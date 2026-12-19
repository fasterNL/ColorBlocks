package com.fasterNL.colorblocks;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TreePaintTest {

    private static final int PIXELS = 16;
    // A World proxy would need the server to load its method types; the paint code reads no world here
    private static final World WORLD = null;

    private final BlockGeometryResolver resolver = new BlockGeometryResolver();

    private static Block cell(int x, int y, int z, Material material) {
        return TreeCellBlock.of(UUID.randomUUID(), WORLD, x, y, z, material, new Location(WORLD, 40.5, 70.5, 3.5));
    }

    @Test
    void logAndLeavesArePaintedAsAWholeCell() {
        assertEquals(1, resolver.parts(cell(0, 64, 0, Material.OAK_LOG)).size());
        assertEquals(1, resolver.parts(cell(0, 64, 0, Material.OAK_LEAVES)).size());
        assertEquals(resolver.parts(cell(0, 64, 0, Material.OAK_LOG)).get(0).partId(),
                resolver.parts(cell(5, 70, 5, Material.BIRCH_LOG)).get(0).partId());
    }

    // Their shape comes from a world block, and a fallen tree has none
    @Test
    void vinesCocoaAndAirHaveNothingToPaint() {
        assertTrue(resolver.parts(cell(0, 64, 0, Material.VINE)).isEmpty());
        assertTrue(resolver.parts(cell(0, 64, 0, Material.COCOA)).isEmpty());
        assertTrue(resolver.parts(TreeCellBlock.air(WORLD, 0, 64, 0)).isEmpty());
    }

    @Test
    void aClickOnATreeBlockHitsItsCellFace() {
        Block log = cell(2, 64, -3, Material.OAK_LOG);

        BlockGeometryHit hit = resolver.resolve(log, BlockFace.SOUTH, new Vector(2.25, 64.75, -2.0)).orElseThrow();

        assertEquals(BlockFace.SOUTH, hit.face());
        assertEquals(0.25, hit.u(), 1.0e-9);
        assertEquals(0.25, hit.v(), 1.0e-9);
    }

    @Test
    void onlyTreeCellsAreRecognized() {
        Block log = cell(0, 64, 0, Material.OAK_LOG);

        assertSame(TreeCellBlock.class, TreeCellBlock.from(log).getClass());
        assertNull(TreeCellBlock.from(TestBlocks.block(0, 64, 0, List.of(), TestBlocks.box(0, 0, 0, 0, 0, 0))));
        assertNull(TreeCellBlock.from(null));
        assertNull(TreeCellBlock.from(TreeCellBlock.air(WORLD, 0, 64, 0)).id());
        assertEquals(new Location(WORLD, 40.5, 70.5, 3.5), TreeCellBlock.from(log).center());
    }

    @Test
    void cellsOfOneBlockAreEqualAndOfAnotherBlockAreNot() {
        UUID id = UUID.randomUUID();
        Location center = new Location(WORLD, 0.5, 64.5, 0.5);
        Block first = TreeCellBlock.of(id, WORLD, 0, 64, 0, Material.OAK_LOG, center);
        Block second = TreeCellBlock.of(id, WORLD, 0, 64, 0, Material.OAK_LOG, center);

        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(first, cell(0, 64, 0, Material.OAK_LOG));
    }

    // By the cells in the standing pose, a cell the tree does not fill stops it like air
    @Test
    void strokeCrossesToTheNextTreeBlockByItsCell() {
        Map<String, Block> tree = new HashMap<>();
        Block clicked = cell(0, 64, 0, Material.OAK_LOG);
        tree.put("0,64,0", clicked);
        tree.put("1,64,0", cell(1, 64, 0, Material.OAK_LOG));
        PaintStroke.Surroundings cells = new PaintStroke.Surroundings() {
            @Override
            public Block blockAt(int x, int y, int z) {
                Block block = tree.get(x + "," + y + "," + z);
                return block == null ? TreeCellBlock.air(WORLD, x, y, z) : block;
            }

            @Override
            public boolean hidesFace(Block front) {
                return front.getType().isOccluding();
            }

            @Override
            public boolean mayPaint(Block block) {
                return TreeCellBlock.from(block).id() != null;
            }
        };
        BlockGeometryHit hit = resolver.resolve(clicked, BlockFace.SOUTH, new Vector(15.9 / 16, 64.5, 1.0))
                .orElseThrow();

        List<PaintStroke.Target> stroke = PaintStroke.plan(
                clicked, hit, 4, BrushDefinition.Shape.CIRCLE, PIXELS, resolver, cells);

        assertEquals(2, stroke.size());
        assertSame(clicked, stroke.get(0).block());
        assertEquals(1, stroke.get(1).block().getX());
    }

    @Test
    void aFaceCoveredByTheNextLogIsNotPainted() {
        Map<String, Block> tree = new HashMap<>();
        Block clicked = cell(0, 64, 0, Material.OAK_LOG);
        tree.put("0,64,0", clicked);
        tree.put("1,64,0", cell(1, 64, 0, Material.OAK_LOG));
        tree.put("1,64,1", cell(1, 64, 1, Material.OAK_LOG));
        PaintStroke.Surroundings cells = new PaintStroke.Surroundings() {
            @Override
            public Block blockAt(int x, int y, int z) {
                Block block = tree.get(x + "," + y + "," + z);
                return block == null ? TreeCellBlock.air(WORLD, x, y, z) : block;
            }

            @Override
            public boolean hidesFace(Block front) {
                return front.getType().isOccluding();
            }

            @Override
            public boolean mayPaint(Block block) {
                return true;
            }
        };
        BlockGeometryHit hit = resolver.resolve(clicked, BlockFace.SOUTH, new Vector(15.9 / 16, 64.5, 1.0))
                .orElseThrow();

        List<PaintStroke.Target> stroke = PaintStroke.plan(
                clicked, hit, 4, BrushDefinition.Shape.CIRCLE, PIXELS, resolver, cells);

        assertEquals(1, stroke.size());
        assertSame(clicked, stroke.get(0).block());
    }

    // LogPhysics applies R * T(-0.5) * local, in the standing pose R is the identity
    @Test
    void localMatrixKeepsTheDisplayInPlaceInTheStandingPose() {
        Location display = new Location(WORLD, 10.5, 65.02, -4.25);
        Transformation transformation = new Transformation(
                new Vector3f(0.1f, -0.2f, 0.0f),
                new Quaternionf(new AxisAngle4f((float) Math.PI / 2, 0, 1, 0)),
                new Vector3f(0.25f, 0.5f, 1.0f),
                new Quaternionf(new AxisAngle4f((float) Math.PI, 1, 0, 0))
        );
        Matrix4f pose = new Matrix4f()
                .translation(transformation.getTranslation())
                .rotate(transformation.getLeftRotation())
                .scale(transformation.getScale())
                .rotate(transformation.getRightRotation());

        Matrix4f local = TreePaint.local(display, transformation, 10, 64, -5);

        for (Vector3f point : List.of(new Vector3f(), new Vector3f(1, 2, 3), new Vector3f(-4, 0.5f, 7))) {
            Vector3f expected = pose.transformPosition(new Vector3f(point))
                    .add((float) display.getX(), (float) display.getY(), (float) display.getZ());
            Vector3f fromCell = local.transformPosition(new Vector3f(point)).add(10, 64, -5);
            assertEquals(expected.x, fromCell.x, 1.0e-4);
            assertEquals(expected.y, fromCell.y, 1.0e-4);
            assertEquals(expected.z, fromCell.z, 1.0e-4);
        }
        assertFalse(Float.isNaN(local.m00()));
    }
}
