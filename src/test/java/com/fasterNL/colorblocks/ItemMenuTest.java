package com.fasterNL.colorblocks;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemMenuTest {

    private static YamlConfiguration file() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(String.join("\n",
                "red_brush:",
                "  type: stick",
                "  material: STICK",
                "  radius: 1",
                "  color: '#FF0000'",
                "  effect: none",
                "broken_brush:",
                "  type: stick",
                "  material: STICK",
                "  radius: 20",
                "  color: '#FFFFFF'",
                "  effect: none",
                ""));
        return config;
    }

    @Test
    void savingRefusesToBreakAnItemThatLoaded() throws Exception {
        ItemDraft draft = ItemDraft.of(file());
        draft.set("red_brush", "color", "orange");

        assertEquals(
                List.of("red_brush: Invalid color 'orange'. Expected \"#RRGGBB\" or random"),
                ItemMenu.savingProblems(draft, file())
        );
    }

    @Test
    void savingRefusesABrokenNewItem() throws Exception {
        ItemDraft draft = ItemDraft.of(file());
        draft.create("blue_brush", ItemEdits.newItem());
        draft.remove("blue_brush", "color");

        assertEquals(1, ItemMenu.savingProblems(draft, file()).size());
    }

    @Test
    void anItemBrokenInTheFileMaySaveWhileItIsFixedStepByStep() throws Exception {
        ItemDraft draft = ItemDraft.of(file());
        draft.set("broken_brush", "color", "#000000");

        assertEquals(List.of(), ItemMenu.savingProblems(draft, file()));
    }

    @Test
    void savingRefusesTwoModelsOnOneCustomModelData() throws Exception {
        ItemDraft draft = ItemDraft.of(file());
        draft.set("red_brush", "cmd", 1);
        draft.set("red_brush", "model", "spray_can");
        draft.create("blue_brush", ItemEdits.newItem());
        draft.set("blue_brush", "cmd", 1);
        draft.set("blue_brush", "model", "brush");

        List<String> problems = ItemMenu.savingProblems(draft, file());

        assertEquals(1, problems.size());
        assertTrue(problems.get(0).startsWith("blue_brush: Invalid cmd '1'. Expected a cmd other than 1, which shows"
                + " model 'spray_can'"), problems.get(0));
    }

    @Test
    void theMenuIdIsRejected() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString("Menu:\n  type: erase\n  material: FEATHER\n  effect: none\n");

        BrushCatalog.Load load = BrushCatalog.load(config);

        assertEquals("Invalid item id 'Menu'. Expected an id other than menu, which /cb item menu takes",
                load.rejected().get("Menu"));
        assertTrue(load.items().isEmpty());
        assertEquals(List.of("Invalid item id 'Menu' in items.yml. Expected an id other than menu, which /cb item menu"
                + " takes; item skipped"), load.warnings());
    }
}
