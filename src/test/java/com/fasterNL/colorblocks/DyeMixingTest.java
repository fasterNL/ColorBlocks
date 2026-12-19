package com.fasterNL.colorblocks;

import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DyeMixingTest {

    private static final int RED = 0xB02E26;
    private static final int YELLOW = 0xFED83D;

    @Test
    void oneDyeOnAnUncoloredItemGivesTheDyeColor() {
        assertEquals(RED, DyeMixing.mix(OptionalInt.empty(), List.of(RED)));
    }

    // The average (215, 131, 49) already has the average brightness
    @Test
    void twoDyesMixLikeLeatherArmor() {
        assertEquals(0xD78331, DyeMixing.mix(OptionalInt.empty(), List.of(RED, YELLOW)));
    }

    @Test
    void currentColorTakesPartInTheMix() {
        assertEquals(0xD78331, DyeMixing.mix(OptionalInt.of(RED), List.of(YELLOW)));
    }

    @Test
    void mixingNeedsADye() {
        assertThrows(IllegalArgumentException.class, () -> DyeMixing.mix(OptionalInt.of(RED), List.of()));
    }

    @Test
    void everyVanillaDyeIsItsOwnNearestDye() {
        for (DyeColor dye : DyeColor.values()) {
            assertEquals(dye, DyeMixing.nearest(DyeMixing.rgb(dye)), dye.name());
        }
        assertEquals(DyeColor.RED, DyeMixing.nearest(0xFF0000));
    }

    @Test
    void dyeItemsMapToTheirColors() {
        assertEquals(16, DyeMixing.DYES.size());
        assertEquals(Optional.of(DyeColor.LIGHT_BLUE), DyeMixing.dyeOf(Material.LIGHT_BLUE_DYE));
        assertEquals(Optional.empty(), DyeMixing.dyeOf(Material.STICK));
    }
}
