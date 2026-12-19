package com.fasterNL.colorblocks;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.Plugin;

import java.util.OptionalLong;
import java.util.Set;
import java.util.logging.Logger;

public record ColorBlocksSettings(
        ColorType colorType,
        int pixelsPerSurface,
        ColorBlockLifetime colorBlockLifetime,
        int maxColorBlocks,
        double surfaceOffset,
        String resourcePackFont,
        String resourcePackPixelGlyph,
        String resourcePackEmptyGlyph,
        String resourcePackNegativeAdvanceGlyph,
        int resourcePackGlyphAdvance,
        boolean bstatsData,
        boolean packServer,
        boolean updateCheck
) {

    private static final int DEFAULT_PIXELS_PER_SURFACE = 16;
    private static final int MAX_PIXELS_PER_SURFACE = 64;
    private static final int DEFAULT_MAX_COLOR_BLOCKS = 5000;
    private static final Set<String> KNOWN_OPTIONS = Set.of(
            "color_type",
            "pixels_per_surface",
            "color_block_lifetime",
            "max_color_blocks",
            "bstats_data",
            "pack_server",
            "update_check",
            ConfigUpdater.VERSION_KEY
    );

    /**
     * For a server that cannot give text the font of the pack. The codes are from the supplementary private use area,
     * other packs put their glyphs in the basic one
     */
    ColorBlocksSettings withDefaultFontGlyphs() {
        return new ColorBlocksSettings(
                colorType,
                pixelsPerSurface,
                colorBlockLifetime,
                maxColorBlocks,
                surfaceOffset,
                "minecraft:default",
                new String(Character.toChars(0xF0000)),
                new String(Character.toChars(0xF0001)),
                new String(Character.toChars(0xF0002)),
                resourcePackGlyphAdvance,
                bstatsData,
                packServer,
                updateCheck
        );
    }

    public static ColorBlocksSettings load(Plugin plugin) {
        return load(plugin.getConfig(), plugin.getLogger());
    }

    static ColorBlocksSettings load(FileConfiguration config, Logger logger) {
        // Or a typo in an option name silently keeps the default value
        for (String key : config.getKeys(false)) {
            if (!KNOWN_OPTIONS.contains(key)) {
                logger.warning("Unknown key '" + key + "' in config.yml is ignored");
            }
        }

        String rawColorType = config.getString("color_type", ColorType.DEFAULT.configValue());
        ColorType colorType = ColorType.fromConfig(rawColorType).orElseGet(() -> {
            logger.warning("Invalid color_type '" + rawColorType + "'. Expected default or resourcepack; using default");
            return ColorType.DEFAULT;
        });

        int pixelsPerSurface = integerOption(
                config,
                logger,
                "pixels_per_surface",
                DEFAULT_PIXELS_PER_SURFACE,
                1,
                MAX_PIXELS_PER_SURFACE,
                "an integer from 1 to " + MAX_PIXELS_PER_SURFACE
        );

        Object rawLifetime = config.get("color_block_lifetime", "restart");
        ColorBlockLifetime lifetime = ColorBlockLifetime.parse(rawLifetime).orElseGet(() -> {
            logger.warning("Invalid color_block_lifetime '" + rawLifetime
                    + "'. Expected restart, infinity or <seconds>; using restart");
            return ColorBlockLifetime.restart();
        });

        int maxColorBlocks = integerOption(
                config,
                logger,
                "max_color_blocks",
                DEFAULT_MAX_COLOR_BLOCKS,
                0,
                Integer.MAX_VALUE,
                "an integer from 0"
        );

        // "false" in quotes or a typo must not silently keep statistics on
        Object rawBstatsData = config.get("bstats_data", true);
        boolean bstatsData = true;
        if (rawBstatsData instanceof Boolean value) {
            bstatsData = value;
        } else {
            logger.warning("Invalid bstats_data '" + rawBstatsData + "'. Expected true or false; using true");
        }

        Object rawPackServer = config.get("pack_server", false);
        boolean packServer = false;
        if (rawPackServer instanceof Boolean value) {
            packServer = value;
        } else {
            logger.warning("Invalid pack_server '" + rawPackServer + "'. Expected true or false; using false");
        }

        Object rawUpdateCheck = config.get("update_check", true);
        boolean updateCheck = true;
        if (rawUpdateCheck instanceof Boolean value) {
            updateCheck = value;
        } else {
            logger.warning("Invalid update_check '" + rawUpdateCheck + "'. Expected true or false; using true");
        }

        return new ColorBlocksSettings(
                colorType,
                pixelsPerSurface,
                lifetime,
                maxColorBlocks,
                0.0001,
                "colorblocks:pixels",
                "\uE000",
                "\uE001",
                "\uE002",
                9,
                bstatsData,
                packServer,
                updateCheck
        );
    }

    // Bukkit getInt silently drops the fraction and replaces a non-number with the default
    private static int integerOption(
            FileConfiguration config,
            Logger logger,
            String key,
            int fallback,
            int minimum,
            int maximum,
            String requirement
    ) {
        OptionalLong value = ConfigValues.integer(config.get(key, fallback));
        if (value.isPresent()
                && value.getAsLong() >= minimum
                && value.getAsLong() <= maximum) {
            return (int) value.getAsLong();
        }
        logger.warning("Invalid " + key + " '" + config.get(key) + "'. Expected " + requirement + "; using " + fallback);
        return fallback;
    }
}
