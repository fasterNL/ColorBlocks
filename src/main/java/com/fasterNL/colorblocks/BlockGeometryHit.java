package com.fasterNL.colorblocks;

import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;

import java.util.Objects;

/**
 * A click on one face of one part of a block. bounds() are block-local; u and v run from 0 to 1
 * across that face, not across the whole block
 */
public record BlockGeometryHit(
        String partId,
        BoundingBox bounds,
        BlockFace face,
        double u,
        double v
) {

    public BlockGeometryHit {
        partId = Objects.requireNonNull(partId, "partId");
        bounds = Objects.requireNonNull(bounds, "bounds").clone();
        face = Objects.requireNonNull(face, "face");

        if (!Double.isFinite(u) || u < 0.0 || u > 1.0) {
            throw new IllegalArgumentException("u must be finite and between 0 and 1");
        }
        if (!Double.isFinite(v) || v < 0.0 || v > 1.0) {
            throw new IllegalArgumentException("v must be finite and between 0 and 1");
        }
    }

    /** A copy: Bukkit bounding boxes are mutable */
    @Override
    public BoundingBox bounds() {
        return bounds.clone();
    }
}
