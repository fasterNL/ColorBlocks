package com.fasterNL.colorblocks;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColorPackBuilderTest {

    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY = 0xFFC8C8C8;

    @TempDir
    Path root;

    private final List<String> errors = new ArrayList<>();
    private ColorPackBuilder builder;

    @BeforeEach
    void setUp() {
        Logger logger = Logger.getLogger("ColorPackBuilderTest-" + UUID.randomUUID());
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                errors.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        builder = new ColorPackBuilder(root, logger, false);
    }

    private static BufferedImage image(int... pixels) {
        BufferedImage image = new BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, pixels[0]);
        image.setRGB(1, 0, pixels[1]);
        return image;
    }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }

    private Path resource(String name) {
        return root.resolve("Resource").resolve(name);
    }

    private JsonObject json(String path) throws IOException {
        return JsonParser.parseString(Files.readString(root.resolve("ColorPack").resolve(path))).getAsJsonObject();
    }

    // The tip: a white and a gray pixel
    private void sprite() throws IOException {
        Files.createDirectories(resource("").getParent().resolve("Resource"));
        Files.write(resource("tip_color.png"), png(image(WHITE, GRAY)));
    }

    // A body without color and the can_color layer. The second cube is rotated and lies in an outliner group
    private void bbmodel() throws IOException {
        String base = "data:image/png;base64," + Base64.getEncoder().encodeToString(png(image(GRAY, GRAY)));
        String color = "data:image/png;base64," + Base64.getEncoder().encodeToString(png(image(WHITE, WHITE)));
        String model = """
                {
                  "textures": [
                    {"name": "can", "id": "3", "uuid": "t-base", "particle": true, "source": "%s"},
                    {"name": "can_color", "id": "4", "uuid": "t-color", "source": "%s"}
                  ],
                  "elements": [
                    {"name": "ring", "uuid": "e-ring", "from": [7, 10, 7], "to": [9, 11, 9],
                     "rotation": [0, 45, 0], "origin": [8, 8, 8],
                     "faces": {"north": {"uv": [0, 0, 1, 1], "texture": 1}, "up": {"uv": [0, 0, 1, 1], "texture": null}}},
                    {"name": "body", "uuid": "e-body", "from": [6, 0, 6], "to": [10, 10, 10], "origin": [8, 8, 8],
                     "faces": {"north": {"uv": [0, 0, 4, 10], "texture": "t-base"}}}
                  ],
                  "outliner": ["e-body", {"name": "top", "children": ["e-ring"]}],
                  "display": {"gui": {"scale": [1.4, 1.4, 1.4]}}
                }
                """.formatted(base, color);
        Files.createDirectories(root.resolve("Resource"));
        Files.writeString(resource("can.bbmodel"), model, StandardCharsets.UTF_8);
    }

    private int build() throws IOException {
        return builder.build(List.of(
                new ColorPackBuilder.ItemModel(Material.STICK, 1, "can"),
                new ColorPackBuilder.ItemModel(Material.STICK, 2, "tip")
        ));
    }

    @Test
    void aNewServerGetsTheModelsOfTheDefaultItems() throws IOException {
        assertTrue(builder.installDefaultResources());
        assertTrue(Files.isRegularFile(resource("brush_color.png")));
        assertTrue(Files.isRegularFile(resource("spray_can.bbmodel")));
        assertFalse(builder.installDefaultResources());
    }

    @Test
    void anExistingResourceFolderStaysAsItIs() throws IOException {
        sprite();

        assertFalse(builder.installDefaultResources());
        assertFalse(Files.exists(resource("spray_can.bbmodel")));
    }

    @Test
    void theDefaultModelsBuild() throws IOException {
        builder.installDefaultResources();

        int models = builder.build(List.of(
                new ColorPackBuilder.ItemModel(Material.STICK, 1, "brush"),
                new ColorPackBuilder.ItemModel(Material.STICK, 2, "spray_can")
        ));

        assertEquals(2, models);
        assertEquals(List.of(), errors);
    }

    @Test
    void packMetaCoversEveryVersionFrom1204To263() throws IOException {
        builder.build(List.of());

        JsonObject pack = json("pack.mcmeta").getAsJsonObject("pack");
        assertEquals(ColorPackBuilder.DESCRIPTION, pack.get("description").getAsString());
        assertEquals(22, pack.get("pack_format").getAsInt());
        assertEquals("[22,64]", pack.get("supported_formats").toString());
        assertEquals(22, pack.get("min_format").getAsInt());
        assertEquals(97, pack.get("max_format").getAsInt());
        assertTrue(Files.isRegularFile(root.resolve("ColorPack/pack.png")));
        assertTrue(Files.isRegularFile(root.resolve("ColorPack/assets/colorblocks/font/pixels.json")));
        assertTrue(Files.isRegularFile(root.resolve("ColorPack/assets/colorblocks/textures/font/pixel.png")));
        assertFalse(Files.exists(root.resolve("ColorPack/assets/minecraft/items/stick.json")));
        assertTrue(Files.isDirectory(root.resolve("Resource")));
    }

    @Test
    void spriteIsDrawnOverTheVanillaStick() throws IOException {
        sprite();
        bbmodel();

        assertEquals(2, build());

        JsonObject model = json("assets/colorblocks/models/item/tip.json");
        assertEquals("minecraft:item/handheld", model.get("parent").getAsString());
        assertEquals("minecraft:item/stick", model.getAsJsonObject("textures").get("layer0").getAsString());
        assertEquals("colorblocks:item/tip/tip_color", model.getAsJsonObject("textures").get("layer1").getAsString());
        assertEquals(List.of(), errors);
    }

    // The white pixel becomes the color of the dye, the gray one its darker shade
    @Test
    void legacyVariantsBakeTheVanillaDyeColors() throws IOException {
        sprite();
        bbmodel();
        build();

        JsonObject red = json("assets/colorblocks/models/item/tip_red.json");
        assertEquals("colorblocks:item/tip/tip_color_red", red.getAsJsonObject("textures").get("layer1").getAsString());
        BufferedImage texture = ImageIO.read(
                root.resolve("ColorPack/assets/colorblocks/textures/item/tip/tip_color_red.png").toFile());
        assertEquals(0xFFB02E26, texture.getRGB(0, 0));
        assertEquals(0xFF8A241E, texture.getRGB(1, 0));
        for (DyeColor dye : DyeColor.values()) {
            assertTrue(Files.isRegularFile(root.resolve("ColorPack/assets/colorblocks/models/item/"
                    + ColorPackBuilder.variantModel("can", dye) + ".json")), dye.name());
        }
    }

    @Test
    void bbmodelKeepsOutlinerOrderAndTintsOnlyTheColorLayer() throws IOException {
        bbmodel();
        build();

        JsonObject model = json("assets/colorblocks/models/item/can.json");
        assertEquals("colorblocks:item/can/can", model.getAsJsonObject("textures").get("3").getAsString());
        assertEquals("colorblocks:item/can/can", model.getAsJsonObject("textures").get("particle").getAsString());
        JsonArray elements = model.getAsJsonArray("elements");
        assertEquals("[6,0,6]", elements.get(0).getAsJsonObject().get("from").toString());
        JsonObject body = elements.get(0).getAsJsonObject().getAsJsonObject("faces").getAsJsonObject("north");
        assertEquals("#3", body.get("texture").getAsString());
        assertFalse(body.has("tintindex"));
        JsonObject ring = elements.get(1).getAsJsonObject();
        assertEquals("y", ring.getAsJsonObject("rotation").get("axis").getAsString());
        assertEquals(45, ring.getAsJsonObject("rotation").get("angle").getAsInt());
        JsonObject faces = ring.getAsJsonObject("faces");
        assertEquals(0, faces.getAsJsonObject("north").get("tintindex").getAsInt());
        assertFalse(faces.has("up"));
        assertEquals("[1.4,1.4,1.4]", model.getAsJsonObject("display").getAsJsonObject("gui").get("scale").toString());
    }

    // Before 1.21.4 the item number is the base model, number * 10000 + dye + 1 its variant. On newer clients the stick
    // of a flat model stays without color
    @Test
    void stickMapsEveryCmdForOldAndNewClients() throws IOException {
        sprite();
        bbmodel();
        build();

        JsonArray overrides = json("assets/minecraft/models/item/stick.json").getAsJsonArray("overrides");
        assertEquals(2 * 17, overrides.size());
        int previous = 0;
        for (JsonElement override : overrides) {
            int cmd = override.getAsJsonObject().getAsJsonObject("predicate").get("custom_model_data").getAsInt();
            assertTrue(cmd > previous);
            previous = cmd;
        }
        assertEquals("colorblocks:item/can", overrides.get(0).getAsJsonObject().get("model").getAsString());
        assertEquals(10015, ColorPackBuilder.variantModelData(1, DyeColor.RED));

        JsonArray entries = json("assets/minecraft/items/stick.json").getAsJsonObject("model").getAsJsonArray("entries");
        assertEquals(2, entries.size());
        // Or a brush recolored on every stroke replays the hand swap animation
        assertFalse(json("assets/minecraft/items/stick.json").get("hand_animation_on_swap").getAsBoolean());
        JsonArray canTints = entries.get(0).getAsJsonObject().getAsJsonObject("model").getAsJsonArray("tints");
        assertEquals(1, canTints.size());
        assertEquals("minecraft:custom_model_data", canTints.get(0).getAsJsonObject().get("type").getAsString());
        JsonArray tipTints = entries.get(1).getAsJsonObject().getAsJsonObject("model").getAsJsonArray("tints");
        assertEquals("minecraft:constant", tipTints.get(0).getAsJsonObject().get("type").getAsString());
        assertEquals(-1, tipTints.get(0).getAsJsonObject().get("value").getAsInt());
        assertEquals("minecraft:custom_model_data", tipTints.get(1).getAsJsonObject().get("type").getAsString());
    }

    // Without cmd the material keeps its vanilla look, and the stick is not touched when no stick has a model
    @Test
    void anyMaterialGetsItsOwnModelFiles() throws IOException {
        sprite();
        bbmodel();
        builder.build(List.of(
                new ColorPackBuilder.ItemModel(Material.FEATHER, 1, "tip"),
                new ColorPackBuilder.ItemModel(Material.WHITE_WOOL, 1, "can"),
                new ColorPackBuilder.ItemModel(Material.DIAMOND_SWORD, 3, "can")
        ));

        assertFalse(Files.exists(root.resolve("ColorPack/assets/minecraft/items/stick.json")));
        JsonObject feather = json("assets/minecraft/models/item/feather.json");
        assertEquals("minecraft:item/generated", feather.get("parent").getAsString());
        assertEquals("minecraft:item/feather", feather.getAsJsonObject("textures").get("layer0").getAsString());
        assertEquals(17, feather.getAsJsonArray("overrides").size());
        assertEquals("minecraft:block/white_wool",
                json("assets/minecraft/models/item/white_wool.json").get("parent").getAsString());
        assertEquals("minecraft:item/handheld",
                json("assets/minecraft/models/item/diamond_sword.json").get("parent").getAsString());
        assertEquals("minecraft:item/feather", json("assets/minecraft/items/feather.json").getAsJsonObject("model")
                .getAsJsonObject("fallback").get("model").getAsString());
        assertEquals("minecraft:block/white_wool", json("assets/minecraft/items/white_wool.json")
                .getAsJsonObject("model").getAsJsonObject("fallback").get("model").getAsString());
    }

    @Test
    void missingModelIsReportedAndLeftOut() throws IOException {
        sprite();

        assertEquals(1, build());

        assertEquals(List.of("Model 'can' is left out of ColorPack: resourcepacks/Resource has neither"
                + " can.bbmodel nor can_color.png"), errors);
        assertEquals(1, json("assets/minecraft/items/stick.json").getAsJsonObject("model")
                .getAsJsonArray("entries").size());
    }

    @Test
    void zipHoldsTheSameFilesAndOldFilesAreRemoved() throws IOException {
        sprite();
        Files.createDirectories(root.resolve("ColorPack"));
        Files.writeString(root.resolve("ColorPack/stale.txt"), "old");

        build();

        assertFalse(Files.exists(root.resolve("ColorPack/stale.txt")));
        List<String> files;
        try (Stream<Path> paths = Files.walk(root.resolve("ColorPack"))) {
            files = paths.filter(Files::isRegularFile)
                    .map(path -> root.resolve("ColorPack").relativize(path).toString().replace('\\', '/'))
                    .sorted().toList();
        }
        try (ZipFile zip = new ZipFile(root.resolve("ColorPack.zip").toFile())) {
            assertEquals(files, zip.stream().map(entry -> entry.getName()).sorted().toList());
        }
    }

    // Spigot cannot give text the font of the pack
    @Test
    void spigotPackPutsTheCanvasGlyphsIntoTheDefaultFont() throws IOException {
        builder.build(List.of());
        assertFalse(Files.exists(root.resolve("ColorPack/assets/minecraft/font/default.json")));

        new ColorPackBuilder(root, Logger.getLogger("ColorPackBuilderTest-spigot"), true).build(List.of());

        ColorBlocksSettings spigot = ColorBlocksSettings.load(new org.bukkit.configuration.file.YamlConfiguration(),
                Logger.getLogger("ColorPackBuilderTest-settings")).withDefaultFontGlyphs();
        JsonArray providers = json("assets/minecraft/font/default.json").getAsJsonArray("providers");
        assertEquals(spigot.resourcePackPixelGlyph(),
                providers.get(0).getAsJsonObject().getAsJsonArray("chars").get(0).getAsString());
        JsonObject advances = providers.get(1).getAsJsonObject().getAsJsonObject("advances");
        assertEquals(9, advances.get(spigot.resourcePackEmptyGlyph()).getAsInt());
        assertEquals(-1, advances.get(spigot.resourcePackNegativeAdvanceGlyph()).getAsInt());
        assertEquals(0xF0000, spigot.resourcePackPixelGlyph().codePointAt(0));
        assertEquals(ResourcePackSurfaceRenderer.fadedGlyph(spigot.resourcePackPixelGlyph(), 7),
                providers.get(8).getAsJsonObject().getAsJsonArray("chars").get(0).getAsString());
    }

    @Test
    void everyFadeLevelHasItsGlyphAndTexture() throws IOException {
        builder.build(List.of());

        JsonArray providers = json("assets/colorblocks/font/pixels.json").getAsJsonArray("providers");
        assertEquals(2 + PixelColor.MAX_LEVEL, providers.size());
        for (int level = 1; level <= PixelColor.MAX_LEVEL; level++) {
            JsonObject faded = providers.get(1 + level).getAsJsonObject();
            assertEquals("colorblocks:font/pixel_" + level + ".png", faded.get("file").getAsString());
            assertEquals(0xE002 + level, faded.getAsJsonArray("chars").get(0).getAsString().codePointAt(0));
            java.awt.image.BufferedImage texture = javax.imageio.ImageIO.read(
                    root.resolve("ColorPack/assets/colorblocks/textures/font/pixel_" + level + ".png").toFile());
            int alpha = texture.getRGB(0, 0) >>> 24;
            assertEquals(Math.round(255 * PixelColor.opacity(level)), alpha, 1);
        }
    }
}
