package com.fasterNL.colorblocks;

import org.bukkit.DyeColor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemEditsTest {

    @Test
    void dyeMixesIntoTheColorAsLeatherArmor() {
        assertEquals("#D78331", ItemEdits.mixColor("#B02E26", DyeColor.YELLOW));
    }

    @Test
    void randomOrNoColorMixesIntoTheDyeItself() {
        assertEquals("#B02E26", ItemEdits.mixColor("random", DyeColor.RED));
        assertEquals("#B02E26", ItemEdits.mixColor("", DyeColor.RED));
    }

    @Test
    void newItemLoads() {
        ItemDraft draft = ItemDraft.of(new YamlConfiguration());
        draft.create("blue_brush", ItemEdits.newItem());

        BrushDefinition brush = BrushCatalog.parse("blue_brush", draft.section("blue_brush"));

        assertEquals(BrushDefinition.ToolType.STICK, brush.type());
        assertEquals(1, brush.radius());
        assertEquals(0xFFFFFF, brush.rgb());
    }

    @Test
    void newIdsAreLowerCaseWordsAndNotTheMenuOrTheVersion() {
        assertEquals(Optional.empty(), ItemEdits.newIdError("blue_brush_2"));
        assertTrue(ItemEdits.newIdError("Blue").isPresent());
        assertTrue(ItemEdits.newIdError("blue brush").isPresent());
        assertTrue(ItemEdits.newIdError("").isPresent());
        assertEquals(
                Optional.of("Invalid id 'blue brush'. Expected 1 to 32 lower case letters, digits and '_'"),
                ItemEdits.newIdError("blue brush")
        );
        assertEquals(
                Optional.of("The id 'menu' is taken by /cb item menu"),
                ItemEdits.newIdError("menu")
        );
        assertEquals(
                Optional.of("The id 'config_version' is taken by the version of items.yml"),
                ItemEdits.newIdError("config_version")
        );
    }

    @Test
    void namesHaveOneTo64Characters() {
        assertEquals(Optional.empty(), ItemEdits.nameError("Blue brush"));
        assertEquals(Optional.empty(), ItemEdits.nameError("a".repeat(64)));
        assertEquals(Optional.of("Invalid name ''. Expected 1 to 64 characters"), ItemEdits.nameError(""));
        assertTrue(ItemEdits.nameError("a".repeat(65)).isPresent());
    }

    @Test
    void materialStaysUnderTheKeyTheFileUses() {
        assertEquals("item", ItemEdits.materialKey(Map.of("item", "STICK")));
        assertEquals("material", ItemEdits.materialKey(Map.of("material", "STICK", "item", "STICK")));
        assertEquals("material", ItemEdits.materialKey(Map.of()));
    }

    @Test
    void hexColorsAreUpperCaseWithHash() {
        assertEquals(Optional.of("#A0B1C2"), ItemEdits.hexColor("a0b1c2"));
        assertEquals(Optional.of("#A0B1C2"), ItemEdits.hexColor(" #a0B1c2 "));
        assertEquals(Optional.empty(), ItemEdits.hexColor("#12345"));
        assertEquals("#00FF10", ItemEdits.hexColor(0x00FF10));
    }

    @Test
    void sticksKeepRadiusAndCustomModelDataInRange() {
        assertEquals(12, ItemEdits.radius(10, 4));
        assertEquals(0, ItemEdits.radius(1, -4));
        assertEquals(0, ItemEdits.customModelData(5, -10));
        assertEquals(105, ItemEdits.customModelData(5, 100));
    }

    @Test
    void offsetStepsAddAsDecimals() {
        assertEquals(0.3, ItemEdits.offset(0.1, 0.2));
        assertEquals(-0.05, ItemEdits.offset(0.0, -0.05));
    }

    @Test
    void effectsAreWrittenAsItemsYmlReadsThem() {
        BrushCatalog.ParsedEffect parsed = ItemEdits.parsedEffect("item:0.40,0.2,-0.2");

        assertEquals("item:0.4,0.2,-0.2", ItemEdits.effect(parsed.effect(), parsed.offset()));
        assertEquals("pixel:0,0,0", ItemEdits.effect(BrushDefinition.Effect.PIXEL, BrushDefinition.EffectOffset.ZERO));
        assertEquals("none", ItemEdits.effect(BrushDefinition.Effect.NONE, parsed.offset()));
        assertEquals(BrushDefinition.Effect.NONE, ItemEdits.parsedEffect("sparkles").effect());
    }

    @Test
    void effectsGoPixelItemNone() {
        assertEquals(BrushDefinition.Effect.ITEM, ItemEdits.nextEffect(BrushDefinition.Effect.PIXEL));
        assertEquals(BrushDefinition.Effect.NONE, ItemEdits.nextEffect(BrushDefinition.Effect.ITEM));
        assertEquals(BrushDefinition.Effect.PIXEL, ItemEdits.nextEffect(BrushDefinition.Effect.NONE));
    }

    @Test
    void typesGoStickEraseFill() {
        assertEquals("erase", ItemEdits.nextType("stick"));
        assertEquals("fill", ItemEdits.nextType("ERASE"));
        assertEquals("stick", ItemEdits.nextType("fill"));
        assertEquals("stick", ItemEdits.nextType("broken"));
    }

    @Test
    void shapesGoCircleSquareSpray() {
        assertEquals("square", ItemEdits.nextShape(""));
        assertEquals("square", ItemEdits.nextShape("circle"));
        assertEquals("spray", ItemEdits.nextShape("square"));
        assertEquals("circle", ItemEdits.nextShape("spray"));
        assertEquals("circle", ItemEdits.nextShape("spray:40"));
    }

    @Test
    void sticksMoveSprayFadeWithin0To100() {
        assertEquals("spray:5", ItemEdits.withSprayFade("spray", 5));
        assertEquals("spray", ItemEdits.withSprayFade("spray:3", -5));
        assertEquals("spray:100", ItemEdits.withSprayFade("spray:95", 10));
        assertEquals(40, ItemEdits.sprayFade("spray:40"));
        assertEquals(0, ItemEdits.sprayFade("square"));
    }

    @Test
    void modelsComeInOrderAndThenNoModel() {
        List<String> models = List.of("brush", "spray_can");

        assertEquals("brush", ItemEdits.nextModel(models, ""));
        assertEquals("spray_can", ItemEdits.nextModel(models, "brush"));
        assertEquals("", ItemEdits.nextModel(models, "spray_can"));
        assertEquals("", ItemEdits.nextModel(models, "missing"));
        assertEquals("", ItemEdits.nextModel(List.of(), ""));
    }

    @Test
    void modelsAreTheBbmodelsAndColorLayersOfResource(@TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve("spray_can.bbmodel"), "{}");
        Files.writeString(directory.resolve("brush_color.png"), "");
        Files.writeString(directory.resolve("brush.png"), "");
        Files.writeString(directory.resolve("Bad Name.bbmodel"), "{}");
        Files.writeString(directory.resolve("notes.txt"), "");

        assertEquals(List.of("brush", "spray_can"), ItemEdits.models(directory));
        assertEquals(List.of(), ItemEdits.models(directory.resolve("missing")));
    }

    @Test
    void valuesOfALoadedItemLoadToTheSameItem() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(String.join("\n",
                "brush:",
                "  type: stick",
                "  item: STICK",
                "  name: Brush",
                "  cmd: 3",
                "  hex_texture: true",
                "  radius: 2",
                "  shape: spray",
                "  color: random",
                "  effect: item:0.4,0.2,-0.2",
                "  sound: block.wool.place",
                ""));
        BrushDefinition brush = BrushCatalog.parse("brush", config.getConfigurationSection("brush"));

        ItemDraft draft = ItemDraft.of(new YamlConfiguration());
        draft.create("brush", ItemEdits.values(brush));

        assertEquals(brush, BrushCatalog.parse("brush", draft.section("brush")));
    }

    @Test
    void valuesOfAFillItemLoadToTheSameItem() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(String.join("\n",
                "bucket:",
                "  type: fill",
                "  material: BUCKET",
                "  color: \"#3366CC\"",
                "  effect: none",
                ""));
        BrushDefinition brush = BrushCatalog.parse("bucket", config.getConfigurationSection("bucket"));

        ItemDraft draft = ItemDraft.of(new YamlConfiguration());
        draft.create("bucket", ItemEdits.values(brush));

        assertEquals("fill", ItemEdits.values(brush).get("type"));
        assertEquals(brush, BrushCatalog.parse("bucket", draft.section("bucket")));
    }

    @Test
    void wholeNumbersFallBackForMissingOrBrokenValues() {
        assertEquals(3, ItemEdits.whole(3, 1));
        assertEquals(1, ItemEdits.whole(null, 1));
        assertEquals(1, ItemEdits.whole(2.5, 1));
        assertEquals(1, ItemEdits.whole("abc", 1));
    }
}
