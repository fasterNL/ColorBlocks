package com.fasterNL.colorblocks;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PixelColorTest {

    private static final int RED = 0xFF0000;
    private static final int BLUE = 0x0000FF;

    @Test
    void anOpaquePixelKeepsTheValueItHadBeforeFading() {
        assertEquals(RED, PixelColor.of(RED, 0));
        assertEquals(RED, PixelColor.over(PaintSurfaceState.EMPTY, RED, 1.0));
        assertEquals(1.0, PixelColor.opacity(0));
        assertEquals(0.125, PixelColor.opacity(PixelColor.MAX_LEVEL));
    }

    @Test
    void aFadedPixelOnAnEmptyOneKeepsItsColorWithLessOpacity() {
        int pixel = PixelColor.over(PaintSurfaceState.EMPTY, RED, 0.5);

        assertEquals(RED, PixelColor.rgb(pixel));
        assertEquals(4, PixelColor.level(pixel));
        assertEquals(0x80FF0000, PixelColor.argb(pixel));
    }

    @Test
    void zeroOpacityPaintsNothing() {
        assertEquals(PaintSurfaceState.EMPTY, PixelColor.over(PaintSurfaceState.EMPTY, RED, 0.0));
        assertEquals(BLUE, PixelColor.over(BLUE, RED, 0.0));
    }

    // The level is rounded toward opaque
    @Test
    void aThinLayerGetsTheMostTransparentLevel() {
        assertEquals(PixelColor.MAX_LEVEL, PixelColor.level(PixelColor.over(PaintSurfaceState.EMPTY, RED, 0.01)));
    }

    @Test
    void sprayingAgainStrengthensUpToTheBrushColor() {
        int pixel = PaintSurfaceState.EMPTY;
        int previous = PixelColor.LEVELS;
        for (int layer = 0; layer < 10; layer++) {
            pixel = PixelColor.over(pixel, RED, 0.1);
            assertEquals(RED, PixelColor.rgb(pixel));
            assertTrue(PixelColor.level(pixel) < previous || PixelColor.level(pixel) == 0);
            previous = PixelColor.level(pixel);
        }
        assertEquals(RED, pixel);
        assertEquals(RED, PixelColor.over(pixel, RED, 0.1));
    }

    @Test
    void aLayerOverAnotherColorMixesWithIt() {
        int pixel = PixelColor.over(BLUE, RED, 0.5);

        assertEquals(0, PixelColor.level(pixel));
        assertEquals(0x800080, PixelColor.rgb(pixel));
    }
}
