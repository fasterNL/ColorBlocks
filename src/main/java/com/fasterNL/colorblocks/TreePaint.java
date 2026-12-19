package com.fasterNL.colorblocks;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Matrix4f;

import java.util.UUID;

/**
 * The rest of the plugin sees only this interface: the classes of LogPhysics load only when it is installed with a
 * matching API
 *
 * A tree block is painted as a TreeCellBlock in its standing pose, its displays are attached to the block and
 * LogPhysics moves them
 */
interface TreePaint {

    /** A tree block, or air where the tree has none */
    interface Cells {
        Block at(int x, int y, int z);
    }

    /**
     * point is in the coordinates of the cell, hitPoint in the world, for effects. cells is null for a chopped world
     * cell: its neighbors are world blocks
     */
    record Target(Block cell, BlockFace face, Vector point, Location hitPoint, Cells cells, double distance) {
    }

    /** null without a paintable tree block in sight or with a world block in front of it */
    Target target(Player player);

    /**
     * The client cannot click a stump, which is only displays, so the ray goes through the cells itself and stops at a
     * solid world block
     */
    Target choppedTarget(Player player);

    /** A chopped cell as its cubes, any other block as it is */
    Block shaped(Block block);

    /** For /cb undo. null when the block is gone or its chunk is not loaded */
    Block cell(UUID blockId);

    /** false when LogPhysics refuses the block, for example one that is gone */
    boolean attach(Block cell, Display display);

    /** The paint code moved an attached display back to the cell, LogPhysics has to pose it again */
    void reattach(Block cell, Display display);

    void stop();

    /**
     * From the minimum corner of the cell. LogPhysics applies R * T(-0.5) * local, R is the rotation of the tree. The
     * display stands with yaw and pitch 0
     */
    static Matrix4f local(Location display, Transformation transformation, int cellX, int cellY, int cellZ) {
        Matrix4f pose = new Matrix4f()
                .translation(transformation.getTranslation())
                .rotate(transformation.getLeftRotation())
                .scale(transformation.getScale())
                .rotate(transformation.getRightRotation());
        return new Matrix4f()
                .translation(
                        (float) (display.getX() - cellX),
                        (float) (display.getY() - cellY),
                        (float) (display.getZ() - cellZ)
                )
                .mul(pose);
    }
}
