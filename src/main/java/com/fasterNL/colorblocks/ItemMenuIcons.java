package com.fasterNL.colorblocks;

import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

final class ItemMenuIcons {

    private ItemMenuIcons() {
    }

    /** " - Label: value" */
    static Text line(String label, String value) {
        return Text.of(" - ", Text.DARK_GRAY).then(label + ": ", Text.GRAY).then(value, Text.AQUA).upright();
    }

    /** " - text" */
    static Text note(String text) {
        return Text.of(" - ", Text.DARK_GRAY).then(text, Text.GRAY).upright();
    }

    static Text state(String text, int rgb) {
        return Text.of(" - ", rgb).then(text, rgb).upright();
    }

    /** The setting the sticks change now */
    static Text selected(String label, String value) {
        return Text.of(" - ", Text.GREEN).then(label + ": ", Text.WHITE).then(value, Text.AQUA).upright();
    }

    /** " - LMB: what it does" */
    static Text action(String click, String what) {
        return line(click, what);
    }

    static ItemStack named(Material material, String name, List<Text> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        platform().name(meta, Text.of(name, Text.WHITE).upright());
        platform().lore(meta, lore);
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    static ItemStack filler() {
        return named(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
    }

    static ItemStack colored(int rgb, String name, List<Text> lore) {
        ItemStack item = named(Material.LEATHER_HORSE_ARMOR, name, lore);
        if (item.getItemMeta() instanceof LeatherArmorMeta meta) {
            meta.setColor(Color.fromRGB(rgb & 0xFFFFFF));
            item.setItemMeta(meta);
        }
        return item;
    }

    static ItemStack stick(String label, boolean increase, List<Text> lore) {
        ItemStack item = new ItemStack(Material.STICK);
        ItemMeta meta = item.getItemMeta();
        platform().name(meta, Text.of((increase ? "+" : "-") + label, increase ? Text.GREEN : Text.RED).upright());
        platform().lore(meta, lore);
        item.setItemMeta(meta);
        return item;
    }

    /** Under the lore the item already has */
    static ItemStack withLore(ItemStack item, List<Text> lines) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }
        platform().addLore(meta, lines);
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }

    static ItemStack renamed(ItemStack item, String name) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            platform().name(meta, Text.of(name, Text.WHITE).upright());
            item.setItemMeta(meta);
        }
        return item;
    }

    private static Platform platform() {
        return JavaPlugin.getPlugin(ColorBlocks.class).getPlatform();
    }
}
