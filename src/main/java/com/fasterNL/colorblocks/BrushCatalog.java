package com.fasterNL.colorblocks;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class BrushCatalog {

    private static final Pattern RGB_HEX = Pattern.compile("^(?:#|0[xX])?([0-9A-Fa-f]{6})$");
    private static final Set<String> KNOWN_KEYS = Set.of(
            "type",
            "material",
            "item",
            "name",
            "cmd",
            "model",
            "hex_texture",
            "radius",
            "shape",
            "color",
            "effect",
            "sound",
            "lore",
            "color_copy"
    );

    private static final String ID_KEY = "item id";
    private static final String TYPES = "stick, erase or fill";
    private static final String MATERIAL = "an item material, for example STICK";
    private static final String RADIUS = "an integer from 0 to 12";
    private static final String COLOR = "\"#RRGGBB\" or random";
    private static final String EFFECT = "<pixel|item>:<x>,<y>,<z> or none, for example pixel:0,0,0";
    private static final String LORE = "a text or a list of lines";

    /** Taken by /cb item menu */
    static final String RESERVED_ID = "menu";

    private final ColorBlocks plugin;
    private final File file;
    private Map<String, BrushDefinition> brushes = Map.of();
    private Map<String, String> rejected = Map.of();

    BrushCatalog(ColorBlocks plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "items.yml");
        if (!file.isFile()) {
            plugin.saveResource("items.yml", false);
        }
        reload();
    }

    void reload() {
        Load load = load(YamlConfiguration.loadConfiguration(file));
        load.warnings().forEach(plugin.getLogger()::warning);
        brushes = load.items();
        rejected = load.rejected();
        plugin.getLogger().info("Loaded " + Chat.count(brushes.size(), "item") + " from items.yml");
        long hexTextureBrushes = brushes.values().stream()
                .filter(BrushDefinition::hexTexture)
                .count();
        if (hexTextureBrushes > 0) {
            if (plugin.getItemColorTintSupport().isAvailable()) {
                plugin.getLogger().info("hex_texture shows the item color on " + Chat.count((int) hexTextureBrushes, "item"));
            } else {
                plugin.getLogger().info(
                        "Before Minecraft 1.21.4 hex_texture shows the resource pack variant"
                                + " of the nearest dye on items with a model"
                );
            }
        }
    }

    /** Does not touch the plugin: the item menu checks a draft with it before saving */
    static Load load(ConfigurationSection root) {
        Map<String, BrushDefinition> loaded = new LinkedHashMap<>();
        Map<String, String> rejected = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
        Map<String, BrushDefinition> modelsByCmd = new LinkedHashMap<>();
        for (String id : root.getKeys(false)) {
            if (id.equals(ConfigUpdater.VERSION_KEY)) {
                continue;
            }
            ConfigurationSection section = root.getConfigurationSection(id);
            if (section == null) {
                warnings.add("Invalid item '" + id + "' in items.yml. Expected a section of keys; item skipped");
                continue;
            }
            for (String key : unknownKeys(section)) {
                warnings.add("Unknown key '" + key + "' in item '" + id + "' is ignored");
            }
            try {
                if (normalize(id).equals(RESERVED_ID)) {
                    throw new InvalidValue(ID_KEY, id, "an id other than " + RESERVED_ID + ", which /cb item menu takes");
                }
                BrushDefinition brush = parse(id, section);
                // The pack picks the model of a material by cmd, so one number holds one model
                if (brush.hasModel()) {
                    BrushDefinition owner = modelsByCmd.putIfAbsent(
                            brush.material().name() + ":" + brush.customModelData(), brush);
                    if (owner != null && !owner.model().equals(brush.model())) {
                        throw new InvalidValue("cmd", brush.customModelData(), "a cmd other than "
                                + brush.customModelData() + ", which shows model '" + owner.model()
                                + "' of item '" + owner.id() + "'");
                    }
                }
                if (loaded.putIfAbsent(normalize(id), brush) != null) {
                    warnings.add("Duplicate item id '" + id + "' in items.yml; the first one is used");
                }
            } catch (InvalidValue invalid) {
                rejected.put(id, invalid.getMessage());
                String place = invalid.key().equals(ID_KEY) ? "in items.yml" : "in item '" + id + "'";
                warnings.add(invalid.at(place, "item skipped"));
            } catch (RuntimeException exception) {
                rejected.put(id, exception.getMessage());
                warnings.add("Invalid item '" + id + "' in items.yml: " + exception.getMessage() + "; item skipped");
            }
        }
        return new Load(
                Collections.unmodifiableMap(loaded),
                Collections.unmodifiableMap(rejected),
                List.copyOf(warnings)
        );
    }

    /** Item id to the reason */
    Map<String, String> rejected() {
        return rejected;
    }

    File file() {
        return file;
    }

    Optional<BrushDefinition> find(String id) {
        return Optional.ofNullable(brushes.get(normalize(id)));
    }

    List<String> ids() {
        return brushes.values().stream().map(BrushDefinition::id).toList();
    }

    ItemStack createItem(BrushDefinition brush, PaintItemData itemData) {
        ItemStack item = new ItemStack(brush.material());
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            throw new IllegalArgumentException("Material does not support item metadata");
        }
        plugin.getPlatform().name(meta, Text.of(brush.displayName()));
        if (!brush.lore().isEmpty()) {
            plugin.getPlatform().lore(meta, brush.lore().stream().map(Text::of).toList());
        }
        if (brush.customModelData() != null) {
            meta.setCustomModelData(brush.customModelData());
        }
        item.setItemMeta(meta);
        itemData.setConfiguredBrush(item, brush);
        itemData.setStage(item, 1);
        if (brush.hexTexture()) {
            plugin.getItemColorAppearance().show(item, brush, brush.nextRgb());
        }
        return item;
    }

    List<ColorPackBuilder.ItemModel> itemModels() {
        return brushes.values().stream()
                .filter(BrushDefinition::hasModel)
                .map(brush -> new ColorPackBuilder.ItemModel(brush.material(), brush.customModelData(), brush.model()))
                .toList();
    }

    // Or a typo in a key name silently keeps the default value
    static List<String> unknownKeys(ConfigurationSection section) {
        return section.getKeys(false).stream()
                .filter(key -> !KNOWN_KEYS.contains(key))
                .sorted()
                .toList();
    }

    /** A value that makes the item unusable throws InvalidValue */
    static BrushDefinition parse(String id, ConfigurationSection section) {
        String rawType = required(section, "type", TYPES);
        BrushDefinition.ToolType type = switch (rawType.toLowerCase(Locale.ROOT)) {
            case "stick" -> BrushDefinition.ToolType.STICK;
            case "erase" -> BrushDefinition.ToolType.ERASE;
            case "fill" -> BrushDefinition.ToolType.FILL;
            default -> throw new InvalidValue("type", rawType, TYPES);
        };

        String materialKey = hasText(section, "material") || !hasText(section, "item") ? "material" : "item";
        // Messages name the key the file uses: material, or its alias item
        String materialName = required(section, materialKey, MATERIAL);
        Material material = Material.matchMaterial(materialName);
        if (material == null || material.isAir() || !material.isItem()) {
            throw new InvalidValue("material", materialName, MATERIAL);
        }
        String displayName = section.getString("name", id).trim();
        if (displayName.isEmpty()) {
            displayName = id;
        }

        Integer customModelData = section.contains("cmd")
                ? wholeNumber(section, "cmd", "an integer")
                : null;
        // The number of a color variant is cmd * 10000 + dye, so the cmd of a model is limited to 1-9999
        String model = section.getString("model", "").trim();
        if (!model.isEmpty()) {
            if (!ColorPackBuilder.NAME.matcher(model).matches()) {
                throw new InvalidValue("model", model, "a file name of a-z, 0-9, '_', '-' and '.'");
            }
            if (customModelData == null
                    || customModelData < 1
                    || customModelData >= ColorPackBuilder.VARIANT_STEP) {
                throw new InvalidValue("cmd", customModelData, "1 to 9999 for an item with a model");
            }
        }
        // A texture name here does not turn the option on
        Object rawHexTexture = section.get("hex_texture");
        if (rawHexTexture != null && !(rawHexTexture instanceof Boolean)) {
            throw new InvalidValue("hex_texture", rawHexTexture, "true or false");
        }
        boolean hexTexture = Boolean.TRUE.equals(rawHexTexture);
        if (hexTexture && type == BrushDefinition.ToolType.ERASE) {
            throw new InvalidValue("hex_texture", true, "false for an erase item");
        }
        int radius = section.contains("radius")
                ? wholeNumber(section, "radius", RADIUS)
                : 1;
        if (radius < PaintItemData.MIN_ERASER_RADIUS
                || radius > PaintItemData.MAX_ERASER_RADIUS) {
            throw new InvalidValue("radius", section.get("radius"), RADIUS);
        }
        String rawShape = section.getString("shape", "circle").trim();
        ParsedShape shape = parseShape(rawShape);
        // An eraser removes whole pixels, so it cannot leave a faded one
        if (shape.fade() > 0 && type == BrushDefinition.ToolType.ERASE) {
            throw new InvalidValue("shape", rawShape, "circle, square or spray for an erase item");
        }

        // YAML reads an unquoted #FF0000 as a comment: the key disappears, and the brush would silently turn white
        Object rawColor = section.get("color");
        if (type != BrushDefinition.ToolType.ERASE && rawColor == null) {
            throw new InvalidValue("color", null, COLOR + " for a stick or fill item");
        }
        boolean randomColor = false;
        int rgb = 0xFFFFFF;
        if (rawColor != null) {
            String color = rawColor.toString().trim();
            randomColor = color.equalsIgnoreCase("random");
            rgb = randomColor ? 0xFFFFFF : parseRgb(color);
        }

        ParsedEffect parsedEffect = parseEffect(required(section, "effect", EFFECT));

        Object rawColorCopy = section.get("color_copy");
        if (rawColorCopy != null && !(rawColorCopy instanceof Boolean)) {
            throw new InvalidValue("color_copy", rawColorCopy, "true or false");
        }
        boolean colorCopy = Boolean.TRUE.equals(rawColorCopy);
        if (colorCopy && type == BrushDefinition.ToolType.ERASE) {
            throw new InvalidValue("color_copy", true, "false for an erase item");
        }

        return new BrushDefinition(
                id,
                type,
                material,
                displayName,
                customModelData,
                model,
                hexTexture,
                radius,
                shape.shape(),
                shape.fade(),
                randomColor,
                rgb,
                parsedEffect.effect(),
                parsedEffect.offset(),
                section.getString("sound", "").trim(),
                lore(section.get("lore")),
                colorCopy
        );
    }

    /** One text where \n starts a new line, or a list of lines. YAML turns "\n" in double quotes into a line break */
    static List<String> lore(Object raw) {
        if (raw == null) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object line : list) {
                if (line == null || line instanceof ConfigurationSection || line instanceof Map<?, ?>) {
                    throw new InvalidValue("lore", raw, LORE);
                }
                lines.addAll(splitLines(line.toString()));
            }
        } else if (raw instanceof String text) {
            lines.addAll(splitLines(text));
        } else {
            throw new InvalidValue("lore", raw, LORE);
        }
        return List.copyOf(lines);
    }

    private static List<String> splitLines(String text) {
        return List.of(text.replace("\\n", "\n").split("\n", -1));
    }

    private static int wholeNumber(ConfigurationSection section, String key, String requirement) {
        OptionalLong value = ConfigValues.integer(section.get(key));
        if (value.isEmpty()
                || value.getAsLong() < Integer.MIN_VALUE
                || value.getAsLong() > Integer.MAX_VALUE) {
            throw new InvalidValue(key, section.get(key), requirement);
        }
        return (int) value.getAsLong();
    }

    static ParsedEffect parseEffect(String rawEffect) {
        String value = rawEffect.trim();
        if (value.equalsIgnoreCase("none")) {
            return new ParsedEffect(
                    BrushDefinition.Effect.NONE,
                    BrushDefinition.EffectOffset.ZERO
            );
        }

        int separator = value.indexOf(':');
        if (separator < 1) {
            throw new InvalidValue("effect", value, EFFECT);
        }
        BrushDefinition.Effect effect = switch (
                value.substring(0, separator).trim().toLowerCase(Locale.ROOT)
        ) {
            case "pixel" -> BrushDefinition.Effect.PIXEL;
            case "item" -> BrushDefinition.Effect.ITEM;
            default -> throw new InvalidValue("effect", value, EFFECT);
        };

        String[] values = value.substring(separator + 1).split(",", -1);
        if (values.length != 3) {
            throw new InvalidValue("effect", value, EFFECT);
        }
        try {
            return new ParsedEffect(effect, new BrushDefinition.EffectOffset(
                    Double.parseDouble(values[0].trim()),
                    Double.parseDouble(values[1].trim()),
                    Double.parseDouble(values[2].trim())
            ));
        } catch (IllegalArgumentException exception) {
            // NaN and infinity come here too, the offset refuses them
            throw new InvalidValue("effect", value, EFFECT);
        }
    }

    private static int parseRgb(String input) {
        Matcher matcher = RGB_HEX.matcher(input);
        if (!matcher.matches()) {
            throw new InvalidValue("color", input, COLOR);
        }
        return Integer.parseInt(matcher.group(1), 16);
    }

    private static String required(ConfigurationSection section, String path, String expected) {
        String value = section.getString(path);
        if (value == null || value.isBlank()) {
            throw new InvalidValue(path, null, expected);
        }
        return value.trim();
    }

    private static boolean hasText(ConfigurationSection section, String path) {
        String value = section.getString(path);
        return value != null && !value.isBlank();
    }

    private static String normalize(String id) {
        return id.trim().toLowerCase(Locale.ROOT);
    }

    record ParsedShape(BrushDefinition.Shape shape, int fade) {
    }

    /** spray alone is spray:0 */
    static ParsedShape parseShape(String raw) {
        String shape = raw.trim().toLowerCase(Locale.ROOT);
        switch (shape) {
            case "circle" -> {
                return new ParsedShape(BrushDefinition.Shape.CIRCLE, 0);
            }
            case "square" -> {
                return new ParsedShape(BrushDefinition.Shape.SQUARE, 0);
            }
            case "spray" -> {
                return new ParsedShape(BrushDefinition.Shape.SPRAY, 0);
            }
            default -> {
            }
        }
        if (shape.startsWith("spray:")) {
            String number = shape.substring("spray:".length()).trim();
            if (number.matches("[0-9]{1,3}") && Integer.parseInt(number) <= 100) {
                return new ParsedShape(BrushDefinition.Shape.SPRAY, Integer.parseInt(number));
            }
        }
        throw new InvalidValue("shape", raw.trim(), "circle, square, spray or spray:<0-100>");
    }

    /** rejected - item id to the reason */
    record Load(Map<String, BrushDefinition> items, Map<String, String> rejected, List<String> warnings) {
    }

    record ParsedEffect(
            BrushDefinition.Effect effect,
            BrushDefinition.EffectOffset offset
    ) {
    }
}
