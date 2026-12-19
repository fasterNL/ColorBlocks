package com.fasterNL.colorblocks;

import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.random.RandomGenerator;

import static com.fasterNL.colorblocks.TestBlocks.box;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaintSurfaceStateTest {

    private static final int RED = 0xFF0000;
    private static final int BLUE = 0x0000FF;
    private static final int[] PIXELS_PER_RADIUS = {1, 4, 5, 12, 21, 24, 37, 44, 61, 76, 89, 112, 121};

    private static PaintSurfaceState empty(int size) {
        BlockGeometryHit hit = new BlockGeometryHit("q", box(0, 0, 0, 1, 1, 1), BlockFace.NORTH, 0.5, 0.5);
        return PaintSurfaceState.empty(hit, size, ColorType.DEFAULT);
    }

    // (x, y) in pixels of the face, as a stroke clicks it
    private static PaintSurfaceState paint(PaintSurfaceState state, double x, double y, int radius) {
        PaintSurfaceState.PixelPoint center = PaintSurfaceState.brushCenter(
                x, y, state.pixelWidth(), state.pixelHeight(), radius);
        return paint(state, x, y, radius, BrushDefinition.Shape.CIRCLE, fixed(0.0));
    }

    private static PaintSurfaceState paint(
            PaintSurfaceState state,
            double x,
            double y,
            int radius,
            BrushDefinition.Shape shape,
            RandomGenerator random
    ) {
        PaintSurfaceState.PixelPoint center = PaintSurfaceState.brushCenter(
                x, y, state.pixelWidth(), state.pixelHeight(), radius);
        return state.paint(center, radius, shape, 0, RED, ColorType.DEFAULT, random).state();
    }

    private static RandomGenerator fixed(double value) {
        return new RandomGenerator() {
            @Override
            public long nextLong() {
                return 0L;
            }

            @Override
            public double nextDouble() {
                return value;
            }
        };
    }

    /** '.' is empty, 'b' blue, 'r' red */
    private static PaintSurfaceState face(String... rows) {
        int[] pixels = new int[16];
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                char pixel = rows[y].charAt(x);
                pixels[y * 4 + x] = pixel == 'b' ? BLUE : pixel == 'r' ? RED : PaintSurfaceState.EMPTY;
            }
        }
        return new PaintSurfaceState("q", box(0, 0, 0, 1, 1, 1), BlockFace.NORTH, 4, 4, ColorType.DEFAULT, pixels);
    }

    private static String rows(PaintSurfaceState state) {
        StringBuilder rows = new StringBuilder();
        for (int y = 0; y < state.pixelHeight(); y++) {
            if (y > 0) {
                rows.append('/');
            }
            for (int x = 0; x < state.pixelWidth(); x++) {
                int pixel = state.pixel(x, y);
                rows.append(pixel == BLUE ? 'b' : pixel == RED ? 'r' : '.');
            }
        }
        return rows.toString();
    }

    private static List<int[]> painted(PaintSurfaceState state) {
        List<int[]> result = new ArrayList<>();
        for (int y = 0; y < state.pixelHeight(); y++) {
            for (int x = 0; x < state.pixelWidth(); x++) {
                if (state.pixel(x, y) != PaintSurfaceState.EMPTY) {
                    result.add(new int[]{x, y});
                }
            }
        }
        return result;
    }

    private static int extent(List<int[]> pixels, int axis) {
        int min = Integer.MAX_VALUE;
        int max = Integer.MIN_VALUE;
        for (int[] pixel : pixels) {
            min = Math.min(min, pixel[axis]);
            max = Math.max(max, pixel[axis]);
        }
        return max - min + 1;
    }

    @Test
    void radiusZeroPaintsTheClickedPixelOnly() {
        PaintSurfaceState state = paint(empty(16), 5.7, 9.2, 0);

        List<int[]> pixels = painted(state);
        assertEquals(1, pixels.size());
        assertEquals(5, pixels.get(0)[0]);
        assertEquals(9, pixels.get(0)[1]);
    }

    @Test
    void everyRadiusStepAddsOnePixelOfWidth() {
        for (int radius = 0; radius <= 12; radius++) {
            List<int[]> pixels = painted(paint(empty(32), 16.4, 16.4, radius));

            assertEquals(radius + 1, extent(pixels, 0), "width at radius " + radius);
            assertEquals(radius + 1, extent(pixels, 1), "height at radius " + radius);
            assertEquals(PIXELS_PER_RADIUS[radius], pixels.size(), "pixels at radius " + radius);
        }
    }

    @Test
    void evenWidthCentersOnTheCornerNearestTheClick() {
        List<int[]> lowerRight = painted(paint(empty(16), 8.9, 8.9, 1));
        List<int[]> upperLeft = painted(paint(empty(16), 8.1, 8.1, 1));

        assertTrue(lowerRight.stream().allMatch(p -> p[0] >= 8 && p[0] <= 9 && p[1] >= 8 && p[1] <= 9));
        assertTrue(upperLeft.stream().allMatch(p -> p[0] >= 7 && p[0] <= 8 && p[1] >= 7 && p[1] <= 8));
        assertEquals(4, lowerRight.size());
        assertEquals(4, upperLeft.size());
    }

    @Test
    void brushAtTheEdgeIsClippedToTheSurface() {
        List<int[]> pixels = painted(paint(empty(16), 0.2, 0.2, 4));

        assertTrue(pixels.stream().allMatch(p -> p[0] >= 0 && p[1] >= 0));
        assertEquals(8, pixels.size());
    }

    // The center keeps the full color, the edge itself is not painted
    @Test
    void sprayFadeMakesPixelsMoreTransparentTowardTheEdge() {
        PaintSurfaceState state = empty(16);
        PaintSurfaceState.PixelPoint center = PaintSurfaceState.brushCenter(8.5, 8.5, 16, 16, 8);
        PaintSurfaceState painted = state.paint(center, 8, BrushDefinition.Shape.SPRAY, 100, RED,
                ColorType.DEFAULT, fixed(0.0)).state();

        assertEquals(RED, painted.pixel(8, 8));
        int near = PixelColor.level(painted.pixel(10, 8));
        int far = PixelColor.level(painted.pixel(12, 8));
        assertTrue(near > 0 && far > near, near + " " + far);
        assertEquals(RED, PixelColor.rgb(painted.pixel(12, 8)));
        assertEquals(RED, painted.colorAt(12.5 / 16, 8.5 / 16).orElseThrow());
    }

    @Test
    void sprayWithoutFadeIsOpaque() {
        PaintSurfaceState state = empty(16);
        PaintSurfaceState.PixelPoint center = PaintSurfaceState.brushCenter(8.5, 8.5, 16, 16, 8);
        PaintSurfaceState painted = state.paint(center, 8, BrushDefinition.Shape.SPRAY, 0, RED,
                ColorType.DEFAULT, fixed(0.0)).state();

        assertEquals(RED, painted.pixel(12, 8));
    }

    // The brush center of a neighboring face lies beyond the edge of this one
    @Test
    void centerOutsideTheSurfacePaintsOnlyTheCoveredPixels() {
        PaintSurfaceState state = empty(16).paint(new PaintSurfaceState.PixelPoint(-1.5, 8.5), 4,
                BrushDefinition.Shape.CIRCLE, 0, RED, ColorType.DEFAULT, fixed(0.0)).state();

        List<int[]> pixels = painted(state);
        assertEquals(List.of(7, 8, 9), pixels.stream().map(p -> p[1]).sorted().toList());
        assertTrue(pixels.stream().allMatch(p -> p[0] == 0));
    }

    @Test
    void brushTouchesOnlyWhenAPixelIsCovered() {
        assertTrue(PaintSurfaceState.brushTouches(16, 16, new PaintSurfaceState.PixelPoint(-1.5, 8.5), 4,
                BrushDefinition.Shape.CIRCLE));
        assertFalse(PaintSurfaceState.brushTouches(16, 16, new PaintSurfaceState.PixelPoint(-2.5, 8.5), 4,
                BrushDefinition.Shape.CIRCLE));
    }

    @Test
    void eraserUsesTheSameShape() {
        PaintSurfaceState state = paint(empty(16), 7.5, 7.5, 6);

        PaintSurfaceState.EraseResult erased = state.erase(PaintSurfaceState.brushCenter(7.5, 7.5, 16, 16, 6), 6,
                BrushDefinition.Shape.CIRCLE, ColorType.DEFAULT, fixed(0.0));

        assertEquals(PIXELS_PER_RADIUS[6], erased.erasedPixels());
        assertTrue(erased.state().isEmpty());
    }

    @Test
    void radiusOutsideZeroToTwelveIsRejected() {
        PaintSurfaceState state = empty(16);

        assertEquals("Radius must be between 0 and 12: -1", assertThrows(IllegalArgumentException.class,
                () -> paint(state, 8, 8, -1)).getMessage());
        assertEquals("Radius must be between 0 and 12: 13", assertThrows(IllegalArgumentException.class,
                () -> state.erase(new PaintSurfaceState.PixelPoint(8, 8), 13, BrushDefinition.Shape.CIRCLE,
                        ColorType.DEFAULT, fixed(0.0))).getMessage());
    }

    @Test
    void squareCoversItsWholeWidth() {
        for (int radius = 0; radius <= 12; radius++) {
            List<int[]> pixels = painted(paint(empty(32), 16.4, 16.4, radius, BrushDefinition.Shape.SQUARE, fixed(0.0)));

            assertEquals(radius + 1, extent(pixels, 0), "width at radius " + radius);
            assertEquals((radius + 1) * (radius + 1), pixels.size(), "pixels at radius " + radius);
        }
    }

    @Test
    void sprayPaintsAPixelOnlyBelowItsChance() {
        double below = Math.nextDown(PaintSurfaceState.SPRAY_DENSITY);

        assertEquals(PIXELS_PER_RADIUS[6],
                painted(paint(empty(16), 7.5, 7.5, 6, BrushDefinition.Shape.SPRAY, fixed(below))).size());
        assertEquals(0, painted(paint(empty(16), 7.5, 7.5, 6, BrushDefinition.Shape.SPRAY,
                fixed(PaintSurfaceState.SPRAY_DENSITY))).size());
    }

    @Test
    void sprayEraserErasesOnlyBelowItsChance() {
        PaintSurfaceState state = paint(empty(16), 7.5, 7.5, 6);
        PaintSurfaceState.PixelPoint center = PaintSurfaceState.brushCenter(7.5, 7.5, 16, 16, 6);

        assertEquals(0, state.erase(center, 6, BrushDefinition.Shape.SPRAY, ColorType.DEFAULT,
                fixed(PaintSurfaceState.SPRAY_DENSITY)).erasedPixels());
        assertEquals(PIXELS_PER_RADIUS[6], state.erase(center, 6, BrushDefinition.Shape.SPRAY, ColorType.DEFAULT,
                fixed(0.0)).erasedPixels());
    }

    @Test
    void fillPaintsAllOfACleanFace() {
        PaintSurfaceState.PaintResult filled = empty(16).fill(0.5, 0.5, RED, ColorType.DEFAULT);

        assertEquals(256, filled.changedPixels());
        assertEquals(256, painted(filled.state()).size());
    }

    @Test
    void fillStopsAtOtherColors() {
        PaintSurfaceState state = face(
                "..b.",
                "..b.",
                "..bb",
                "....");

        PaintSurfaceState.PaintResult filled = state.fill(0.1, 0.1, RED, ColorType.DEFAULT);

        assertEquals(10, filled.changedPixels());
        assertEquals("rrb./rrb./rrbb/rrrr", rows(filled.state()));
    }

    @Test
    void fillJoinsPixelsBySidesOnly() {
        PaintSurfaceState state = face(
                "rb..",
                "br..",
                "....",
                "....");

        PaintSurfaceState.PaintResult filled = state.fill(0.1, 0.1, BLUE, ColorType.DEFAULT);

        assertEquals(1, filled.changedPixels());
        assertEquals("bb../br../..../....", rows(filled.state()));
    }

    @Test
    void fillWithTheSameColorChangesNothing() {
        PaintSurfaceState state = face(
                "rr..",
                "....",
                "....",
                "....");

        PaintSurfaceState.PaintResult filled = state.fill(0.1, 0.1, RED, ColorType.DEFAULT);

        assertEquals(0, filled.changedPixels());
        assertTrue(filled.state() == state);
    }

    // The pixel painted over later keeps its new color
    @Test
    void revertRestoresOnlyPixelsWithTheStrokeColor() {
        PaintSurfaceState before = face(
                "bb..",
                "....",
                "....",
                "....");
        PaintSurfaceState after = face(
                "rr..",
                "....",
                "....",
                "....");
        PaintHistory.SurfaceChange change = PaintHistory.SurfaceChange.of(
                java.util.UUID.randomUUID(), 0, 0, 0, before, after, null);
        PaintSurfaceState later = face(
                "rb..",
                "r...",
                "....",
                "....");

        PaintSurfaceState.PaintResult reverted = later.revert(change, ColorType.DEFAULT);

        assertEquals(1, reverted.changedPixels());
        assertEquals("bb../r.../..../....", rows(reverted.state()));
    }

    @Test
    void colorAtReadsThePixelUnderTheClick() {
        PaintSurfaceState state = face(
                "....",
                ".b..",
                "....",
                "...r");

        assertEquals(OptionalInt.of(BLUE), state.colorAt(0.3, 0.3));
        assertEquals(OptionalInt.empty(), state.colorAt(0.1, 0.1));
        assertEquals(OptionalInt.of(RED), state.colorAt(1.0, 1.0));
    }
}
