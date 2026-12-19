package com.fasterNL.colorblocks;

import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Objects;

/**
 * On 1.21.4+ the color layer of the model takes the color, below it the item switches to the pack variant of the
 * nearest vanilla dye
 */
final class ItemColorAppearance {

    private final ItemColorTintSupport tintSupport;

    ItemColorAppearance(ItemColorTintSupport tintSupport) {
        this.tintSupport = Objects.requireNonNull(tintSupport, "tintSupport");
    }

    boolean colorsModels() {
        return tintSupport.isAvailable();
    }

    void show(ItemStack item, BrushDefinition brush, int rgb) {
        if (tintSupport.isAvailable()) {
            tintSupport.apply(item, rgb);
            return;
        }
        if (!brush.hasModel() || brush.customModelData() == null) {
            return;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }
        meta.setCustomModelData(ColorPackBuilder.variantModelData(
                brush.customModelData(),
                DyeMixing.nearest(rgb)
        ));
        item.setItemMeta(meta);
    }
}
