package com.fasterNL.colorblocks;

import org.bukkit.block.Block;
import org.bukkit.entity.Display;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.UUID;

/**
 * A block changes its shape in many ways: doors, fence connections, plant growth, falling sand, /fill. With a
 * BlockPhysicsEvent listener every block update on the server would cost an event: Paper skips it only while nobody
 * listens
 *
 * So painted blocks are checked in turn, each once per CYCLE_TICKS, and the cost depends only on the amount of paint
 */
final class PaintSurfaceValidator {

    static final int CYCLE_TICKS = 20;

    private final PaintDisplayRegistry registry;
    private final PaintSurfaceStorage storage;
    private final BlockGeometryResolver resolver;
    private final Function<Block, Block> shaped;
    private List<List<Display>> cycle = List.of();
    private int cursor;

    PaintSurfaceValidator(
            PaintDisplayRegistry registry,
            PaintSurfaceStorage storage,
            BlockGeometryResolver resolver,
            Function<Block, Block> shaped
    ) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.shaped = Objects.requireNonNull(shaped, "shaped");
    }

    void tick() {
        if (cursor >= cycle.size()) {
            cycle = groupByBlock(registry.loadedDisplays());
            cursor = 0;
        }
        int end = Math.min(cycle.size(), cursor + batchSize(cycle.size(), CYCLE_TICKS));
        while (cursor < end) {
            validate(cycle.get(cursor));
            cursor++;
        }
    }

    static int batchSize(int blocks, int ticks) {
        return blocks == 0 ? 0 : Math.max(1, (blocks + ticks - 1) / ticks);
    }

    private List<List<Display>> groupByBlock(List<Display> displays) {
        Map<BlockKey, List<Display>> byBlock = new LinkedHashMap<>();
        for (Display display : displays) {
            Block block = registry.originBlock(display);
            if (block != null) {
                byBlock.computeIfAbsent(BlockKey.of(block), ignored -> new ArrayList<>())
                        .add(display);
            }
        }
        return new ArrayList<>(byBlock.values());
    }

    private void validate(List<Display> displays) {
        Display first = displays.get(0);
        if (!first.isValid()) {
            return;
        }
        Block block = registry.originBlock(first);
        // The display may stand on the border of a neighboring chunk, and reading the shape of its block would load the
        // chunk synchronously
        if (block == null || !block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) {
            return;
        }
        // A chopped log is a barrier and a stump is air: their paint lies on the cubes of the stages
        Set<String> present = resolver.partIds(shaped.apply(block));
        for (Display display : displays) {
            String partId = storage.readPartId(display);
            if (display.isValid() && partId != null && !present.contains(partId)) {
                display.remove();
            }
        }
    }

    private record BlockKey(UUID world, int x, int y, int z) {
        static BlockKey of(Block block) {
            return new BlockKey(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }
    }
}
