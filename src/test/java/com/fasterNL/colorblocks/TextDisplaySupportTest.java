package com.fasterNL.colorblocks;

import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.fasterNL.colorblocks.TestBlocks.block;
import static com.fasterNL.colorblocks.TestBlocks.box;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TextDisplaySupportTest {

    private static final BoundingBox FULL = box(0, 0, 0, 1, 1, 1);
    private static final Block CUBE = block(0, 64, 0, List.of(FULL), FULL);

    private static SurfacePlane plane(BlockFace face, double x, double y, double z,
                                      double minU, double minV, double maxU, double maxV) {
        BlockGeometryHit hit = new BlockGeometryResolver()
                .resolve(CUBE, face, new Vector(x, 64 + y, z))
                .orElseThrow();
        PaintSurfaceState state = PaintSurfaceState.empty(hit, 16, ColorType.DEFAULT);
        return SurfacePlane.region(CUBE, state, minU, minV, maxU, maxV, 0.0001);
    }

    @Test
    void verticalCanvasKeepsItsOwnSize() {
        TextDisplaySupport.CullingSize size = TextDisplaySupport.cullingSize(
                plane(BlockFace.NORTH, 0.5, 0.5, 0.0, 0.0, 0.0, 1.0, 0.5));

        assertEquals(1.0f, size.width());
        assertEquals(0.5f, size.height());
    }

    @Test
    void topCanvasWidensToCoverItsLength() {
        TextDisplaySupport.CullingSize size = TextDisplaySupport.cullingSize(
                plane(BlockFace.UP, 0.5, 1.0, 0.5, 0.0, 0.0, 0.25, 1.0));

        assertEquals(2.0f, size.width());
        assertEquals(0.01f, size.height());
    }

    @Test
    void bottomCanvasWidensToCoverItsLength() {
        TextDisplaySupport.CullingSize size = TextDisplaySupport.cullingSize(
                plane(BlockFace.DOWN, 0.5, 0.0, 0.5, 0.0, 0.0, 1.0, 0.5));

        assertEquals(1.0f, size.width());
        assertEquals(0.01f, size.height());
    }
}
