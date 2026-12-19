package com.fasterNL.colorblocks;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultItemsTest {

    private static YamlConfiguration bundled(String name) throws Exception {
        try (Reader reader = new InputStreamReader(
                DefaultItemsTest.class.getResourceAsStream("/" + name), StandardCharsets.UTF_8)) {
            YamlConfiguration config = new YamlConfiguration();
            config.load(reader);
            return config;
        }
    }

    private static List<Object> grid(ConfigurationSection slots) {
        List<Object> grid = new ArrayList<>(Arrays.asList(new Object[BrushRecipeLayout.GRID_SLOTS]));
        for (String key : slots.getKeys(false)) {
            Optional<Object> entry = BrushRecipes.slotEntry(slots.getString(key));
            assertTrue(entry.isPresent(), slots.getCurrentPath() + "." + key);
            grid.set(BrushRecipes.slotIndex(key), entry.get());
        }
        return grid;
    }

    // The item menu and the craft editor save through Bukkit, which writes header lines as "# " + text
    @Test
    void framesSurviveMenuAndEditorSaves(@TempDir Path folder) throws Exception {
        for (String name : List.of("items.yml", "recipes.yml")) {
            String text;
            try (InputStream input = DefaultItemsTest.class.getResourceAsStream("/" + name)) {
                text = new String(Objects.requireNonNull(input).readAllBytes(), StandardCharsets.UTF_8);
            }
            List<String> header = ConfigText.rawHeader(text);
            assertTrue(header.get(0).startsWith("#####-"), name);

            File file = folder.resolve(name).toFile();
            Files.writeString(file.toPath(), text, StandardCharsets.UTF_8);
            for (int save = 0; save < 2; save++) {
                BrushRecipes.save(YamlConfiguration.loadConfiguration(file), file);
            }
            String saved = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            assertEquals(header, ConfigText.rawHeader(saved), name);
            assertEquals(1, saved.split(name + " -", -1).length - 1, saved);
            assertEquals(bundled(name).getValues(true).toString(),
                    YamlConfiguration.loadConfiguration(file).getValues(true).toString(), name);
        }
    }

    // The menu and the editor add new items and crafts at the end of the file
    @Test
    void theVersionStaysTheLastKeyAfterAnAddedItem(@TempDir Path folder) throws Exception {
        for (String name : List.of("items.yml", "recipes.yml")) {
            File file = folder.resolve(name).toFile();
            try (InputStream input = DefaultItemsTest.class.getResourceAsStream("/" + name)) {
                Files.write(file.toPath(), Objects.requireNonNull(input).readAllBytes());
            }
            YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
            List<String> description = config.getComments(ConfigUpdater.VERSION_KEY);
            config.createSection("new_item").set("stage_1.4", "STICK");

            BrushRecipes.save(config, file);

            YamlConfiguration saved = YamlConfiguration.loadConfiguration(file);
            List<String> keys = new ArrayList<>(saved.getKeys(false));
            assertEquals(List.of("new_item", ConfigUpdater.VERSION_KEY), keys.subList(keys.size() - 2, keys.size()), name);
            assertEquals(bundled(name).getString(ConfigUpdater.VERSION_KEY), saved.getString(ConfigUpdater.VERSION_KEY), name);
            assertFalse(description.isEmpty(), name);
            assertEquals(description, saved.getComments(ConfigUpdater.VERSION_KEY), name);
            String text = Files.readString(file.toPath(), StandardCharsets.UTF_8);
            assertTrue(text.endsWith(ConfigUpdater.VERSION_KEY + ": \"" + saved.getString(ConfigUpdater.VERSION_KEY)
                    + "\"\n"), text);
        }
    }

    @Test
    void bundledItemsLoadWithoutWarnings() throws Exception {
        BrushCatalog.Load load = BrushCatalog.load(bundled("items.yml"));

        assertEquals(List.of(), load.warnings());
        assertEquals(Set.of("brush", "fine_brush", "wide_brush", "spray_can", "bucket", "eraser"), load.items().keySet());
        assertEquals(BrushDefinition.Shape.SPRAY, load.items().get("spray_can").shape());
        assertEquals(BrushDefinition.ToolType.FILL, load.items().get("bucket").type());
    }

    // Every item has stage 1, every painting item a dye stage 2. Stage 1 has no item in the grid to tell two items of
    // one layout apart
    @Test
    void bundledCraftsAreValidAndDistinct() throws Exception {
        YamlConfiguration recipes = bundled("recipes.yml");
        BrushCatalog.Load items = BrushCatalog.load(bundled("items.yml"));
        Set<String> firstStages = new HashSet<>();

        Set<String> ids = new HashSet<>(recipes.getKeys(false));
        ids.remove(ConfigUpdater.VERSION_KEY);
        for (String id : ids) {
            BrushDefinition brush = items.items().get(id);
            assertTrue(brush != null, id);
            ConfigurationSection stages = recipes.getConfigurationSection(id);
            for (String stageKey : stages.getKeys(false)) {
                int stage = BrushRecipes.stageIndex(stageKey);
                List<Object> grid = grid(stages.getConfigurationSection(stageKey));
                BrushRecipes.validate(stage, grid);
                if (stage == 1) {
                    BrushRecipeLayout<Object> layout = BrushRecipeLayout.of(grid, Objects::equals).orElseThrow();
                    assertTrue(firstStages.add(layout.shape() + " " + layout.ingredients()), id);
                }
                if (stage == 2) {
                    assertTrue(grid.contains(BrushRecipes.Marker.DYE), id);
                }
            }
            assertTrue(stages.contains("stage_1"), id);
            assertEquals(brush.paintsColor(), stages.contains("stage_2"), id);
        }
        assertEquals(items.items().keySet(), ids);
    }

    @Test
    void slotsAreMarkersOrItemNames() {
        assertEquals(Optional.of(BrushRecipes.Marker.BRUSH), BrushRecipes.slotEntry("brush"));
        assertEquals(Optional.of(Material.STICK), BrushRecipes.slotEntry("STICK"));
        assertEquals(Optional.of(Material.WHITE_WOOL), BrushRecipes.slotEntry("minecraft:white_wool"));
        assertEquals(Optional.empty(), BrushRecipes.slotEntry("AIR"));
        assertEquals(Optional.empty(), BrushRecipes.slotEntry("paint"));
    }

    // One recipe for the server, the plugin tells the stages apart by the item in the grid
    @Test
    void shiftedGridsHaveTheSameLayout() {
        List<Object> center = Arrays.asList(null, null, null, null, BrushRecipes.Marker.BRUSH, BrushRecipes.Marker.DYE,
                null, null, null);
        List<Object> top = Arrays.asList(BrushRecipes.Marker.BRUSH, BrushRecipes.Marker.DYE, null, null, null, null,
                null, null, null);
        List<Object> swapped = Arrays.asList(null, null, null, null, BrushRecipes.Marker.DYE, BrushRecipes.Marker.BRUSH,
                null, null, null);

        assertTrue(BrushRecipes.sameLayout(center, top));
        assertFalse(BrushRecipes.sameLayout(center, swapped));
        assertFalse(BrushRecipes.sameLayout(center, null));
    }
}
