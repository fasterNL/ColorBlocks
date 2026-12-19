package com.fasterNL.colorblocks;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static com.fasterNL.colorblocks.TestBlocks.box;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaintRefitTest {

    private static final int RED = 0xFF0000;
    private static final int BLUE = 0x0000FF;
    private static final BoundingBox WHOLE = box(0, 0, 0, 1, 1, 1);
    // The north half of the log is chopped away
    private static final BoundingBox SOUTH_HALF = box(0, 0, 0.5, 1, 1, 1);

    private final BlockGeometryResolver resolver = new BlockGeometryResolver();

    private static PaintSurfaceState solid(BoundingBox bounds, BlockFace face, int rgb) {
        PaintSurfaceState empty = PaintSurfaceState.empty(new BlockGeometryHit("old", bounds, face, 0.5, 0.5), 16,
                ColorType.RESOURCEPACK);
        int[] pixels = new int[empty.pixelWidth() * empty.pixelHeight()];
        Arrays.fill(pixels, rgb);
        return new PaintSurfaceState("old", bounds, face, empty.pixelWidth(), empty.pixelHeight(),
                ColorType.RESOURCEPACK, pixels);
    }

    private List<BlockGeometryResolver.Part> parts(List<BoundingBox> cubes) {
        Block cell = TreeCellBlock.chopped(null, 0, 64, 0, Material.OAK_LOG, cubes);
        return resolver.parts(cell);
    }

    private static PaintSurfaceState face(List<PaintRefit.Refitted> refitted, BlockFace face) {
        return refitted.stream().map(PaintRefit.Refitted::state).filter(state -> state.face() == face)
                .findFirst().orElse(null);
    }

    private static long painted(PaintSurfaceState state) {
        return Arrays.stream(state.pixels()).filter(pixel -> pixel != PaintSurfaceState.EMPTY).count();
    }

    // The fresh cut comes out clean
    @Test
    void choppingKeepsThePaintOfTheSurfaceThatStays() {
        List<PaintRefit.Refitted> refitted = PaintRefit.refit(
                List.of(solid(WHOLE, BlockFace.SOUTH, RED), solid(WHOLE, BlockFace.NORTH, BLUE),
                        solid(WHOLE, BlockFace.EAST, BLUE)),
                parts(List.of(SOUTH_HALF)), 16, ColorType.RESOURCEPACK);

        assertEquals(256, painted(face(refitted, BlockFace.SOUTH)));
        assertEquals(RED, face(refitted, BlockFace.SOUTH).pixel(3, 3));
        assertNull(face(refitted, BlockFace.NORTH));
        PaintSurfaceState east = face(refitted, BlockFace.EAST);
        assertEquals(8 * 16, east.pixelWidth() * east.pixelHeight());
        assertEquals(128, painted(east));
        assertEquals(0, refitted.stream().filter(r -> r.state().face() == BlockFace.SOUTH).findFirst()
                .orElseThrow().source());
    }

    // The part that was cut away stays clean
    @Test
    void rollbackToTheWholeLogKeepsThePaintWhereItWas() {
        List<PaintRefit.Refitted> chopped = PaintRefit.refit(
                List.of(solid(WHOLE, BlockFace.EAST, BLUE)), parts(List.of(SOUTH_HALF)), 16, ColorType.RESOURCEPACK);

        List<PaintRefit.Refitted> whole = PaintRefit.refit(
                chopped.stream().map(PaintRefit.Refitted::state).toList(),
                resolver.parts(TestBlocks.block(0, 64, 0, List.of(WHOLE), WHOLE)), 16, ColorType.RESOURCEPACK);

        PaintSurfaceState east = face(whole, BlockFace.EAST);
        assertNotNull(east);
        assertEquals(128, painted(east));
        // EAST runs u from south to north, so the first half of the face is the half that stayed
        assertEquals(BLUE, east.pixel(0, 8));
        assertEquals(PaintSurfaceState.EMPTY, east.pixel(15, 8));
    }

    @Test
    void aFadedPixelKeepsItsFade() {
        int faded = PixelColor.of(RED, 5);
        List<PaintRefit.Refitted> refitted = PaintRefit.refit(
                List.of(solid(WHOLE, BlockFace.SOUTH, faded)), parts(List.of(SOUTH_HALF)), 16, ColorType.RESOURCEPACK);

        assertEquals(faded, face(refitted, BlockFace.SOUTH).pixel(0, 0));
    }

    @Test
    void aFreshCutTakesPaint() {
        Block cell = TreeCellBlock.chopped(null, 0, 64, 0, Material.OAK_LOG, List.of(SOUTH_HALF));

        assertTrue(resolver.resolve(cell, BlockFace.NORTH, new Vector(0.5, 64.5, 0.5)).isPresent());
        assertTrue(resolver.resolve(cell, BlockFace.SOUTH, new Vector(0.5, 64.5, 1.0)).isPresent());
        assertTrue(resolver.resolve(cell, BlockFace.EAST, new Vector(1.0, 64.5, 0.75)).isPresent());
    }

    // A deeper cut is a new plane
    @Test
    void paintOnACutStaysUntilTheCutGoesDeeper() {
        PaintSurfaceState onCut = solid(SOUTH_HALF, BlockFace.NORTH, RED);

        List<PaintRefit.Refitted> same = PaintRefit.refit(List.of(onCut),
                parts(List.of(box(0, 0, 0.5, 0.5, 1, 1), box(0.5, 0, 0.5, 1, 1, 1))), 16, ColorType.RESOURCEPACK);
        List<PaintRefit.Refitted> deeper = PaintRefit.refit(List.of(onCut),
                parts(List.of(box(0, 0, 0.75, 1, 1, 1))), 16, ColorType.RESOURCEPACK);

        assertEquals(2, same.stream().filter(r -> r.state().face() == BlockFace.NORTH).count());
        assertNull(face(deeper, BlockFace.NORTH));
    }

    // The top of such a cube is still the top of the log
    @Test
    void paintOfTheWholeLogGoesOntoLiftedCubes() {
        BoundingBox lifted = box(0, 0.0009375, 0.5, 1, 1.0009375, 1);

        List<PaintRefit.Refitted> refitted = PaintRefit.refit(List.of(solid(WHOLE, BlockFace.UP, RED)),
                parts(List.of(lifted)), 16, ColorType.RESOURCEPACK);

        assertNotNull(face(refitted, BlockFace.UP));
        Block cell = TreeCellBlock.chopped(null, 0, 64, 0, Material.OAK_LOG, List.of(lifted));
        assertTrue(resolver.resolve(cell, BlockFace.UP, new Vector(0.5, 65.0009375, 0.75)).isPresent());
    }

    // The client cannot click a stump, so ColorBlocks casts its own ray
    @Test
    void rayEntersTheNearestCubeFace() {
        TreeCellBlock.CubeHit fromSouth = TreeCellBlock.ray(List.of(SOUTH_HALF), new Vector(0.5, 0.5, 3.0),
                new Vector(0, 0, -1));
        assertEquals(BlockFace.SOUTH, fromSouth.face());
        assertEquals(2.0, fromSouth.distance(), 1.0e-9);

        TreeCellBlock.CubeHit fromNorth = TreeCellBlock.ray(List.of(SOUTH_HALF), new Vector(0.5, 0.5, -2.0),
                new Vector(0, 0, 1));
        assertEquals(BlockFace.NORTH, fromNorth.face());
        assertEquals(0.5, fromNorth.point().getZ(), 1.0e-9);

        assertNull(TreeCellBlock.ray(List.of(SOUTH_HALF), new Vector(0.5, 0.5, 3.0), new Vector(0, 1, 0)));
    }
}
