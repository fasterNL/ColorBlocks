package com.fasterNL.colorblocks;

import org.bukkit.GameMode;
import org.junit.jupiter.api.Test;

import static com.fasterNL.colorblocks.BuildPermission.gameModeAllowsBuilding;
import static com.fasterNL.colorblocks.BuildPermission.underSpawnProtection;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildPermissionTest {

    @Test
    void survivalAndCreativeMayBuild() {
        assertTrue(gameModeAllowsBuilding(GameMode.SURVIVAL));
        assertTrue(gameModeAllowsBuilding(GameMode.CREATIVE));
    }

    @Test
    void adventureAndSpectatorMayNotBuild() {
        assertFalse(gameModeAllowsBuilding(GameMode.ADVENTURE));
        assertFalse(gameModeAllowsBuilding(GameMode.SPECTATOR));
    }

    @Test
    void blockInsideTheSpawnSquareIsProtected() {
        assertTrue(underSpawnProtection(16, true, false, false, 10, 3));
        assertTrue(underSpawnProtection(16, true, false, false, 16, 16));
    }

    @Test
    void blockOutsideTheSpawnSquareIsFree() {
        assertFalse(underSpawnProtection(16, true, false, false, 17, 0));
    }

    @Test
    void operatorsIgnoreSpawnProtection() {
        assertFalse(underSpawnProtection(16, true, false, true, 0, 0));
    }

    @Test
    void serverWithoutOperatorsHasNoSpawnProtection() {
        assertFalse(underSpawnProtection(16, true, true, false, 0, 0));
    }

    @Test
    void otherWorldsAndZeroRadiusHaveNoSpawnProtection() {
        assertFalse(underSpawnProtection(16, false, false, false, 0, 0));
        assertFalse(underSpawnProtection(0, true, false, false, 0, 0));
    }
}
