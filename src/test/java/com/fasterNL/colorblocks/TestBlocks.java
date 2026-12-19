package com.fasterNL.colorblocks;

import org.bukkit.block.Block;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.VoxelShape;

import java.lang.reflect.Proxy;
import java.util.List;

/** A block without a server: the resolver needs only coordinates, collision and outline */
final class TestBlocks {

    private TestBlocks() {
    }

    static BoundingBox box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        return new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
    }

    static Block block(int x, int y, int z, List<BoundingBox> collision, BoundingBox outline) {
        ClassLoader loader = TestBlocks.class.getClassLoader();
        VoxelShape shape = (VoxelShape) Proxy.newProxyInstance(
                loader,
                new Class<?>[]{VoxelShape.class},
                (proxy, method, arguments) -> {
                    if (method.getName().equals("getBoundingBoxes")) {
                        return collision;
                    }
                    throw new UnsupportedOperationException(method.getName());
                }
        );
        return (Block) Proxy.newProxyInstance(
                loader,
                new Class<?>[]{Block.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getX" -> x;
                    case "getY" -> y;
                    case "getZ" -> z;
                    case "getWorld" -> null;
                    case "getCollisionShape" -> shape;
                    case "getBoundingBox" -> outline.clone().shift(x, y, z);
                    case "toString" -> "block(" + x + "," + y + "," + z + ")";
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );
    }
}
