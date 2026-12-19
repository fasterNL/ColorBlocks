package com.fasterNL.colorblocks;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Color type default, without a resource pack: pixels of one color merge into rectangles, each is the background of one
 * TextDisplay
 */
final class DefaultSurfaceRenderer {

    private static final double TEXT_PIXEL_SIZE = 1.0 / 40.0;
    // The vanilla font gives a space a 4px advance and extends its background by 1px, so the quad is exactly 5 x 10
    // text pixels
    private static final double BACKGROUND_WIDTH_PIXELS = 5.0;
    private static final double BACKGROUND_HEIGHT_PIXELS = 10.0;
    private static final double BACKGROUND_CENTER_OFFSET_PIXELS = 0.5;

    private final Platform platform;

    DefaultSurfaceRenderer(Platform platform) {
        this.platform = platform;
    }

    TextDisplay spawn(
            Block block,
            PaintSurfaceState state,
            Rectangle rectangle,
            ColorBlocksSettings settings
    ) {
        SurfacePlane plane = SurfacePlane.region(
                block,
                state,
                rectangle.x() / (double) state.pixelWidth(),
                rectangle.y() / (double) state.pixelHeight(),
                (rectangle.x() + rectangle.width()) / (double) state.pixelWidth(),
                (rectangle.y() + rectangle.height()) / (double) state.pixelHeight(),
                settings.surfaceOffset()
        );

        World world = block.getWorld();
        return world.spawn(
                plane.lightProbe(),
                TextDisplay.class,
                entity -> {
                    TextDisplaySupport.configure(entity, plane);
                    platform.text(entity, Text.of(" "));
                    entity.setTextOpacity((byte) 0);
                    entity.setLineWidth(Integer.MAX_VALUE);
                    entity.setBackgroundColor(Color.fromARGB(PixelColor.argb(rectangle.pixel())));
                    entity.setTransformationMatrix(SurfacePlane.placed(
                            plane.lightProbe(),
                            backgroundAnchor(plane),
                            plane.transformation(
                                    BACKGROUND_WIDTH_PIXELS * TEXT_PIXEL_SIZE,
                                    BACKGROUND_HEIGHT_PIXELS * TEXT_PIXEL_SIZE
                            )
                    ));
                }
        );
    }

    // A click touches 3-5 displays on average instead of all of them, counted on random pictures: from 20 on a plain
    // 16x16 face to 750 on a busy 64x64 one
    //
    // A display without a rectangle or a second one with the same rectangle is removed
    static <T> Reuse<T> reuse(List<Rectangle> wanted, Map<T, Rectangle> placed) {
        Map<Rectangle, T> byRectangle = new HashMap<>();
        List<T> removed = new ArrayList<>();
        for (Map.Entry<T, Rectangle> entry : placed.entrySet()) {
            if (entry.getValue() == null
                    || byRectangle.putIfAbsent(entry.getValue(), entry.getKey()) != null) {
                removed.add(entry.getKey());
            }
        }
        List<T> kept = new ArrayList<>(wanted.size());
        for (Rectangle rectangle : wanted) {
            kept.add(byRectangle.remove(rectangle));
        }
        removed.addAll(byRectangle.values());
        return new Reuse<>(kept, removed);
    }

    // The client centers the background half a text pixel right of the origin. Without the shift rectangles of
    // different widths do not meet at exact pixel borders
    private Location backgroundAnchor(SurfacePlane plane) {
        double shift = plane.width()
                * BACKGROUND_CENTER_OFFSET_PIXELS
                / BACKGROUND_WIDTH_PIXELS;
        return plane.bottomCenter().clone().add(
                -plane.right().x * shift,
                -plane.right().y * shift,
                -plane.right().z * shift
        );
    }

    static List<Rectangle> mesh(PaintSurfaceState state) {
        int width = state.pixelWidth();
        int height = state.pixelHeight();
        int[] pixels = state.pixels();
        boolean[] used = new boolean[pixels.length];
        List<Rectangle> result = new ArrayList<>();

        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int index = y * width + x;
                int color = pixels[index];
                if (color == PaintSurfaceState.EMPTY || used[index]) {
                    continue;
                }

                Rectangle best = largestRectangleFrom(
                        pixels,
                        used,
                        width,
                        height,
                        x,
                        y,
                        color
                );
                markUsed(used, width, best);
                result.add(best);
            }
        }
        return result;
    }

    private static Rectangle largestRectangleFrom(
            int[] pixels,
            boolean[] used,
            int surfaceWidth,
            int surfaceHeight,
            int startX,
            int startY,
            int color
    ) {
        int maximumWidth = surfaceWidth - startX;
        Rectangle best = new Rectangle(startX, startY, 1, 1, color);

        for (int y = startY; y < surfaceHeight; y++) {
            int rowWidth = 0;
            while (rowWidth < maximumWidth) {
                int index = y * surfaceWidth + startX + rowWidth;
                if (used[index] || pixels[index] != color) {
                    break;
                }
                rowWidth++;
            }
            maximumWidth = Math.min(maximumWidth, rowWidth);
            if (maximumWidth == 0) {
                break;
            }

            int height = y - startY + 1;
            if (maximumWidth * height > best.width() * best.height()) {
                best = new Rectangle(startX, startY, maximumWidth, height, color);
            }
        }
        return best;
    }

    private static void markUsed(boolean[] used, int surfaceWidth, Rectangle rectangle) {
        for (int y = rectangle.y(); y < rectangle.y() + rectangle.height(); y++) {
            for (int x = rectangle.x(); x < rectangle.x() + rectangle.width(); x++) {
                used[y * surfaceWidth + x] = true;
            }
        }
    }

    /** pixel is a PixelColor with its fade */
    record Rectangle(int x, int y, int width, int height, int pixel) {

        Rectangle {
            if (x < 0 || y < 0 || width < 1 || height < 1 || pixel < 0 || pixel > PixelColor.MAX_PIXEL) {
                throw new IllegalArgumentException("Invalid surface rectangle");
            }
        }
    }

    /** kept goes in the order of the wanted rectangles, null where a new display is needed */
    record Reuse<T>(List<T> kept, List<T> removed) {

        Reuse {
            kept = Objects.requireNonNull(kept, "kept");
            removed = List.copyOf(removed);
        }
    }
}
