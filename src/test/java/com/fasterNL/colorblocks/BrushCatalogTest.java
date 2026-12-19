package com.fasterNL.colorblocks;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrushCatalogTest {

    private static ConfigurationSection section(String... lines) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString("brush:\n  " + String.join("\n  ", lines) + "\n");
        return config.getConfigurationSection("brush");
    }

    private static String rejection(String... lines) throws Exception {
        ConfigurationSection section = section(lines);
        return assertThrows(
                IllegalArgumentException.class,
                () -> BrushCatalog.parse("brush", section)
        ).getMessage();
    }

    @Test
    void stickWithItemAliasParses() throws Exception {
        BrushDefinition brush = BrushCatalog.parse("brush", section(
                "type: stick", "item: STICK", "cmd: 1", "radius: 1",
                "color: \"#FF0000\"", "effect: pixel:0,0,0"));

        assertEquals(Material.STICK, brush.material());
        assertEquals(Integer.valueOf(1), brush.customModelData());
        assertEquals(0xFF0000, brush.rgb());
        assertFalse(brush.randomColor());
    }

    @Test
    void eraserWithoutColorParses() throws Exception {
        BrushDefinition brush = BrushCatalog.parse("brush", section(
                "type: erase", "item: bone_meal", "radius: 2", "effect: none"));

        assertEquals(BrushDefinition.ToolType.ERASE, brush.type());
        assertEquals(Material.BONE_MEAL, brush.material());
        assertEquals(2, brush.radius());
    }

    @Test
    void bundledItemsFileIsValid() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        try (Reader reader = new InputStreamReader(
                BrushCatalogTest.class.getResourceAsStream("/items.yml"),
                StandardCharsets.UTF_8
        )) {
            config.load(reader);
        }

        assertEquals(Set.of("brush", "fine_brush", "wide_brush", "spray_can", "bucket", "eraser",
                ConfigUpdater.VERSION_KEY), config.getKeys(false));
        for (String id : config.getKeys(false)) {
            if (id.equals(ConfigUpdater.VERSION_KEY)) {
                continue;
            }
            ConfigurationSection section = config.getConfigurationSection(id);
            assertEquals(List.of(), BrushCatalog.unknownKeys(section), id);
            assertEquals(id, BrushCatalog.parse(id, section).id());
        }
    }

    @Test
    void radiusZeroParses() throws Exception {
        BrushDefinition brush = BrushCatalog.parse("brush", section(
                "type: stick", "item: STICK", "radius: 0", "color: random", "effect: none"));

        assertEquals(0, brush.radius());
    }

    @Test
    void textCmdIsRejected() throws Exception {
        assertEquals("Invalid cmd 'abc'. Expected an integer", rejection(
                "type: stick", "item: STICK", "cmd: abc", "color: random", "effect: none"));
    }

    @Test
    void fractionalCmdIsRejected() throws Exception {
        assertEquals("Invalid cmd '1.7'. Expected an integer", rejection(
                "type: stick", "item: STICK", "cmd: 1.7", "color: random", "effect: none"));
    }

    @Test
    void textRadiusIsRejected() throws Exception {
        assertEquals("Invalid radius 'big'. Expected an integer from 0 to 12", rejection(
                "type: stick", "item: STICK", "radius: big", "color: random", "effect: none"));
    }

    @Test
    void fractionalRadiusIsRejected() throws Exception {
        assertEquals("Invalid radius '2.9'. Expected an integer from 0 to 12", rejection(
                "type: stick", "item: STICK", "radius: 2.9", "color: random", "effect: none"));
    }

    @Test
    void unquotedHexColorIsRejected() throws Exception {
        assertEquals("Missing color. Expected \"#RRGGBB\" or random for a stick or fill item", rejection(
                "type: stick", "item: STICK", "color: #FF0000", "effect: none"));
    }

    @Test
    void fillWithoutColorIsRejected() throws Exception {
        assertEquals("Missing color. Expected \"#RRGGBB\" or random for a stick or fill item", rejection(
                "type: fill", "item: BUCKET", "effect: none"));
    }

    @Test
    void fillWithHexTextureParses() throws Exception {
        BrushDefinition brush = BrushCatalog.parse("bucket", section(
                "type: fill", "item: STICK", "hex_texture: true", "color: \"#3366CC\"", "effect: none"));

        assertEquals(BrushDefinition.ToolType.FILL, brush.type());
        assertTrue(brush.hexTexture());
        assertEquals(0x3366CC, brush.rgb());
    }

    @Test
    void unknownTypeIsRejected() throws Exception {
        assertEquals("Invalid type 'spray'. Expected stick, erase or fill", rejection(
                "type: spray", "item: STICK", "color: random", "effect: none"));
    }

    @Test
    void shapeIsCircleWithoutTheKey() throws Exception {
        BrushDefinition brush = BrushCatalog.parse("brush", section(
                "type: stick", "item: STICK", "color: random", "effect: none"));

        assertEquals(BrushDefinition.Shape.CIRCLE, brush.shape());
    }

    @Test
    void squareAndSprayShapesParse() throws Exception {
        assertEquals(BrushDefinition.Shape.SQUARE, BrushCatalog.parse("brush", section(
                "type: stick", "item: STICK", "shape: square", "color: random", "effect: none")).shape());
        assertEquals(BrushDefinition.Shape.SPRAY, BrushCatalog.parse("eraser", section(
                "type: erase", "item: FEATHER", "shape: Spray", "effect: none")).shape());
    }

    @Test
    void unknownShapeIsRejected() throws Exception {
        assertEquals("Invalid shape 'star'. Expected circle, square, spray or spray:<0-100>", rejection(
                "type: stick", "item: STICK", "shape: star", "color: random", "effect: none"));
    }

    @Test
    void sprayFadeParses() throws Exception {
        BrushDefinition brush = BrushCatalog.parse("brush", section(
                "type: stick", "item: STICK", "shape: spray:40", "color: random", "effect: none"));

        assertEquals(BrushDefinition.Shape.SPRAY, brush.shape());
        assertEquals(40, brush.sprayFade());
        assertEquals(0, BrushCatalog.parse("brush", section(
                "type: stick", "item: STICK", "shape: spray", "color: random", "effect: none")).sprayFade());
    }

    @Test
    void sprayFadeOutsideTheRangeIsRejected() throws Exception {
        assertEquals("Invalid shape 'spray:150'. Expected circle, square, spray or spray:<0-100>", rejection(
                "type: stick", "item: STICK", "shape: spray:150", "color: random", "effect: none"));
        assertEquals("Invalid shape 'spray:-5'. Expected circle, square, spray or spray:<0-100>", rejection(
                "type: stick", "item: STICK", "shape: spray:-5", "color: random", "effect: none"));
    }

    @Test
    void eraserWithSprayFadeIsRejected() throws Exception {
        assertEquals("Invalid shape 'spray:40'. Expected circle, square or spray for an erase item", rejection(
                "type: erase", "item: FEATHER", "shape: spray:40", "effect: none"));
    }

    @Test
    void hexTextureIsOffWithoutTheKey() throws Exception {
        BrushDefinition brush = BrushCatalog.parse("brush", section(
                "type: stick", "item: STICK", "color: random", "effect: none"));

        assertFalse(brush.hexTexture());
    }

    @Test
    void hexTextureTrueParses() throws Exception {
        BrushDefinition brush = BrushCatalog.parse("brush", section(
                "type: stick", "item: STICK", "hex_texture: true", "color: random", "effect: none"));

        assertTrue(brush.hexTexture());
    }

    @Test
    void textureNameHexTextureIsRejected() throws Exception {
        assertEquals("Invalid hex_texture 'spray_can_color'. Expected true or false", rejection(
                "type: stick", "item: STICK", "hex_texture: \"spray_can_color\"",
                "color: random", "effect: none"));
    }

    @Test
    void emptyHexTextureIsRejected() throws Exception {
        assertEquals("Invalid hex_texture ''. Expected true or false", rejection(
                "type: stick", "item: STICK", "hex_texture: \"\"", "color: random", "effect: none"));
    }

    @Test
    void eraserWithHexTextureIsRejected() throws Exception {
        assertEquals("Invalid hex_texture 'true'. Expected false for an erase item", rejection(
                "type: erase", "item: bone_meal", "hex_texture: true", "effect: none"));
    }

    @Test
    void eraserWithHexTextureOffParses() throws Exception {
        BrushDefinition brush = BrushCatalog.parse("brush", section(
                "type: erase", "item: bone_meal", "hex_texture: false", "effect: none"));

        assertFalse(brush.hexTexture());
    }

    @Test
    void modelOnAStickWithCmdParses() throws Exception {
        BrushDefinition brush = BrushCatalog.parse("brush", section(
                "type: stick", "item: STICK", "cmd: 2", "model: brush", "color: random", "effect: none"));

        assertEquals("brush", brush.model());
        assertTrue(brush.hasModel());
    }

    @Test
    void itemWithoutModelHasNone() throws Exception {
        assertFalse(BrushCatalog.parse("brush", section(
                "type: stick", "item: STICK", "color: random", "effect: none")).hasModel());
    }

    // YAML makes "\n" in double quotes a line break
    @Test
    void loreIsATextOrAList() throws Exception {
        assertEquals(List.of("Paints", "pixels"), BrushCatalog.parse("brush", section(
                "type: stick", "item: STICK", "lore: \"Paints\\npixels\"", "color: random", "effect: none")).lore());
        assertEquals(List.of("Paints", "pixels"), BrushCatalog.parse("brush", section(
                "type: stick", "item: STICK", "lore: 'Paints\\npixels'", "color: random", "effect: none")).lore());
        assertEquals(List.of("One", "Two"), BrushCatalog.parse("brush", section(
                "type: stick", "item: STICK", "lore:", "- One", "- Two", "color: random", "effect: none")).lore());
        assertEquals(List.of(), BrushCatalog.parse("brush", section(
                "type: stick", "item: STICK", "color: random", "effect: none")).lore());
        assertEquals("Invalid lore '5'. Expected a text or a list of lines", rejection(
                "type: stick", "item: STICK", "lore: 5", "color: random", "effect: none"));
    }

    @Test
    void colorCopyIsOffByDefault() throws Exception {
        assertFalse(BrushCatalog.parse("brush", section(
                "type: stick", "item: STICK", "color: random", "effect: none")).colorCopy());
        assertTrue(BrushCatalog.parse("brush", section(
                "type: stick", "item: STICK", "color_copy: true", "color: random", "effect: none")).colorCopy());
        assertEquals("Invalid color_copy 'yes'. Expected true or false", rejection(
                "type: stick", "item: STICK", "color_copy: 'yes'", "color: random", "effect: none"));
        assertEquals("Invalid color_copy 'true'. Expected false for an erase item", rejection(
                "type: erase", "item: FEATHER", "color_copy: true", "effect: none"));
    }

    // One cmd shows one model within a material
    @Test
    void modelWorksOnAnyMaterial() throws Exception {
        BrushDefinition eraser = BrushCatalog.parse("eraser", section(
                "type: erase", "item: FEATHER", "cmd: 1", "model: eraser", "effect: none"));
        assertEquals(Material.FEATHER, eraser.material());
        assertTrue(eraser.hasModel());

        YamlConfiguration root = new YamlConfiguration();
        root.loadFromString(String.join("\n",
                "brush:", "  type: stick", "  material: STICK", "  cmd: 1", "  model: brush", "  color: random",
                "  effect: none",
                "eraser:", "  type: erase", "  material: FEATHER", "  cmd: 1", "  model: eraser", "  effect: none",
                "duster:", "  type: erase", "  material: FEATHER", "  cmd: 1", "  model: duster", "  effect: none"));
        BrushCatalog.Load load = BrushCatalog.load(root);

        assertEquals(List.of("brush", "eraser"), List.copyOf(load.items().keySet()));
        assertEquals("Invalid cmd '1'. Expected a cmd other than 1, which shows model 'eraser' of item 'eraser'",
                load.rejected().get("duster"));
    }

    @Test
    void modelNeedsCmd() throws Exception {
        assertEquals("Missing cmd. Expected 1 to 9999 for an item with a model", rejection(
                "type: stick", "item: STICK", "model: brush", "color: random", "effect: none"));
        assertEquals("Invalid cmd '10000'. Expected 1 to 9999 for an item with a model", rejection(
                "type: stick", "item: STICK", "cmd: 10000", "model: brush", "color: random", "effect: none"));
    }

    @Test
    void modelNameIsAFileName() throws Exception {
        assertEquals("Invalid model 'Brush Tip'. Expected a file name of a-z, 0-9, '_', '-' and '.'", rejection(
                "type: stick", "item: STICK", "cmd: 1", "model: Brush Tip", "color: random", "effect: none"));
    }

    @Test
    void unknownKeysAreListed() throws Exception {
        assertEquals(List.of("colour"), BrushCatalog.unknownKeys(section(
                "type: stick", "item: STICK", "colour: \"#FF0000\"", "effect: none")));
    }
}
