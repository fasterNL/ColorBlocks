package com.fasterNL.colorblocks;

import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public final class BlockGeometryResolver {

    private static final double SURFACE_EPSILON = 1.0e-4;
    private static final double MIN_BOX_SIZE = 1.0e-9;
    private static final long PART_ID_QUANTIZATION = 4096L;

    /** The part id comes from quantized bounds, so it survives a different order of the same boxes */
    public Optional<BlockGeometryHit> resolve(
            Block block,
            BlockFace face,
            Vector worldPoint
    ) {
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(face, "face");
        Objects.requireNonNull(worldPoint, "worldPoint");
        requireCardinalFace(face);
        requireFinite(worldPoint);

        Vector localPoint = worldPoint.clone().subtract(new Vector(
                block.getX(),
                block.getY(),
                block.getZ()
        ));

        List<Candidate> candidates = new ArrayList<>();
        for (BoundingBox bounds : paintableBoxes(block)) {
            candidate(bounds, face, localPoint).ifPresent(candidates::add);
        }
        return candidates.stream()
                .min(Comparator
                        .comparingDouble(Candidate::normalDistance)
                        .thenComparing(Candidate::partId))
                .map(candidate -> toHit(candidate, face, localPoint));
    }

    /** A painted face whose part is missing here no longer matches the block */
    public Set<String> partIds(Block block) {
        Set<String> ids = new LinkedHashSet<>();
        for (Part part : parts(block)) {
            ids.add(part.partId());
        }
        return ids;
    }

    /** Bounds are block-local */
    List<Part> parts(Block block) {
        Objects.requireNonNull(block, "block");
        List<Part> parts = new ArrayList<>();
        for (BoundingBox bounds : paintableBoxes(block)) {
            parts.add(new Part(stablePartId(bounds), bounds));
        }
        return parts;
    }

    // One rule for the click and the shape check, or fresh paint would lose its part
    //
    // A single collision box below the top of the outline means a block things sink into (soul sand, mud, snow, honey,
    // cactus). Its model matches the outline, and by collision the top rows of the sides would stay bare
    //
    // Bamboo is not one: its outline is wider than the stem, but just as high
    private List<BoundingBox> paintableBoxes(Block block) {
        BoundingBox outline = localOutline(block);
        List<BoundingBox> collision = clippedCollisionBoxes(block, outline);
        if (collision.isEmpty()) {
            return outline == null ? List.of() : List.of(outline);
        }
        if (outline != null
                && collision.size() == 1
                && collision.get(0).getMaxY() < outline.getMaxY() - SURFACE_EPSILON) {
            return List.of(outline);
        }
        return collision;
    }

    private BoundingBox localOutline(Block block) {
        BoundingBox worldBounds = block.getBoundingBox();
        BoundingBox local = new BoundingBox(
                worldBounds.getMinX() - block.getX(),
                worldBounds.getMinY() - block.getY(),
                worldBounds.getMinZ() - block.getZ(),
                worldBounds.getMaxX() - block.getX(),
                worldBounds.getMaxY() - block.getY(),
                worldBounds.getMaxZ() - block.getZ()
        );
        return isUsable(local) ? local : null;
    }

    private List<BoundingBox> clippedCollisionBoxes(Block block, BoundingBox outline) {
        Collection<BoundingBox> collisionBoxes = block
                .getCollisionShape()
                .getBoundingBoxes();

        List<BoundingBox> validBoxes = new ArrayList<>(collisionBoxes.size());
        for (BoundingBox bounds : collisionBoxes) {
            BoundingBox copy = Objects.requireNonNull(bounds, "collision bounds").clone();
            // The collision of fences, walls and gates is half a block higher than the model
            if (outline != null) {
                if (!copy.overlaps(outline)) {
                    continue;
                }
                copy.intersection(outline);
            }
            if (isUsable(copy)) {
                validBoxes.add(copy);
            }
        }
        return validBoxes;
    }

    private Optional<Candidate> candidate(
            BoundingBox bounds,
            BlockFace face,
            Vector point
    ) {
        if (!insideTangentialExtents(bounds, face, point, SURFACE_EPSILON)) {
            return Optional.empty();
        }

        // The click may come from the outline while collision boxes are painted, so the nearest plane along the normal
        // wins
        double normalDistance = Math.abs(normalCoordinate(point, face)
                - facePlane(bounds, face));

        return Optional.of(new Candidate(
                bounds,
                stablePartId(bounds),
                normalDistance
        ));
    }

    private BlockGeometryHit toHit(
            Candidate candidate,
            BlockFace face,
            Vector point
    ) {
        BoundingBox bounds = candidate.bounds();
        double x = normalize(point.getX(), bounds.getMinX(), bounds.getMaxX());
        double y = normalize(point.getY(), bounds.getMinY(), bounds.getMaxY());
        double z = normalize(point.getZ(), bounds.getMinZ(), bounds.getMaxZ());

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
            default -> throw new IllegalArgumentException("Unsupported block face: " + face);
        }

        return new BlockGeometryHit(
                candidate.partId(),
                bounds,
                face,
                clampUnit(u),
                clampUnit(v)
        );
    }

    private boolean insideTangentialExtents(
            BoundingBox bounds,
            BlockFace face,
            Vector point,
            double epsilon
    ) {
        return switch (face) {
            case NORTH, SOUTH -> inside(point.getX(), bounds.getMinX(), bounds.getMaxX(), epsilon)
                    && inside(point.getY(), bounds.getMinY(), bounds.getMaxY(), epsilon);
            case EAST, WEST -> inside(point.getZ(), bounds.getMinZ(), bounds.getMaxZ(), epsilon)
                    && inside(point.getY(), bounds.getMinY(), bounds.getMaxY(), epsilon);
            case UP, DOWN -> inside(point.getX(), bounds.getMinX(), bounds.getMaxX(), epsilon)
                    && inside(point.getZ(), bounds.getMinZ(), bounds.getMaxZ(), epsilon);
            default -> throw new IllegalArgumentException("Unsupported block face: " + face);
        };
    }

    private double facePlane(BoundingBox bounds, BlockFace face) {
        return switch (face) {
            case WEST -> bounds.getMinX();
            case EAST -> bounds.getMaxX();
            case DOWN -> bounds.getMinY();
            case UP -> bounds.getMaxY();
            case NORTH -> bounds.getMinZ();
            case SOUTH -> bounds.getMaxZ();
            default -> throw new IllegalArgumentException("Unsupported block face: " + face);
        };
    }

    private double normalCoordinate(Vector point, BlockFace face) {
        return switch (face) {
            case EAST, WEST -> point.getX();
            case UP, DOWN -> point.getY();
            case NORTH, SOUTH -> point.getZ();
            default -> throw new IllegalArgumentException("Unsupported block face: " + face);
        };
    }

    private String stablePartId(BoundingBox bounds) {
        return "q" + PART_ID_QUANTIZATION + ':'
                + quantize(bounds.getMinX()) + ','
                + quantize(bounds.getMinY()) + ','
                + quantize(bounds.getMinZ()) + ','
                + quantize(bounds.getMaxX()) + ','
                + quantize(bounds.getMaxY()) + ','
                + quantize(bounds.getMaxZ());
    }

    private long quantize(double coordinate) {
        return Math.round(coordinate * PART_ID_QUANTIZATION);
    }

    private boolean isUsable(BoundingBox bounds) {
        return finite(bounds.getMinX())
                && finite(bounds.getMinY())
                && finite(bounds.getMinZ())
                && finite(bounds.getMaxX())
                && finite(bounds.getMaxY())
                && finite(bounds.getMaxZ())
                && bounds.getWidthX() > MIN_BOX_SIZE
                && bounds.getHeight() > MIN_BOX_SIZE
                && bounds.getWidthZ() > MIN_BOX_SIZE;
    }

    private double normalize(double value, double minimum, double maximum) {
        return clampUnit((value - minimum) / (maximum - minimum));
    }

    private double clampUnit(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    private boolean inside(double value, double minimum, double maximum, double epsilon) {
        return value >= minimum - epsilon && value <= maximum + epsilon;
    }

    private void requireCardinalFace(BlockFace face) {
        switch (face) {
            case NORTH, SOUTH, EAST, WEST, UP, DOWN -> {
                return;
            }
            default -> throw new IllegalArgumentException("Face must be cardinal: " + face);
        }
    }

    private void requireFinite(Vector point) {
        if (!finite(point.getX()) || !finite(point.getY()) || !finite(point.getZ())) {
            throw new IllegalArgumentException("Interaction point must be finite");
        }
    }

    private boolean finite(double value) {
        return Double.isFinite(value);
    }

    record Part(String partId, BoundingBox bounds) {

        Part {
            partId = Objects.requireNonNull(partId, "partId");
            bounds = Objects.requireNonNull(bounds, "bounds").clone();
        }

        @Override
        public BoundingBox bounds() {
            return bounds.clone();
        }
    }

    private record Candidate(
            BoundingBox bounds,
            String partId,
            double normalDistance
    ) {
    }
}
