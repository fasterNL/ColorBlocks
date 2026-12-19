package com.fasterNL.colorblocks;

import com.fasterNL.logphysics.api.ChoppedBlock;
import com.fasterNL.logphysics.api.FallenTree;
import com.fasterNL.logphysics.api.FallenTreeBlock;
import com.fasterNL.logphysics.api.FallenTreeHit;
import com.fasterNL.logphysics.api.LogPhysicsApi;
import com.fasterNL.logphysics.api.event.ChoppedBlockChangeEvent;
import com.fasterNL.logphysics.api.event.FallenTreeBlockReshapeEvent;
import com.fasterNL.logphysics.api.event.TreeSpawnEvent;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.util.BlockVector;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Created by name only when LogPhysics is enabled: no other class may name its types */
final class LogPhysicsTreePaint implements TreePaint, Listener {

    private static final double RAY_STEP = 0.05;

    private record Chopped(Material original, List<BoundingBox> cubes) {
    }

    private final ColorBlocks plugin;
    private final LogPhysicsApi api;
    private final PaintSurfaceStorage storage;
    // The shape check of paint asks for them every tick, so they are kept from the events. Damage rolls back on a
    // restart, so the events see every cell
    private final Map<UUID, Map<Long, Chopped>> chopped = new HashMap<>();

    LogPhysicsTreePaint(ColorBlocks plugin) {
        this.plugin = plugin;
        LogPhysicsApi found = plugin.getServer().getServicesManager().load(LogPhysicsApi.class);
        if (found == null) {
            throw new IllegalStateException("LogPhysics gives no API");
        }
        // VERSION is inlined at build time, getVersion reads the installed plugin
        if (found.getVersion() != LogPhysicsApi.VERSION) {
            throw new IllegalStateException("LogPhysics API " + found.getVersion() + " is not supported. Expected "
                    + LogPhysicsApi.VERSION);
        }
        this.api = found;
        this.storage = new PaintSurfaceStorage(plugin);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @Override
    public void stop() {
        HandlerList.unregisterAll(this);
        chopped.clear();
    }

    // The event comes in the same call that takes the blocks out of the world, so the paint still stands at them
    //
    // Only the canvas of color type resourcepack goes with the tree: with default a 16x16 face takes up to 256
    // displays, each teleported every tick of the fall
    //
    // The end of the trunk falls as rests whose origin is the chopped support. The stump keeps the same cell, so the
    // paint of the support is copied
    @EventHandler(priority = EventPriority.MONITOR)
    public void onTreeSpawn(TreeSpawnEvent event) {
        PaintDisplayRegistry registry = plugin.getPaintDisplayRegistry();
        if (registry == null || registry.loadedDisplays().isEmpty()) {
            return;
        }
        boolean resourcepack = plugin.getPluginSettings().colorType() == ColorType.RESOURCEPACK;
        for (FallenTreeBlock block : event.getTree().getBlocks()) {
            Location origin = block.origin();
            if (origin == null) {
                continue;
            }
            List<Display> displays = registry.loadedDisplaysOf(origin.getBlock());
            BlockVector cell = block.cell();
            if (displays.isEmpty() || cell == null) {
                continue;
            }
            if (block.rest()) {
                Block target = cellOf(block);
                if (resourcepack && target != null) {
                    plugin.getPaintCanvasManager().refit(displays, target, false);
                }
                continue;
            }
            for (Display display : displays) {
                if (storage.readColorType(display) != ColorType.RESOURCEPACK) {
                    display.remove();
                    continue;
                }
                registry.moveToTree(display, block.id());
                if (!api.attachDisplay(block.id(), display, TreePaint.local(display.getLocation(),
                        display.getTransformation(), cell.getBlockX(), cell.getBlockY(), cell.getBlockZ()))) {
                    display.remove();
                }
            }
        }
    }

    // Also after the fall that leaves a stump, and when the cell is gone
    @EventHandler(priority = EventPriority.MONITOR)
    public void onChoppedChange(ChoppedBlockChangeEvent event) {
        Block block = event.getBlock();
        Map<Long, Chopped> cells = chopped.computeIfAbsent(block.getWorld().getUID(), ignored -> new HashMap<>());
        ChoppedBlock now = event.getChoppedBlock();
        long key = key(block.getX(), block.getY(), block.getZ());
        if (now == null) {
            cells.remove(key);
            if (cells.isEmpty()) {
                chopped.remove(block.getWorld().getUID());
            }
        } else {
            Material original = now.original() == null ? Material.OAK_LOG : now.original().getMaterial();
            cells.put(key, new Chopped(original, now.cubes()));
        }
        PaintDisplayRegistry registry = plugin.getPaintDisplayRegistry();
        List<Display> displays = registry == null ? List.of() : registry.loadedDisplaysOf(block);
        if (!displays.isEmpty()) {
            plugin.getPaintCanvasManager().refit(displays, shaped(block), true);
        }
    }

    // LogPhysics detached the displays before the event and removes what stays detached after it
    @EventHandler(priority = EventPriority.MONITOR)
    public void onReshape(FallenTreeBlockReshapeEvent event) {
        PaintDisplayRegistry registry = plugin.getPaintDisplayRegistry();
        if (registry == null) {
            return;
        }
        List<Display> paint = new ArrayList<>();
        for (Display display : event.getDetachedDisplays()) {
            if (display.isValid() && registry.isMarked(display)) {
                paint.add(display);
            }
        }
        Block target = cellOf(event.getBlock());
        if (paint.isEmpty()) {
            return;
        }
        if (target == null || plugin.getPluginSettings().colorType() != ColorType.RESOURCEPACK) {
            paint.forEach(Entity::remove);
            return;
        }
        plugin.getPaintCanvasManager().refit(paint, target, true);
    }

    @Override
    public Block shaped(Block block) {
        if (chopped.isEmpty()) {
            return block;
        }
        Map<Long, Chopped> cells = chopped.get(block.getWorld().getUID());
        Chopped cell = cells == null ? null : cells.get(key(block.getX(), block.getY(), block.getZ()));
        return cell == null
                ? block
                : TreeCellBlock.chopped(block.getWorld(), block.getX(), block.getY(), block.getZ(), cell.original(),
                        cell.cubes());
    }

    @Override
    public Target choppedTarget(Player player) {
        Map<Long, Chopped> cells = chopped.get(player.getWorld().getUID());
        if (cells == null || cells.isEmpty()) {
            return null;
        }
        Location eye = player.getEyeLocation();
        Vector direction = eye.getDirection().normalize();
        double reach = player.getGameMode() == GameMode.CREATIVE ? 5.0 : 4.5;
        World world = player.getWorld();
        long last = key(eye.getBlockX(), eye.getBlockY(), eye.getBlockZ());
        for (double distance = 0.0; distance <= reach; distance += RAY_STEP) {
            Location point = eye.clone().add(direction.clone().multiply(distance));
            int x = point.getBlockX();
            int y = point.getBlockY();
            int z = point.getBlockZ();
            long key = key(x, y, z);
            if (key == last) {
                continue;
            }
            last = key;
            Chopped cell = cells.get(key);
            if (cell == null) {
                if (!world.getBlockAt(x, y, z).isPassable()) {
                    return null;
                }
                continue;
            }
            Vector origin = eye.toVector().subtract(new Vector(x, y, z));
            TreeCellBlock.CubeHit hit = TreeCellBlock.ray(cell.cubes(), origin, direction);
            if (hit == null) {
                continue;
            }
            if (hit.distance() > reach) {
                return null;
            }
            return new Target(TreeCellBlock.chopped(world, x, y, z, cell.original(), cell.cubes()), hit.face(),
                    hit.point().clone().add(new Vector(x, y, z)),
                    eye.clone().add(direction.clone().multiply(hit.distance())), null, hit.distance());
        }
        return null;
    }

    @Override
    public Target target(Player player) {
        FallenTreeHit hit = api.getTargetTreeBlock(player);
        if (hit == null || hit.face() == null || hit.localPoint() == null) {
            return null;
        }
        Block cell = cellOf(hit.block());
        // The canvas spawns at the cell and LogPhysics moves it to the block, an unloaded chunk would lose it
        if (cell == null || !cell.getWorld().isChunkLoaded(cell.getX() >> 4, cell.getZ() >> 4)) {
            return null;
        }
        Map<Long, FallenTreeBlock> byCell = new HashMap<>();
        for (FallenTreeBlock block : hit.tree().getBlocks()) {
            BlockVector position = block.cell();
            if (position != null) {
                byCell.put(key(position.getBlockX(), position.getBlockY(), position.getBlockZ()), block);
            }
        }
        World world = cell.getWorld();
        Cells cells = (x, y, z) -> {
            FallenTreeBlock block = byCell.get(key(x, y, z));
            Block found = block == null ? null : cellOf(block);
            return found == null ? TreeCellBlock.air(world, x, y, z) : found;
        };
        Vector point = new Vector(cell.getX(), cell.getY(), cell.getZ()).add(hit.localPoint());
        Location eye = player.getEyeLocation();
        Location hitPoint = eye.clone().add(eye.getDirection().multiply(hit.distance()));
        return new Target(cell, hit.face(), point, hitPoint, cells, hit.distance());
    }

    @Override
    public Block cell(UUID blockId) {
        for (FallenTree tree : api.getTrees()) {
            FallenTreeBlock block = tree.getBlock(blockId);
            if (block != null) {
                return cellOf(block);
            }
        }
        return null;
    }

    @Override
    public boolean attach(Block cell, Display display) {
        UUID treeBlock = TreeCellBlock.treeBlock(cell);
        return treeBlock != null && api.attachDisplay(treeBlock, display, TreePaint.local(
                display.getLocation(), display.getTransformation(), cell.getX(), cell.getY(), cell.getZ()));
    }

    @Override
    public void reattach(Block cell, Display display) {
        api.detachDisplay(display.getUniqueId());
        if (!attach(cell, display)) {
            display.remove();
        }
    }

    /** A rest of a chopped log has the cubes of its stages */
    private static Block cellOf(FallenTreeBlock block) {
        BlockVector cell = block.cell();
        Location location = block.location();
        if (cell == null || location == null || location.getWorld() == null || block.data() == null) {
            return null;
        }
        return TreeCellBlock.of(block.id(), location.getWorld(), cell.getBlockX(), cell.getBlockY(), cell.getBlockZ(),
                block.data().getMaterial(), location, block.cubes());
    }

    private static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFFL) << 38 | ((long) z & 0x3FFFFFFL) << 12 | ((long) y & 0xFFFL);
    }
}
