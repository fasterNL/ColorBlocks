package com.fasterNL.colorblocks;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.io.Reader;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class ColorBlocksPermissionsTest {

    private static ConfigurationSection pluginPermissions() throws Exception {
        try (Reader reader = new InputStreamReader(
                ColorBlocksPermissionsTest.class.getResourceAsStream("/plugin.yml"),
                StandardCharsets.UTF_8
        )) {
            // Permission names have dots, they must not split paths here
            YamlConfiguration config = new YamlConfiguration();
            config.options().pathSeparator('/');
            config.load(reader);
            return config.getConfigurationSection("permissions");
        }
    }

    // A node missing from plugin.yml would be op only instead of its default
    @Test
    void everyConstantNodeIsDeclaredInPluginYml() throws Exception {
        ConfigurationSection permissions = pluginPermissions();
        Set<String> constants = new TreeSet<>();
        for (Field field : ColorBlocksPermissions.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class
                    && !field.getName().endsWith("_PREFIX")) {
                field.setAccessible(true);
                constants.add((String) field.get(null));
            }
        }
        for (String node : constants) {
            assertNotNull(permissions.getConfigurationSection(node), node);
        }
        Set<String> declared = new TreeSet<>();
        for (String node : permissions.getKeys(false)) {
            if (!node.equals("colorblocks.*") && !node.equals("colorblocks.command.*")) {
                declared.add(node);
            }
        }
        assertEquals(constants, declared);
    }

    @Test
    void commandsGoToOperatorsAndItemsToEveryone() throws Exception {
        ConfigurationSection permissions = pluginPermissions();

        assertEquals("false", permissions.getString("colorblocks.*/default"));
        assertEquals("op", permissions.getString("colorblocks.command.*/default"));
        assertEquals("op", permissions.getString("colorblocks.command.item.edit/default"));
        assertEquals("true", permissions.getString("colorblocks.command.undo/default"));
        assertEquals("op", permissions.getString("colorblocks.erase.others/default"));
        assertEquals("op", permissions.getString("colorblocks.command.info/default"));
        assertEquals("op", permissions.getString("colorblocks.command.update/default"));
        assertEquals("true", permissions.getString("colorblocks.*/children/colorblocks.erase.others"));
        assertEquals("true", permissions.getString("colorblocks.use.*/default"));
        assertEquals("true", permissions.getString("colorblocks.craft.*/default"));
        assertFalse(permissions.contains("colorblocks.admin"));
    }

    @Test
    void theHighestLimitNodeCounts() {
        assertEquals(500, ColorBlocksPermissions.surfaceLimit(java.util.List.of(
                "colorblocks.limit.100", "COLORBLOCKS.LIMIT.500", "colorblocks.limit.*", "colorblocks.limit.big",
                "other.limit.900")));
        assertEquals(0, ColorBlocksPermissions.surfaceLimit(java.util.List.of("colorblocks.use.*")));
    }

    @Test
    void ownAndUnsignedPaintMayBeErasedOthersOnlyWithThePermission() {
        java.util.UUID player = java.util.UUID.randomUUID();
        java.util.UUID other = java.util.UUID.randomUUID();

        assertEquals(true, PaintCanvasManager.mayErase(player, player, false));
        assertEquals(true, PaintCanvasManager.mayErase(null, player, false));
        assertEquals(false, PaintCanvasManager.mayErase(other, player, false));
        assertEquals(true, PaintCanvasManager.mayErase(other, player, true));
    }

    @Test
    void itemNodesUseTheLowerCaseId() {
        assertEquals("colorblocks.use.red_brush", ColorBlocksPermissions.use("Red_Brush"));
        assertEquals("colorblocks.craft.red_brush", ColorBlocksPermissions.craft("red_brush"));
    }
}
