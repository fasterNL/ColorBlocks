package com.fasterNL.colorblocks;

import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * The clicked face and the faces in the same plane next to it, on neighboring blocks and on other parts of the clicked
 * block
 */
final class PaintStroke {

    private static final double PLANE_EPSILON = 1.0e-4;
    /** Clicks farther apart are separate strokes even within the join time */
    static final double MAX_JOIN_BLOCKS = 4.0;

    /** The game supplies it, tests replace it */
    interface Surroundings {

        /** null when the chunk is not loaded */
        Block blockAt(int x, int y, int z);

        boolean hidesFace(Block front);

        boolean mayPaint(Block block);
    }

    /** center is in the pixel units of this face */
    record Target(Block block, BlockGeometryHit surface, PaintSurfaceState.PixelPoint center) {

        Target {
            block = Objects.requireNonNull(block, "block");
            surface = Objects.requireNonNull(surface, "surface");
            center = Objects.requireNonNull(center, "center");
        }
    }

    /** s and t as in SurfacePlane.faceFrame, depth along the normal, all in blocks */
    record PlanePoint(BlockFace face, double depth, double s, double t) {

        PlanePoint {
            face = Objects.requireNonNull(face, "face");
            if (!Double.isFinite(depth) || !Double.isFinite(s) || !Double.isFinite(t)) {
                throw new IllegalArgumentException("Plane point must be finite");
            }
        }
    }

    private PaintStroke() {
    }

    // A circle at a seam of blocks looks the same as on one large face, but does not wrap around a corner
    //
    // The clicked face is always first
    static List<Target> plan(
            Block clicked,
            BlockGeometryHit hit,
            int radius,
            BrushDefinition.Shape shape,
            int pixelsPerBlock,
            BlockGeometryResolver resolver,
            Surroundings surroundings
    ) {
        List<Target> targets = new ArrayList<>();
        targets.add(new Target(clicked, hit, clickedCenter(hit, radius, pixelsPerBlock)));
        collect(
                clicked,
                hit.partId(),
                center(clicked, hit, radius, pixelsPerBlock),
                clicked,
                radius,
                shape,
                pixelsPerBlock,
                resolver::parts,
                surroundings,
                targets
        );
        return targets;
    }

    // The previous center itself is not painted again
    static List<Target> planLine(
            Block clicked,
            BlockGeometryHit hit,
            PlanePoint previous,
            int radius,
            BrushDefinition.Shape shape,
            int pixelsPerBlock,
            BlockGeometryResolver resolver,
            Surroundings surroundings
    ) {
        // Neighboring stamps look at the same blocks
        Surroundings cached = new CachedSurroundings(surroundings);
        Map<Long, List<BlockGeometryResolver.Part>> parts = new HashMap<>();
        Function<Block, List<BlockGeometryResolver.Part>> partsOf =
                block -> parts.computeIfAbsent(key(block), ignored -> resolver.parts(block));

        List<Target> targets = new ArrayList<>();
        targets.add(new Target(clicked, hit, clickedCenter(hit, radius, pixelsPerBlock)));
        PlanePoint current = center(clicked, hit, radius, pixelsPerBlock);
        collect(clicked, hit.partId(), current, clicked, radius, shape, pixelsPerBlock, partsOf, cached, targets);
        for (PlanePoint point : between(previous, current, radius, pixelsPerBlock)) {
            Vector3f right = SurfacePlane.right(point.face());
            Vector3f up = SurfacePlane.up(point.face());
            Vector3f normal = SurfacePlane.normal(point.face());
            // A step against the normal enters the block behind the plane
            double depth = point.depth() - PLANE_EPSILON;
            Block anchor = cached.blockAt(
                    (int) Math.floor(right.x * point.s() - up.x * point.t() + normal.x * depth),
                    (int) Math.floor(right.y * point.s() - up.y * point.t() + normal.y * depth),
                    (int) Math.floor(right.z * point.s() - up.z * point.t() + normal.z * depth)
            );
            if (anchor != null) {
                collect(anchor, null, point, clicked, radius, shape, pixelsPerBlock, partsOf, cached, targets);
            }
        }
        return targets;
    }

    static PlanePoint center(Block clicked, BlockGeometryHit hit, int radius, int pixelsPerBlock) {
        BlockFace face = hit.face();
        BoundingBox bounds = hit.bounds();
        int width = PaintSurfaceState.gridWidth(bounds, face, pixelsPerBlock);
        int height = PaintSurfaceState.gridHeight(bounds, face, pixelsPerBlock);
        PaintSurfaceState.PixelPoint center = clickedCenter(hit, radius, pixelsPerBlock);
        SurfacePlane.FaceFrame frame = SurfacePlane.faceFrame(clicked, bounds, face);
        return new PlanePoint(
                face,
                frame.depth(),
                frame.originS() + center.x() * frame.width() / width,
                frame.originT() + center.y() * frame.height() / height
        );
    }

    static boolean joins(PlanePoint previous, PlanePoint next) {
        return previous.face() == next.face()
                && Math.abs(previous.depth() - next.depth()) <= PLANE_EPSILON
                && Math.hypot(next.s() - previous.s(), next.t() - previous.t()) <= MAX_JOIN_BLOCKS;
    }

    // Without the two centers themselves. Stamps are at most half the brush width apart, so the line has no gaps
    static List<PlanePoint> between(PlanePoint from, PlanePoint to, int radius, int pixelsPerBlock) {
        double deltaS = (to.s() - from.s()) * pixelsPerBlock;
        double deltaT = (to.t() - from.t()) * pixelsPerBlock;
        double length = Math.hypot(deltaS, deltaT);
        int step = Math.max(1, (radius + 1) / 2);
        int stamps = (int) Math.ceil(length / step - 1.0e-9);
        List<PlanePoint> points = new ArrayList<>();
        PlanePoint last = from;
        for (int index = 1; index < stamps; index++) {
            double amount = (double) index / stamps;
            PlanePoint point = new PlanePoint(
                    to.face(),
                    to.depth(),
                    snap(from.s() + (to.s() - from.s()) * amount, radius, pixelsPerBlock),
                    snap(from.t() + (to.t() - from.t()) * amount, radius, pixelsPerBlock)
            );
            if (!samePlace(point, last) && !samePlace(point, to)) {
                points.add(point);
                last = point;
            }
        }
        return points;
    }

    // An odd width centers on a pixel, an even one on a pixel corner, as PaintSurfaceState.brushCenter does
    private static double snap(double coordinate, int radius, int pixelsPerBlock) {
        double pixels = coordinate * pixelsPerBlock;
        double snapped = (radius + 1) % 2 == 1 ? Math.floor(pixels) + 0.5 : Math.round(pixels);
        return snapped / pixelsPerBlock;
    }

    private static boolean samePlace(PlanePoint first, PlanePoint second) {
        return Math.abs(first.s() - second.s()) <= PLANE_EPSILON
                && Math.abs(first.t() - second.t()) <= PLANE_EPSILON;
    }

    private static PaintSurfaceState.PixelPoint clickedCenter(BlockGeometryHit hit, int radius, int pixelsPerBlock) {
        int width = PaintSurfaceState.gridWidth(hit.bounds(), hit.face(), pixelsPerBlock);
        int height = PaintSurfaceState.gridHeight(hit.bounds(), hit.face(), pixelsPerBlock);
        return PaintSurfaceState.brushCenter(hit.u() * width, hit.v() * height, width, height, radius);
    }

    // The clicked block needs no permission check, and the caller has already added skipPart
    private static void collect(
            Block anchor,
            String skipPart,
            PlanePoint point,
            Block clicked,
            int radius,
            BrushDefinition.Shape shape,
            int pixelsPerBlock,
            Function<Block, List<BlockGeometryResolver.Part>> partsOf,
            Surroundings surroundings,
            List<Target> targets
    ) {
        BlockFace face = point.face();
        int reach = (int) Math.ceil(
                (PaintSurfaceState.brushLimit(radius) + 1.0) / pixelsPerBlock
        );
        BlockFace[] axes = planeAxes(face);

        for (int first = -reach; first <= reach; first++) {
            for (int second = -reach; second <= reach; second++) {
                int x = anchor.getX() + first * axes[0].getModX() + second * axes[1].getModX();
                int y = anchor.getY() + first * axes[0].getModY() + second * axes[1].getModY();
                int z = anchor.getZ() + first * axes[0].getModZ() + second * axes[1].getModZ();
                boolean clickedBlock = x == clicked.getX() && y == clicked.getY() && z == clicked.getZ();
                Block block = clickedBlock ? clicked : surroundings.blockAt(x, y, z);
                if (block == null) {
                    continue;
                }

                Boolean allowed = clickedBlock ? Boolean.TRUE : null;
                for (BlockGeometryResolver.Part part : partsOf.apply(block)) {
                    if (clickedBlock && part.partId().equals(skipPart)) {
                        continue;
                    }
                    BoundingBox bounds = part.bounds();
                    SurfacePlane.FaceFrame frame = SurfacePlane.faceFrame(block, bounds, face);
                    if (Math.abs(frame.depth() - point.depth()) > PLANE_EPSILON) {
                        continue;
                    }
                    int partWidth = PaintSurfaceState.gridWidth(bounds, face, pixelsPerBlock);
                    int partHeight = PaintSurfaceState.gridHeight(bounds, face, pixelsPerBlock);
                    PaintSurfaceState.PixelPoint partCenter = new PaintSurfaceState.PixelPoint(
                            (point.s() - frame.originS()) * partWidth / frame.width(),
                            (point.t() - frame.originT()) * partHeight / frame.height()
                    );
                    if (!PaintSurfaceState.brushTouches(partWidth, partHeight, partCenter, radius, shape)
                            || hiddenFromFront(block, bounds, face, surroundings)) {
                        continue;
                    }
                    if (allowed == null) {
                        allowed = surroundings.mayPaint(block);
                    }
                    if (!allowed) {
                        break;
                    }
                    targets.add(new Target(block, new BlockGeometryHit(
                            part.partId(),
                            bounds,
                            face,
                            unit(partCenter.x() / partWidth),
                            unit(partCenter.y() / partHeight)
                    ), partCenter));
                }
            }
        }
    }

    // A face on the wall of the cell looks into the neighboring cell. A face inside it (the top of a bottom slab, the
    // step of stairs) looks into the same block, and neighbors do not cover it
    private static boolean hiddenFromFront(
            Block block,
            BoundingBox bounds,
            BlockFace face,
            Surroundings surroundings
    ) {
        if (!onCellWall(bounds, face)) {
            return false;
        }
        Block front = surroundings.blockAt(
                block.getX() + face.getModX(),
                block.getY() + face.getModY(),
                block.getZ() + face.getModZ()
        );
        return front == null || surroundings.hidesFace(front);
    }

    static boolean onCellWall(BoundingBox bounds, BlockFace face) {
        double offset = switch (face) {
            case EAST -> bounds.getMaxX() - 1.0;
            case WEST -> bounds.getMinX();
            case UP -> bounds.getMaxY() - 1.0;
            case DOWN -> bounds.getMinY();
            case SOUTH -> bounds.getMaxZ() - 1.0;
            case NORTH -> bounds.getMinZ();
            default -> throw new IllegalArgumentException("Unsupported face: " + face);
        };
        return Math.abs(offset) <= PLANE_EPSILON;
    }

    private static BlockFace[] planeAxes(BlockFace face) {
        return switch (face) {
            case NORTH, SOUTH -> new BlockFace[]{BlockFace.EAST, BlockFace.UP};
            case EAST, WEST -> new BlockFace[]{BlockFace.SOUTH, BlockFace.UP};
            case UP, DOWN -> new BlockFace[]{BlockFace.EAST, BlockFace.SOUTH};
            default -> throw new IllegalArgumentException("Unsupported face: " + face);
        };
    }

    private static double unit(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    // By position: test blocks have no equals
    private static long key(Block block) {
        return key(block.getX(), block.getY(), block.getZ());
    }

    private static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | ((long) y & 0xFFFL);
    }

    private static final class CachedSurroundings implements Surroundings {

        private final Surroundings world;
        private final Map<Long, Block> blocks = new HashMap<>();
        private final Map<Long, Boolean> hides = new HashMap<>();
        private final Map<Long, Boolean> allowed = new HashMap<>();

        private CachedSurroundings(Surroundings world) {
            this.world = world;
        }

        @Override
        public Block blockAt(int x, int y, int z) {
            long key = key(x, y, z);
            if (blocks.containsKey(key)) {
                return blocks.get(key);
            }
            Block block = world.blockAt(x, y, z);
            blocks.put(key, block);
            return block;
        }

        @Override
        public boolean hidesFace(Block front) {
            return hides.computeIfAbsent(key(front), ignored -> world.hidesFace(front));
        }

        @Override
        public boolean mayPaint(Block block) {
            return allowed.computeIfAbsent(key(block), ignored -> world.mayPaint(block));
        }
    }
}
