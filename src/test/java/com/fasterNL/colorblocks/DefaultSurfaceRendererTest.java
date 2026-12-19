package com.fasterNL.colorblocks;

import com.fasterNL.colorblocks.DefaultSurfaceRenderer.Rectangle;
import com.fasterNL.colorblocks.DefaultSurfaceRenderer.Reuse;
import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static com.fasterNL.colorblocks.TestBlocks.box;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultSurfaceRendererTest {

    private static final int RED = 0xFF0000;
    private static final int BLUE = 0x0000FF;
    private static final int GREEN = 0x00FF00;

    private static PaintSurfaceState state(int size, int[] pixels) {
        return new PaintSurfaceState("part", box(0, 0, 0, 1, 1, 1), BlockFace.NORTH, size, size,
                ColorType.DEFAULT, pixels);
    }

    // As the previous picture put them, the name of a display is its number
    private static Map<String, Rectangle> placed(List<Rectangle> rectangles) {
        Map<String, Rectangle> placed = new LinkedHashMap<>();
        for (int index = 0; index < rectangles.size(); index++) {
            placed.put("display" + index, rectangles.get(index));
        }
        return placed;
    }

    private static int created(Reuse<String> reuse) {
        return (int) reuse.kept().stream().filter(display -> display == null).count();
    }

    private static PaintSurfaceState paint(PaintSurfaceState state, double x, double y, int radius, int rgb) {
        PaintSurfaceState.PixelPoint center = PaintSurfaceState.brushCenter(
                x, y, state.pixelWidth(), state.pixelHeight(), radius);
        return state.paint(center, radius, BrushDefinition.Shape.CIRCLE, 0, rgb, ColorType.DEFAULT, new java.util.Random(0))
                .state();
    }

    @Test
    void meshCoversEveryPaintedPixelExactlyOnce() {
        Random random = new Random(3);
        for (int round = 0; round < 300; round++) {
            int size = 1 + random.nextInt(20);
            int[] pixels = new int[size * size];
            for (int i = 0; i < pixels.length; i++) {
                pixels[i] = random.nextInt(3) == 0 ? PaintSurfaceState.EMPTY : random.nextInt(3);
            }

            int[] covered = new int[pixels.length];
            for (Rectangle rectangle : DefaultSurfaceRenderer.mesh(state(size, pixels))) {
                for (int y = rectangle.y(); y < rectangle.y() + rectangle.height(); y++) {
                    for (int x = rectangle.x(); x < rectangle.x() + rectangle.width(); x++) {
                        covered[y * size + x]++;
                        assertEquals(pixels[y * size + x], rectangle.pixel());
                    }
                }
            }
            for (int i = 0; i < pixels.length; i++) {
                assertEquals(pixels[i] == PaintSurfaceState.EMPTY ? 0 : 1, covered[i], "pixel " + i);
            }
        }
    }

    @Test
    void unchangedPictureKeepsEveryDisplay() {
        int[] pixels = new int[16 * 16];
        Arrays.fill(pixels, RED);
        pixels[5] = BLUE;
        List<Rectangle> rectangles = DefaultSurfaceRenderer.mesh(state(16, pixels));

        Reuse<String> reuse = DefaultSurfaceRenderer.reuse(rectangles, placed(rectangles));

        assertEquals(0, created(reuse));
        assertEquals(List.of(), reuse.removed());
    }

    // The left half is red, the right one blue. A green pixel in the bottom right corner reshapes only the blue half
    @Test
    void clickReplacesOnlyTheChangedRectangles() {
        int[] pixels = new int[16 * 16];
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                pixels[y * 16 + x] = x < 8 ? RED : BLUE;
            }
        }
        PaintSurfaceState before = state(16, pixels);
        List<Rectangle> old = DefaultSurfaceRenderer.mesh(before);
        assertEquals(List.of(new Rectangle(0, 0, 8, 16, RED), new Rectangle(8, 0, 8, 16, BLUE)), old);

        List<Rectangle> wanted = DefaultSurfaceRenderer.mesh(paint(before, 12.5, 15.5, 0, GREEN));
        Reuse<String> reuse = DefaultSurfaceRenderer.reuse(wanted, placed(old));

        assertEquals("display0", reuse.kept().get(0));
        assertEquals(wanted.size() - 1, created(reuse));
        assertEquals(List.of("display1"), reuse.removed());
    }

    @Test
    void displaysWithoutARectangleAndDuplicatesAreRemoved() {
        Rectangle rectangle = new Rectangle(0, 0, 2, 2, RED);
        Map<String, Rectangle> placed = new LinkedHashMap<>();
        placed.put("first", rectangle);
        placed.put("copy", rectangle);
        placed.put("unknown", null);

        Reuse<String> reuse = DefaultSurfaceRenderer.reuse(List.of(rectangle), placed);

        assertEquals(List.of("first"), reuse.kept());
        assertEquals(Set.of("copy", "unknown"), new HashSet<>(reuse.removed()));
    }

    @Test
    void newRectangleWithoutAMatchingDisplayIsCreated() {
        Reuse<String> reuse = DefaultSurfaceRenderer.reuse(
                List.of(new Rectangle(0, 0, 1, 1, RED)),
                placed(List.of(new Rectangle(0, 0, 1, 1, BLUE))));

        assertNull(reuse.kept().get(0));
        assertEquals(List.of("display0"), reuse.removed());
    }

    // A 16x16 face of 25 strokes: fewer than 8 displays per click, a full rebuild takes more than 40
    @Test
    void clickOnABusySurfaceTouchesFewDisplays() {
        Random random = new Random(9);
        int[] palette = {RED, BLUE, GREEN, 0xFFFF00};
        long replaced = 0;
        long recreated = 0;
        int rounds = 200;
        for (int round = 0; round < rounds; round++) {
            int[] pixels = new int[16 * 16];
            Arrays.fill(pixels, PaintSurfaceState.EMPTY);
            PaintSurfaceState surface = state(16, pixels);
            for (int stroke = 0; stroke < 25; stroke++) {
                surface = paint(surface, random.nextDouble() * 16, random.nextDouble() * 16,
                        random.nextInt(4), palette[random.nextInt(palette.length)]);
            }
            List<Rectangle> old = DefaultSurfaceRenderer.mesh(surface);
            PaintSurfaceState after = paint(surface, random.nextDouble() * 16, random.nextDouble() * 16,
                    random.nextInt(4), palette[random.nextInt(palette.length)]);
            List<Rectangle> wanted = DefaultSurfaceRenderer.mesh(after);

            Reuse<String> reuse = DefaultSurfaceRenderer.reuse(wanted, placed(old));
            replaced += created(reuse) + reuse.removed().size();
            recreated += old.size() + wanted.size();
        }

        assertTrue(replaced < rounds * 8L, "average " + (double) replaced / rounds);
        assertTrue(recreated > rounds * 40L, "average " + (double) recreated / rounds);
    }
}
