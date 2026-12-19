package com.fasterNL.colorblocks;

import java.util.Objects;

/** Other plugins get it from the ServicesManager of Bukkit */
public final class ColorBlocksApi {

    private final ColorBlocks plugin;

    ColorBlocksApi(ColorBlocks plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
    }

    public String getVersion() {
        return plugin.getPlatform().pluginVersion(plugin);
    }

    public boolean isDebugEnabled() {
        return false;
    }

    public ColorType getColorType() {
        return plugin.getPluginSettings().colorType();
    }
}
