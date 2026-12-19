package com.fasterNL.colorblocks;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.bukkit.DyeColor;
import org.bukkit.Material;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** One pack for clients 1.20.4 and newer, from the files of resourcepacks/Resource */
final class ColorPackBuilder {

    static final String FOLDER = "resourcepacks";
    static final String DESCRIPTION = "ColorBlocks - paint pixels on any block\n"
            + "Brushes and spray cans · 1.20.4+";
    /** Color variant d of the model with cmd N gets N * step + d + 1 */
    static final int VARIANT_STEP = 10000;
    static final Pattern NAME = Pattern.compile("[a-z0-9_.-]+");

    private static final String TINTED_SUFFIX = "_color";
    private static final int FORMAT_1_20_4 = 22;
    private static final int LAST_PACK_FORMAT_VERSION = 64;
    private static final int FORMAT_26_3 = 97;
    private static final int OPAQUE_WHITE = -1;
    private static final Set<Double> ROTATION_ANGLES = Set.of(-45.0, -22.5, 0.0, 22.5, 45.0);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    record ItemModel(Material material, int customModelData, String model) {
    }

    private static final List<String> DEFAULT_RESOURCES = List.of("brush_color.png", "spray_can.bbmodel");

    private final Path resourceDirectory;
    private final Path packDirectory;
    private final Path zipFile;
    private final Logger logger;
    private final boolean defaultFontGlyphs;

    /** defaultFontGlyphs also puts the canvas glyphs in the default font, for Spigot */
    ColorPackBuilder(Path root, Logger logger, boolean defaultFontGlyphs) {
        this.resourceDirectory = root.resolve("Resource");
        this.packDirectory = root.resolve("ColorPack");
        this.zipFile = root.resolve("ColorPack.zip");
        this.logger = logger;
        this.defaultFontGlyphs = defaultFontGlyphs;
    }

    // An existing folder belongs to the server
    boolean installDefaultResources() throws IOException {
        if (Files.exists(resourceDirectory)) {
            return false;
        }
        Files.createDirectories(resourceDirectory);
        for (String name : DEFAULT_RESOURCES) {
            Files.write(resourceDirectory.resolve(name), template("Resource/" + name));
        }
        return true;
    }

    static int variantModelData(int customModelData, DyeColor dye) {
        return customModelData * VARIANT_STEP + dye.ordinal() + 1;
    }

    // A broken model is logged and left out, the rest is still built
    int build(List<ItemModel> items) throws IOException {
        if (installDefaultResources()) {
            logger.info("Created resourcepacks/Resource with the models of the default items");
        }
        deleteTree(packDirectory);
        Files.createDirectories(packDirectory);

        writeJson("pack.mcmeta", packMeta());
        writeBytes("pack.png", template("pack.png"));
        writeJson("assets/colorblocks/font/pixels.json", fadedFont(json(template("pixels.json"))));
        writeBytes("assets/colorblocks/textures/font/pixel.png", template("pixel.png"));
        BufferedImage pixel = ImageIO.read(new ByteArrayInputStream(template("pixel.png")));
        for (int level = 1; level <= PixelColor.MAX_LEVEL; level++) {
            writeImage("assets/colorblocks/textures/font/pixel_" + level + ".png",
                    fade(pixel, PixelColor.opacity(level)));
        }
        if (defaultFontGlyphs) {
            writeJson("assets/minecraft/font/default.json", fadedFont(json(template("pixels-default.json"))));
        }

        Map<String, Model> models = new TreeMap<>();
        for (ItemModel item : items) {
            if (models.containsKey(item.model())) {
                continue;
            }
            try {
                models.put(item.model(), load(item.model()));
            } catch (IllegalArgumentException | IOException exception) {
                logger.severe("Model '" + item.model() + "' is left out of ColorPack: " + exception.getMessage());
            }
        }

        Map<Material, Map<Integer, ItemModel>> mapped = new TreeMap<>();
        for (ItemModel item : items) {
            if (models.containsKey(item.model())) {
                mapped.computeIfAbsent(item.material(), ignored -> new TreeMap<>())
                        .putIfAbsent(item.customModelData(), item);
            }
        }
        for (Model model : models.values()) {
            writeModel(model);
        }
        for (Map.Entry<Material, Map<Integer, ItemModel>> material : mapped.entrySet()) {
            String id = material.getKey().getKey().getKey();
            writeJson("assets/minecraft/models/item/" + id + ".json",
                    legacyModel(material.getKey(), material.getValue().values(), models));
            writeJson("assets/minecraft/items/" + id + ".json",
                    itemDefinition(material.getKey(), material.getValue().values(), models));
        }
        zip();
        return models.size();
    }

    // Clients before 1.21.9 read pack_format and supported_formats (up to 64), newer ones min_format and max_format
    //
    // Clients before 1.21.4 take the model of the material with overrides, newer ones items/<material>.json
    private static JsonObject packMeta() {
        JsonObject pack = new JsonObject();
        pack.addProperty("description", DESCRIPTION);
        pack.addProperty("pack_format", FORMAT_1_20_4);
        JsonArray supported = new JsonArray();
        supported.add(FORMAT_1_20_4);
        supported.add(LAST_PACK_FORMAT_VERSION);
        pack.add("supported_formats", supported);
        pack.addProperty("min_format", FORMAT_1_20_4);
        pack.addProperty("max_format", FORMAT_26_3);
        JsonObject root = new JsonObject();
        root.add("pack", pack);
        return root;
    }

    // Tinted textures take the item color. A layered model is a flat sprite over an uncolored layer
    private record Model(
            String name,
            JsonObject json,
            Map<String, BufferedImage> textures,
            Set<String> tinted,
            boolean layered
    ) {
    }

    private Model load(String name) throws IOException {
        Path bbmodel = resourceDirectory.resolve(name + ".bbmodel");
        Path colorLayer = resourceDirectory.resolve(name + TINTED_SUFFIX + ".png");
        boolean hasBbmodel = Files.isRegularFile(bbmodel);
        boolean hasColorLayer = Files.isRegularFile(colorLayer);
        if (hasBbmodel && hasColorLayer) {
            throw new IllegalArgumentException("both " + name + ".bbmodel and " + name + TINTED_SUFFIX
                    + ".png are in resourcepacks/Resource; keep one of them");
        }
        if (hasBbmodel) {
            return loadBbmodel(name, bbmodel);
        }
        if (hasColorLayer) {
            return loadSprite(name, colorLayer, resourceDirectory.resolve(name + ".png"));
        }
        throw new IllegalArgumentException("resourcepacks/Resource has neither " + name + ".bbmodel nor "
                + name + TINTED_SUFFIX + ".png");
    }

    // The _color layer goes over the item's own picture or over the vanilla stick. It covers the layer below, as the
    // overlay of leather armor, so only the tip changes color
    private Model loadSprite(String name, Path colorLayer, Path base) throws IOException {
        Map<String, BufferedImage> textures = new LinkedHashMap<>();
        textures.put(name + TINTED_SUFFIX, readImage(colorLayer));
        String baseTexture = "minecraft:item/stick";
        if (Files.isRegularFile(base)) {
            textures.put(name, readImage(base));
            baseTexture = texturePath(name, name);
        }
        JsonObject layers = new JsonObject();
        layers.addProperty("layer0", baseTexture);
        layers.addProperty("layer1", texturePath(name, name + TINTED_SUFFIX));
        JsonObject json = new JsonObject();
        json.addProperty("parent", "minecraft:item/handheld");
        json.add("textures", layers);
        return new Model(name, json, textures, Set.of(name + TINTED_SUFFIX), true);
    }

    // The java_block format: elements in outliner order, rotation about one axis. Faces of textures named *_color get
    // tintindex 0 and take the item color
    private Model loadBbmodel(String name, Path file) throws IOException {
        JsonObject bbmodel;
        try {
            bbmodel = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException(name + ".bbmodel is not valid JSON: " + exception.getMessage());
        }
        JsonArray textureList = array(bbmodel, "textures");
        Map<String, BufferedImage> textures = new LinkedHashMap<>();
        Set<String> tinted = new LinkedHashSet<>();
        List<String> keys = new ArrayList<>();
        List<String> textureNames = new ArrayList<>();
        Map<String, Integer> byUuid = new HashMap<>();
        JsonObject references = new JsonObject();
        String particle = null;
        for (int index = 0; index < textureList.size(); index++) {
            JsonObject texture = textureList.get(index).getAsJsonObject();
            String textureName = string(texture, "name").toLowerCase(Locale.ROOT);
            if (textureName.endsWith(".png")) {
                textureName = textureName.substring(0, textureName.length() - ".png".length());
            }
            if (!NAME.matcher(textureName).matches()) {
                throw new IllegalArgumentException("texture name '" + textureName
                        + "' may use only a-z, 0-9, '_', '-' and '.'");
            }
            String key = texture.has("id") ? texture.get("id").getAsString() : Integer.toString(index);
            textures.put(textureName, embeddedImage(texture, textureName));
            if (textureName.endsWith(TINTED_SUFFIX)) {
                tinted.add(textureName);
            }
            keys.add(key);
            textureNames.add(textureName);
            if (texture.has("uuid")) {
                byUuid.put(texture.get("uuid").getAsString(), index);
            }
            references.addProperty(key, texturePath(name, textureName));
            if (particle == null && texture.has("particle") && texture.get("particle").getAsBoolean()) {
                particle = texturePath(name, textureName);
            }
        }
        if (textures.isEmpty()) {
            throw new IllegalArgumentException(name + ".bbmodel has no textures");
        }
        references.addProperty("particle", particle == null ? texturePath(name, textureNames.get(0)) : particle);

        Map<String, JsonObject> elementsByUuid = new HashMap<>();
        for (JsonElement element : array(bbmodel, "elements")) {
            JsonObject object = element.getAsJsonObject();
            elementsByUuid.put(string(object, "uuid"), object);
        }
        List<String> order = new ArrayList<>();
        for (JsonElement node : array(bbmodel, "outliner")) {
            collectOutliner(node, order);
        }
        JsonArray elements = new JsonArray();
        for (String uuid : order) {
            JsonObject element = elementsByUuid.get(uuid);
            if (element == null || (element.has("export") && !element.get("export").getAsBoolean())) {
                continue;
            }
            elements.add(element(element, keys, textureNames, byUuid, tinted));
        }

        JsonObject json = new JsonObject();
        json.add("textures", references);
        json.add("elements", elements);
        if (bbmodel.has("display")) {
            json.add("display", bbmodel.get("display").deepCopy());
        }
        if (bbmodel.has("ambientocclusion") && !bbmodel.get("ambientocclusion").getAsBoolean()) {
            json.addProperty("ambientocclusion", false);
        }
        if (bbmodel.has("front_gui_light") && bbmodel.get("front_gui_light").getAsBoolean()) {
            json.addProperty("gui_light", "front");
        }
        return new Model(name, json, textures, tinted, false);
    }

    private static void collectOutliner(JsonElement node, List<String> order) {
        if (node.isJsonPrimitive()) {
            order.add(node.getAsString());
            return;
        }
        JsonObject group = node.getAsJsonObject();
        if (group.has("children")) {
            for (JsonElement child : group.getAsJsonArray("children")) {
                collectOutliner(child, order);
            }
        }
    }

    private static JsonObject element(
            JsonObject source,
            List<String> keys,
            List<String> textureNames,
            Map<String, Integer> byUuid,
            Set<String> tinted
    ) {
        String elementName = source.has("name") ? source.get("name").getAsString() : "element";
        double inflate = source.has("inflate") ? source.get("inflate").getAsDouble() : 0.0;
        JsonObject out = new JsonObject();
        out.add("from", shifted(array(source, "from"), -inflate));
        out.add("to", shifted(array(source, "to"), inflate));
        if (source.has("rotation") && source.get("rotation").isJsonArray()) {
            JsonArray rotation = source.getAsJsonArray("rotation");
            int axis = -1;
            for (int index = 0; index < 3; index++) {
                if (rotation.get(index).getAsDouble() != 0.0) {
                    if (axis >= 0) {
                        throw new IllegalArgumentException("element '" + elementName
                                + "' rotates around more than one axis");
                    }
                    axis = index;
                }
            }
            if (axis >= 0) {
                double angle = rotation.get(axis).getAsDouble();
                if (!ROTATION_ANGLES.contains(angle)) {
                    throw new IllegalArgumentException("element '" + elementName
                            + "' rotates by " + angle + "; Java models allow -45, -22.5, 0, 22.5 and 45");
                }
                JsonObject javaRotation = new JsonObject();
                javaRotation.add("angle", rotation.get(axis));
                javaRotation.addProperty("axis", String.valueOf("xyz".charAt(axis)));
                javaRotation.add("origin", array(source, "origin").deepCopy());
                out.add("rotation", javaRotation);
            }
        }
        if (source.has("shade") && !source.get("shade").getAsBoolean()) {
            out.addProperty("shade", false);
        }
        JsonObject faces = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : source.getAsJsonObject("faces").entrySet()) {
            JsonObject face = entry.getValue().getAsJsonObject();
            JsonElement texture = face.get("texture");
            if (texture == null || texture.isJsonNull()) {
                continue;
            }
            int index = texture.getAsJsonPrimitive().isNumber()
                    ? texture.getAsInt()
                    : byUuid.getOrDefault(texture.getAsString(), -1);
            if (index < 0 || index >= keys.size()) {
                throw new IllegalArgumentException("element '" + elementName + "' uses a missing texture");
            }
            JsonObject faceOut = new JsonObject();
            faceOut.add("uv", face.get("uv").deepCopy());
            faceOut.addProperty("texture", "#" + keys.get(index));
            if (face.has("rotation") && face.get("rotation").getAsDouble() != 0.0) {
                faceOut.add("rotation", face.get("rotation"));
            }
            if (face.has("cullface") && !face.get("cullface").getAsString().isEmpty()) {
                faceOut.add("cullface", face.get("cullface"));
            }
            if (tinted.contains(textureNames.get(index))) {
                faceOut.addProperty("tintindex", 0);
            }
            faces.add(entry.getKey(), faceOut);
        }
        out.add("faces", faces);
        return out;
    }

    private static JsonArray shifted(JsonArray point, double amount) {
        if (amount == 0.0) {
            return point.deepCopy();
        }
        JsonArray shifted = new JsonArray();
        for (JsonElement value : point) {
            shifted.add(value.getAsDouble() + amount);
        }
        return shifted;
    }

    // Clients before 1.21.4 cannot color a model with the color of the item, so its _color layers are multiplied by the
    // 16 vanilla dyes in advance
    private void writeModel(Model model) throws IOException {
        for (Map.Entry<String, BufferedImage> texture : model.textures().entrySet()) {
            writeImage(textureFile(model, texture.getKey()), texture.getValue());
            if (!model.tinted().contains(texture.getKey())) {
                continue;
            }
            for (DyeColor dye : DyeColor.values()) {
                writeImage(textureFile(model, variantName(texture.getKey(), dye)),
                        multiply(texture.getValue(), DyeMixing.rgb(dye)));
            }
        }
        writeJson("assets/colorblocks/models/item/" + model.name() + ".json", model.json());
        if (model.tinted().isEmpty()) {
            return;
        }
        for (DyeColor dye : DyeColor.values()) {
            JsonObject variant = model.json().deepCopy();
            JsonObject textures = variant.getAsJsonObject("textures");
            for (Map.Entry<String, JsonElement> reference : textures.entrySet()) {
                for (String tintedName : model.tinted()) {
                    if (reference.getValue().getAsString().equals(texturePath(model.name(), tintedName))) {
                        reference.setValue(new JsonPrimitive(texturePath(model.name(), variantName(tintedName, dye))));
                    }
                }
            }
            writeJson("assets/colorblocks/models/item/" + variantModel(model.name(), dye) + ".json", variant);
        }
    }

    private static JsonObject legacyModel(Material material, Iterable<ItemModel> items, Map<String, Model> models) {
        List<JsonObject> overrides = new ArrayList<>();
        for (ItemModel item : items) {
            Model model = models.get(item.model());
            overrides.add(override(item.customModelData(), "colorblocks:item/" + item.model()));
            for (DyeColor dye : DyeColor.values()) {
                String variant = model.tinted().isEmpty() ? item.model() : variantModel(item.model(), dye);
                overrides.add(override(variantModelData(item.customModelData(), dye), "colorblocks:item/" + variant));
            }
        }
        // The client takes the last matching rule, so the numbers go up
        overrides.sort(Comparator.comparingInt(override ->
                override.getAsJsonObject("predicate").get("custom_model_data").getAsInt()));
        JsonArray list = new JsonArray();
        overrides.forEach(list::add);
        JsonObject vanilla = vanillaModel(material);
        vanilla.add("overrides", list);
        return vanilla;
    }

    // Clients before 1.21.4 read the overrides from the model file of the material, so the file repeats its vanilla
    // look
    //
    // Items with a model of their own (bows, compasses, fences, chests) look simpler there while ColorPack is on
    static JsonObject vanillaModel(Material material) {
        String id = material.getKey().getKey();
        JsonObject model = new JsonObject();
        if (material.isBlock()) {
            model.addProperty("parent", "minecraft:block/" + id);
            return model;
        }
        model.addProperty("parent", handheld(material) ? "minecraft:item/handheld" : "minecraft:item/generated");
        JsonObject textures = new JsonObject();
        textures.addProperty("layer0", "minecraft:item/" + id);
        model.add("textures", textures);
        return model;
    }

    // items/<id>.json of 1.21.4+ names the vanilla model, nothing is copied
    static String vanillaModelId(Material material) {
        return (material.isBlock() ? "minecraft:block/" : "minecraft:item/") + material.getKey().getKey();
    }

    private static boolean handheld(Material material) {
        String name = material.name();
        return material == Material.STICK || material == Material.BLAZE_ROD || material == Material.BONE
                || name.endsWith("_SWORD") || name.endsWith("_AXE") || name.endsWith("_PICKAXE")
                || name.endsWith("_SHOVEL") || name.endsWith("_HOE");
    }

    private static JsonObject override(int customModelData, String model) {
        JsonObject predicate = new JsonObject();
        predicate.addProperty("custom_model_data", customModelData);
        JsonObject override = new JsonObject();
        override.add("predicate", predicate);
        override.addProperty("model", model);
        return override;
    }

    // colors[0] of custom_model_data is the item color. In a flat model the first layer is the stick, a constant white
    // tint keeps it as it is
    private static JsonObject itemDefinition(Material material, Iterable<ItemModel> items, Map<String, Model> models) {
        JsonArray entries = new JsonArray();
        for (ItemModel item : items) {
            Model model = models.get(item.model());
            JsonObject itemModel = new JsonObject();
            itemModel.addProperty("type", "minecraft:model");
            itemModel.addProperty("model", "colorblocks:item/" + item.model());
            if (!model.tinted().isEmpty()) {
                JsonArray tints = new JsonArray();
                if (model.layered()) {
                    JsonObject constant = new JsonObject();
                    constant.addProperty("type", "minecraft:constant");
                    constant.addProperty("value", OPAQUE_WHITE);
                    tints.add(constant);
                }
                JsonObject color = new JsonObject();
                color.addProperty("type", "minecraft:custom_model_data");
                color.addProperty("index", 0);
                color.addProperty("default", OPAQUE_WHITE);
                tints.add(color);
                itemModel.add("tints", tints);
            }
            JsonObject entry = new JsonObject();
            entry.addProperty("threshold", (double) item.customModelData());
            entry.add("model", itemModel);
            entries.add(entry);
        }
        JsonObject fallback = new JsonObject();
        fallback.addProperty("type", "minecraft:model");
        fallback.addProperty("model", vanillaModelId(material));
        JsonObject model = new JsonObject();
        model.addProperty("type", "minecraft:range_dispatch");
        model.addProperty("property", "minecraft:custom_model_data");
        model.addProperty("index", 0);
        model.add("fallback", fallback);
        model.add("entries", entries);
        JsonObject definition = new JsonObject();
        // A brush with color: random or a dye changes its components on every stroke, and 1.21.4+ clients would replay
        // the hand swap animation each time
        definition.addProperty("hand_animation_on_swap", false);
        definition.add("model", model);
        return definition;
    }

    static String variantModel(String model, DyeColor dye) {
        return model + "_" + dye.name().toLowerCase(Locale.ROOT);
    }

    private static String variantName(String texture, DyeColor dye) {
        return texture + "_" + dye.name().toLowerCase(Locale.ROOT);
    }

    private static String texturePath(String model, String texture) {
        return "colorblocks:item/" + model + "/" + texture;
    }

    private static String textureFile(Model model, String texture) {
        return "assets/colorblocks/textures/item/" + model.name() + "/" + texture + ".png";
    }

    // As the client does: channel by channel, alpha stays
    static BufferedImage multiply(BufferedImage source, int rgb) {
        BufferedImage result = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        int red = rgb >> 16 & 0xFF;
        int green = rgb >> 8 & 0xFF;
        int blue = rgb & 0xFF;
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                int pixel = source.getRGB(x, y);
                int alpha = pixel >>> 24;
                int r = Math.round((pixel >> 16 & 0xFF) * red / 255.0f);
                int g = Math.round((pixel >> 8 & 0xFF) * green / 255.0f);
                int b = Math.round((pixel & 0xFF) * blue / 255.0f);
                result.setRGB(x, y, alpha << 24 | r << 16 | g << 8 | b);
            }
        }
        return result;
    }

    private static BufferedImage embeddedImage(JsonObject texture, String name) throws IOException {
        if (!texture.has("source")) {
            throw new IllegalArgumentException("texture '" + name + "' has no embedded image");
        }
        String source = texture.get("source").getAsString();
        int comma = source.indexOf(',');
        if (!source.startsWith("data:image/png;base64,") || comma < 0) {
            throw new IllegalArgumentException("texture '" + name + "' is not an embedded PNG");
        }
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(source.substring(comma + 1))));
        if (image == null) {
            throw new IllegalArgumentException("texture '" + name + "' cannot be read as PNG");
        }
        return image;
    }

    private static BufferedImage readImage(Path file) throws IOException {
        BufferedImage image = ImageIO.read(file.toFile());
        if (image == null) {
            throw new IllegalArgumentException(file.getFileName() + " is not a PNG image");
        }
        return image;
    }

    private static JsonArray array(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonArray()) {
            throw new IllegalArgumentException("'" + key + "' is missing");
        }
        return object.getAsJsonArray(key);
    }

    private static String string(JsonObject object, String key) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()) {
            throw new IllegalArgumentException("'" + key + "' is missing");
        }
        return object.get(key).getAsString();
    }

    // A glyph per fade level of spray:N is the pixel with less alpha. The text color still tints it, so one glyph
    // serves every color
    static JsonObject fadedFont(JsonObject font) {
        JsonObject result = font.deepCopy();
        JsonArray providers = result.getAsJsonArray("providers");
        JsonObject pixel = providers.get(0).getAsJsonObject();
        int code = pixel.getAsJsonArray("chars").get(0).getAsString().codePointAt(0);
        for (int level = 1; level <= PixelColor.MAX_LEVEL; level++) {
            JsonObject faded = pixel.deepCopy();
            faded.addProperty("file", "colorblocks:font/pixel_" + level + ".png");
            JsonArray chars = new JsonArray();
            chars.add(ResourcePackSurfaceRenderer.fadedGlyph(new String(Character.toChars(code)), level));
            faded.add("chars", chars);
            providers.add(faded);
        }
        return result;
    }

    static BufferedImage fade(BufferedImage source, double opacity) {
        BufferedImage result = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                int pixel = source.getRGB(x, y);
                int alpha = (int) Math.round((pixel >>> 24) * opacity);
                result.setRGB(x, y, alpha << 24 | pixel & 0xFFFFFF);
            }
        }
        return result;
    }

    private static JsonObject json(byte[] bytes) {
        return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static byte[] template(String name) throws IOException {
        try (InputStream input = ColorPackBuilder.class.getResourceAsStream("/resourcepacks/" + name)) {
            if (input == null) {
                throw new IOException("resourcepacks/" + name + " is missing from the plugin jar");
            }
            return input.readAllBytes();
        }
    }

    private void writeJson(String path, JsonObject json) throws IOException {
        writeBytes(path, (GSON.toJson(json) + "\n").getBytes(StandardCharsets.UTF_8));
    }

    private void writeImage(String path, BufferedImage image) throws IOException {
        Path file = packDirectory.resolve(path);
        Files.createDirectories(file.getParent());
        if (!ImageIO.write(image, "png", file.toFile())) {
            throw new IOException("No PNG writer is available");
        }
    }

    private void writeBytes(String path, byte[] bytes) throws IOException {
        Path file = packDirectory.resolve(path);
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
    }

    private void zip() throws IOException {
        List<Path> files;
        try (Stream<Path> paths = Files.walk(packDirectory)) {
            files = paths.filter(Files::isRegularFile).sorted().toList();
        }
        Path temporary = zipFile.resolveSibling(zipFile.getFileName() + ".tmp");
        try (OutputStream output = Files.newOutputStream(temporary);
             ZipOutputStream zip = new ZipOutputStream(output)) {
            for (Path file : files) {
                zip.putNextEntry(new ZipEntry(packDirectory.relativize(file).toString().replace('\\', '/')));
                Files.copy(file, zip);
                zip.closeEntry();
            }
        }
        Files.move(temporary, zipFile, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void deleteTree(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }
        List<Path> paths;
        try (Stream<Path> walk = Files.walk(directory)) {
            paths = walk.sorted(Comparator.reverseOrder()).toList();
        }
        for (Path path : paths) {
            Files.delete(path);
        }
    }
}
