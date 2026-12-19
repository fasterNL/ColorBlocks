package com.fasterNL.colorblocks;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColorBlocksSettingsTest {

    private static final String PIXELS_MESSAGE =
            "Invalid pixels_per_surface '%s'. Expected an integer from 1 to 64; using 16";

    private final List<String> warnings = new ArrayList<>();

    private ColorBlocksSettings load(String... lines) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(String.join("\n", lines) + "\n");
        return load(config);
    }

    private ColorBlocksSettings load(YamlConfiguration config) {
        Logger logger = Logger.getLogger("ColorBlocksSettingsTest-" + UUID.randomUUID());
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                warnings.add(record.getMessage());
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        return ColorBlocksSettings.load(config, logger);
    }

    @Test
    void shippedDefaultsLoadSilently() throws Exception {
        ColorBlocksSettings settings = load(
                "color_type: default",
                "pixels_per_surface: 16",
                "color_block_lifetime: restart",
                "max_color_blocks: 5000");

        assertEquals(List.of(), warnings);
        assertEquals(ColorType.DEFAULT, settings.colorType());
        assertEquals(16, settings.pixelsPerSurface());
        assertEquals(ColorBlockLifetime.Mode.RESTART, settings.colorBlockLifetime().mode());
        assertEquals(5000, settings.maxColorBlocks());
    }

    @Test
    void bundledConfigLoadsSilently() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        try (Reader reader = new InputStreamReader(
                ColorBlocksSettingsTest.class.getResourceAsStream("/config.yml"),
                StandardCharsets.UTF_8
        )) {
            config.load(reader);
        }

        ColorBlocksSettings settings = load(config);

        assertEquals(List.of(), warnings);
        assertTrue(settings.bstatsData());
    }

    @Test
    void bstatsDataIsOnWithoutTheKey() throws Exception {
        assertTrue(load("color_type: default").bstatsData());
        assertEquals(List.of(), warnings);
    }

    @Test
    void bstatsDataFalseTurnsStatisticsOff() throws Exception {
        assertFalse(load("bstats_data: false").bstatsData());
        assertEquals(List.of(), warnings);
    }

    @Test
    void quotedBstatsDataWarnsAndStaysOn() throws Exception {
        ColorBlocksSettings settings = load("bstats_data: \"false\"");

        assertEquals(List.of("Invalid bstats_data 'false'. Expected true or false; using true"), warnings);
        assertTrue(settings.bstatsData());
    }

    @Test
    void updateCheckIsOnWithoutTheKey() throws Exception {
        assertTrue(load("color_type: default").updateCheck());
        assertFalse(load("update_check: false").updateCheck());
        assertEquals(List.of(), warnings);
    }

    @Test
    void quotedUpdateCheckWarnsAndStaysOn() throws Exception {
        ColorBlocksSettings settings = load("update_check: \"false\"");

        assertEquals(List.of("Invalid update_check 'false'. Expected true or false; using true"), warnings);
        assertTrue(settings.updateCheck());
    }

    @Test
    void textPixelsPerSurfaceWarnsAndUsesDefault() throws Exception {
        ColorBlocksSettings settings = load("pixels_per_surface: abc");

        assertEquals(List.of(String.format(PIXELS_MESSAGE, "abc")), warnings);
        assertEquals(16, settings.pixelsPerSurface());
    }

    @Test
    void fractionalPixelsPerSurfaceWarns() throws Exception {
        load("pixels_per_surface: 16.7");

        assertEquals(List.of(String.format(PIXELS_MESSAGE, "16.7")), warnings);
    }

    @Test
    void textMaxColorBlocksWarnsAndUsesDefault() throws Exception {
        ColorBlocksSettings settings = load("max_color_blocks: \"many\"");

        assertEquals(List.of("Invalid max_color_blocks 'many'. Expected an integer from 0; using 5000"), warnings);
        assertEquals(5000, settings.maxColorBlocks());
    }

    @Test
    void fractionalLifetimeWarnsAndUsesRestart() throws Exception {
        ColorBlocksSettings settings = load("color_block_lifetime: 1.5");

        assertEquals(List.of("Invalid color_block_lifetime '1.5'. Expected restart, infinity or <seconds>;"
                + " using restart"), warnings);
        load("color_block_lifetime: seconds:300");
        assertEquals("Invalid color_block_lifetime 'seconds:300'. Expected restart, infinity or <seconds>;"
                + " using restart", warnings.get(warnings.size() - 1));
        assertEquals(ColorBlockLifetime.Mode.RESTART, settings.colorBlockLifetime().mode());
    }

    @Test
    void wholeSecondsStillParse() throws Exception {
        ColorBlocksSettings settings = load("color_block_lifetime: 300");

        assertEquals(List.of(), warnings);
        assertEquals(300, settings.colorBlockLifetime().seconds());
    }

    @Test
    void packServerIsOffWithoutTheKey() throws Exception {
        assertFalse(load("color_type: default").packServer());
        assertEquals(List.of(), warnings);
    }

    @Test
    void packServerIsTrueOrFalse() throws Exception {
        assertTrue(load("pack_server: true").packServer());
        assertEquals(List.of(), warnings);
    }

    @Test
    void invalidPackServerWarnsAndStaysOff() throws Exception {
        assertFalse(load("pack_server: 8080").packServer());
        assertEquals(List.of("Invalid pack_server '8080'. Expected true or false; using false"), warnings);
    }

    @Test
    void unknownOptionIsReported() throws Exception {
        ColorBlocksSettings settings = load("pixel_per_surface: 8");

        assertEquals(List.of("Unknown key 'pixel_per_surface' in config.yml is ignored"), warnings);
        assertEquals(16, settings.pixelsPerSurface());
    }
}
