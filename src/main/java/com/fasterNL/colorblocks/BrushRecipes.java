package com.fasterNL.colorblocks;

import org.bukkit.Keyed;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/** Stage 1 makes the item, every later stage takes the item of the stage before */
final class BrushRecipes implements Listener {

    enum Marker {
        /** The item of the previous stage, whatever other plugins changed on it */
        BRUSH("brush"),
        DYE("dye");

        private final String key;

        Marker(String key) {
            this.key = key;
        }

        static Optional<Marker> of(String key) {
            for (Marker marker : values()) {
                if (marker.key.equals(key)) {
                    return Optional.of(marker);
                }
            }
            return Optional.empty();
        }
    }

    /** rival is another recipe of the same layout, rivalWins - the server crafts it instead of the stage */
    record Saved(
            boolean removed,
            boolean previousStageMissing,
            Optional<NamespacedKey> rival,
            boolean rivalWins
    ) {
    }

    private record StageRecipe(String itemId, int stage, boolean dyes) {
    }

    private static final String FILE_NAME = "recipes.yml";
    private static final String STAGE = "stage";
    private static final String CRAFT = "craft";
    private static final String SLOT = "an item name, a saved item, brush or dye";
    private static final String KEY_PREFIX = "craft_";
    private static final String STAGE_PREFIX = "stage_";
    private final ColorBlocks plugin;
    private final File file;
    /** Item id, stage, 9 grid slots: an ItemStack, a Marker or null */
    private final Map<String, Map<Integer, List<Object>>> crafts = new LinkedHashMap<>();
    private final Map<NamespacedKey, StageRecipe> registered = new HashMap<>();

    BrushRecipes(ColorBlocks plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), FILE_NAME);
        if (!file.isFile()) {
            plugin.saveResource(FILE_NAME, false);
        }
    }

    void reload() {
        crafts.clear();
        if (file.isFile()) {
            YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
            for (String id : config.getKeys(false)) {
                if (id.equals(ConfigUpdater.VERSION_KEY)) {
                    continue;
                }
                ConfigurationSection section = config.getConfigurationSection(id);
                if (section == null) {
                    plugin.getLogger().warning("Invalid item '" + id
                            + "' in recipes.yml. Expected a section of stages; its crafts are skipped");
                    continue;
                }
                Map<Integer, List<Object>> stages = new TreeMap<>();
                for (String stageKey : section.getKeys(false)) {
                    try {
                        int stage = stageIndex(stageKey);
                        ConfigurationSection slots = section.getConfigurationSection(stageKey);
                        if (slots == null) {
                            throw InvalidValue.section(CRAFT, "a section of slots 0-8");
                        }
                        List<Object> grid = readGrid(slots);
                        validate(stage, grid);
                        stages.put(stage, grid);
                    } catch (InvalidValue invalid) {
                        String place = invalid.key().equals(STAGE)
                                ? "of item '" + id + "' in recipes.yml"
                                : "in " + stageKey + " of item '" + id + "' in recipes.yml";
                        plugin.getLogger().warning(invalid.at(place, "stage skipped"));
                    } catch (IllegalArgumentException exception) {
                        plugin.getLogger().warning("Invalid " + stageKey + " of item '" + id + "' in recipes.yml: "
                                + exception.getMessage() + "; stage skipped");
                    }
                }
                if (!stages.isEmpty()) {
                    crafts.put(normalize(id), stages);
                }
            }
        }
        registerAll();
    }

    SortedSet<Integer> stages(String itemId) {
        return new TreeSet<>(crafts.getOrDefault(normalize(itemId), Map.of()).keySet());
    }

    List<ItemStack> displayGrid(BrushDefinition brush, int stage) {
        List<Object> grid = crafts.getOrDefault(normalize(brush.id()), Map.of()).get(stage);
        List<ItemStack> display = new ArrayList<>(BrushRecipeLayout.GRID_SLOTS);
        for (int slot = 0; slot < BrushRecipeLayout.GRID_SLOTS; slot++) {
            Object entry = grid == null ? null : grid.get(slot);
            if (entry == Marker.BRUSH) {
                ItemStack item = plugin.getBrushCatalog().createItem(brush, plugin.getPaintItemData());
                plugin.getPaintItemData().setStage(item, Math.max(1, stage - 1));
                display.add(item);
            } else if (entry == Marker.DYE) {
                display.add(anyDye(plugin.getPlatform()));
            } else {
                display.add(entry == null ? null : ((ItemStack) entry).clone());
            }
        }
        return display;
    }

    // Any dye in the window becomes the marker dye. An empty grid removes the stage
    Saved save(BrushDefinition brush, int stage, List<ItemStack> window) throws IOException {
        String id = normalize(brush.id());
        List<Object> grid = new ArrayList<>(BrushRecipeLayout.GRID_SLOTS);
        for (ItemStack item : window) {
            grid.add(item == null ? null : slotOf(brush, item));
        }
        Optional<BrushRecipeLayout<Object>> layout = BrushRecipeLayout.of(grid, BrushRecipes::sameSlot);
        if (layout.isPresent()) {
            validate(stage, grid);
        }

        YamlConfiguration config = file.isFile()
                ? YamlConfiguration.loadConfiguration(file)
                : new YamlConfiguration();
        String path = id + "." + STAGE_PREFIX + stage;
        config.set(path, null);
        if (layout.isPresent()) {
            ConfigurationSection section = config.createSection(path);
            for (int slot = 0; slot < BrushRecipeLayout.GRID_SLOTS; slot++) {
                Object entry = grid.get(slot);
                if (entry instanceof Marker marker) {
                    section.set(Integer.toString(slot), marker.key);
                } else if (entry != null) {
                    // A saved item carries the data version of the server, and older versions cannot read it. A plain
                    // item is written by name
                    ItemStack item = (ItemStack) entry;
                    section.set(Integer.toString(slot), item.hasItemMeta() ? item : item.getType().name());
                }
            }
        }
        ConfigurationSection item = config.getConfigurationSection(id);
        if (item != null && item.getKeys(false).isEmpty()) {
            config.set(id, null);
        }
        save(config, file);

        Map<Integer, List<Object>> stages = crafts.computeIfAbsent(id, ignored -> new TreeMap<>());
        if (layout.isPresent()) {
            stages.put(stage, grid);
        } else {
            stages.remove(stage);
            if (stages.isEmpty()) {
                crafts.remove(id);
            }
        }
        // Without the crafts of ColorBlocks the server shows which other recipe has this layout, with them - which one
        // it crafts
        unregisterAll();
        Optional<NamespacedKey> rival = layout.isPresent() ? crafted(brush, grid) : Optional.empty();
        registerAll();
        boolean rivalWins = rival.isPresent() && crafted(brush, grid).equals(rival);

        boolean previousMissing = stage > 1 && !stages(id).contains(stage - 1);
        return new Saved(
                layout.isEmpty(),
                layout.isPresent() && previousMissing,
                rival,
                rivalWins
        );
    }

    void removeItem(String itemId) throws IOException {
        String id = normalize(itemId);
        crafts.remove(id);
        registerAll();
        if (!file.isFile()) {
            return;
        }
        // Stages that did not load are in the file too
        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        boolean removed = false;
        for (String key : config.getKeys(false)) {
            if (normalize(key).equals(id)) {
                config.set(key, null);
                removed = true;
            }
        }
        if (removed) {
            save(config, file);
        }
    }

    // Bukkit would write the frame of the header as "# ####"
    static void save(YamlConfiguration config, File file) throws IOException {
        String original = file.isFile() ? Files.readString(file.toPath(), StandardCharsets.UTF_8) : "";
        Files.writeString(file.toPath(), ConfigText.saveKeepingHeader(config, original), StandardCharsets.UTF_8);
    }

    void discover(Player player) {
        List<NamespacedKey> keys = new ArrayList<>();
        registered.forEach((key, stage) -> {
            if (player.hasPermission(ColorBlocksPermissions.craft(stage.itemId()))) {
                keys.add(key);
            }
        });
        if (!keys.isEmpty()) {
            player.discoverRecipes(keys);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        discover(event.getPlayer());
    }

    // Which recipe the server crafts from this layout
    private Optional<NamespacedKey> crafted(BrushDefinition brush, List<Object> grid) {
        List<World> worlds = plugin.getServer().getWorlds();
        if (worlds.isEmpty()) {
            return Optional.empty();
        }
        ItemStack[] matrix = new ItemStack[BrushRecipeLayout.GRID_SLOTS];
        for (int slot = 0; slot < matrix.length; slot++) {
            Object entry = grid.get(slot);
            if (entry == Marker.BRUSH) {
                matrix[slot] = plugin.getBrushCatalog().createItem(brush, plugin.getPaintItemData());
            } else if (entry == Marker.DYE) {
                matrix[slot] = new ItemStack(Material.WHITE_DYE);
            } else if (entry != null) {
                matrix[slot] = ((ItemStack) entry).clone();
            }
        }
        Recipe recipe = plugin.getServer().getCraftingRecipe(matrix, worlds.get(0));
        return recipe instanceof Keyed keyed ? Optional.of(keyed.getKey()) : Optional.empty();
    }

    private NamespacedKey key(BrushDefinition brush, int stage) {
        return new NamespacedKey(plugin, KEY_PREFIX + normalize(brush.id()) + "_" + stage);
    }

    // An id that cannot be a recipe key has no registered stage
    private Optional<NamespacedKey> keyOf(BrushDefinition brush, int stage) {
        try {
            return Optional.of(key(brush, stage));
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    void unregisterAll() {
        for (NamespacedKey key : registered.keySet()) {
            plugin.getServer().removeRecipe(key);
        }
        registered.clear();
    }

    // The Bukkit recipe checks only the type of the brush, so its tag is checked here
    //
    // The result is this very item with the new stage: changes of other plugins stay on it
    //
    // A stage with a dye repeats on its own result, as leather armor is dyed again
    @EventHandler
    public void onPrepare(PrepareItemCraftEvent event) {
        Recipe recipe = event.getRecipe();
        if (!(recipe instanceof Keyed keyed)) {
            return;
        }
        StageRecipe stage = registered.get(keyed.getKey());
        if (stage == null) {
            return;
        }
        stage = stageFor(stage, event.getInventory().getMatrix());
        if (!event.getView().getPlayer().hasPermission(ColorBlocksPermissions.craft(stage.itemId()))) {
            event.getInventory().setResult(null);
            return;
        }
        event.getInventory().setResult(result(stage, event.getInventory().getMatrix()));
    }

    private ItemStack result(StageRecipe recipe, ItemStack[] matrix) {
        BrushDefinition brush = plugin.getBrushCatalog().find(recipe.itemId()).orElse(null);
        if (brush == null) {
            return null;
        }
        PaintItemData itemData = plugin.getPaintItemData();
        List<Integer> dyes = new ArrayList<>();
        ItemStack input = null;
        int inputs = 0;
        for (ItemStack item : matrix) {
            if (item == null || item.getType().isAir()) {
                continue;
            }
            DyeMixing.dyeOf(item.getType()).ifPresent(dye -> dyes.add(DyeMixing.rgb(dye)));
            if (recipe.stage() > 1 && itemData.readBrushId(item)
                    .map(id -> normalize(id).equals(recipe.itemId()))
                    .orElse(false)) {
                input = item;
                inputs++;
            }
        }

        ItemStack result;
        OptionalInt currentColor = OptionalInt.empty();
        if (recipe.stage() > 1) {
            if (inputs != 1 || !acceptsStage(recipe, itemData.readStage(input))) {
                return null;
            }
            result = input.clone();
            result.setAmount(1);
            itemData.setStage(result, recipe.stage());
            currentColor = itemData.readColor(input);
            if (currentColor.isEmpty() && !brush.randomColor()) {
                currentColor = OptionalInt.of(brush.rgb());
            }
        } else {
            result = plugin.getBrushCatalog().createItem(brush, itemData);
        }
        if (recipe.dyes() && !dyes.isEmpty()) {
            int rgb = DyeMixing.mix(currentColor, dyes);
            itemData.setColor(result, rgb);
            if (brush.hexTexture()) {
                plugin.getItemColorAppearance().show(result, brush, rgb);
            }
        }
        return result;
    }

    // Stages of one material with the same layout are one recipe for the server, it matches the stage registered first.
    // The item in the grid tells them apart
    private StageRecipe stageFor(StageRecipe matched, ItemStack[] matrix) {
        if (matched.stage() == 1) {
            return matched;
        }
        PaintItemData itemData = plugin.getPaintItemData();
        ItemStack input = null;
        for (ItemStack item : matrix) {
            if (item != null && !item.getType().isAir() && itemData.readBrushId(item).isPresent()) {
                input = item;
                break;
            }
        }
        if (input == null) {
            return matched;
        }
        String inputId = normalize(itemData.readBrushId(input).orElseThrow());
        int inputStage = itemData.readStage(input);
        if (inputId.equals(matched.itemId()) && acceptsStage(matched, inputStage)) {
            return matched;
        }
        List<Object> matchedGrid = grid(matched);
        for (StageRecipe candidate : registered.values()) {
            if (candidate.itemId().equals(inputId)
                    && candidate.stage() > 1
                    && acceptsStage(candidate, inputStage)
                    && sameLayout(grid(candidate), matchedGrid)) {
                return candidate;
            }
        }
        return matched;
    }

    private List<Object> grid(StageRecipe recipe) {
        return crafts.getOrDefault(recipe.itemId(), Map.of()).get(recipe.stage());
    }

    static boolean sameLayout(List<Object> first, List<Object> second) {
        if (first == null || second == null) {
            return false;
        }
        Optional<BrushRecipeLayout<Object>> one = BrushRecipeLayout.of(first, BrushRecipes::sameSlot);
        Optional<BrushRecipeLayout<Object>> other = BrushRecipeLayout.of(second, BrushRecipes::sameSlot);
        if (one.isEmpty() || other.isEmpty()
                || !one.get().shape().equals(other.get().shape())
                || one.get().ingredients().size() != other.get().ingredients().size()) {
            return false;
        }
        for (Map.Entry<Character, Object> ingredient : one.get().ingredients().entrySet()) {
            Object match = other.get().ingredients().get(ingredient.getKey());
            if (match == null || !sameSlot(ingredient.getValue(), match)) {
                return false;
            }
        }
        return true;
    }

    static boolean acceptsStage(int recipeStage, boolean dyes, int itemStage) {
        return itemStage == recipeStage - 1 || (dyes && itemStage == recipeStage);
    }

    private static boolean acceptsStage(StageRecipe recipe, int itemStage) {
        return acceptsStage(recipe.stage(), recipe.dyes(), itemStage);
    }

    /** A later stage takes exactly one item of the stage before */
    static void validate(int stage, List<Object> grid) {
        long brushes = grid.stream().filter(entry -> entry == Marker.BRUSH).count();
        if (stage == 1 && brushes > 0) {
            throw InvalidValue.section(CRAFT, "no brush: stage 1 makes the item");
        }
        if (stage > 1 && brushes != 1) {
            throw InvalidValue.section(CRAFT, "the item of stage " + (stage - 1) + " exactly once");
        }
    }

    static int stageIndex(String key) {
        if (key.startsWith(STAGE_PREFIX)) {
            try {
                int stage = Integer.parseInt(key.substring(STAGE_PREFIX.length()));
                if (stage >= 1) {
                    return stage;
                }
            } catch (NumberFormatException ignored) {
                // The common message for any invalid stage follows below
            }
        }
        throw new InvalidValue(STAGE, key, "stage_1, stage_2 and so on");
    }

    static int slotIndex(String key) {
        try {
            int slot = Integer.parseInt(key.trim());
            if (slot >= 0 && slot < BrushRecipeLayout.GRID_SLOTS) {
                return slot;
            }
        } catch (NumberFormatException ignored) {
            // The common message for any invalid number follows below
        }
        throw new InvalidValue("slot", key, "a number from 0 to 8");
    }

    static boolean sameSlot(Object first, Object second) {
        if (first instanceof Marker || second instanceof Marker) {
            return first == second;
        }
        return ((ItemStack) first).isSimilar((ItemStack) second);
    }

    private Object slotOf(BrushDefinition brush, ItemStack item) {
        boolean thisItem = plugin.getPaintItemData().readBrushId(item)
                .map(id -> normalize(id).equals(normalize(brush.id())))
                .orElse(false);
        if (thisItem) {
            return Marker.BRUSH;
        }
        if (DyeMixing.dyeOf(item.getType()).isPresent()) {
            return Marker.DYE;
        }
        return single(item);
    }

    private void registerAll() {
        unregisterAll();
        for (Map.Entry<String, Map<Integer, List<Object>>> craft : crafts.entrySet()) {
            Optional<BrushDefinition> brush = plugin.getBrushCatalog().find(craft.getKey());
            if (brush.isEmpty()) {
                plugin.getLogger().warning("Unknown item '" + craft.getKey() + "' in recipes.yml; its crafts are skipped");
                continue;
            }
            for (Map.Entry<Integer, List<Object>> stage : craft.getValue().entrySet()) {
                register(brush.get(), stage.getKey(), stage.getValue());
            }
        }
        if (!registered.isEmpty()) {
            plugin.getLogger().info("Registered " + Chat.count(registered.size(), "craft stage") + " from recipes.yml");
        }
        warnTakenStages();
        plugin.getServer().getOnlinePlayers().forEach(this::discover);
    }

    // Another later stage of ColorBlocks with the same layout is told apart by the item in the grid, so it still crafts
    private boolean resolvedByItem(StageRecipe stage, NamespacedKey winner) {
        StageRecipe other = registered.get(winner);
        return stage.stage() > 1 && other != null && other.stage() > 1;
    }

    private void warnTakenStages() {
        for (Map.Entry<NamespacedKey, StageRecipe> entry : registered.entrySet()) {
            StageRecipe stage = entry.getValue();
            BrushDefinition brush = plugin.getBrushCatalog().find(stage.itemId()).orElse(null);
            List<Object> grid = crafts.getOrDefault(stage.itemId(), Map.of()).get(stage.stage());
            if (brush == null || grid == null) {
                continue;
            }
            crafted(brush, grid)
                    .filter(key -> !key.equals(entry.getKey()) && !resolvedByItem(stage, key))
                    .ifPresent(key -> plugin.getLogger().warning("Craft stage " + stage.stage() + " of item '"
                            + stage.itemId() + "' has the layout of the recipe " + key
                            + ", which the server crafts instead; change the layout"));
        }
    }

    private void register(BrushDefinition brush, int stage, List<Object> grid) {
        NamespacedKey key;
        try {
            key = key(brush, stage);
        } catch (IllegalArgumentException exception) {
            plugin.getLogger().warning("Invalid item id '" + brush.id() + "' in recipes.yml. Expected a-z, 0-9, '.',"
                    + " '_' and '-' for an item with crafts; its crafts are skipped");
            return;
        }
        BrushRecipeLayout<Object> layout = BrushRecipeLayout.of(grid, BrushRecipes::sameSlot).orElseThrow();
        ShapedRecipe recipe = new ShapedRecipe(
                key,
                plugin.getBrushCatalog().createItem(brush, plugin.getPaintItemData())
        );
        recipe.shape(layout.shape().toArray(String[]::new));
        layout.ingredients().forEach((letter, entry) -> recipe.setIngredient(letter, choice(brush, entry)));
        if (plugin.getServer().addRecipe(recipe)) {
            registered.put(key, new StageRecipe(normalize(brush.id()), stage, grid.contains(Marker.DYE)));
        } else {
            plugin.getLogger().warning("Could not register craft stage " + stage + " of item '" + brush.id() + "'");
        }
    }

    // An item with a name or data matches only an exact copy. The brush of the previous stage is checked by type here,
    // by its tag when crafted
    private static RecipeChoice choice(BrushDefinition brush, Object entry) {
        if (entry == Marker.BRUSH) {
            return new RecipeChoice.MaterialChoice(brush.material());
        }
        if (entry == Marker.DYE) {
            return new RecipeChoice.MaterialChoice(new ArrayList<>(DyeMixing.DYES.keySet()));
        }
        ItemStack item = (ItemStack) entry;
        return item.hasItemMeta()
                ? new RecipeChoice.ExactChoice(single(item))
                : new RecipeChoice.MaterialChoice(item.getType());
    }

    private static List<Object> readGrid(ConfigurationSection section) {
        List<Object> grid = new ArrayList<>(Collections.nCopies(BrushRecipeLayout.GRID_SLOTS, null));
        for (String key : section.getKeys(false)) {
            int slot = slotIndex(key);
            Object raw = section.get(key);
            if (raw instanceof String text) {
                Object entry = slotEntry(text).orElseThrow(() -> new InvalidValue("slot " + key, text, SLOT));
                grid.set(slot, entry instanceof Material material ? new ItemStack(material) : entry);
                continue;
            }
            ItemStack item = section.getItemStack(key);
            if (item == null || item.getType().isAir()) {
                throw new InvalidValue("slot " + key, raw, SLOT);
            }
            grid.set(slot, single(item));
        }
        if (grid.stream().allMatch(entry -> entry == null)) {
            throw InvalidValue.section(CRAFT, "at least one item");
        }
        return grid;
    }

    /** brush, dye or the name of an item material */
    static Optional<Object> slotEntry(String text) {
        Optional<Marker> marker = Marker.of(text.trim());
        if (marker.isPresent()) {
            return Optional.of(marker.get());
        }
        Material material = Material.matchMaterial(text.trim());
        return material == null || material.isAir() || !material.isItem() ? Optional.empty() : Optional.of(material);
    }

    private static ItemStack anyDye(Platform platform) {
        ItemStack dye = new ItemStack(Material.WHITE_DYE);
        ItemMeta meta = dye.getItemMeta();
        platform.name(meta, Text.of("Any dye"));
        dye.setItemMeta(meta);
        return dye;
    }

    private static ItemStack single(ItemStack item) {
        ItemStack copy = item.clone();
        copy.setAmount(1);
        return copy;
    }

    private static String normalize(String id) {
        return id.trim().toLowerCase(Locale.ROOT);
    }
}
