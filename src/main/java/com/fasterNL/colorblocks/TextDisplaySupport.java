package com.fasterNL.colorblocks;

import org.bukkit.Color;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;

final class TextDisplaySupport {

    private static final double MIN_CULLING_SIZE = 0.01;

    private TextDisplaySupport() {
    }

    static void configure(TextDisplay display, SurfacePlane plane) {
        display.setBillboard(Display.Billboard.FIXED);
        display.setAlignment(TextDisplay.TextAlignment.CENTER);
        display.setDefaultBackground(false);
        display.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
        display.setShadowed(false);
        display.setSeeThrough(false);
        // The light of the world, as on the block itself. null also clears a level set before
        display.setBrightness(null);
        display.setInterpolationDelay(0);
        display.setInterpolationDuration(0);
        CullingSize culling = cullingSize(plane);
        display.setDisplayWidth(culling.width());
        display.setDisplayHeight(culling.height());
        display.setPersistent(true);
        display.setInvulnerable(true);
        display.setGravity(false);
    }

    // The client culls a display by the box [x +- w/2, y..y+h, z +- w/2] around its position
    //
    // A horizontal display stretches from the anchor by height horizontally, so the width must cover its length too.
    // The height must not be zero, or the client turns culling off
    static CullingSize cullingSize(SurfacePlane plane) {
        boolean horizontal = Math.abs(plane.up().y) < 0.5f;
        double width = horizontal
                ? Math.max(plane.width(), 2.0 * plane.height())
                : plane.width();
        double height = horizontal ? MIN_CULLING_SIZE : plane.height();
        return new CullingSize(
                (float) Math.max(width, MIN_CULLING_SIZE),
                (float) Math.max(height, MIN_CULLING_SIZE)
        );
    }

    record CullingSize(float width, float height) {
    }
}
