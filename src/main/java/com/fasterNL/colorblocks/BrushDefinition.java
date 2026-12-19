package com.fasterNL.colorblocks;

import org.bukkit.Material;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

record BrushDefinition(
        String id,
        ToolType type,
        Material material,
        String displayName,
        Integer customModelData,
        String model,
        boolean hexTexture,
        int radius,
        Shape shape,
        int sprayFade,
        boolean randomColor,
        int rgb,
        Effect effect,
        EffectOffset effectOffset,
        String sound,
        List<String> lore,
        boolean colorCopy
) {

    BrushDefinition {
        id = Objects.requireNonNull(id, "id");
        type = Objects.requireNonNull(type, "type");
        material = Objects.requireNonNull(material, "material");
        displayName = Objects.requireNonNull(displayName, "displayName");
        model = Objects.requireNonNull(model, "model");
        shape = Objects.requireNonNull(shape, "shape");
        effect = Objects.requireNonNull(effect, "effect");
        effectOffset = Objects.requireNonNull(effectOffset, "effectOffset");
        sound = Objects.requireNonNull(sound, "sound");
        lore = List.copyOf(lore);
        if (radius < PaintItemData.MIN_ERASER_RADIUS
                || radius > PaintItemData.MAX_ERASER_RADIUS) {
            throw new IllegalArgumentException("Radius is outside 0..12");
        }
        if (rgb < 0 || rgb > 0xFFFFFF) {
            throw new IllegalArgumentException("RGB is outside #000000..#FFFFFF");
        }
        if (sprayFade < 0 || sprayFade > 100 || sprayFade > 0 && shape != Shape.SPRAY) {
            throw new IllegalArgumentException("Spray fade is outside 0..100 or not on a spray");
        }
        if (type == ToolType.ERASE && hexTexture) {
            throw new IllegalArgumentException("hex_texture is available only for stick and fill items");
        }
        if (type == ToolType.ERASE && colorCopy) {
            throw new IllegalArgumentException("color_copy is available only for stick and fill items");
        }
    }

    boolean hasModel() {
        return !model.isEmpty();
    }

    int nextRgb() {
        return randomColor
                ? ThreadLocalRandom.current().nextInt(0x1000000)
                : rgb;
    }

    /** The pipette and dyes apply only to such items */
    boolean paintsColor() {
        return type != ToolType.ERASE;
    }

    enum ToolType {
        STICK,
        ERASE,
        /** The area of one color around the clicked pixel, within one face */
        FILL
    }

    /** Fill items ignore the shape */
    enum Shape {
        CIRCLE,
        SQUARE,
        /** Each pixel of the circle with the chance PaintSurfaceState.SPRAY_DENSITY */
        SPRAY
    }

    enum Effect {
        PIXEL,
        ITEM,
        NONE
    }

    record EffectOffset(double x, double y, double z) {

        static final EffectOffset ZERO = new EffectOffset(0.0, 0.0, 0.0);

        EffectOffset {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
                throw new IllegalArgumentException("Effect offset must contain finite numbers");
            }
        }
    }
}
