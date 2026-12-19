package com.fasterNL.colorblocks;

import org.junit.jupiter.api.Test;

import static com.fasterNL.colorblocks.PaintSurfaceValidator.CYCLE_TICKS;
import static com.fasterNL.colorblocks.PaintSurfaceValidator.batchSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaintSurfaceValidatorTest {

    @Test
    void noPaintMeansNoWork() {
        assertEquals(0, batchSize(0, CYCLE_TICKS));
    }

    @Test
    void fewBlocksAreCheckedOnePerTick() {
        assertEquals(1, batchSize(1, CYCLE_TICKS));
        assertEquals(1, batchSize(CYCLE_TICKS, CYCLE_TICKS));
    }

    @Test
    void everyBlockIsCheckedWithinOneCycle() {
        for (int blocks : new int[]{21, 99, 5000}) {
            assertTrue(batchSize(blocks, CYCLE_TICKS) * CYCLE_TICKS >= blocks, "blocks " + blocks);
        }
        assertEquals(250, batchSize(5000, CYCLE_TICKS));
    }
}
