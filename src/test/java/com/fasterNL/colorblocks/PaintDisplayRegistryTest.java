package com.fasterNL.colorblocks;

import com.fasterNL.colorblocks.PaintDisplayRegistry.SurfaceUsage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.fasterNL.colorblocks.PaintDisplayRegistry.needsMaintenance;
import static com.fasterNL.colorblocks.PaintDisplayRegistry.surfacesToRemove;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaintDisplayRegistryTest {

    private static SurfaceUsage surface(long createdAt, int displays) {
        return new SurfaceUsage(createdAt, displays);
    }

    @Test
    void restartWithoutLimitSkipsTheSecondlyScan() {
        assertFalse(needsMaintenance(ColorBlockLifetime.restart(), 0));
    }

    @Test
    void infinityWithoutLimitSkipsTheSecondlyScan() {
        assertFalse(needsMaintenance(ColorBlockLifetime.parse("infinity").orElseThrow(), 0));
    }

    @Test
    void secondsLifetimeKeepsTheScan() {
        assertTrue(needsMaintenance(ColorBlockLifetime.parse(300).orElseThrow(), 0));
    }

    @Test
    void limitKeepsTheScan() {
        assertTrue(needsMaintenance(ColorBlockLifetime.restart(), 5000));
    }

    @Test
    void paintWithinTheLimitStays() {
        assertEquals(List.of(), surfacesToRemove(List.of(surface(1, 50), surface(2, 50)), 100));
    }

    @Test
    void oldestWholeSurfacesMakeRoomUntilTheLimitFits() {
        List<SurfaceUsage> surfaces = List.of(surface(1, 50), surface(2, 30), surface(3, 40));

        assertEquals(List.of(0), surfacesToRemove(surfaces, 100));
        assertEquals(List.of(0, 1), surfacesToRemove(surfaces, 50));
    }

    @Test
    void surfaceLargerThanTheLimitKeepsItselfAndRemovesOlderPaint() {
        assertEquals(List.of(0), surfacesToRemove(List.of(surface(1, 10), surface(5, 120)), 100));
    }

    @Test
    void loneSurfaceLargerThanTheLimitIsKept() {
        assertEquals(List.of(), surfacesToRemove(List.of(surface(5, 120)), 100));
    }

    @Test
    void ageDecidesTheOrderNotThePositionInTheList() {
        List<SurfaceUsage> surfaces = List.of(surface(3, 10), surface(1, 10), surface(2, 10));

        assertEquals(List.of(1, 2), surfacesToRemove(surfaces, 15));
    }

    @Test
    void equalAgeKeepsTheLaterSurface() {
        assertEquals(List.of(0), surfacesToRemove(List.of(surface(7, 10), surface(7, 10)), 10));
    }

    @Test
    void zeroLimitRemovesNothing() {
        assertEquals(List.of(), surfacesToRemove(List.of(surface(1, 100), surface(2, 100)), 0));
    }
}
