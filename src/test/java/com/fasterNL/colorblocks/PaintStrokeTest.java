package com.fasterNL.colorblocks;

import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.fasterNL.colorblocks.TestBlocks.block;
import static com.fasterNL.colorblocks.TestBlocks.box;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaintStrokeTest {

    private static final BoundingBox FULL = box(0, 0, 0, 1, 1, 1);
    private static final BoundingBox NONE = box(0, 0, 0, 0, 0, 0);
    private static final int PIXELS = 16;

    private final BlockGeometryResolver resolver = new BlockGeometryResolver();

    /** Every block not given is loaded air */
    private static final class World implements PaintStroke.Surroundings {

        private final Map<String, Block> blocks = new HashMap<>();
        private final Set<String> occluding = new HashSet<>();
        private final Set<String> unloaded = new HashSet<>();
        private final Set<String> denied = new HashSet<>();
        private final List<String> permissionAsked = new ArrayList<>();

        Block put(int x, int y, int z, List<BoundingBox> collision, BoundingBox outline) {
            Block block = block(x, y, z, collision, outline);
            blocks.put(key(x, y, z), block);
            return block;
        }

        Block full(int x, int y, int z) {
            return put(x, y, z, List.of(FULL), FULL);
        }

        @Override
        public Block blockAt(int x, int y, int z) {
            if (unloaded.contains(key(x, y, z))) {
                return null;
            }
            return blocks.computeIfAbsent(key(x, y, z), ignored -> block(x, y, z, List.of(), NONE));
        }

        @Override
        public boolean hidesFace(Block front) {
            return occluding.contains(key(front));
        }

        @Override
        public boolean mayPaint(Block block) {
            permissionAsked.add(key(block));
            return !denied.contains(key(block));
        }

        static String key(int x, int y, int z) {
            return x + "," + y + "," + z;
        }

        static String key(Block block) {
            return key(block.getX(), block.getY(), block.getZ());
        }
    }

    private BlockGeometryHit hit(Block block, BlockFace face, double x, double y, double z) {
        Vector world = new Vector(block.getX() + x, block.getY() + y, block.getZ() + z);
        return resolver.resolve(block, face, world).orElseThrow();
    }

    private List<PaintStroke.Target> plan(World world, Block clicked, BlockGeometryHit hit, int radius) {
        return plan(world, clicked, hit, radius, BrushDefinition.Shape.CIRCLE);
    }

    private List<PaintStroke.Target> plan(
            World world,
            Block clicked,
            BlockGeometryHit hit,
            int radius,
            BrushDefinition.Shape shape
    ) {
        return PaintStroke.plan(clicked, hit, radius, shape, PIXELS, resolver, world);
    }

    private static int paintedPixels(List<PaintStroke.Target> stroke, int radius) {
        return paintedPixels(stroke, radius, BrushDefinition.Shape.CIRCLE);
    }

    private static int paintedPixels(List<PaintStroke.Target> stroke, int radius, BrushDefinition.Shape shape) {
        int total = 0;
        for (PaintStroke.Target target : stroke) {
            total += PaintSurfaceState.empty(target.surface(), PIXELS, ColorType.DEFAULT)
                    .paint(target.center(), radius, shape, 0, 0xFF0000, ColorType.DEFAULT, new java.util.Random(0))
                    .changedPixels();
        }
        return total;
    }

    private static List<String> blocks(List<PaintStroke.Target> stroke) {
        return stroke.stream().map(target -> World.key(target.block())).toList();
    }

    @Test
    void strokeInsideAFaceStaysOnIt() {
        World world = new World();
        Block clicked = world.full(0, 64, 0);
        world.full(1, 64, 0);

        List<PaintStroke.Target> stroke = plan(world, clicked, hit(clicked, BlockFace.SOUTH, 0.5, 0.5, 1.0), 4);

        assertEquals(List.of("0,64,0"), blocks(stroke));
        assertEquals(List.of(), world.permissionAsked);
    }

    // Radius 4 gives 21 pixels however many faces the circle touches
    @Test
    void strokeAtTheEdgeContinuesOnTheNeighborInTheSamePlane() {
        World world = new World();
        Block clicked = world.full(0, 64, 0);
        world.full(1, 64, 0);

        List<PaintStroke.Target> stroke = plan(world, clicked, hit(clicked, BlockFace.SOUTH, 15.9 / 16, 0.5, 1.0), 4);

        assertEquals(List.of("0,64,0", "1,64,0"), blocks(stroke));
        assertEquals(new PaintSurfaceState.PixelPoint(15.5, 8.5), stroke.get(0).center());
        assertEquals(-0.5, stroke.get(1).center().x(), 1.0e-9);
        assertEquals(8.5, stroke.get(1).center().y(), 1.0e-9);
        assertEquals(21, paintedPixels(stroke, 4));
        assertEquals(List.of("1,64,0"), world.permissionAsked);
    }

    @Test
    void cornerOfAFloorReachesFourBlocks() {
        World world = new World();
        Block clicked = world.full(0, 64, 0);
        world.full(1, 64, 0);
        world.full(0, 64, 1);
        world.full(1, 64, 1);

        List<PaintStroke.Target> stroke = plan(world, clicked, hit(clicked, BlockFace.UP, 0.99, 1.0, 0.99), 3);

        assertEquals(4, stroke.size());
        assertEquals(12, paintedPixels(stroke, 3));
    }

    // A 3 pixel wide brush on the corner pixel: the circle leaves out the diagonal one, the square covers it
    @Test
    void squareReachesTheDiagonalBlockThatTheCircleMisses() {
        World world = new World();
        Block clicked = world.full(0, 64, 0);
        world.full(1, 64, 0);
        world.full(0, 64, 1);
        world.full(1, 64, 1);
        BlockGeometryHit corner = hit(clicked, BlockFace.UP, 15.5 / 16, 1.0, 15.5 / 16);

        List<PaintStroke.Target> circle = plan(world, clicked, corner, 2);
        List<PaintStroke.Target> square = plan(world, clicked, corner, 2, BrushDefinition.Shape.SQUARE);

        assertEquals(3, circle.size());
        assertEquals(5, paintedPixels(circle, 2));
        assertEquals(4, square.size());
        assertEquals(9, paintedPixels(square, 2, BrushDefinition.Shape.SQUARE));
    }

    // Blocks 0 and 2 of a wall: the line crosses block 1 and paints one pixel per pixel of length
    @Test
    void joinedClickPaintsTheLineFromThePreviousCenter() {
        World world = new World();
        Block first = world.full(0, 64, 0);
        world.full(1, 64, 0);
        Block second = world.full(2, 64, 0);
        world.full(3, 64, 0);
        PaintStroke.PlanePoint previous = PaintStroke.center(
                first, hit(first, BlockFace.SOUTH, 8.5 / 16, 0.5, 1.0), 0, PIXELS);

        List<PaintStroke.Target> stroke = PaintStroke.planLine(second, hit(second, BlockFace.SOUTH, 8.5 / 16, 0.5, 1.0),
                previous, 0, BrushDefinition.Shape.CIRCLE, PIXELS, resolver, world);

        assertEquals("2,64,0", World.key(stroke.get(0).block()));
        assertEquals(Set.of("0,64,0", "1,64,0", "2,64,0"), new HashSet<>(blocks(stroke)));
        assertEquals(32, paintedPixels(stroke, 0));
    }

    @Test
    void stampsAreOnePixelApartForANarrowBrush() {
        PaintStroke.PlanePoint from = new PaintStroke.PlanePoint(BlockFace.SOUTH, 1.0, 0.5 / 16, 0.5);
        PaintStroke.PlanePoint to = new PaintStroke.PlanePoint(BlockFace.SOUTH, 1.0, 4.5 / 16, 0.5);

        List<PaintStroke.PlanePoint> stamps = PaintStroke.between(from, to, 0, PIXELS);

        assertEquals(List.of(1.5 / 16, 2.5 / 16, 3.5 / 16), stamps.stream().map(PaintStroke.PlanePoint::s).toList());
    }

    // A brush 4 pixels wide steps 2 pixels and centers on pixel corners
    @Test
    void stampsOfAWideBrushAreHalfItsWidthApart() {
        PaintStroke.PlanePoint from = new PaintStroke.PlanePoint(BlockFace.UP, 65.0, 0.0, 0.0);
        PaintStroke.PlanePoint to = new PaintStroke.PlanePoint(BlockFace.UP, 65.0, 1.0, 0.0);

        List<PaintStroke.PlanePoint> stamps = PaintStroke.between(from, to, 3, PIXELS);

        assertEquals(7, stamps.size());
        assertTrue(stamps.stream().allMatch(point -> Math.abs(point.s() * PIXELS - Math.rint(point.s() * PIXELS)) < 1.0e-9));
    }

    @Test
    void clicksJoinOnlyOnTheSamePlaneAndNearby() {
        PaintStroke.PlanePoint point = new PaintStroke.PlanePoint(BlockFace.SOUTH, 1.0, 0.5, 0.5);

        assertTrue(PaintStroke.joins(point, new PaintStroke.PlanePoint(BlockFace.SOUTH, 1.0, 3.5, 0.5)));
        assertFalse(PaintStroke.joins(point, new PaintStroke.PlanePoint(BlockFace.SOUTH, 2.0, 0.5, 0.5)));
        assertFalse(PaintStroke.joins(point, new PaintStroke.PlanePoint(BlockFace.NORTH, 1.0, 0.5, 0.5)));
        assertFalse(PaintStroke.joins(point, new PaintStroke.PlanePoint(BlockFace.SOUTH, 1.0, 5.0, 0.5)));
    }

    @Test
    void occludingBlockInFrontOfTheNeighborStopsTheStroke() {
        World world = new World();
        Block clicked = world.full(0, 64, 0);
        world.full(1, 64, 0);
        world.full(1, 64, 1);
        world.occluding.add("1,64,1");

        List<PaintStroke.Target> stroke = plan(world, clicked, hit(clicked, BlockFace.SOUTH, 15.9 / 16, 0.5, 1.0), 4);

        assertEquals(List.of("0,64,0"), blocks(stroke));
    }

    @Test
    void seeThroughBlockInFrontOfTheNeighborKeepsTheStroke() {
        World world = new World();
        Block clicked = world.full(0, 64, 0);
        world.full(1, 64, 0);
        world.full(1, 64, 1);

        List<PaintStroke.Target> stroke = plan(world, clicked, hit(clicked, BlockFace.SOUTH, 15.9 / 16, 0.5, 1.0), 4);

        assertEquals(List.of("0,64,0", "1,64,0"), blocks(stroke));
    }

    // A cactus is 1/16 in from the edge of the cell, so its side lies in another plane
    @Test
    void recessedNeighborIsNotInThePlane() {
        World world = new World();
        Block clicked = world.full(0, 64, 0);
        BoundingBox cactus = box(1.0 / 16, 0, 1.0 / 16, 15.0 / 16, 15.0 / 16, 15.0 / 16);
        world.put(1, 64, 0, List.of(cactus), box(1.0 / 16, 0, 1.0 / 16, 15.0 / 16, 1, 15.0 / 16));

        List<PaintStroke.Target> stroke = plan(world, clicked, hit(clicked, BlockFace.SOUTH, 15.9 / 16, 0.5, 1.0), 4);

        assertEquals(List.of("0,64,0"), blocks(stroke));
    }

    @Test
    void neighborThePlayerMayNotChangeIsSkipped() {
        World world = new World();
        Block clicked = world.full(0, 64, 0);
        world.full(1, 64, 0);
        world.denied.add("1,64,0");

        List<PaintStroke.Target> stroke = plan(world, clicked, hit(clicked, BlockFace.SOUTH, 15.9 / 16, 0.5, 1.0), 4);

        assertEquals(List.of("0,64,0"), blocks(stroke));
    }

    @Test
    void neighborInAnUnloadedChunkIsSkipped() {
        World world = new World();
        Block clicked = world.full(0, 64, 0);
        world.unloaded.add("1,64,0");

        List<PaintStroke.Target> stroke = plan(world, clicked, hit(clicked, BlockFace.SOUTH, 15.9 / 16, 0.5, 1.0), 4);

        assertEquals(List.of("0,64,0"), blocks(stroke));
    }

    // The side of the bottom slab and the side of the step lie in one plane x = 1
    @Test
    void coplanarPartOfTheSameBlockIsIncluded() {
        World world = new World();
        BoundingBox slab = box(0, 0, 0, 1, 0.5, 1);
        BoundingBox step = box(0, 0.5, 0.5, 1, 1, 1);
        Block stairs = world.put(0, 64, 0, List.of(slab, step), FULL);

        List<PaintStroke.Target> stroke = plan(world, stairs, hit(stairs, BlockFace.EAST, 1.0, 0.49, 0.6), 4);

        assertEquals(2, stroke.size());
        assertEquals(slab, stroke.get(0).surface().bounds());
        assertEquals(step, stroke.get(1).surface().bounds());
        assertEquals(8.5, stroke.get(1).center().y(), 1.0e-9);
        assertTrue(paintedPixels(stroke.subList(1, 2), 4) > 0);
        assertEquals(List.of(), world.permissionAsked);
    }
}
