package com.fasterNL.colorblocks;

import org.bukkit.inventory.EquipmentSlot;
import org.junit.jupiter.api.Test;

import static com.fasterNL.colorblocks.PaintInteractionListener.Role;
import static com.fasterNL.colorblocks.PaintInteractionListener.classify;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PaintInteractionListenerTest {

    @Test
    void brushInMainHandPaints() {
        assertEquals(Role.PAINT, classify(EquipmentSlot.HAND, true, true));
    }

    @Test
    void ordinaryItemInMainHandIsIgnored() {
        assertEquals(Role.IGNORE, classify(EquipmentSlot.HAND, false, false));
    }

    @Test
    void offHandIsDeniedWhileMainHandHoldsBrush() {
        assertEquals(Role.DENY_OFF_HAND, classify(EquipmentSlot.OFF_HAND, false, true));
    }

    @Test
    void offHandBrushNeverPaints() {
        assertEquals(Role.IGNORE, classify(EquipmentSlot.OFF_HAND, true, false));
    }
}
