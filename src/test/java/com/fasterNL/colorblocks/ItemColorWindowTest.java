package com.fasterNL.colorblocks;

import org.bukkit.DyeColor;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ItemColorWindowTest {

    @Test
    void everyDyeHasItsOwnSlotInTheTopTwoRows() {
        for (DyeColor dye : DyeColor.values()) {
            int slot = ItemColorWindow.dyeSlot(dye);
            assertTrue(slot < 18, dye + " in slot " + slot);
            assertEquals(Optional.of(dye), ItemColorWindow.dyeAt(slot));
        }
    }

    @Test
    void theLastColumnAndTheButtonsAreNotDyes() {
        assertEquals(0, ItemColorWindow.dyeSlot(DyeColor.WHITE));
        assertEquals(16, ItemColorWindow.dyeSlot(DyeColor.BLACK));
        for (int slot : new int[]{8, 17, 18, 27, 31, -1}) {
            assertTrue(ItemColorWindow.dyeAt(slot).isEmpty(), "slot " + slot);
        }
    }
}
