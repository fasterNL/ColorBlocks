package com.fasterNL.colorblocks;

import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

public final class PaintDisplayRegistry implements Listener {

    private static final byte MARKER_VALUE = 1;
    // The anchor is at most 0.1 from the face, the outline of offset plants reaches out of the block by at most 0.25
    private static final double BLOCK_SEARCH_MARGIN = 0.5;
    private static final long ORPHAN_CHECK_DELAY_TICKS = 20L;
    // LogPhysics keeps an attached display in the middle of its tree block
    private static final double TREE_BLOCK_SEARCH = 1.0;

    private final ColorBlocks plugin;
    private final String sessionId = UUID.randomUUID().toString();
    private final NamespacedKey markerKey;
    private final NamespacedKey originXKey;
    private final NamespacedKey originYKey;
    private final NamespacedKey originZKey;
    private final NamespacedKey createdAtKey;
    private final NamespacedKey surfaceGroupKey;
    private final NamespacedKey sessionKey;
    private final NamespacedKey treeBlockKey;
    private final LoadedDisplayIndex index = new LoadedDisplayIndex();
    private TreePaint treePaint;

    public PaintDisplayRegistry(ColorBlocks plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        markerKey = new NamespacedKey(plugin, "paint_display");
        originXKey = new NamespacedKey(plugin, "origin_block_x");
        originYKey = new NamespacedKey(plugin, "origin_block_y");
        originZKey = new NamespacedKey(plugin, "origin_block_z");
        createdAtKey = new NamespacedKey(plugin, "created_at");
        surfaceGroupKey = new NamespacedKey(plugin, "surface_group");
        sessionKey = new NamespacedKey(plugin, "paint_session");
        treeBlockKey = new NamespacedKey(plugin, "tree_block");
        indexDisplaysLoadedBeforeEnable();
        plugin.getServer().getScheduler().runTaskTimer(
                plugin,
                this::maintainLoadedDisplays,
                20L,
                20L
        );
    }

    void treePaint(TreePaint treePaint) {
        this.treePaint = treePaint;
        if (treePaint != null) {
            removeOrphansLater(index.snapshot());
        }
    }

    // Paint of a tree that is gone stays in the world, for example after a crash right after the fall. The block
    // display of LogPhysics has the id of its block and lies in the same chunk, so paint without it is removed
    //
    // LogPhysics clears its own leftovers on load, hence the second of delay
    //
    // Without LogPhysics nothing is checked: it may only have failed to load, and the paint would be lost
    private void removeOrphansLater(Collection<? extends Entity> entities) {
        List<Display> treePaint = new ArrayList<>();
        for (Entity entity : entities) {
            if (entity instanceof Display display && treeBlock(display) != null && isMarked(display)) {
                treePaint.add(display);
            }
        }
        if (treePaint.isEmpty()) {
            return;
        }
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (this.treePaint == null) {
                return;
            }
            for (Display display : treePaint) {
                Entity block = display.isValid() ? plugin.getServer().getEntity(treeBlock(display)) : null;
                if (display.isValid() && (block == null || !block.isValid())) {
                    display.remove();
                }
            }
        }, ORPHAN_CHECK_DELAY_TICKS);
    }

    /**
     * The displays share an age and are removed together. On a fallen tree block they carry the block id instead of a
     * world block and are attached to it
     */
    void markSurface(Collection<? extends Display> displays, Block originBlock) {
        Objects.requireNonNull(displays, "displays");
        Objects.requireNonNull(originBlock, "originBlock");
        UUID treeBlock = TreeCellBlock.treeBlock(originBlock);
        String groupId = UUID.randomUUID().toString();
        long createdAt = System.currentTimeMillis();
        for (Display display : displays) {
            mark(display, originBlock, groupId, createdAt);
            if (treeBlock != null) {
                moveToTree(display, treeBlock);
                if (treePaint == null || !treePaint.attach(originBlock, display)) {
                    throw new IllegalStateException("LogPhysics did not attach the paint to tree block " + treeBlock);
                }
            }
            // The add-to-world event came at spawn, before the mark
            index.add(display);
        }
    }

    /** The paint code moved the displays back to the cell of a tree block, LogPhysics has to pose them again */
    void placed(Block block, Collection<? extends Display> displays) {
        if (TreeCellBlock.treeBlock(block) != null && treePaint != null) {
            displays.forEach(display -> treePaint.reattach(block, display));
        }
    }

    void moveToTree(Display display, UUID treeBlock) {
        PersistentDataContainer data = display.getPersistentDataContainer();
        data.remove(originXKey);
        data.remove(originYKey);
        data.remove(originZKey);
        data.set(treeBlockKey, PersistentDataType.STRING, treeBlock.toString());
    }

    /** null for paint on a world block */
    UUID treeBlock(Display display) {
        String raw = display.getPersistentDataContainer().get(treeBlockKey, PersistentDataType.STRING);
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /** The face becomes the newest one */
    void touchSurface(Collection<? extends Display> displays) {
        long createdAt = System.currentTimeMillis();
        for (Display display : displays) {
            PersistentDataContainer data = display.getPersistentDataContainer();
            data.set(createdAtKey, PersistentDataType.LONG, createdAt);
            data.set(sessionKey, PersistentDataType.STRING, sessionId);
        }
    }

    public boolean isMarked(Display display) {
        return position(display) != null;
    }

    boolean belongsToBlock(Display display, Block block) {
        if (!display.getWorld().equals(block.getWorld())) {
            return false;
        }
        UUID cellTreeBlock = TreeCellBlock.treeBlock(block);
        if (cellTreeBlock != null) {
            return cellTreeBlock.equals(treeBlock(display));
        }
        Origin origin = readOrigin(display);
        return origin != null
                && origin.x() == block.getX()
                && origin.y() == block.getY()
                && origin.z() == block.getZ();
    }

    List<Display> loadedDisplaysOf(Block block) {
        TreeCellBlock cell = TreeCellBlock.from(block);
        BoundingBox search = cell == null || cell.id() == null
                ? new BoundingBox(block.getX(), block.getY(), block.getZ(),
                        block.getX() + 1, block.getY() + 1, block.getZ() + 1).expand(BLOCK_SEARCH_MARGIN)
                : BoundingBox.of(cell.center(), TREE_BLOCK_SEARCH, TREE_BLOCK_SEARCH, TREE_BLOCK_SEARCH);
        List<Display> result = new ArrayList<>();
        for (Entity entity : block.getWorld().getNearbyEntities(search)) {
            if (entity instanceof Display display && belongsToBlock(display, block)) {
                result.add(display);
            }
        }
        return result;
    }

    public int clearBlock(Block block) {
        List<Display> displays = loadedDisplaysOf(block);
        displays.forEach(Entity::remove);
        return displays.size();
    }

    // Breaking, explosions and pistons happen all the time, so only the displays next to the blocks are looked up
    int removeLoadedBlocks(Collection<Block> blocks) {
        int removed = 0;
        for (Block block : blocks) {
            removed += clearBlock(block);
        }
        return removed;
    }

    public int clearChunk(Chunk chunk) {
        World world = chunk.getWorld();
        return removeMatching(
                (display, origin) -> display.getWorld().equals(world)
                        && Math.floorDiv(origin.x(), 16) == chunk.getX()
                        && Math.floorDiv(origin.z(), 16) == chunk.getZ()
        );
    }

    public int clearRadius(Location center, double radius) {
        World world = Objects.requireNonNull(center.getWorld(), "center world");
        if (!Double.isFinite(radius) || radius < 0.0) {
            throw new IllegalArgumentException("Radius must be finite and non-negative");
        }
        double radiusSquared = radius * radius;
        return removeMatching((display, origin) -> {
            if (!display.getWorld().equals(world)) {
                return false;
            }
            double deltaX = origin.x() + 0.5 - center.getX();
            double deltaY = origin.y() + 0.5 - center.getY();
            double deltaZ = origin.z() + 0.5 - center.getZ();
            return deltaX * deltaX + deltaY * deltaY + deltaZ * deltaZ <= radiusSquared;
        });
    }

    public int clearAll() {
        return removeMatching((display, origin) -> true);
    }

    int clearWhere(Predicate<Display> predicate) {
        return removeMatching((display, origin) -> predicate.test(display));
    }

    /** Whole faces, oldest first. The newest one always stays */
    int enforceSurfaceLimit(Predicate<Display> owned, int maximumSurfaces) {
        Map<String, List<Display>> bySurface = new LinkedHashMap<>();
        for (Display display : allMarkedLoadedDisplays()) {
            if (owned.test(display)) {
                String group = display.getPersistentDataContainer().get(surfaceGroupKey, PersistentDataType.STRING);
                bySurface.computeIfAbsent(group, ignored -> new ArrayList<>()).add(display);
            }
        }
        if (bySurface.size() <= maximumSurfaces) {
            return 0;
        }
        List<List<Display>> surfaces = new ArrayList<>(bySurface.values());
        List<SurfaceUsage> usage = new ArrayList<>(surfaces.size());
        for (List<Display> surface : surfaces) {
            usage.add(new SurfaceUsage(surfaceCreatedAt(surface), 1));
        }
        int removed = 0;
        for (int index : surfacesToRemove(usage, maximumSurfaces)) {
            for (Display display : surfaces.get(index)) {
                display.remove();
                removed++;
            }
        }
        return removed;
    }

    int enforceLimit(int maximumDisplays) {
        if (maximumDisplays == 0) {
            return 0;
        }
        return enforceLimit(maximumDisplays, allMarkedLoadedDisplays());
    }

    private int enforceLimit(int maximumDisplays, List<Display> displays) {
        if (maximumDisplays == 0) {
            return 0;
        }
        if (displays.size() <= maximumDisplays) {
            return 0;
        }

        // Displays without a group gather under null and are removed as one face
        Map<String, List<Display>> bySurface = new LinkedHashMap<>();
        for (Display display : displays) {
            String group = display.getPersistentDataContainer().get(
                    surfaceGroupKey,
                    PersistentDataType.STRING
            );
            bySurface.computeIfAbsent(group, ignored -> new ArrayList<>()).add(display);
        }

        List<List<Display>> surfaces = new ArrayList<>(bySurface.values());
        List<SurfaceUsage> usage = new ArrayList<>(surfaces.size());
        for (List<Display> surface : surfaces) {
            usage.add(new SurfaceUsage(surfaceCreatedAt(surface), surface.size()));
        }
        int removed = 0;
        for (int index : surfacesToRemove(usage, maximumDisplays)) {
            for (Display display : surfaces.get(index)) {
                display.remove();
                removed++;
            }
        }
        return removed;
    }

    // Whole faces, oldest first. The newest one never goes: a face that alone needs more than the limit would erase
    // itself
    static List<Integer> surfacesToRemove(List<SurfaceUsage> surfaces, int maximumDisplays) {
        long total = 0;
        for (SurfaceUsage surface : surfaces) {
            total += surface.displays();
        }
        if (maximumDisplays == 0 || total <= maximumDisplays) {
            return List.of();
        }

        // The sort is stable: at equal times the one later in the index is newer
        List<Integer> oldestFirst = new ArrayList<>(surfaces.size());
        for (int index = 0; index < surfaces.size(); index++) {
            oldestFirst.add(index);
        }
        oldestFirst.sort(Comparator.comparingLong(index -> surfaces.get(index).createdAt()));

        List<Integer> result = new ArrayList<>();
        for (int position = 0;
             position < oldestFirst.size() - 1 && total > maximumDisplays;
             position++) {
            int index = oldestFirst.get(position);
            result.add(index);
            total -= surfaces.get(index).displays();
        }
        return result;
    }

    record SurfaceUsage(long createdAt, int displays) {
    }

    void purgeExpiredLoadedDisplays() {
        long now = System.currentTimeMillis();
        for (Display display : allMarkedLoadedDisplays()) {
            if (isExpired(display, now)) {
                display.remove();
            }
        }
    }

    private void maintainLoadedDisplays() {
        ColorBlocksSettings settings = plugin.getPluginSettings();
        if (!needsMaintenance(settings.colorBlockLifetime(), settings.maxColorBlocks())) {
            return;
        }
        long now = System.currentTimeMillis();
        List<Display> active = allMarkedLoadedDisplays();
        active.removeIf(display -> {
            if (!isExpired(display, now)) {
                return false;
            }
            display.remove();
            return true;
        });
        enforceLimit(settings.maxColorBlocks(), active);
    }

    // Only a lifetime in seconds and the limit need a pass over the index once a second: restart removes the paint of
    // past sessions on enable and on entity load, infinity never expires
    static boolean needsMaintenance(ColorBlockLifetime lifetime, int maxColorBlocks) {
        return lifetime.mode() == ColorBlockLifetime.Mode.SECONDS || maxColorBlocks > 0;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        long now = System.currentTimeMillis();
        for (Entity entity : event.getEntities()) {
            if (entity instanceof Display display
                    && isMarked(display)
                    && isExpired(display, now)) {
                display.remove();
            }
        }
        if (treePaint != null) {
            removeOrphansLater(event.getEntities());
        }
    }

    private void mark(
            Display display,
            Block originBlock,
            String groupId,
            long createdAt
    ) {
        if (!display.getWorld().equals(originBlock.getWorld())) {
            throw new IllegalArgumentException("Display and origin block must share a world");
        }
        PersistentDataContainer data = display.getPersistentDataContainer();
        data.set(markerKey, PersistentDataType.BYTE, MARKER_VALUE);
        data.set(originXKey, PersistentDataType.INTEGER, originBlock.getX());
        data.set(originYKey, PersistentDataType.INTEGER, originBlock.getY());
        data.set(originZKey, PersistentDataType.INTEGER, originBlock.getZ());
        data.set(createdAtKey, PersistentDataType.LONG, createdAt);
        data.set(surfaceGroupKey, PersistentDataType.STRING, groupId);
        data.set(sessionKey, PersistentDataType.STRING, sessionId);
    }

    private boolean isExpired(Display display, long now) {
        ColorBlockLifetime lifetime = plugin.getPluginSettings().colorBlockLifetime();
        return switch (lifetime.mode()) {
            case INFINITY -> false;
            case RESTART -> !sessionId.equals(display.getPersistentDataContainer().get(
                    sessionKey,
                    PersistentDataType.STRING
            ));
            case SECONDS -> {
                long createdAt = readCreatedAt(display);
                long lifetimeMillis;
                try {
                    lifetimeMillis = Math.multiplyExact(lifetime.seconds(), 1000L);
                } catch (ArithmeticException exception) {
                    lifetimeMillis = Long.MAX_VALUE;
                }
                yield createdAt <= 0 || now - createdAt >= lifetimeMillis;
            }
        };
    }

    private long surfaceCreatedAt(List<Display> surface) {
        return surface.stream().mapToLong(this::readCreatedAt).min().orElse(0L);
    }

    private long readCreatedAt(Display display) {
        Long createdAt = display.getPersistentDataContainer().get(
                createdAtKey,
                PersistentDataType.LONG
        );
        return createdAt == null ? 0L : createdAt;
    }

    private int removeMatching(BiPredicate<Display, Origin> predicate) {
        List<Display> matches = new ArrayList<>();
        for (Display display : index.snapshot()) {
            Origin origin = position(display);
            if (origin != null && predicate.test(display, origin)) {
                matches.add(display);
            }
        }
        matches.forEach(Entity::remove);
        return matches.size();
    }

    private List<Display> allMarkedLoadedDisplays() {
        return index.snapshot();
    }

    List<Display> loadedDisplays() {
        return index.snapshot();
    }

    /** Displays of one face share a group */
    int loadedSurfaces() {
        java.util.Set<String> groups = new java.util.HashSet<>();
        int withoutGroup = 0;
        for (Display display : index.snapshot()) {
            String group = display.getPersistentDataContainer().get(surfaceGroupKey, PersistentDataType.STRING);
            if (group == null) {
                withoutGroup = 1;
            } else {
                groups.add(group);
            }
        }
        return groups.size() + withoutGroup;
    }

    /** null for a display without an origin */
    Block originBlock(Display display) {
        Origin origin = readOrigin(display);
        return origin == null
                ? null
                : display.getWorld().getBlockAt(origin.x(), origin.y(), origin.z());
    }

    // Displays loaded before the plugin was enabled get no add-to-world events. This is the only pass over all entities
    private void indexDisplaysLoadedBeforeEnable() {
        for (World world : plugin.getServer().getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (entity instanceof Display display && isMarked(display)) {
                    index.add(display);
                }
            }
        }
    }

    // Paper forbids changing the world inside the events that call these, so they only keep count
    void track(Display display) {
        if (isMarked(display)) {
            index.add(display);
        }
    }

    void untrack(Display display) {
        index.remove(display);
    }

    // Paint on a fallen tree has no world block, /cb clear by chunk or radius takes it where it lies now
    private Origin position(Display display) {
        Origin origin = readOrigin(display);
        if (origin != null || treeBlock(display) == null) {
            return origin;
        }
        Byte marker = display.getPersistentDataContainer().get(markerKey, PersistentDataType.BYTE);
        if (marker == null || marker != MARKER_VALUE) {
            return null;
        }
        Location location = display.getLocation();
        return new Origin(location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    private Origin readOrigin(Display display) {
        PersistentDataContainer data = display.getPersistentDataContainer();
        Byte marker = data.get(markerKey, PersistentDataType.BYTE);
        if (marker == null || marker != MARKER_VALUE) {
            return null;
        }
        Integer x = data.get(originXKey, PersistentDataType.INTEGER);
        Integer y = data.get(originYKey, PersistentDataType.INTEGER);
        Integer z = data.get(originZKey, PersistentDataType.INTEGER);
        return x == null || y == null || z == null ? null : new Origin(x, y, z);
    }

    private record Origin(int x, int y, int z) {
        private static Origin of(Block block) {
            return new Origin(block.getX(), block.getY(), block.getZ());
        }
    }
}
