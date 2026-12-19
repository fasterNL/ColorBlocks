package com.fasterNL.colorblocks;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/** The bottom center, axes and size of a face in the world */
record SurfacePlane(
        Location bottomCenter,
        Vector3f right,
        Vector3f up,
        Vector3f normal,
        double width,
        double height
) {

    static SurfacePlane region(
            Block block,
            PaintSurfaceState state,
            double minU,
            double minV,
            double maxU,
            double maxV,
            double offset
    ) {
        if (minU < 0.0 || minV < 0.0 || maxU > 1.0 || maxV > 1.0
                || minU >= maxU || minV >= maxV) {
            throw new IllegalArgumentException("Invalid normalized surface region");
        }

        BoundingBox bounds = state.bounds();
        BlockFace face = state.face();
        double u = (minU + maxU) * 0.5;
        Vector localBottom = localPoint(bounds, face, u, maxV);
        Vector3f normal = normal(face);
        Location origin = new Location(
                block.getWorld(),
                block.getX() + localBottom.getX() + normal.x * offset,
                block.getY() + localBottom.getY() + normal.y * offset,
                block.getZ() + localBottom.getZ() + normal.z * offset
        );

        return new SurfacePlane(
                origin,
                right(face),
                up(face),
                normal,
                faceWidth(bounds, face) * (maxU - minU),
                faceHeight(bounds, face) * (maxV - minV)
        );
    }

    /**
     * s grows along right and t along -up, originS and originT are the corner at u = 0, v = 0, depth is the plane along
     * the normal
     *
     * Faces of one plane on neighboring blocks share s and t, and a stroke moves between them by these
     */
    static FaceFrame faceFrame(Block block, BoundingBox bounds, BlockFace face) {
        Vector local = localPoint(bounds, face, 0.0, 0.0);
        Vector origin = new Vector(
                block.getX() + local.getX(),
                block.getY() + local.getY(),
                block.getZ() + local.getZ()
        );
        return new FaceFrame(
                dot(right(face), origin),
                -dot(up(face), origin),
                dot(normal(face), origin),
                faceWidth(bounds, face),
                faceHeight(bounds, face)
        );
    }

    record FaceFrame(
            double originS,
            double originT,
            double depth,
            double width,
            double height
    ) {
    }

    // The client lights a display by the cell of its position. The anchor of a picture is on the bottom edge of the
    // face or a little below, often in the ground with light 0
    //
    // So the display stands a little up the face, in the cell in front of it, and its transformation moves the picture
    // back
    private static final double LIGHT_PROBE = 0.01;

    Location lightProbe() {
        return bottomCenter.clone().add(up.x * LIGHT_PROBE, up.y * LIGHT_PROBE, up.z * LIGHT_PROBE);
    }

    static Matrix4f placed(Location probe, Location anchor, Matrix4f transformation) {
        return new Matrix4f()
                .translation(
                        (float) (anchor.getX() - probe.getX()),
                        (float) (anchor.getY() - probe.getY()),
                        (float) (anchor.getZ() - probe.getZ())
                )
                .mul(transformation);
    }

    Matrix4f transformation(double intrinsicWidth, double intrinsicHeight) {
        if (intrinsicWidth <= 0.0 || intrinsicHeight <= 0.0) {
            throw new IllegalArgumentException("Intrinsic text size must be positive");
        }
        float scaleX = (float) (width / intrinsicWidth);
        float scaleY = (float) (height / intrinsicHeight);

        return new Matrix4f()
                .setColumn(0, new Vector4f(
                        right.x * scaleX,
                        right.y * scaleX,
                        right.z * scaleX,
                        0.0f
                ))
                .setColumn(1, new Vector4f(
                        up.x * scaleY,
                        up.y * scaleY,
                        up.z * scaleY,
                        0.0f
                ))
                .setColumn(2, new Vector4f(normal.x, normal.y, normal.z, 0.0f))
                .setColumn(3, new Vector4f(0.0f, 0.0f, 0.0f, 1.0f));
    }

    static Vector localPoint(
            BoundingBox bounds,
            BlockFace face,
            double u,
            double v
    ) {
        double x;
        double y;
        double z;
        switch (face) {
            case SOUTH -> {
                x = lerp(bounds.getMinX(), bounds.getMaxX(), u);
                y = lerp(bounds.getMaxY(), bounds.getMinY(), v);
                z = bounds.getMaxZ();
            }
            case NORTH -> {
                x = lerp(bounds.getMaxX(), bounds.getMinX(), u);
                y = lerp(bounds.getMaxY(), bounds.getMinY(), v);
                z = bounds.getMinZ();
            }
            case EAST -> {
                x = bounds.getMaxX();
                y = lerp(bounds.getMaxY(), bounds.getMinY(), v);
                z = lerp(bounds.getMaxZ(), bounds.getMinZ(), u);
            }
            case WEST -> {
                x = bounds.getMinX();
                y = lerp(bounds.getMaxY(), bounds.getMinY(), v);
                z = lerp(bounds.getMinZ(), bounds.getMaxZ(), u);
            }
            case UP -> {
                x = lerp(bounds.getMinX(), bounds.getMaxX(), u);
                y = bounds.getMaxY();
                z = lerp(bounds.getMinZ(), bounds.getMaxZ(), v);
            }
            case DOWN -> {
                x = lerp(bounds.getMaxX(), bounds.getMinX(), u);
                y = bounds.getMinY();
                z = lerp(bounds.getMinZ(), bounds.getMaxZ(), v);
            }
            default -> throw new IllegalArgumentException("Unsupported face: " + face);
        }
        return new Vector(x, y, z);
    }

    static Vector3f right(BlockFace face) {
        return switch (face) {
            case SOUTH -> new Vector3f(1, 0, 0);
            case NORTH -> new Vector3f(-1, 0, 0);
            case EAST -> new Vector3f(0, 0, -1);
            case WEST -> new Vector3f(0, 0, 1);
            case UP -> new Vector3f(1, 0, 0);
            case DOWN -> new Vector3f(-1, 0, 0);
            default -> throw new IllegalArgumentException("Unsupported face: " + face);
        };
    }

    static Vector3f up(BlockFace face) {
        return switch (face) {
            case NORTH, SOUTH, EAST, WEST -> new Vector3f(0, 1, 0);
            case UP, DOWN -> new Vector3f(0, 0, -1);
            default -> throw new IllegalArgumentException("Unsupported face: " + face);
        };
    }

    static Vector3f normal(BlockFace face) {
        return switch (face) {
            case SOUTH -> new Vector3f(0, 0, 1);
            case NORTH -> new Vector3f(0, 0, -1);
            case EAST -> new Vector3f(1, 0, 0);
            case WEST -> new Vector3f(-1, 0, 0);
            case UP -> new Vector3f(0, 1, 0);
            case DOWN -> new Vector3f(0, -1, 0);
            default -> throw new IllegalArgumentException("Unsupported face: " + face);
        };
    }

    private static double faceWidth(BoundingBox bounds, BlockFace face) {
        return switch (face) {
            case NORTH, SOUTH, UP, DOWN -> bounds.getWidthX();
            case EAST, WEST -> bounds.getWidthZ();
            default -> throw new IllegalArgumentException("Unsupported face: " + face);
        };
    }

    private static double faceHeight(BoundingBox bounds, BlockFace face) {
        return switch (face) {
            case NORTH, SOUTH, EAST, WEST -> bounds.getHeight();
            case UP, DOWN -> bounds.getWidthZ();
            default -> throw new IllegalArgumentException("Unsupported face: " + face);
        };
    }

    private static double dot(Vector3f axis, Vector point) {
        return axis.x * point.getX() + axis.y * point.getY() + axis.z * point.getZ();
    }

    private static double lerp(double start, double end, double amount) {
        return start + (end - start) * amount;
    }
}
