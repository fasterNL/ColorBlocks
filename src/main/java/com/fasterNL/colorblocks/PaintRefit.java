package com.fasterNL.colorblocks;

import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/**
 * Carries paint over to a cell whose shape changed, such as a log chopped one stage further: a pixel of a new face
 * takes the pixel of an old face of the same side in the same plane under the same point
 *
 * A fresh cut lies in a new plane and comes out clean. A face that grows back is empty where the cut away piece was
 */
final class PaintRefit {

    private static final double EDGE = 1.0e-6;

    private PaintRefit() {
    }

    /** source is the index of the old face its first pixel came from, so the author carries over */
    record Refitted(PaintSurfaceState state, int source) {
    }

    static List<Refitted> refit(
            List<PaintSurfaceState> old,
            List<BlockGeometryResolver.Part> parts,
            int pixelsPerBlock,
            ColorType colorType
    ) {
        List<Refitted> result = new ArrayList<>();
        for (BlockGeometryResolver.Part part : parts) {
            for (BlockFace face : TreeCellBlock.faces()) {
                Refitted refitted = refit(old, part, face, pixelsPerBlock, colorType);
                if (refitted != null) {
                    result.add(refitted);
                }
            }
        }
        return result;
    }

    private static Refitted refit(
            List<PaintSurfaceState> old,
            BlockGeometryResolver.Part part,
            BlockFace face,
            int pixelsPerBlock,
            ColorType colorType
    ) {
        BoundingBox bounds = part.bounds();
        double plane = TreeCellBlock.plane(bounds, face);
        int width = PaintSurfaceState.gridWidth(bounds, face, pixelsPerBlock);
        int height = PaintSurfaceState.gridHeight(bounds, face, pixelsPerBlock);
        int[] pixels = new int[width * height];
        int source = -1;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                Vector point = SurfacePlane.localPoint(bounds, face, (x + 0.5) / width, (y + 0.5) / height);
                pixels[y * width + x] = PaintSurfaceState.EMPTY;
                for (int index = 0; index < old.size(); index++) {
                    int pixel = pixelAt(old.get(index), face, plane, point);
                    if (pixel != PaintSurfaceState.EMPTY) {
                        pixels[y * width + x] = pixel;
                        source = source < 0 ? index : source;
                        break;
                    }
                }
            }
        }
        return source < 0
                ? null
                : new Refitted(new PaintSurfaceState(part.partId(), bounds, face, width, height, colorType, pixels),
                        source);
    }

    private static int pixelAt(PaintSurfaceState state, BlockFace face, double plane, Vector point) {
        if (state.face() != face || Math.abs(TreeCellBlock.plane(state.bounds(), face) - plane) > TreeCellBlock.PLANE) {
            return PaintSurfaceState.EMPTY;
        }
        BoundingBox bounds = state.bounds();
        double x = unit(point.getX(), bounds.getMinX(), bounds.getMaxX());
        double y = unit(point.getY(), bounds.getMinY(), bounds.getMaxY());
        double z = unit(point.getZ(), bounds.getMinZ(), bounds.getMaxZ());
        double u;
        double v;
        switch (face) {
            case NORTH -> {
                u = 1.0 - x;
                v = 1.0 - y;
            }
            case SOUTH -> {
                u = x;
                v = 1.0 - y;
            }
            case EAST -> {
                u = 1.0 - z;
                v = 1.0 - y;
            }
            case WEST -> {
                u = z;
                v = 1.0 - y;
            }
            case UP -> {
                u = x;
                v = z;
            }
            case DOWN -> {
                u = 1.0 - x;
                v = z;
            }
            default -> {
                return PaintSurfaceState.EMPTY;
            }
        }
        if (u < -EDGE || u > 1.0 + EDGE || v < -EDGE || v > 1.0 + EDGE) {
            return PaintSurfaceState.EMPTY;
        }
        int column = Math.min(state.pixelWidth() - 1, Math.max(0, (int) Math.floor(u * state.pixelWidth())));
        int row = Math.min(state.pixelHeight() - 1, Math.max(0, (int) Math.floor(v * state.pixelHeight())));
        return state.pixel(column, row);
    }

    // A flat face has no extent along its normal, so a coordinate on the wall counts as inside
    private static double unit(double value, double minimum, double maximum) {
        double size = maximum - minimum;
        return size <= EDGE ? 0.5 : (value - minimum) / size;
    }
}
