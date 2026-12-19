package com.fasterNL.colorblocks;

import org.bukkit.DyeColor;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Apart from the windows, so tests reach it */
final class ItemEdits {

    static final String MATERIAL = "material";
    static final String MATERIAL_ALIAS = "item";
    static final String CANCEL_WORD = "none";
    static final int MAX_NAME_LENGTH = 64;

    private static final Pattern NEW_ID = Pattern.compile("[a-z0-9_]{1,32}");
    private static final Pattern HEX = Pattern.compile("#?([0-9A-Fa-f]{6})");

    private ItemEdits() {
    }

    static Map<String, Object> newItem() {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("type", "stick");
        values.put(MATERIAL, "STICK");
        values.put("radius", 1);
        values.put("color", "#FFFFFF");
        values.put("effect", "none");
        values.put("sound", "");
        return values;
    }

    /** For the settings window without --edit */
    static Map<String, Object> values(BrushDefinition brush) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("type", brush.type().name().toLowerCase(Locale.ROOT));
        values.put(MATERIAL, brush.material().name());
        values.put("name", brush.displayName());
        if (brush.customModelData() != null) {
            values.put("cmd", brush.customModelData());
        }
        if (brush.hasModel()) {
            values.put("model", brush.model());
        }
        values.put("hex_texture", brush.hexTexture());
        values.put("radius", brush.radius());
        values.put("shape", shape(brush.shape(), brush.sprayFade()));
        values.put("color", brush.randomColor() ? "random" : hexColor(brush.rgb()));
        values.put("effect", effect(brush.effect(), brush.effectOffset()));
        values.put("sound", brush.sound());
        if (!brush.lore().isEmpty()) {
            values.put("lore", brush.lore().size() == 1 ? brush.lore().get(0) : brush.lore());
        }
        values.put("color_copy", brush.colorCopy());
        return values;
    }

    /** An unknown type gives stick */
    static String nextType(String type) {
        return next(BrushDefinition.ToolType.values(), type);
    }

    /** A missing shape counts as circle */
    static String nextShape(String shape) {
        return next(BrushDefinition.Shape.values(), shape.isBlank() ? "circle" : shapeName(shape));
    }

    static String shape(BrushDefinition.Shape shape, int fade) {
        String name = shape.name().toLowerCase(Locale.ROOT);
        return fade > 0 ? name + ":" + fade : name;
    }

    /** 0 for any shape but spray:N, or a broken value */
    static int sprayFade(String shape) {
        try {
            return BrushCatalog.parseShape(shape).fade();
        } catch (InvalidValue exception) {
            return 0;
        }
    }

    /** Stays within 0-100, spray:0 is written as spray */
    static String withSprayFade(String shape, int delta) {
        int fade = Math.max(0, Math.min(100, sprayFade(shape) + delta));
        return shape(BrushDefinition.Shape.SPRAY, fade);
    }

    private static String shapeName(String shape) {
        int colon = shape.indexOf(':');
        return colon < 0 ? shape : shape.substring(0, colon);
    }

    private static String next(Enum<?>[] values, String current) {
        for (int index = 0; index < values.length; index++) {
            if (values[index].name().equalsIgnoreCase(current.trim())) {
                return values[(index + 1) % values.length].name().toLowerCase(Locale.ROOT);
            }
        }
        return values[0].name().toLowerCase(Locale.ROOT);
    }

    static int whole(Object raw, int fallback) {
        OptionalLong value = ConfigValues.integer(raw);
        return value.isPresent() && value.getAsLong() >= Integer.MIN_VALUE && value.getAsLong() <= Integer.MAX_VALUE
                ? (int) value.getAsLong()
                : fallback;
    }

    static Optional<String> newIdError(String id) {
        if (!NEW_ID.matcher(id).matches()) {
            return Optional.of("Invalid id '" + id + "'. Expected 1 to 32 lower case letters, digits and '_'");
        }
        if (id.equals(BrushCatalog.RESERVED_ID)) {
            return Optional.of("The id '" + BrushCatalog.RESERVED_ID + "' is taken by /cb item menu");
        }
        if (id.equals(ConfigUpdater.VERSION_KEY)) {
            return Optional.of("The id '" + ConfigUpdater.VERSION_KEY + "' is taken by the version of items.yml");
        }
        return Optional.empty();
    }

    static Optional<String> nameError(String name) {
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH) {
            return Optional.of("Invalid name '" + name + "'. Expected 1 to " + MAX_NAME_LENGTH + " characters");
        }
        return Optional.empty();
    }

    /** The alias item stays when the file uses it */
    static String materialKey(Map<String, Object> values) {
        return !values.containsKey(MATERIAL) && values.containsKey(MATERIAL_ALIAS) ? MATERIAL_ALIAS : MATERIAL;
    }

    /** #RRGGBB in upper case, empty when the text is not a color */
    static Optional<String> hexColor(String text) {
        var matcher = HEX.matcher(text.trim());
        return matcher.matches()
                ? Optional.of("#" + matcher.group(1).toUpperCase(Locale.ROOT))
                : Optional.empty();
    }

    static String hexColor(int rgb) {
        return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF);
    }

    /** As leather armor. Random or no color gives the dye itself */
    static String mixColor(String color, DyeColor dye) {
        OptionalInt current = hexColor(color).map(hex -> OptionalInt.of(Integer.parseInt(hex.substring(1), 16)))
                .orElse(OptionalInt.empty());
        return hexColor(DyeMixing.mix(current, List.of(DyeMixing.rgb(dye))));
    }

    static int radius(int current, int delta) {
        return Math.max(PaintItemData.MIN_ERASER_RADIUS, Math.min(PaintItemData.MAX_ERASER_RADIUS, current + delta));
    }

    /** In decimal: 0.1 steps in double would leave tails like 0.30000000000000004 */
    static double offset(double current, double delta) {
        return BigDecimal.valueOf(current).add(BigDecimal.valueOf(delta)).doubleValue();
    }

    static int customModelData(int current, int delta) {
        return Math.max(0, current + delta);
    }

    static String effect(BrushDefinition.Effect effect, BrushDefinition.EffectOffset offset) {
        if (effect == BrushDefinition.Effect.NONE) {
            return "none";
        }
        return effect.name().toLowerCase(Locale.ROOT) + ":"
                + number(offset.x()) + "," + number(offset.y()) + "," + number(offset.z());
    }

    static BrushCatalog.ParsedEffect parsedEffect(Object raw) {
        try {
            return BrushCatalog.parseEffect(raw == null ? "none" : raw.toString());
        } catch (IllegalArgumentException exception) {
            return BrushCatalog.parseEffect("none");
        }
    }

    /** The offsets stay when the effect changes, after none they start from zero */
    static BrushDefinition.Effect nextEffect(BrushDefinition.Effect effect) {
        return switch (effect) {
            case PIXEL -> BrushDefinition.Effect.ITEM;
            case ITEM -> BrushDefinition.Effect.NONE;
            case NONE -> BrushDefinition.Effect.PIXEL;
        };
    }

    static String number(double value) {
        String text = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
        return text.equals("-0") ? "0" : text;
    }

    /** .bbmodel files and flat _color.png layers */
    static List<String> models(Path resourceDirectory) {
        TreeSet<String> names = new TreeSet<>();
        if (!Files.isDirectory(resourceDirectory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(resourceDirectory)) {
            files.map(path -> path.getFileName().toString()).forEach(file -> {
                String name = null;
                if (file.endsWith(".bbmodel")) {
                    name = file.substring(0, file.length() - ".bbmodel".length());
                } else if (file.endsWith("_color.png")) {
                    name = file.substring(0, file.length() - "_color.png".length());
                }
                if (name != null && ColorPackBuilder.NAME.matcher(name).matches()) {
                    names.add(name);
                }
            });
        } catch (IOException exception) {
            return List.of();
        }
        return new ArrayList<>(names);
    }

    /** After the last comes no model, then the first */
    static String nextModel(List<String> models, String current) {
        if (models.isEmpty()) {
            return "";
        }
        int index = models.indexOf(current);
        if (index < 0) {
            return current.isEmpty() ? models.get(0) : "";
        }
        return index + 1 < models.size() ? models.get(index + 1) : "";
    }
}
