package com.fasterNL.colorblocks;

import org.bukkit.DyeColor;
import org.bukkit.Material;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

final class DyeMixing {

    /** White to black, as in DyeColor */
    static final Map<Material, DyeColor> DYES = dyes();

    private DyeMixing() {
    }

    static int rgb(DyeColor dye) {
        return dye.getColor().asRGB();
    }

    static Optional<DyeColor> dyeOf(Material material) {
        return Optional.ofNullable(DYES.get(material));
    }

    // As vanilla leather armor (DyedItemColor.applyDyes): the brightness of the average is pulled up, so the mix does
    // not darken
    static int mix(OptionalInt current, List<Integer> dyes) {
        if (dyes.isEmpty()) {
            throw new IllegalArgumentException("Mixing needs at least one dye");
        }
        int red = 0;
        int green = 0;
        int blue = 0;
        int brightness = 0;
        int count = 0;
        if (current.isPresent()) {
            int rgb = current.getAsInt();
            red += rgb >> 16 & 0xFF;
            green += rgb >> 8 & 0xFF;
            blue += rgb & 0xFF;
            brightness += Math.max(rgb >> 16 & 0xFF, Math.max(rgb >> 8 & 0xFF, rgb & 0xFF));
            count++;
        }
        for (int dye : dyes) {
            red += dye >> 16 & 0xFF;
            green += dye >> 8 & 0xFF;
            blue += dye & 0xFF;
            brightness += Math.max(dye >> 16 & 0xFF, Math.max(dye >> 8 & 0xFF, dye & 0xFF));
            count++;
        }
        int averageRed = red / count;
        int averageGreen = green / count;
        int averageBlue = blue / count;
        float averageBrightness = (float) brightness / (float) count;
        float maximum = (float) Math.max(averageRed, Math.max(averageGreen, averageBlue));
        if (maximum == 0.0f) {
            return 0;
        }
        averageRed = (int) ((float) averageRed * averageBrightness / maximum);
        averageGreen = (int) ((float) averageGreen * averageBrightness / maximum);
        averageBlue = (int) ((float) averageBlue * averageBrightness / maximum);
        return averageRed << 16 | averageGreen << 8 | averageBlue;
    }

    // Before 1.21.4 the client does not recolor an item model, and the pack holds variants only for the sixteen vanilla
    // dyes
    static DyeColor nearest(int rgb) {
        DyeColor best = DyeColor.WHITE;
        long bestDistance = Long.MAX_VALUE;
        for (DyeColor dye : DyeColor.values()) {
            int color = rgb(dye);
            long red = (rgb >> 16 & 0xFF) - (color >> 16 & 0xFF);
            long green = (rgb >> 8 & 0xFF) - (color >> 8 & 0xFF);
            long blue = (rgb & 0xFF) - (color & 0xFF);
            long distance = red * red + green * green + blue * blue;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = dye;
            }
        }
        return best;
    }

    private static Map<Material, DyeColor> dyes() {
        Map<Material, DyeColor> dyes = new EnumMap<>(Material.class);
        for (DyeColor dye : DyeColor.values()) {
            dyes.put(Material.valueOf(dye.name() + "_DYE"), dye);
        }
        return Collections.unmodifiableMap(dyes);
    }
}
