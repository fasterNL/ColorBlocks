package com.fasterNL.colorblocks;

import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static com.fasterNL.colorblocks.TestBlocks.box;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaintHistoryTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID WORLD = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final int RED = 0xFF0000;

    private static PaintSurfaceState state(int... pixels) {
        return new PaintSurfaceState("q", box(0, 0, 0, 1, 1, 1), BlockFace.NORTH, 2, 2, ColorType.DEFAULT, pixels);
    }

    private static PaintHistory.SurfaceChange change() {
        return PaintHistory.SurfaceChange.of(WORLD, 0, 64, 0, state(-1, -1, -1, -1), state(RED, -1, -1, -1), PLAYER);
    }

    private static PaintHistory.Stroke stroke(PaintHistory history, boolean continues) {
        PaintHistory.Stroke stroke = history.begin(PLAYER, continues);
        stroke.add(change());
        history.commit(PLAYER, stroke);
        return stroke;
    }

    @Test
    void changeKeepsOnlyTheChangedPixels() {
        PaintHistory.SurfaceChange change = PaintHistory.SurfaceChange.of(
                WORLD, 1, 2, 3, state(-1, RED, -1, 5), state(7, RED, -1, -1), PLAYER);

        assertArrayEquals(new int[]{0, 3}, change.indices());
        assertArrayEquals(new int[]{-1, 5}, change.before());
        assertArrayEquals(new int[]{7, -1}, change.after());
        assertEquals(2, change.width());
        assertEquals(PLAYER, change.author());
    }

    @Test
    void equalStatesMakeNoChange() {
        assertNull(PaintHistory.SurfaceChange.of(WORLD, 0, 0, 0, state(RED, -1, -1, -1), state(RED, -1, -1, -1), null));
    }

    @Test
    void joinedClicksAddToOneStroke() {
        PaintHistory history = new PaintHistory();

        PaintHistory.Stroke first = stroke(history, false);
        PaintHistory.Stroke joined = stroke(history, true);
        PaintHistory.Stroke separate = stroke(history, false);

        assertSame(first, joined);
        assertNotSame(first, separate);
        assertEquals(2, history.size(PLAYER));
        assertEquals(2, first.changes().size());
    }

    @Test
    void strokeWithoutChangesIsNotKept() {
        PaintHistory history = new PaintHistory();
        stroke(history, false);

        history.commit(PLAYER, history.begin(PLAYER, false));

        assertEquals(1, history.size(PLAYER));
    }

    @Test
    void onlyTheLastStrokesAreKept() {
        PaintHistory history = new PaintHistory();
        for (int index = 0; index < PaintHistory.MAX_STROKES + 5; index++) {
            stroke(history, false);
        }

        assertEquals(PaintHistory.MAX_STROKES, history.size(PLAYER));
    }

    @Test
    void takeLastGivesTheNewestFirst() {
        PaintHistory history = new PaintHistory();
        PaintHistory.Stroke older = stroke(history, false);
        PaintHistory.Stroke newer = stroke(history, false);

        assertEquals(List.of(newer, older), history.takeLast(PLAYER, 5));
        assertTrue(history.takeLast(PLAYER, 1).isEmpty());
    }

    @Test
    void anUndoneStrokeIsNotContinued() {
        PaintHistory history = new PaintHistory();
        PaintHistory.Stroke undone = stroke(history, false);
        history.takeLast(PLAYER, 1);

        assertNotSame(undone, history.begin(PLAYER, true));
    }

    @Test
    void forgetDropsThePlayer() {
        PaintHistory history = new PaintHistory();
        stroke(history, false);

        history.forget(PLAYER);

        assertEquals(0, history.size(PLAYER));
    }
}
