package com.fasterNL.colorblocks;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static com.fasterNL.colorblocks.TestBlocks.box;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ResourcePackSurfaceRendererTest {

    private static final char PIXEL = '';
    private static final char EMPTY_CELL = '';
    private static final char BACK = '';
    private static final int WHITE = 0xFFFFFF;
    private static final int LINE_BREAK = -2;

    private static final ColorBlocksSettings SETTINGS = new ColorBlocksSettings(
            ColorType.RESOURCEPACK,
            16,
            ColorBlockLifetime.restart(),
            5000,
            0.0001,
            "colorblocks:pixels",
            String.valueOf(PIXEL),
            String.valueOf(EMPTY_CELL),
            String.valueOf(BACK),
            9,
            false,
            false,
            false
    );

    private record Glyph(char character, int color) {
    }

    private static PaintSurfaceState state(int width, int height, int[] pixels) {
        return new PaintSurfaceState("part", box(0, 0, 0, 1, 1, 1), BlockFace.NORTH, width, height,
                ColorType.RESOURCEPACK, pixels);
    }

    // As Paper gets it, in the Adventure form
    private static Component paperCanvas(PaintSurfaceState state, ColorBlocksSettings settings) {
        return PaperPlatform.component(ResourcePackSurfaceRenderer.buildCanvas(state, settings));
    }

    private static List<Glyph> glyphs(Component canvas) {
        List<Glyph> result = new ArrayList<>();
        for (Component child : canvas.children()) {
            TextColor color = child.color();
            for (char character : ((TextComponent) child).content().toCharArray()) {
                result.add(character == '\n'
                        ? new Glyph(character, LINE_BREAK)
                        : new Glyph(character, color.value()));
            }
        }
        return result;
    }

    // A separate piece of text per pixel, without merging
    private static List<Glyph> glyphsPerPixel(PaintSurfaceState state) {
        List<Glyph> result = new ArrayList<>();
        int[] pixels = state.pixels();
        for (int y = 0; y < state.pixelHeight(); y++) {
            if (y > 0) {
                result.add(new Glyph('\n', LINE_BREAK));
            }
            for (int x = 0; x < state.pixelWidth(); x++) {
                int rgb = pixels[y * state.pixelWidth() + x];
                if (rgb == PaintSurfaceState.EMPTY) {
                    result.add(new Glyph(EMPTY_CELL, WHITE));
                } else {
                    result.add(new Glyph(PIXEL, rgb));
                    result.add(new Glyph(BACK, rgb));
                }
            }
        }
        return result;
    }

    @Test
    void mergedCanvasDrawsTheSameGlyphsInTheSameColors() {
        Random random = new Random(5);
        for (int round = 0; round < 200; round++) {
            int width = 1 + random.nextInt(20);
            int height = 1 + random.nextInt(20);
            int colors = 1 + random.nextInt(3);
            int[] pixels = new int[width * height];
            for (int i = 0; i < pixels.length; i++) {
                pixels[i] = random.nextInt(3) == 0 ? PaintSurfaceState.EMPTY : random.nextInt(colors);
            }
            PaintSurfaceState state = state(width, height, pixels);

            assertEquals(glyphsPerPixel(state), glyphs(paperCanvas(state, SETTINGS)),
                    width + "x" + height);
        }
    }

    @Test
    void solidRowsBecomeOnePartEach() {
        int[] pixels = new int[16 * 16];
        Arrays.fill(pixels, 0xFF0000);

        Component canvas = paperCanvas(state(16, 16, pixels), SETTINGS);

        assertEquals(16 + 15, canvas.children().size());
    }

    @Test
    void singlePixelSplitsOnlyItsOwnRow() {
        int[] pixels = new int[16 * 16];
        Arrays.fill(pixels, PaintSurfaceState.EMPTY);
        pixels[8 * 16 + 8] = 0x00FF00;

        Component canvas = paperCanvas(state(16, 16, pixels), SETTINGS);

        assertEquals(15 + 3 + 15, canvas.children().size());
    }

    @Test
    void differentNeighborsStaySeparate() {
        int[] pixels = {0xFF0000, 0x00FF00, 0x00FF00, PaintSurfaceState.EMPTY};

        Component canvas = paperCanvas(state(4, 1, pixels), SETTINGS);

        assertEquals(3, canvas.children().size());
        assertEquals(String.valueOf(PIXEL) + BACK + PIXEL + BACK,
                ((TextComponent) canvas.children().get(1)).content());
    }

    // The same color at another level is another piece of text
    @Test
    void fadedPixelUsesTheGlyphOfItsLevel() {
        int faded = PixelColor.of(0xFF0000, 3);
        int[] pixels = {0xFF0000, faded, faded};

        Component canvas = paperCanvas(state(3, 1, pixels), SETTINGS);

        assertEquals(2, canvas.children().size());
        TextComponent fadedPart = (TextComponent) canvas.children().get(1);
        String glyph = ResourcePackSurfaceRenderer.fadedGlyph(String.valueOf(PIXEL), 3);
        assertEquals(glyph + BACK + glyph + BACK, fadedPart.content());
        assertEquals(0xFF0000, fadedPart.color().value());
        assertEquals(PIXEL + 5, glyph.charAt(0));
    }

    @Test
    void canvasUsesThePixelFont() {
        Component canvas = paperCanvas(
                state(1, 1, new int[]{0x123456}), SETTINGS);

        assertEquals(Key.key("colorblocks:pixels"), canvas.font());
    }
}
