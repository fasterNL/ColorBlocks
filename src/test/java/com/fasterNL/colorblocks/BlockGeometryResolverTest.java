package com.fasterNL.colorblocks;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.Set;

import static com.fasterNL.colorblocks.TestBlocks.block;
import static com.fasterNL.colorblocks.TestBlocks.box;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockGeometryResolverTest {

    private static final BoundingBox FULL = box(0, 0, 0, 1, 1, 1);
    private static final double OFFSET = 0.0001;

    private final BlockGeometryResolver resolver = new BlockGeometryResolver();

    private BlockGeometryHit hit(Block block, BlockFace face, double x, double y, double z) {
        Vector world = new Vector(block.getX() + x, block.getY() + y, block.getZ() + z);
        return resolver.resolve(block, face, world).orElseThrow();
    }

    @Test
    void fenceCollisionIsClippedToTheOutline() {
        BoundingBox post = box(0.375, 0, 0.375, 0.625, 1, 0.625);
        Block fence = block(0, 64, 0, List.of(box(0.375, 0, 0.375, 0.625, 1.5, 0.625)), post);

        assertEquals(post, hit(fence, BlockFace.UP, 0.5, 1.0, 0.5).bounds());
        BlockGeometryHit side = hit(fence, BlockFace.NORTH, 0.5, 0.9, 0.375);
        assertEquals(post, side.bounds());
        PaintSurfaceState surface = PaintSurfaceState.empty(side, 16, ColorType.DEFAULT);
        assertEquals(4, surface.pixelWidth());
        assertEquals(16, surface.pixelHeight());
    }

    // Vanilla 1.21.4, in sixteenths of a block
    private static BoundingBox px(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        return box(minX / 16, minY / 16, minZ / 16, maxX / 16, maxY / 16, maxZ / 16);
    }

    private static final Block SOUL_SAND = block(3, 70, -2, List.of(px(0, 0, 0, 16, 14, 16)), FULL);
    private static final Block CACTUS = block(0, 0, 0, List.of(px(1, 0, 1, 15, 15, 15)), px(1, 0, 1, 15, 16, 15));
    private static final Block HONEY = block(0, 0, 0, List.of(px(1, 0, 1, 15, 15, 15)), FULL);
    private static final Block SNOW_FOUR_LAYERS = block(0, 0, 0, List.of(px(0, 0, 0, 16, 6, 16)), px(0, 0, 0, 16, 8, 16));
    private static final Block BAMBOO = block(0, 0, 0, List.of(px(6.5, 0, 6.5, 9.5, 16, 9.5)), px(3, 0, 3, 13, 16, 13));

    @Test
    void sunkenCollisionPaintsTheWholeVisibleSide() {
        BlockGeometryHit side = hit(SOUL_SAND, BlockFace.NORTH, 0.5, 15.0 / 16, 0.0);

        assertEquals(FULL, side.bounds());
        assertEquals(FULL, hit(SOUL_SAND, BlockFace.NORTH, 0.5, 0.5, 0.0).bounds());
        assertEquals(FULL, hit(SOUL_SAND, BlockFace.UP, 0.5, 1.0, 0.5).bounds());
        PaintSurfaceState surface = PaintSurfaceState.empty(side, 16, ColorType.DEFAULT);
        assertEquals(16, surface.pixelWidth());
        assertEquals(16, surface.pixelHeight());
    }

    @Test
    void cactusSidesReachTheTopRow() {
        BlockGeometryHit side = hit(CACTUS, BlockFace.NORTH, 0.5, 15.5 / 16, 1.0 / 16);

        assertEquals(px(1, 0, 1, 15, 16, 15), side.bounds());
        PaintSurfaceState surface = PaintSurfaceState.empty(side, 16, ColorType.DEFAULT);
        assertEquals(14, surface.pixelWidth());
        assertEquals(16, surface.pixelHeight());
        assertEquals(1.0, hit(CACTUS, BlockFace.UP, 0.5, 1.0, 0.5).bounds().getMaxY());
    }

    @Test
    void snowLayerSidesReachTheTopLayer() {
        assertEquals(px(0, 0, 0, 16, 8, 16), hit(SNOW_FOUR_LAYERS, BlockFace.NORTH, 0.5, 7.0 / 16, 0.0).bounds());
    }

    @Test
    void honeyPaintsItsOuterShell() {
        assertEquals(FULL, hit(HONEY, BlockFace.NORTH, 0.5, 0.5, 0.0).bounds());
        assertEquals(FULL, hit(HONEY, BlockFace.UP, 0.5, 1.0, 0.5).bounds());
    }

    @Test
    void bambooPaintsTheStalkNotItsSelectionBox() {
        BoundingBox stalk = px(6.5, 0, 6.5, 9.5, 16, 9.5);

        assertEquals(stalk, hit(BAMBOO, BlockFace.NORTH, 0.5, 0.5, 3.0 / 16).bounds());
        assertEquals(stalk, hit(BAMBOO, BlockFace.UP, 0.5, 1.0, 0.5).bounds());
        assertTrue(resolver.resolve(BAMBOO, BlockFace.NORTH, new Vector(4.0 / 16, 0.5, 3.0 / 16)).isEmpty());
    }

    @Test
    void multiBoxShapesKeepTheirCollisionParts() {
        BoundingBox lower = box(0, 0, 0, 1, 0.5, 1);
        BoundingBox upper = box(0, 0.5, 0.5, 1, 1, 1);
        Block stairs = block(5, 5, 5, List.of(lower, upper), FULL);

        assertEquals(lower, hit(stairs, BlockFace.UP, 0.5, 0.5, 0.25).bounds());
        assertEquals(upper, hit(stairs, BlockFace.UP, 0.5, 1.0, 0.75).bounds());
        assertEquals(upper, hit(stairs, BlockFace.NORTH, 0.5, 0.75, 0.5).bounds());
        assertEquals(lower, hit(stairs, BlockFace.NORTH, 0.5, 0.25, 0.0).bounds());
    }

    @Test
    void blocksWithoutCollisionUseTheOutline() {
        BoundingBox torch = box(0.4375, 0, 0.4375, 0.5625, 0.625, 0.5625);
        Block block = block(0, 0, 0, List.of(), torch);

        assertEquals(torch, hit(block, BlockFace.UP, 0.5, 0.625, 0.5).bounds());
    }

    @Test
    void sameBoundsGiveTheSamePartId() {
        Block cube = block(1, 2, 3, List.of(FULL), FULL);

        assertEquals(hit(cube, BlockFace.UP, 0.1, 1.0, 0.1).partId(),
                hit(cube, BlockFace.WEST, 0.0, 0.9, 0.9).partId());
    }

    @Test
    void clickPointLandsInsideItsOwnPixelCell() {
        Random random = new Random(7);
        BlockFace[] faces = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.UP, BlockFace.DOWN};
        // A cube, a bottom slab, stairs, a chest and soul sand, whose outline is painted
        record Shape(List<BoundingBox> collision, BoundingBox outline, List<BoundingBox> painted) {
        }
        BoundingBox slab = box(0, 0, 0, 1, 0.5, 1);
        BoundingBox step = box(0, 0.5, 0.5, 1, 1, 1);
        BoundingBox chest = px(1, 0, 1, 15, 14, 15);
        List<Shape> shapes = List.of(
                new Shape(List.of(FULL), FULL, List.of(FULL)),
                new Shape(List.of(slab), slab, List.of(slab)),
                new Shape(List.of(slab, step), FULL, List.of(slab, step)),
                new Shape(List.of(chest), chest, List.of(chest)),
                new Shape(List.of(px(0, 0, 0, 16, 14, 16)), FULL, List.of(FULL)));
        for (Shape shape : shapes) {
            Block block = block(-7, -3, -16, shape.collision(), shape.outline());
            for (BoundingBox target : shape.painted()) {
                for (BlockFace face : faces) {
                    for (int i = 0; i < 40; i++) {
                        Vector local = facePoint(target, face, random);
                        Vector world = local.clone().add(new Vector(-7, -3, -16));
                        BlockGeometryHit hit = resolver.resolve(block, face, world).orElseThrow();
                        PaintSurfaceState state = PaintSurfaceState.empty(hit, 16, ColorType.DEFAULT);
                        int px = Math.min(state.pixelWidth() - 1, (int) Math.floor(hit.u() * state.pixelWidth()));
                        int py = Math.min(state.pixelHeight() - 1, (int) Math.floor(hit.v() * state.pixelHeight()));
                        SurfacePlane plane = SurfacePlane.region(block, state,
                                px / (double) state.pixelWidth(), py / (double) state.pixelHeight(),
                                (px + 1) / (double) state.pixelWidth(), (py + 1) / (double) state.pixelHeight(),
                                OFFSET);
                        Location anchor = plane.bottomCenter();
                        Vector d = world.clone().subtract(new Vector(anchor.getX(), anchor.getY(), anchor.getZ()));
                        double along = dot(d, plane.right());
                        double up = dot(d, plane.up());
                        assertTrue(Math.abs(along) <= plane.width() / 2 + 1e-6, "right offset " + along);
                        assertTrue(up >= -1e-6 && up <= plane.height() + 1e-6, "up offset " + up);
                        assertEquals(-OFFSET, dot(d, plane.normal()), 1e-9);
                    }
                }
            }
        }
    }

    // Or the shape check would remove fresh paint
    @Test
    void everyResolvedPartIsPresentOnTheBlock() {
        Random random = new Random(11);
        BlockFace[] faces = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.UP, BlockFace.DOWN};
        List<Block> blocks = List.of(
                block(0, 64, 0, List.of(FULL), FULL),
                block(1, 64, 0, List.of(box(0, 0, 0, 1, 0.5, 1), box(0, 0.5, 0.5, 1, 1, 1)), FULL),
                block(2, 64, 0, List.of(box(0.375, 0, 0.375, 0.625, 1.5, 0.625)), box(0.375, 0, 0.375, 0.625, 1, 0.625)),
                SOUL_SAND,
                CACTUS,
                HONEY,
                SNOW_FOUR_LAYERS,
                BAMBOO,
                block(4, 64, 0, List.of(), box(0.4375, 0, 0.4375, 0.5625, 0.625, 0.5625)));
        for (Block block : blocks) {
            BoundingBox outline = block.getBoundingBox().shift(-block.getX(), -block.getY(), -block.getZ());
            for (BlockFace face : faces) {
                for (int i = 0; i < 50; i++) {
                    Vector world = facePoint(outline, face, random).add(new Vector(block.getX(), block.getY(), block.getZ()));
                    resolver.resolve(block, face, world).ifPresent(hit ->
                            assertTrue(resolver.partIds(block).contains(hit.partId()), block + " " + face));
                }
            }
        }
    }

    @Test
    void changedShapeNoLongerHasThePaintedPart() {
        Block closedDoor = block(0, 64, 0, List.of(box(0, 0, 0, 1, 1, 0.1875)), box(0, 0, 0, 1, 1, 0.1875));
        Block openDoor = block(0, 64, 0, List.of(box(0, 0, 0, 0.1875, 1, 1)), box(0, 0, 0, 0.1875, 1, 1));
        String painted = hit(closedDoor, BlockFace.NORTH, 0.5, 0.5, 0.0).partId();

        assertFalse(resolver.partIds(openDoor).contains(painted));
    }

    @Test
    void airHasNoParts() {
        Block air = block(0, 64, 0, List.of(), box(0, 0, 0, 0, 0, 0));

        assertEquals(Set.of(), resolver.partIds(air));
    }

    private static Vector facePoint(BoundingBox b, BlockFace face, Random random) {
        double x = b.getMinX() + random.nextDouble() * b.getWidthX();
        double y = b.getMinY() + random.nextDouble() * b.getHeight();
        double z = b.getMinZ() + random.nextDouble() * b.getWidthZ();
        return switch (face) {
            case NORTH -> new Vector(x, y, b.getMinZ());
            case SOUTH -> new Vector(x, y, b.getMaxZ());
            case WEST -> new Vector(b.getMinX(), y, z);
            case EAST -> new Vector(b.getMaxX(), y, z);
            case DOWN -> new Vector(x, b.getMinY(), z);
            default -> new Vector(x, b.getMaxY(), z);
        };
    }

    private static double dot(Vector d, Vector3f v) {
        return d.getX() * v.x + d.getY() * v.y + d.getZ() * v.z;
    }
}
