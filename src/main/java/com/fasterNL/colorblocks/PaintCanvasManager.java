package com.fasterNL.colorblocks;

import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.function.IntSupplier;

final class PaintCanvasManager {

    enum PaintResult {
        CREATED,
        UPDATED,
        UNCHANGED
    }

    /**
     * The face limit is read only when a face is created, 0 for none; a null
     * history records nothing
     */
    static final class Painter {

        private final UUID player;
        private final boolean erasesOthers;
        private final IntSupplier surfaceLimit;
        private final PaintHistory.Stroke history;
        private int foreignSurfaces;

        Painter(UUID player, boolean erasesOthers, IntSupplier surfaceLimit, PaintHistory.Stroke history) {
            this.player = player;
            this.erasesOthers = erasesOthers;
            this.surfaceLimit = surfaceLimit;
            this.history = history;
        }

        UUID player() {
            return player;
        }

        PaintHistory.Stroke history() {
            return history;
        }

        /** An eraser left faces alone because other players painted them first */
        boolean skippedForeignPaint() {
            return foreignSurfaces > 0;
        }
    }

    /** A face without an author is anyone's */
    static boolean mayErase(UUID author, UUID player, boolean erasesOthers) {
        return author == null || author.equals(player) || erasesOthers;
    }

    private final ColorBlocks plugin;
    private final PaintDisplayRegistry registry;
    private final BlockGeometryResolver resolver;
    private final PaintSurfaceStorage storage;
    private final DefaultSurfaceRenderer defaultRenderer;
    private final ResourcePackSurfaceRenderer resourcePackRenderer;

    PaintCanvasManager(ColorBlocks plugin, PaintDisplayRegistry registry, BlockGeometryResolver resolver) {
        this.plugin = plugin;
        this.registry = registry;
        this.resolver = resolver;
        this.storage = new PaintSurfaceStorage(plugin);
        this.defaultRenderer = new DefaultSurfaceRenderer(plugin.getPlatform());
        this.resourcePackRenderer = new ResourcePackSurfaceRenderer(plugin.getPlatform());
    }

    // The display limit is checked once after all faces: a check after the first one could remove a face the same
    // stroke paints next
    PaintResult paint(
            List<PaintStroke.Target> stroke,
            int rgb,
            int radius,
            BrushDefinition.Shape shape,
            int fade,
            Painter painter
    ) {
        if (rgb < 0 || rgb > 0xFFFFFF) {
            throw new IllegalArgumentException("RGB color is outside #000000..#FFFFFF");
        }
        if (radius < PaintItemData.MIN_ERASER_RADIUS
                || radius > PaintItemData.MAX_ERASER_RADIUS) {
            throw new IllegalArgumentException("Invalid paint radius: " + radius);
        }

        ColorBlocksSettings settings = plugin.getPluginSettings();
        PaintResult result = PaintResult.UNCHANGED;
        for (List<PaintStroke.Target> surface : bySurface(stroke)) {
            PaintStroke.Target first = surface.get(0);
            result = combine(result, paintSurface(first.block(), first.surface(), state -> {
                // A joined stroke puts more than one stamp on a face, it is read and drawn once
                PaintSurfaceState painted = state;
                int changedPixels = 0;
                for (PaintStroke.Target target : surface) {
                    PaintSurfaceState.PaintResult stamp = painted.paint(
                            target.center(),
                            radius,
                            shape,
                            fade,
                            rgb,
                            settings.colorType(),
                            ThreadLocalRandom.current()
                    );
                    painted = stamp.state();
                    changedPixels += stamp.changedPixels();
                }
                return new PaintSurfaceState.PaintResult(painted, changedPixels);
            }, settings, painter));
        }
        if (result != PaintResult.UNCHANGED) {
            registry.enforceLimit(settings.maxColorBlocks());
        }
        if (result == PaintResult.CREATED) {
            enforceSurfaceLimit(painter);
        }
        return result;
    }

    PaintResult fill(Block block, BlockGeometryHit hit, int rgb, Painter painter) {
        if (rgb < 0 || rgb > 0xFFFFFF) {
            throw new IllegalArgumentException("RGB color is outside #000000..#FFFFFF");
        }
        ColorBlocksSettings settings = plugin.getPluginSettings();
        PaintResult result = paintSurface(block, hit, state -> state.fill(
                hit.u(),
                hit.v(),
                rgb,
                settings.colorType()
        ), settings, painter);
        if (result != PaintResult.UNCHANGED) {
            registry.enforceLimit(settings.maxColorBlocks());
        }
        if (result == PaintResult.CREATED) {
            enforceSurfaceLimit(painter);
        }
        return result;
    }

    // The oldest go first, as with max_color_blocks, and the face painted last always stays
    private void enforceSurfaceLimit(Painter painter) {
        int limit = painter.surfaceLimit.getAsInt();
        if (limit > 0) {
            registry.enforceSurfaceLimit(
                    display -> painter.player().equals(storage.readAuthor(display).orElse(null)),
                    limit
            );
        }
    }

    /** Returns displays, not faces */
    int clearAuthor(UUID author) {
        return registry.clearWhere(display -> author.equals(storage.readAuthor(display).orElse(null)));
    }

    /** Empty on a clean or unreadable face */
    OptionalInt colorAt(Block block, BlockGeometryHit hit) {
        List<Display> existing = findSurfaceDisplays(block, hit);
        if (existing.isEmpty()) {
            return OptionalInt.empty();
        }
        PaintSurfaceStorage.SurfaceRead stored = storage.readSurface(existing);
        if (stored.damaged() || stored.state() == null) {
            return OptionalInt.empty();
        }
        return stored.state()
                .fitTo(hit, plugin.getPluginSettings().pixelsPerSurface())
                .colorAt(hit.u(), hit.v());
    }

    PaintResult erase(List<PaintStroke.Target> stroke, int radius, BrushDefinition.Shape shape, Painter painter) {
        if (radius < PaintItemData.MIN_ERASER_RADIUS
                || radius > PaintItemData.MAX_ERASER_RADIUS) {
            throw new IllegalArgumentException("Invalid eraser radius: " + radius);
        }

        ColorBlocksSettings settings = plugin.getPluginSettings();
        PaintResult result = PaintResult.UNCHANGED;
        for (List<PaintStroke.Target> surface : bySurface(stroke)) {
            result = combine(result, eraseSurface(surface, radius, shape, settings, painter));
        }
        if (result != PaintResult.UNCHANGED) {
            registry.enforceLimit(settings.maxColorBlocks());
        }
        return result;
    }

    /**
     * Only pixels that still have the stroke's color get the old one back. A face in an unloaded chunk, on a changed
     * block or with another grid stays as it is. Returns the faces changed
     */
    int undo(PaintHistory.Stroke stroke) {
        ColorBlocksSettings settings = plugin.getPluginSettings();
        List<PaintHistory.SurfaceChange> changes = stroke.changes();
        int restored = 0;
        for (int index = changes.size() - 1; index >= 0; index--) {
            if (undo(changes.get(index), settings)) {
                restored++;
            }
        }
        if (restored > 0) {
            registry.enforceLimit(settings.maxColorBlocks());
        }
        return restored;
    }

    private boolean undo(PaintHistory.SurfaceChange change, ColorBlocksSettings settings) {
        Block block = changedBlock(change, settings);
        if (block == null || !resolver.partIds(block).contains(change.partId())) {
            return false;
        }
        BlockGeometryHit hit = new BlockGeometryHit(change.partId(), change.bounds(), change.face(), 0.0, 0.0);
        List<Display> existing = findSurfaceDisplays(block, hit);
        PaintSurfaceStorage.SurfaceRead stored = storage.readSurface(existing);
        if (stored.damaged()) {
            return false;
        }
        boolean sameGrid = stored.state() == null || stored.state().matchesGrid(hit, settings.pixelsPerSurface());
        PaintSurfaceState state = stored.state() == null
                ? PaintSurfaceState.empty(hit, settings.pixelsPerSurface(), settings.colorType())
                : stored.state().fitTo(hit, settings.pixelsPerSurface());
        if (state.pixelWidth() != change.width() || state.pixelHeight() != change.height()) {
            return false;
        }
        PaintSurfaceState.PaintResult reverted = state.revert(change, settings.colorType());
        if (reverted.changedPixels() == 0) {
            return false;
        }
        if (reverted.state().isEmpty()) {
            existing.forEach(Entity::remove);
        } else {
            UUID author = stored.owner() == null
                    ? change.author()
                    : storage.readAuthor(stored.owner()).orElse(change.author());
            renderChangedSurface(block, state, reverted.state(), existing, sameGrid, settings, author);
        }
        return true;
    }

    // With color type default trees are not painted at all
    private Block changedBlock(PaintHistory.SurfaceChange change, ColorBlocksSettings settings) {
        if (change.treeBlock() != null) {
            TreePaint treePaint = plugin.getTreePaint();
            return treePaint == null || settings.colorType() != ColorType.RESOURCEPACK
                    ? null
                    : treePaint.cell(change.treeBlock());
        }
        World world = plugin.getServer().getWorld(change.world());
        if (world == null || !world.isChunkLoaded(change.x() >> 4, change.z() >> 4)) {
            return null;
        }
        return plugin.shaped(world.getBlockAt(change.x(), change.y(), change.z()));
    }

    /**
     * For a LogPhysics block that changed its shape or whose paint goes to another block: the same points of the cell
     * wall keep their paint
     *
     * Faces that lose all their paint are not created. Returns the faces drawn
     */
    int refit(List<Display> sources, Block target, boolean removeSources) {
        ColorBlocksSettings settings = plugin.getPluginSettings();
        Map<String, List<Display>> bySurface = new LinkedHashMap<>();
        for (Display display : sources) {
            String key = display.isValid() ? storage.readSurfaceKey(display) : null;
            if (key != null) {
                bySurface.computeIfAbsent(key, ignored -> new ArrayList<>()).add(display);
            }
        }
        List<PaintSurfaceState> old = new ArrayList<>();
        List<UUID> authors = new ArrayList<>();
        for (List<Display> surface : bySurface.values()) {
            PaintSurfaceStorage.SurfaceRead stored = storage.readSurface(surface);
            if (stored.state() != null) {
                old.add(stored.state());
                authors.add(storage.readAuthor(stored.owner()).orElse(null));
            }
        }
        if (removeSources) {
            sources.forEach(Entity::remove);
        }
        int drawn = 0;
        for (PaintRefit.Refitted refitted : PaintRefit.refit(
                old, resolver.parts(target), settings.pixelsPerSurface(), settings.colorType())) {
            PaintSurfaceState state = refitted.state();
            renderChangedSurface(target, state, state, List.of(), true, settings, authors.get(refitted.source()));
            drawn++;
        }
        if (drawn > 0) {
            registry.enforceLimit(settings.maxColorBlocks());
        }
        return drawn;
    }

    // In the order of their first target
    private static List<List<PaintStroke.Target>> bySurface(List<PaintStroke.Target> stroke) {
        Map<String, List<PaintStroke.Target>> surfaces = new LinkedHashMap<>();
        for (PaintStroke.Target target : stroke) {
            Block block = target.block();
            String key = block.getX() + "," + block.getY() + "," + block.getZ() + ","
                    + target.surface().partId() + "," + target.surface().face();
            surfaces.computeIfAbsent(key, ignored -> new ArrayList<>()).add(target);
        }
        return new ArrayList<>(surfaces.values());
    }

    private static void record(
            Painter painter,
            Block block,
            PaintSurfaceState before,
            PaintSurfaceState after,
            UUID author
    ) {
        if (painter.history() == null) {
            return;
        }
        PaintHistory.SurfaceChange change = PaintHistory.SurfaceChange.of(
                block.getWorld().getUID(),
                block.getX(),
                block.getY(),
                block.getZ(),
                before,
                after,
                author
        );
        if (change != null) {
            TreeCellBlock cell = TreeCellBlock.from(block);
            painter.history().add(cell == null ? change : change.onTreeBlock(cell.id()));
        }
    }

    private static PaintResult combine(PaintResult first, PaintResult second) {
        if (first == PaintResult.CREATED || second == PaintResult.CREATED) {
            return PaintResult.CREATED;
        }
        if (first == PaintResult.UPDATED || second == PaintResult.UPDATED) {
            return PaintResult.UPDATED;
        }
        return PaintResult.UNCHANGED;
    }

    private PaintResult paintSurface(
            Block block,
            BlockGeometryHit hit,
            Function<PaintSurfaceState, PaintSurfaceState.PaintResult> operation,
            ColorBlocksSettings settings,
            Painter painter
    ) {
        List<Display> existing = findSurfaceDisplays(block, hit);
        PaintSurfaceStorage.SurfaceRead stored = storage.readSurface(existing);
        if (stored.damaged()) {
            removeDamagedSurface(block, hit, existing, stored.damage());
            existing = List.of();
            stored = PaintSurfaceStorage.SurfaceRead.NONE;
        }
        Display stateOwner = stored.owner();
        Optional<PaintSurfaceState> storedState = Optional.ofNullable(stored.state());

        boolean sameGrid = storedState
                .map(value -> value.matchesGrid(hit, settings.pixelsPerSurface()))
                .orElse(true);
        PaintSurfaceState state = storedState.orElseGet(() -> PaintSurfaceState.empty(
                hit,
                settings.pixelsPerSurface(),
                settings.colorType()
        )).fitTo(hit, settings.pixelsPerSurface());

        PaintSurfaceState.PaintResult painted = operation.apply(state);
        boolean sameRenderer = state.colorType() == settings.colorType();
        boolean completeRepresentation = stateOwner != null
                && storage.readExpectedDisplayCount(stateOwner).orElse(-1) == existing.size();
        if (painted.changedPixels() == 0 && sameRenderer && sameGrid
                && completeRepresentation) {
            return PaintResult.UNCHANGED;
        }

        PaintSurfaceState changed = painted.state();
        // Painting over keeps the first author
        UUID author = stateOwner == null ? painter.player() : storage.readAuthor(stateOwner).orElse(null);
        record(painter, block, state, changed, author);

        return renderChangedSurface(block, state, changed, existing, sameGrid, settings, author);
    }

    private PaintResult eraseSurface(
            List<PaintStroke.Target> surface,
            int radius,
            BrushDefinition.Shape shape,
            ColorBlocksSettings settings,
            Painter painter
    ) {
        Block block = surface.get(0).block();
        BlockGeometryHit hit = surface.get(0).surface();
        List<Display> existing = findSurfaceDisplays(block, hit);
        if (existing.isEmpty()) {
            return PaintResult.UNCHANGED;
        }

        PaintSurfaceStorage.SurfaceRead stored = storage.readSurface(existing);
        if (stored.damaged()) {
            removeDamagedSurface(block, hit, existing, stored.damage());
            return PaintResult.UPDATED;
        }
        UUID author = storage.readAuthor(stored.owner()).orElse(null);
        if (!mayErase(author, painter.player(), painter.erasesOthers)) {
            painter.foreignSurfaces++;
            return PaintResult.UNCHANGED;
        }

        boolean sameGrid = stored.state().matchesGrid(hit, settings.pixelsPerSurface());
        PaintSurfaceState state = stored.state().fitTo(
                hit,
                settings.pixelsPerSurface()
        );
        PaintSurfaceState changed = state;
        int erasedPixels = 0;
        for (PaintStroke.Target target : surface) {
            PaintSurfaceState.EraseResult erased = changed.erase(
                    target.center(),
                    radius,
                    shape,
                    settings.colorType(),
                    ThreadLocalRandom.current()
            );
            changed = erased.state();
            erasedPixels += erased.erasedPixels();
        }
        if (erasedPixels == 0) {
            return PaintResult.UNCHANGED;
        }
        record(painter, block, state, changed, author);
        if (changed.isEmpty()) {
            existing.forEach(Entity::remove);
            return PaintResult.UPDATED;
        }
        return renderChangedSurface(block, state, changed, existing, sameGrid, settings, author);
    }

    // Silently painting over unreadable data would hide the cause, so it goes to the log and the face is removed whole
    private void removeDamagedSurface(
            Block block,
            BlockGeometryHit hit,
            List<Display> displays,
            String damage
    ) {
        plugin.getLogger().severe(
                "Removed a damaged face at " + block.getWorld().getName()
                        + " " + block.getX() + "," + block.getY() + "," + block.getZ()
                        + ", face " + hit.face()
                        + " (" + Chat.count(displays.size(), "display") + "): " + damage
        );
        displays.forEach(Entity::remove);
    }

    private PaintResult renderChangedSurface(
            Block block,
            PaintSurfaceState previous,
            PaintSurfaceState changed,
            List<Display> existing,
            boolean sameGrid,
            ColorBlocksSettings settings,
            UUID author
    ) {

        if (canUpdateResourcePackCanvas(existing, previous, settings)) {
            TextDisplay canvas = (TextDisplay) existing.get(0);
            resourcePackRenderer.update(block, canvas, changed, settings);
            storage.write(canvas, changed, true, 1, author);
            registry.touchSurface(existing);
            registry.placed(block, existing);
            return PaintResult.UPDATED;
        }
        if (settings.colorType() == ColorType.DEFAULT) {
            return renderDefaultSurface(
                    block,
                    changed,
                    existing,
                    sameGrid && previous.colorType() == ColorType.DEFAULT,
                    settings,
                    author
            );
        }

        List<Display> created = resourcePackRenderer.create(block, changed, settings);
        try {
            registry.markSurface(created, block);
            for (int index = 0; index < created.size(); index++) {
                Display display = created.get(index);
                storage.write(
                        display,
                        changed,
                        index == 0,
                        created.size(),
                        author
                );
            }
        } catch (RuntimeException exception) {
            created.forEach(Entity::remove);
            throw exception;
        }

        existing.forEach(Entity::remove);
        return existing.isEmpty() ? PaintResult.CREATED : PaintResult.UPDATED;
    }

    // Only the changed rectangles are created and removed, so viewers get packets only about them
    //
    // After a change of the grid or of the color type the old rectangles mean nothing, and the face is created whole
    //
    // New displays come before the old ones are touched: if creating fails, the old face stays whole
    private PaintResult renderDefaultSurface(
            Block block,
            PaintSurfaceState changed,
            List<Display> existing,
            boolean reuseDisplays,
            ColorBlocksSettings settings,
            UUID author
    ) {
        List<DefaultSurfaceRenderer.Rectangle> rectangles = DefaultSurfaceRenderer.mesh(changed);
        Map<Display, DefaultSurfaceRenderer.Rectangle> placed = new LinkedHashMap<>();
        for (Display display : existing) {
            placed.put(display, reuseDisplays ? storage.readRectangle(display).orElse(null) : null);
        }
        DefaultSurfaceRenderer.Reuse<Display> reuse = DefaultSurfaceRenderer.reuse(rectangles, placed);

        List<Display> surface = new ArrayList<>(rectangles.size());
        List<Display> created = new ArrayList<>();
        try {
            for (int index = 0; index < rectangles.size(); index++) {
                Display display = reuse.kept().get(index);
                if (display == null) {
                    display = defaultRenderer.spawn(block, changed, rectangles.get(index), settings);
                    created.add(display);
                }
                surface.add(display);
            }
            registry.markSurface(surface, block);
            for (int index = 0; index < surface.size(); index++) {
                Display display = surface.get(index);
                storage.write(display, changed, index == 0, surface.size(), author);
                storage.writeRectangle(display, rectangles.get(index));
            }
        } catch (RuntimeException exception) {
            created.forEach(Entity::remove);
            throw exception;
        }

        reuse.removed().forEach(Entity::remove);
        return existing.isEmpty() ? PaintResult.CREATED : PaintResult.UPDATED;
    }

    private List<Display> findSurfaceDisplays(Block block, BlockGeometryHit hit) {
        List<Display> displays = new ArrayList<>();
        for (Display display : registry.loadedDisplaysOf(block)) {
            if (storage.belongsTo(display, hit.partId(), hit.face())) {
                displays.add(display);
            }
        }
        displays.sort(Comparator.comparing(display -> display.getUniqueId().toString()));
        return displays;
    }

    private boolean canUpdateResourcePackCanvas(
            List<Display> existing,
            PaintSurfaceState state,
            ColorBlocksSettings settings
    ) {
        return settings.colorType() == ColorType.RESOURCEPACK
                && state.colorType() == ColorType.RESOURCEPACK
                && existing.size() == 1
                && existing.get(0) instanceof TextDisplay;
    }
}
