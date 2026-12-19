package com.fasterNL.colorblocks;

import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

public final class PaintItemData {

    private static final String PAINT_TOOL_TYPE = "paint_tool";
    public static final int MIN_ERASER_RADIUS = 0;
    public static final int MAX_ERASER_RADIUS = 12;

    private final NamespacedKey typeKey;
    private final NamespacedKey brushIdKey;
    private final NamespacedKey colorKey;
    private final NamespacedKey stageKey;

    public PaintItemData(Plugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        typeKey = new NamespacedKey(plugin, "type");
        brushIdKey = new NamespacedKey(plugin, "brush_id");
        colorKey = new NamespacedKey(plugin, "color");
        stageKey = new NamespacedKey(plugin, "stage");
    }

    // The item stores only the brush id. The radius, the mode and the base color come from items.yml on every click, so
    // /cb reload applies to items already given out
    public void setConfiguredBrush(ItemStack item, BrushDefinition brush) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(brush, "brush");
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            throw new IllegalArgumentException("Item does not support persistent metadata");
        }

        PersistentDataContainer data = meta.getPersistentDataContainer();
        data.set(typeKey, PersistentDataType.STRING, PAINT_TOOL_TYPE);
        data.set(brushIdKey, PersistentDataType.STRING, brush.id());
        item.setItemMeta(meta);
    }

    /** The color from dyes in a craft, it paints instead of the items.yml one */
    OptionalInt readColor(ItemStack item) {
        Integer color = data(item).map(data -> data.get(colorKey, PersistentDataType.INTEGER)).orElse(null);
        return color == null || color < 0 || color > 0xFFFFFF ? OptionalInt.empty() : OptionalInt.of(color);
    }

    void setColor(ItemStack item, int rgb) {
        ItemMeta meta = requireMeta(item);
        meta.getPersistentDataContainer().set(colorKey, PersistentDataType.INTEGER, rgb);
        item.setItemMeta(meta);
    }

    /** 1 for an item given by a command or crafted at stage 1 */
    int readStage(ItemStack item) {
        Integer stage = data(item).map(data -> data.get(stageKey, PersistentDataType.INTEGER)).orElse(null);
        return stage == null || stage < 1 ? 1 : stage;
    }

    void setStage(ItemStack item, int stage) {
        ItemMeta meta = requireMeta(item);
        meta.getPersistentDataContainer().set(stageKey, PersistentDataType.INTEGER, stage);
        item.setItemMeta(meta);
    }

    private static Optional<PersistentDataContainer> data(ItemStack item) {
        ItemMeta meta = Objects.requireNonNull(item, "item").getItemMeta();
        return meta == null ? Optional.empty() : Optional.of(meta.getPersistentDataContainer());
    }

    private static ItemMeta requireMeta(ItemStack item) {
        ItemMeta meta = Objects.requireNonNull(item, "item").getItemMeta();
        if (meta == null) {
            throw new IllegalArgumentException("Item does not support persistent metadata");
        }
        return meta;
    }

    public Optional<String> readBrushId(ItemStack item) {
        Objects.requireNonNull(item, "item");
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return Optional.empty();
        }
        PersistentDataContainer data = meta.getPersistentDataContainer();
        if (!PAINT_TOOL_TYPE.equals(data.get(typeKey, PersistentDataType.STRING))) {
            return Optional.empty();
        }
        return Optional.ofNullable(data.get(brushIdKey, PersistentDataType.STRING));
    }
}
