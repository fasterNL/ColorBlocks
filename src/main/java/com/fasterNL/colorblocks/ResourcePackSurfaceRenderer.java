package com.fasterNL.colorblocks;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;

import java.util.List;

/** One TextDisplay shows a whole face as text in the font of ColorPack */
final class ResourcePackSurfaceRenderer {

    private static final double TEXT_PIXEL_SIZE = 1.0 / 40.0;
    private static final int TEXT_LINE_STEP = 10;

    private final Platform platform;

    ResourcePackSurfaceRenderer(Platform platform) {
        this.platform = platform;
    }

    List<Display> create(
            Block block,
            PaintSurfaceState state,
            ColorBlocksSettings settings
    ) {
        SurfacePlane plane = SurfacePlane.region(
                block,
                state,
                0.0,
                0.0,
                1.0,
                1.0,
                settings.surfaceOffset()
        );
        World world = block.getWorld();
        TextDisplay display = world.spawn(
                plane.lightProbe(),
                TextDisplay.class,
                entity -> configureCanvas(entity, plane, state, settings)
        );
        return List.of(display);
    }

    void update(
            Block block,
            TextDisplay display,
            PaintSurfaceState state,
            ColorBlocksSettings settings
    ) {
        SurfacePlane plane = SurfacePlane.region(
                block,
                state,
                0.0,
                0.0,
                1.0,
                1.0,
                settings.surfaceOffset()
        );
        display.teleport(plane.lightProbe());
        configureCanvas(display, plane, state, settings);
    }

    /**
     * TextDisplay shifts centered text one text pixel to the right, and the 9/10 ascent of the bitmap font lifts the
     * canvas one text pixel above the bottom edge
     */
    private Location canvasAnchor(
            SurfacePlane plane,
            PaintSurfaceState state,
            ColorBlocksSettings settings
    ) {
        double rightShift = plane.width()
                / (state.pixelWidth() * (double) settings.resourcePackGlyphAdvance());
        double upShift = plane.height()
                / (state.pixelHeight() * (double) TEXT_LINE_STEP);
        return plane.bottomCenter().clone().add(
                -plane.right().x * rightShift - plane.up().x * upShift,
                -plane.right().y * rightShift - plane.up().y * upShift,
                -plane.right().z * rightShift - plane.up().z * upShift
        );
    }

    private void configureCanvas(
            TextDisplay display,
            SurfacePlane plane,
            PaintSurfaceState state,
            ColorBlocksSettings settings
    ) {
        TextDisplaySupport.configure(display, plane);
        display.setLineWidth(Integer.MAX_VALUE);
        display.setTextOpacity((byte) -1);
        display.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
        platform.text(display, buildCanvas(state, settings));

        double width = state.pixelWidth()
                * settings.resourcePackGlyphAdvance()
                * TEXT_PIXEL_SIZE;
        double height = state.pixelHeight()
                * TEXT_LINE_STEP
                * TEXT_PIXEL_SIZE;
        display.setTransformationMatrix(SurfacePlane.placed(
                plane.lightProbe(), canvasAnchor(plane, state, settings), plane.transformation(width, height)));
    }

    // Cells of one color in a row go as one piece of text: the picture is the same, the text sent to viewers on every
    // click is shorter
    static Text buildCanvas(
            PaintSurfaceState state,
            ColorBlocksSettings settings
    ) {
        int[] pixels = state.pixels();
        int width = state.pixelWidth();
        int height = state.pixelHeight();
        String negativeAdvance = settings.resourcePackNegativeAdvanceGlyph();
        String emptyGlyph = settings.resourcePackEmptyGlyph();

        Text.Builder parts = Text.builder();
        for (int y = 0; y < height; y++) {
            if (y > 0) {
                parts.add("\n", Text.NO_COLOR);
            }
            int x = 0;
            while (x < width) {
                int pixel = pixels[y * width + x];
                int end = x + 1;
                while (end < width && pixels[y * width + end] == pixel) {
                    end++;
                }
                int length = end - x;
                if (pixel == PaintSurfaceState.EMPTY) {
                    parts.add(emptyGlyph.repeat(length), Text.WHITE);
                } else {
                    String glyph = fadedGlyph(settings.resourcePackPixelGlyph(), PixelColor.level(pixel));
                    parts.add((glyph + negativeAdvance).repeat(length), PixelColor.rgb(pixel));
                }
                x = end;
            }
        }
        return parts.build().font(settings.resourcePackFont());
    }

    // The order of ColorPackBuilder: the pixel, the empty and the negative advance glyphs, then one per fade level
    static String fadedGlyph(String pixelGlyph, int level) {
        return level == 0 ? pixelGlyph : new String(Character.toChars(pixelGlyph.codePointAt(0) + 2 + level));
    }
}
