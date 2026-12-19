package com.fasterNL.colorblocks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiPredicate;

/** Empty rows and columns around the items are cut off, equal items share one letter */
record BrushRecipeLayout<T>(List<String> shape, Map<Character, T> ingredients) {

    static final int GRID_SIZE = 3;
    static final int GRID_SLOTS = GRID_SIZE * GRID_SIZE;

    BrushRecipeLayout {
        shape = List.copyOf(shape);
        ingredients = Collections.unmodifiableMap(new LinkedHashMap<>(ingredients));
    }

    // Minecraft accepts a recipe of up to 2x2 both in the inventory grid and on a crafting table, so the empty edges
    // are cut
    static <T> Optional<BrushRecipeLayout<T>> of(List<T> grid, BiPredicate<T, T> sameIngredient) {
        Objects.requireNonNull(grid, "grid");
        Objects.requireNonNull(sameIngredient, "sameIngredient");
        if (grid.size() != GRID_SLOTS) {
            throw new IllegalArgumentException("A craft grid has " + GRID_SLOTS + " slots: " + grid.size());
        }

        int firstRow = GRID_SIZE;
        int lastRow = -1;
        int firstColumn = GRID_SIZE;
        int lastColumn = -1;
        for (int slot = 0; slot < GRID_SLOTS; slot++) {
            if (grid.get(slot) == null) {
                continue;
            }
            int row = slot / GRID_SIZE;
            int column = slot % GRID_SIZE;
            firstRow = Math.min(firstRow, row);
            lastRow = Math.max(lastRow, row);
            firstColumn = Math.min(firstColumn, column);
            lastColumn = Math.max(lastColumn, column);
        }
        if (lastRow < 0) {
            return Optional.empty();
        }

        Map<Character, T> ingredients = new LinkedHashMap<>();
        List<String> shape = new ArrayList<>();
        for (int row = firstRow; row <= lastRow; row++) {
            StringBuilder line = new StringBuilder();
            for (int column = firstColumn; column <= lastColumn; column++) {
                T item = grid.get(row * GRID_SIZE + column);
                line.append(item == null ? ' ' : letterOf(item, ingredients, sameIngredient));
            }
            shape.add(line.toString());
        }
        return Optional.of(new BrushRecipeLayout<>(shape, ingredients));
    }

    private static <T> char letterOf(T item, Map<Character, T> ingredients, BiPredicate<T, T> sameIngredient) {
        for (Map.Entry<Character, T> entry : ingredients.entrySet()) {
            if (sameIngredient.test(entry.getValue(), item)) {
                return entry.getKey();
            }
        }
        char letter = (char) ('A' + ingredients.size());
        ingredients.put(letter, item);
        return letter;
    }
}
