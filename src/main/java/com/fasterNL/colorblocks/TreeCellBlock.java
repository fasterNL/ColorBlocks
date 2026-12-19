package com.fasterNL.colorblocks;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.bukkit.util.VoxelShape;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A LogPhysics block for the paint code, which measures everything by the shape of a Block
 *
 * A block of a fallen tree is in the cell where it stood and has the id of the tree block. A log chopped in stages or a
 * stump stays a world cell without an id, shaped by its cubes. A cell without a tree block is air
 *
 * Any face of a cube takes paint, a fresh cut too. Vines and cocoa take none: their shape comes from a world block, and
 * a tree has none
 */
final class TreeCellBlock implements InvocationHandler {

    private static final ClassLoader LOADER = TreeCellBlock.class.getClassLoader();
    private static final BoundingBox WHOLE = new BoundingBox(0, 0, 0, 1, 1, 1);
    // Cubes of a stage reach up to 16.015 of 16: the top of a chopped log lies at 1.0009, of a whole one at 1
    static final double PLANE = 0.002;
    private static final BlockFace[] FACES = {
            BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.UP, BlockFace.DOWN
    };

    private final UUID id;
    private final World world;
    private final int x;
    private final int y;
    private final int z;
    private final Material material;
    private final Location center;
    private final List<BoundingBox> cubes;

    private TreeCellBlock(UUID id, World world, int x, int y, int z, Material material, Location center,
                          List<BoundingBox> cubes) {
        this.id = id;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.material = Objects.requireNonNull(material, "material");
        this.center = center;
        List<BoundingBox> copies = new ArrayList<>(cubes.size());
        cubes.forEach(cube -> copies.add(cube.clone()));
        this.cubes = List.copyOf(copies);
    }

    /** center is where the block is now, the middle of its display */
    static Block of(UUID id, World world, int x, int y, int z, Material material, Location center) {
        return of(id, world, x, y, z, material, center, List.of(WHOLE));
    }

    /** For a part of a block, such as the rest of a chopped log */
    static Block of(UUID id, World world, int x, int y, int z, Material material, Location center,
                    List<BoundingBox> cubes) {
        return proxy(new TreeCellBlock(Objects.requireNonNull(id, "id"), world, x, y, z, material,
                Objects.requireNonNull(center, "center"), paintable(material) ? cubes : List.of()));
    }

    /** A chopped log or a stump, in its world cell */
    static Block chopped(World world, int x, int y, int z, Material material, List<BoundingBox> cubes) {
        return proxy(new TreeCellBlock(null, world, x, y, z, material, null, cubes));
    }

    static Block air(World world, int x, int y, int z) {
        return proxy(new TreeCellBlock(null, world, x, y, z, Material.AIR, null, List.of()));
    }

    /** null for a world block */
    static TreeCellBlock from(Block block) {
        if (block != null && Proxy.isProxyClass(block.getClass())
                && Proxy.getInvocationHandler(block) instanceof TreeCellBlock cell) {
            return cell;
        }
        return null;
    }

    /** null for a world block, a chopped cell or air */
    static UUID treeBlock(Block block) {
        TreeCellBlock cell = from(block);
        return cell == null ? null : cell.id;
    }

    // By name: Tag.LEAVES is read through the server
    static boolean paintable(Material material) {
        return material.isOccluding() || material.name().endsWith("_LEAVES");
    }

    UUID id() {
        return id;
    }

    Location center() {
        return center.clone();
    }

    /** Cubes but no tree block */
    boolean chopped() {
        return id == null && !cubes.isEmpty();
    }

    /** In the cell where the block is now */
    Block worldBlock() {
        return id == null ? world.getBlockAt(x, y, z) : center.getBlock();
    }

    record CubeHit(double distance, BlockFace face, Vector point) {
    }

    /**
     * The first face the ray enters, null when it misses. origin and direction count from the minimum corner of the
     * cell
     */
    static CubeHit ray(List<BoundingBox> cubes, Vector origin, Vector direction) {
        CubeHit nearest = null;
        for (BoundingBox cube : cubes) {
            CubeHit hit = enter(cube, origin, direction);
            if (hit != null && (nearest == null || hit.distance() < nearest.distance())) {
                nearest = hit;
            }
        }
        return nearest;
    }

    private static CubeHit enter(BoundingBox cube, Vector origin, Vector direction) {
        double[] start = {origin.getX(), origin.getY(), origin.getZ()};
        double[] step = {direction.getX(), direction.getY(), direction.getZ()};
        double[] min = {cube.getMinX(), cube.getMinY(), cube.getMinZ()};
        double[] max = {cube.getMaxX(), cube.getMaxY(), cube.getMaxZ()};
        BlockFace[][] sides = {{BlockFace.WEST, BlockFace.EAST}, {BlockFace.DOWN, BlockFace.UP},
                {BlockFace.NORTH, BlockFace.SOUTH}};
        double near = Double.NEGATIVE_INFINITY;
        double far = Double.POSITIVE_INFINITY;
        BlockFace face = null;
        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(step[axis]) < 1.0e-12) {
                if (start[axis] < min[axis] || start[axis] > max[axis]) {
                    return null;
                }
                continue;
            }
            double first = (min[axis] - start[axis]) / step[axis];
            double second = (max[axis] - start[axis]) / step[axis];
            BlockFace entered = step[axis] > 0 ? sides[axis][0] : sides[axis][1];
            if (first > second) {
                double swap = first;
                first = second;
                second = swap;
            }
            if (first > near) {
                near = first;
                face = entered;
            }
            far = Math.min(far, second);
        }
        if (face == null || near > far || near < 0.0) {
            return null;
        }
        return new CubeHit(near, face, origin.clone().add(direction.clone().multiply(near)));
    }

    /** Along the axis of the face, in the units of the cell */
    static double plane(BoundingBox cube, BlockFace face) {
        return switch (face) {
            case EAST -> cube.getMaxX();
            case WEST -> cube.getMinX();
            case UP -> cube.getMaxY();
            case DOWN -> cube.getMinY();
            case SOUTH -> cube.getMaxZ();
            case NORTH -> cube.getMinZ();
            default -> throw new IllegalArgumentException("Unsupported face: " + face);
        };
    }

    static BlockFace[] faces() {
        return FACES.clone();
    }

    private static Block proxy(TreeCellBlock handler) {
        return (Block) Proxy.newProxyInstance(LOADER, new Class<?>[]{Block.class}, handler);
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] arguments) {
        return switch (method.getName()) {
            case "getX" -> x;
            case "getY" -> y;
            case "getZ" -> z;
            case "getWorld" -> world;
            case "getType" -> material;
            case "getLocation" -> arguments == null || arguments.length == 0
                    ? new Location(world, x, y, z)
                    : moveTo((Location) arguments[0]);
            case "getCollisionShape" -> shape(cubes);
            case "getBoundingBox" -> outline();
            case "isEmpty" -> cubes.isEmpty();
            case "equals" -> arguments[0] instanceof Block other && sameCell(from(other));
            case "hashCode" -> Objects.hash(id, world, x, y, z);
            case "toString" -> "TreeCellBlock{" + id + " at " + x + "," + y + "," + z + " " + cubes + "}";
            default -> throw new UnsupportedOperationException("A LogPhysics block has no " + method.getName());
        };
    }

    private BoundingBox outline() {
        if (cubes.isEmpty()) {
            return new BoundingBox(x, y, z, x, y, z);
        }
        BoundingBox union = cubes.get(0).clone();
        cubes.forEach(union::union);
        return union.shift(x, y, z);
    }

    private Location moveTo(Location target) {
        if (target != null) {
            target.setWorld(world);
            target.setX(x);
            target.setY(y);
            target.setZ(z);
            target.setYaw(0.0f);
            target.setPitch(0.0f);
        }
        return target;
    }

    private boolean sameCell(TreeCellBlock other) {
        return other != null && Objects.equals(id, other.id) && Objects.equals(world, other.world)
                && x == other.x && y == other.y && z == other.z && cubes.equals(other.cubes);
    }

    private static VoxelShape shape(List<BoundingBox> boxes) {
        return (VoxelShape) Proxy.newProxyInstance(LOADER, new Class<?>[]{VoxelShape.class}, (proxy, method, arguments) ->
                switch (method.getName()) {
                    case "getBoundingBoxes" -> boxes;
                    case "overlaps" -> boxes.stream().anyMatch(box -> box.overlaps((BoundingBox) arguments[0]));
                    case "equals" -> proxy == arguments[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "TreeCellShape" + boxes;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
