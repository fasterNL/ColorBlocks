package com.fasterNL.colorblocks;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.fasterNL.colorblocks.TestBlocks.box;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SurfacePlaneTest {

    private static final Block BLOCK = TestBlocks.block(10, 64, -3, List.of(box(0, 0, 0, 1, 1, 1)), box(0, 0, 0, 1, 1, 1));

    private static SurfacePlane plane(BlockFace face, double minV, double maxV) {
        BlockGeometryHit hit = new BlockGeometryHit("q", box(0, 0, 0, 1, 1, 1), face, 0.5, 0.5);
        return SurfacePlane.region(BLOCK, PaintSurfaceState.empty(hit, 16, ColorType.DEFAULT), 0.0, minV, 1.0, maxV,
                0.0001);
    }

    private static List<Integer> cell(Location location) {
        return List.of(location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    // The client lights a display by the cell of its position
    @Test
    void lightProbeOfEveryFaceIsInTheCellInFront() {
        for (BlockFace face : List.of(BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST,
                BlockFace.UP, BlockFace.DOWN)) {
            List<Integer> front = List.of(BLOCK.getX() + face.getModX(), BLOCK.getY() + face.getModY(),
                    BLOCK.getZ() + face.getModZ());
            assertEquals(front, cell(plane(face, 0.0, 1.0).lightProbe()), face.name());
            assertEquals(front, cell(plane(face, 15.0 / 16, 1.0).lightProbe()), face + " bottom row");
        }
    }

    @Test
    void placedMatrixDrawsThePictureAtTheAnchor() {
        Location anchor = new Location(null, 10.5, 63.99, -1.9999);
        Location probe = new Location(null, 10.5, 64.01, -1.9999);
        Matrix4f transformation = new Matrix4f().scale(0.25f, 0.5f, 1.0f).rotateY(0.3f);

        Matrix4f placed = SurfacePlane.placed(probe, anchor, transformation);

        Vector3f point = new Vector3f(1, 2, 3);
        Vector3f expected = transformation.transformPosition(new Vector3f(point))
                .add((float) anchor.getX(), (float) anchor.getY(), (float) anchor.getZ());
        Vector3f actual = placed.transformPosition(new Vector3f(point))
                .add((float) probe.getX(), (float) probe.getY(), (float) probe.getZ());
        assertEquals(expected.x, actual.x, 1.0e-4);
        assertEquals(expected.y, actual.y, 1.0e-4);
        assertEquals(expected.z, actual.z, 1.0e-4);
    }
}
