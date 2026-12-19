package com.fasterNL.colorblocks;

import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * A stroke is one click, or a line of clicks joined by smooth strokes. In memory only, forgotten when the player leaves
 */
final class PaintHistory {

    static final int MAX_STROKES = 20;

    private final Map<UUID, Deque<Stroke>> strokes = new HashMap<>();
    private final Map<UUID, Stroke> current = new HashMap<>();

    Stroke begin(UUID player, boolean continues) {
        Stroke stroke = current.get(player);
        if (!continues || stroke == null) {
            stroke = new Stroke();
            current.put(player, stroke);
        }
        return stroke;
    }

    void commit(UUID player, Stroke stroke) {
        if (stroke.changes.isEmpty()) {
            return;
        }
        Deque<Stroke> history = strokes.computeIfAbsent(player, ignored -> new ArrayDeque<>());
        if (history.peekLast() == stroke) {
            return;
        }
        history.addLast(stroke);
        while (history.size() > MAX_STROKES) {
            history.removeFirst();
        }
    }

    /** Newest first */
    List<Stroke> takeLast(UUID player, int count) {
        Deque<Stroke> history = strokes.getOrDefault(player, new ArrayDeque<>());
        List<Stroke> taken = new ArrayList<>();
        while (taken.size() < count && !history.isEmpty()) {
            taken.add(history.removeLast());
        }
        // An undone stroke is not continued by the next click
        if (taken.contains(current.get(player))) {
            current.remove(player);
        }
        return taken;
    }

    int size(UUID player) {
        Deque<Stroke> history = strokes.get(player);
        return history == null ? 0 : history.size();
    }

    void forget(UUID player) {
        strokes.remove(player);
        current.remove(player);
    }

    static final class Stroke {

        private final List<SurfaceChange> changes = new ArrayList<>();

        void add(SurfaceChange change) {
            changes.add(Objects.requireNonNull(change, "change"));
        }

        List<SurfaceChange> changes() {
            return List.copyOf(changes);
        }
    }

    // On a fallen tree x, y, z are the cell of the block in the standing pose, treeBlock is its id
    record SurfaceChange(
            UUID world,
            int x,
            int y,
            int z,
            String partId,
            BoundingBox bounds,
            BlockFace face,
            int width,
            int height,
            int[] indices,
            int[] before,
            int[] after,
            UUID author,
            UUID treeBlock
    ) {

        SurfaceChange {
            Objects.requireNonNull(world, "world");
            Objects.requireNonNull(partId, "partId");
            bounds = Objects.requireNonNull(bounds, "bounds").clone();
            Objects.requireNonNull(face, "face");
            if (indices.length != before.length || indices.length != after.length) {
                throw new IllegalArgumentException("Change arrays differ in length");
            }
        }

        // null when no pixel differs. The author is needed when undo draws a face that the stroke had erased whole
        static SurfaceChange of(
                UUID world,
                int x,
                int y,
                int z,
                PaintSurfaceState before,
                PaintSurfaceState after,
                UUID author
        ) {
            if (before.pixelWidth() != after.pixelWidth() || before.pixelHeight() != after.pixelHeight()) {
                throw new IllegalArgumentException("States of a change must share a grid");
            }
            int[] old = before.pixels();
            int[] changed = after.pixels();
            int count = 0;
            for (int index = 0; index < old.length; index++) {
                if (old[index] != changed[index]) {
                    count++;
                }
            }
            if (count == 0) {
                return null;
            }
            int[] indices = new int[count];
            int[] previous = new int[count];
            int[] next = new int[count];
            int position = 0;
            for (int index = 0; index < old.length; index++) {
                if (old[index] != changed[index]) {
                    indices[position] = index;
                    previous[position] = old[index];
                    next[position] = changed[index];
                    position++;
                }
            }
            return new SurfaceChange(
                    world,
                    x,
                    y,
                    z,
                    after.partId(),
                    after.bounds(),
                    after.face(),
                    after.pixelWidth(),
                    after.pixelHeight(),
                    indices,
                    previous,
                    next,
                    author,
                    null
            );
        }

        SurfaceChange onTreeBlock(UUID blockId) {
            return new SurfaceChange(world, x, y, z, partId, bounds, face, width, height, indices, before, after,
                    author, blockId);
        }

        @Override
        public BoundingBox bounds() {
            return bounds.clone();
        }
    }
}
