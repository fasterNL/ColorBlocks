package com.fasterNL.colorblocks;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BrushRecipeLayoutTest {

    // Row by row, null is an empty slot
    private static BrushRecipeLayout<String> layout(String... grid) {
        return BrushRecipeLayout.of(Arrays.asList(grid), Objects::equals).orElseThrow();
    }

    @Test
    void emptyGridHasNoCraft() {
        assertTrue(BrushRecipeLayout.of(Arrays.asList(new String[9]), Objects::equals).isEmpty());
    }

    @Test
    void singleItemAnywhereIsAOneSlotRecipe() {
        BrushRecipeLayout<String> layout = layout(
                null, null, null,
                null, null, null,
                null, null, "dye");

        assertEquals(List.of("A"), layout.shape());
        assertEquals(Map.of('A', "dye"), layout.ingredients());
    }

    @Test
    void emptyEdgesAreCutOff() {
        BrushRecipeLayout<String> layout = layout(
                null, null, null,
                null, "dye", "stick",
                null, "stick", null);

        assertEquals(List.of("AB", "B "), layout.shape());
        assertEquals(Map.of('A', "dye", 'B', "stick"), layout.ingredients());
    }

    @Test
    void equalItemsShareALetter() {
        BrushRecipeLayout<String> layout = layout(
                null, null, null,
                "dye", "stick", "dye",
                null, null, null);

        assertEquals(List.of("ABA"), layout.shape());
    }

    @Test
    void cornersKeepTheEmptyMiddle() {
        BrushRecipeLayout<String> layout = layout(
                "iron", null, null,
                null, null, null,
                null, null, "iron");

        assertEquals(List.of("A  ", "   ", "  A"), layout.shape());
    }

    @Test
    void equalIngredientsShareALetter() {
        BrushRecipeLayout<String> layout = BrushRecipeLayout.of(
                Arrays.asList("Dye", "dye", "stick", null, null, null, null, null, null),
                String::equalsIgnoreCase
        ).orElseThrow();

        assertEquals(List.of("AAB"), layout.shape());
        assertEquals(2, layout.ingredients().size());
    }

    @Test
    void gridMustHaveNineSlots() {
        assertThrows(IllegalArgumentException.class,
                () -> BrushRecipeLayout.of(Arrays.asList("dye", "stick"), Objects::equals));
    }
}
