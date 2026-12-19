package com.fasterNL.colorblocks;

import org.bukkit.Material;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/** Black glass panes around a 3x3 grid with one stage of the craft */
final class RecipeEditor implements Listener {

    private static final int COLUMNS = 9;
    private static final int SIZE = BrushRecipeLayout.GRID_SIZE * COLUMNS;
    private static final int FIRST_GRID_COLUMN = 3;

    private final ColorBlocks plugin;
    private final BrushRecipes recipes;

    RecipeEditor(ColorBlocks plugin, BrushRecipes recipes) {
        this.plugin = plugin;
        this.recipes = recipes;
    }

    void open(Player player, BrushDefinition brush, int stage) {
        open(player, brush, stage, null);
    }

    /** afterClose runs on the next tick after the window is saved, for the item menu */
    void open(Player player, BrushDefinition brush, int stage, Runnable afterClose) {
        View view = new View(brush.id(), stage, afterClose);
        Inventory inventory = plugin.getPlatform().inventory(view, SIZE, "Craft: " + brush.id() + ", stage " + stage);
        view.inventory = inventory;
        ItemStack pane = pane();
        for (int slot = 0; slot < SIZE; slot++) {
            if (gridIndex(slot) < 0) {
                inventory.setItem(slot, pane);
            }
        }
        List<ItemStack> grid = recipes.displayGrid(brush, stage);
        for (int index = 0; index < BrushRecipeLayout.GRID_SLOTS; index++) {
            inventory.setItem(gridSlot(index), grid.get(index));
        }
        player.openInventory(inventory);
    }

    /** Closing saves the window */
    void closeAll() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof View) {
                player.closeInventory();
            }
        }
    }

    // The window is a template: a click puts a copy into the slot, and the inventory of the player does not change. So
    // it can open with a recipe laid out without creating items
    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof View)) {
            return;
        }
        int rawSlot = event.getRawSlot();
        if (rawSlot >= 0 && rawSlot < top.getSize()) {
            event.setCancelled(true);
            if (gridIndex(rawSlot) >= 0) {
                top.setItem(rawSlot, copyOf(event.getCursor()));
            }
            return;
        }
        // A shift move and collecting by a double click in the player's own inventory would touch the window
        InventoryAction action = event.getAction();
        if (action == InventoryAction.MOVE_TO_OTHER_INVENTORY
                || action == InventoryAction.COLLECT_TO_CURSOR) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof View)) {
            return;
        }
        boolean touchesWindow = event.getRawSlots().stream().anyMatch(slot -> slot < top.getSize());
        if (!touchesWindow) {
            return;
        }
        event.setCancelled(true);
        ItemStack copy = copyOf(event.getOldCursor());
        for (int slot : event.getRawSlots()) {
            if (gridIndex(slot) >= 0) {
                top.setItem(slot, copy == null ? null : copy.clone());
            }
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        Inventory inventory = event.getInventory();
        if (!(inventory.getHolder() instanceof View view)) {
            return;
        }
        HumanEntity viewer = event.getPlayer();
        if (view.afterClose != null && plugin.isEnabled()) {
            plugin.getServer().getScheduler().runTask(plugin, view.afterClose);
        }
        BrushDefinition brush = plugin.getBrushCatalog().find(view.itemId).orElse(null);
        if (brush == null) {
            plugin.getPlatform().send(viewer, Chat.error("Could not save the craft: ",
                    Chat.value(view.itemId), " is not in items.yml"));
            return;
        }

        List<ItemStack> grid = new ArrayList<>(BrushRecipeLayout.GRID_SLOTS);
        for (int index = 0; index < BrushRecipeLayout.GRID_SLOTS; index++) {
            grid.add(copyOf(inventory.getItem(gridSlot(index))));
        }
        try {
            BrushRecipes.Saved saved = recipes.save(brush, view.stage, grid);
            Text result;
            if (saved.removed()) {
                result = Chat.success("Removed stage ", Chat.value(view.stage), " of ", Chat.value(brush.id()));
            } else {
                result = Chat.success("Saved stage ", Chat.value(view.stage), " of ", Chat.value(brush.id()),
                        saved.previousStageMissing() ? ". Stage " + (view.stage - 1) + " has no craft yet" : "");
            }
            plugin.getPlatform().send(viewer, result);
            saved.rival().ifPresent(rival -> plugin.getPlatform().send(viewer, saved.rivalWins()
                    ? Chat.error("Change the layout: the recipe ", Chat.value(rival), " is crafted instead")
                    : Chat.info("This stage replaces the recipe ", Chat.value(rival))));
        } catch (IllegalArgumentException exception) {
            plugin.getPlatform().send(viewer, Chat.error("Could not save stage ", Chat.value(view.stage), " of ",
                    Chat.value(brush.id()), ": ", Chat.value(exception.getMessage())));
        } catch (IOException exception) {
            plugin.getLogger().log(Level.SEVERE, "Could not save recipes.yml", exception);
            plugin.getPlatform().send(viewer, Chat.error("Could not save the craft of ", Chat.value(brush.id()),
                    ". Check the console"));
        }
    }

    /** Columns 3-5 of the three rows */
    static int gridSlot(int index) {
        if (index < 0 || index >= BrushRecipeLayout.GRID_SLOTS) {
            throw new IllegalArgumentException("Grid index must be 0 to 8: " + index);
        }
        return index / BrushRecipeLayout.GRID_SIZE * COLUMNS
                + FIRST_GRID_COLUMN
                + index % BrushRecipeLayout.GRID_SIZE;
    }

    /** -1 for a pane or a slot outside the window */
    static int gridIndex(int slot) {
        if (slot < 0 || slot >= SIZE) {
            return -1;
        }
        int column = slot % COLUMNS - FIRST_GRID_COLUMN;
        if (column < 0 || column >= BrushRecipeLayout.GRID_SIZE) {
            return -1;
        }
        return slot / COLUMNS * BrushRecipeLayout.GRID_SIZE + column;
    }

    private static ItemStack copyOf(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return null;
        }
        ItemStack copy = item.clone();
        copy.setAmount(1);
        return copy;
    }

    private ItemStack pane() {
        ItemStack pane = new ItemStack(Material.BLACK_STAINED_GLASS_PANE);
        ItemMeta meta = pane.getItemMeta();
        plugin.getPlatform().name(meta, Text.of(" "));
        pane.setItemMeta(meta);
        return pane;
    }

    private static final class View implements InventoryHolder {

        private final String itemId;
        private final int stage;
        private final Runnable afterClose;
        private Inventory inventory;

        private View(String itemId, int stage, Runnable afterClose) {
            this.itemId = itemId;
            this.stage = stage;
            this.afterClose = afterClose;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
