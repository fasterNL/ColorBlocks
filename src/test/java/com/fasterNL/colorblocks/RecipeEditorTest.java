package com.fasterNL.colorblocks;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecipeEditorTest {

    @Test
    void gridTakesTheMiddleThreeColumns() {
        List<Integer> slots = new ArrayList<>();
        for (int index = 0; index < 9; index++) {
            slots.add(RecipeEditor.gridSlot(index));
        }

        assertEquals(List.of(3, 4, 5, 12, 13, 14, 21, 22, 23), slots);
    }

    @Test
    void everyOtherSlotIsAPane() {
        int gridSlots = 0;
        for (int slot = 0; slot < 27; slot++) {
            int index = RecipeEditor.gridIndex(slot);
            if (index >= 0) {
                gridSlots++;
                assertEquals(slot, RecipeEditor.gridSlot(index));
            }
        }

        assertEquals(9, gridSlots);
        assertEquals(-1, RecipeEditor.gridIndex(-999));
        assertEquals(-1, RecipeEditor.gridIndex(27));
    }

    @Test
    void gridIndexOutsideTheGridIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> RecipeEditor.gridSlot(9));
    }

    @Test
    void stageKeysCountFromOne() {
        assertEquals(1, BrushRecipes.stageIndex("stage_1"));
        assertEquals(12, BrushRecipes.stageIndex("stage_12"));
        assertEquals("Invalid stage 'stage_0'. Expected stage_1, stage_2 and so on",
                assertThrows(IllegalArgumentException.class, () -> BrushRecipes.stageIndex("stage_0")).getMessage());
        assertEquals("Invalid stage '4'. Expected stage_1, stage_2 and so on",
                assertThrows(IllegalArgumentException.class, () -> BrushRecipes.stageIndex("4")).getMessage());
    }

    private static List<Object> grid(Object... slots) {
        List<Object> grid = new ArrayList<>(Arrays.asList(new Object[9]));
        for (int index = 0; index < slots.length; index++) {
            grid.set(index, slots[index]);
        }
        return grid;
    }

    @Test
    void stagesFollowTheRule() {
        BrushRecipes.Marker brush = BrushRecipes.Marker.BRUSH;
        BrushRecipes.Marker dye = BrushRecipes.Marker.DYE;

        assertDoesNotThrow(() -> BrushRecipes.validate(1, grid(dye, dye)));
        assertEquals("Invalid craft. Expected no brush: stage 1 makes the item",
                assertThrows(IllegalArgumentException.class, () -> BrushRecipes.validate(1, grid(brush))).getMessage());
        assertDoesNotThrow(() -> BrushRecipes.validate(2, grid(brush, dye)));
        assertEquals("Invalid craft. Expected the item of stage 2 exactly once",
                assertThrows(IllegalArgumentException.class, () -> BrushRecipes.validate(3, grid(dye))).getMessage());
        assertThrows(IllegalArgumentException.class, () -> BrushRecipes.validate(2, grid(brush, brush)));
    }

    // Like dyeing armor again
    @Test
    void dyeStagesAcceptTheirOwnResult() {
        assertTrue(BrushRecipes.acceptsStage(2, false, 1));
        assertFalse(BrushRecipes.acceptsStage(2, false, 2));
        assertTrue(BrushRecipes.acceptsStage(2, true, 2));
        assertTrue(BrushRecipes.acceptsStage(2, true, 1));
        assertFalse(BrushRecipes.acceptsStage(3, true, 1));
    }

    @Test
    void recipeSlotKeysAreZeroToEight() {
        assertEquals(0, BrushRecipes.slotIndex("0"));
        assertEquals(8, BrushRecipes.slotIndex("8"));
        assertEquals("Invalid slot '9'. Expected a number from 0 to 8",
                assertThrows(IllegalArgumentException.class, () -> BrushRecipes.slotIndex("9")).getMessage());
        assertEquals("Invalid slot 'top'. Expected a number from 0 to 8",
                assertThrows(IllegalArgumentException.class, () -> BrushRecipes.slotIndex("top")).getMessage());
    }
}
