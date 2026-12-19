package com.fasterNL.colorblocks;

/**
 * The color in the low 24 bits, the fade level above them. Level 0 is opaque, so pixels painted before fading keep
 * their values. Level L shows (8 - L) / 8 of the color
 *
 * Levels stop at 7, so PaintSurfaceState.EMPTY never matches one
 */
final class PixelColor {

    static final int LEVELS = 8;
    static final int MAX_LEVEL = LEVELS - 1;
    static final int MAX_PIXEL = MAX_LEVEL << 24 | 0xFFFFFF;

    private PixelColor() {
    }

    static int of(int rgb, int level) {
        return level << 24 | rgb & 0xFFFFFF;
    }

    static int rgb(int pixel) {
        return pixel & 0xFFFFFF;
    }

    static int level(int pixel) {
        return pixel >>> 24 & 0xFF;
    }

    static double opacity(int level) {
        return (LEVELS - level) / (double) LEVELS;
    }

    /** ARGB with the opacity of the level, for the background of a display */
    static int argb(int pixel) {
        int alpha = (int) Math.round(255.0 * opacity(level(pixel)));
        return alpha << 24 | rgb(pixel);
    }

    /**
     * Mixes with the paint, on an empty pixel lies as it is. A layer strengthens the pixel by at least one level, up to
     * the opaque brush color. An opacity of 0 or less paints nothing
     */
    static int over(int pixel, int rgb, double opacity) {
        if (opacity <= 0.0) {
            return pixel;
        }
        if (opacity >= 1.0) {
            return rgb & 0xFFFFFF;
        }
        if (pixel == PaintSurfaceState.EMPTY) {
            return of(rgb, levelOf(opacity));
        }
        double below = opacity(level(pixel));
        double combined = opacity + below * (1.0 - opacity);
        int under = rgb(pixel);
        int mixed = mix(under >> 16 & 0xFF, rgb >> 16 & 0xFF, opacity, below, combined) << 16
                | mix(under >> 8 & 0xFF, rgb >> 8 & 0xFF, opacity, below, combined) << 8
                | mix(under & 0xFF, rgb & 0xFF, opacity, below, combined);
        return of(mixed, Math.min(levelOf(combined), Math.max(0, level(pixel) - 1)));
    }

    // Toward opaque, so a thin layer is still seen
    static int levelOf(double opacity) {
        int level = (int) Math.floor((1.0 - opacity) * LEVELS);
        return Math.max(0, Math.min(MAX_LEVEL, level));
    }

    private static int mix(int under, int over, double opacity, double below, double combined) {
        double value = (over * opacity + under * below * (1.0 - opacity)) / combined;
        return Math.max(0, Math.min(255, (int) Math.round(value)));
    }
}
