package com.fasterNL.colorblocks;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemDraftTest {

    private static final String FILE = String.join("\n",
            "# Items of the test server",
            "",
            "# A red brush",
            "red_brush:",
            "  type: stick",
            "  item: STICK",
            "  radius: 1",
            "  color: '#FF0000'",
            "  effect: none",
            "",
            "eraser:",
            "  type: erase",
            "  material: FEATHER",
            "  radius: 2",
            "  effect: none",
            "");

    private static YamlConfiguration file() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(FILE);
        return config;
    }

    @Test
    void valuesShowChangesOverTheFile() throws Exception {
        ItemDraft draft = ItemDraft.of(file());

        draft.set("red_brush", "radius", 4);
        draft.remove("red_brush", "effect");

        Map<String, Object> values = draft.values("red_brush");
        assertEquals(4, values.get("radius"));
        assertFalse(values.containsKey("effect"));
        assertEquals("#FF0000", values.get("color"));
        assertTrue(draft.isChanged("red_brush"));
        assertFalse(draft.isChanged("eraser"));
    }

    @Test
    void changingAValueBackIsNoChange() throws Exception {
        ItemDraft draft = ItemDraft.of(file());

        draft.set("red_brush", "radius", 4);
        draft.set("red_brush", "radius", 1);

        assertFalse(draft.isChanged("red_brush"));
        assertFalse(draft.isDirty());
    }

    @Test
    void replaceMakesTheValuesExactlyTheGivenOnes() throws Exception {
        ItemDraft draft = ItemDraft.of(file());
        Map<String, Object> before = draft.values("red_brush");

        draft.replace("red_brush", Map.of("type", "erase", "item", "STICK", "radius", 3, "effect", "none"));
        assertFalse(draft.values("red_brush").containsKey("color"));

        draft.replace("red_brush", before);
        assertEquals(before, draft.values("red_brush"));
        assertFalse(draft.isDirty());
    }

    @Test
    void newItemsComeAfterTheFileAndDeletedOnesLeave() throws Exception {
        ItemDraft draft = ItemDraft.of(file());

        draft.create("blue_brush", ItemEdits.newItem());
        draft.delete("eraser");

        assertEquals(List.of("red_brush", "blue_brush"), draft.ids());
        assertTrue(draft.isNew("blue_brush"));
        assertEquals(List.of("eraser"), List.copyOf(draft.deletedIds()));
        assertTrue(draft.isDirty());
    }

    @Test
    void deletingANewItemLeavesNoTrace() throws Exception {
        ItemDraft draft = ItemDraft.of(file());

        draft.create("blue_brush", ItemEdits.newItem());
        draft.delete("blue_brush");

        assertFalse(draft.isDirty());
        assertFalse(draft.exists("blue_brush"));
    }

    @Test
    void idsAreTakenWhateverTheCaseAndAfterDeletion() throws Exception {
        ItemDraft draft = ItemDraft.of(file());
        draft.delete("eraser");

        assertTrue(draft.takes("RED_BRUSH"));
        assertTrue(draft.takes("eraser"));
        assertThrows(IllegalArgumentException.class, () -> draft.create("Red_Brush", ItemEdits.newItem()));
    }

    @Test
    void savingKeepsCommentsAliasesAndOtherItems() throws Exception {
        ItemDraft draft = ItemDraft.of(file());
        draft.set("red_brush", "radius", 5);
        draft.set("red_brush", ItemEdits.materialKey(draft.values("red_brush")), "BLAZE_ROD");
        draft.create("blue_brush", ItemEdits.newItem());

        YamlConfiguration disk = file();
        draft.applyTo(disk);
        String saved = disk.saveToString();

        assertTrue(saved.contains("# Items of the test server"), saved);
        assertTrue(saved.contains("# A red brush"), saved);
        assertEquals(5, disk.getInt("red_brush.radius"));
        assertEquals("BLAZE_ROD", disk.getString("red_brush.item"));
        assertNull(disk.get("red_brush.material"));
        assertEquals("FEATHER", disk.getString("eraser.material"));
        assertTrue(saved.indexOf("blue_brush:") > saved.indexOf("eraser:"), saved);
    }

    @Test
    void savingAppliesOnlyChangedKeysOverAFileChangedMeanwhile() throws Exception {
        ItemDraft draft = ItemDraft.of(file());
        draft.set("red_brush", "radius", 5);

        YamlConfiguration disk = file();
        disk.set("red_brush.color", "#00FF00");
        disk.set("eraser.radius", 7);
        draft.applyTo(disk);

        assertEquals(5, disk.getInt("red_brush.radius"));
        assertEquals("#00FF00", disk.getString("red_brush.color"));
        assertEquals(7, disk.getInt("eraser.radius"));
    }

    @Test
    void savingRemovesDeletedItems() throws Exception {
        ItemDraft draft = ItemDraft.of(file());
        draft.delete("eraser");

        YamlConfiguration disk = file();
        draft.applyTo(disk);

        assertFalse(disk.contains("eraser"));
        assertTrue(disk.contains("red_brush"));
    }

    @Test
    void draftSectionsLoadLikeTheFile() throws Exception {
        ItemDraft draft = ItemDraft.of(file());
        draft.set("red_brush", "radius", 20);

        BrushCatalog.Load load = BrushCatalog.load(draft.root());

        assertEquals("Invalid radius '20'. Expected an integer from 0 to 12", load.rejected().get("red_brush"));
        assertTrue(load.items().containsKey("eraser"));
        assertEquals(1, BrushCatalog.parse("red_brush", ItemDraft.of(file()).section("red_brush")).radius());
    }
}
