package com.fasterNL.colorblocks;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ColorBlocksCommandTest {

    private static String unknown(String words) {
        return ColorBlocksCommand.unknownMenuFlag(words.split(" "));
    }

    @Test
    void menuTakesTheLongAndTheShortEditFlag() {
        assertNull(unknown("item menu"));
        assertNull(unknown("item menu --edit"));
        assertNull(unknown("item menu -e"));
    }

    @Test
    void theFirstUnknownMenuFlagIsNamed() {
        assertEquals("edit", unknown("item menu edit"));
        assertEquals("-edit", unknown("item menu -edit"));
        assertEquals("-x", unknown("item menu --edit -x -y"));
    }

    @Test
    void updateHelpNamesEveryConfigAndAction() {
        assertEquals(List.of(
                "[ColorBlocks] Usage: /cb update <config> [action]",
                " - <config>: config.yml, items.yml, recipes.yml",
                " - Without an action: resets the file, asks to repeat the command",
                " - all: updates descriptions and values, adds new keys, removes old ones",
                " - outdated <key> description|value: only one of them",
                " - new <key>: adds one key",
                " - language ru|en: language of the descriptions",
                " - Your values and items stay, except on reset"
        ), ColorBlocksCommand.updateUsage().stream().map(Text::plain).toList());
    }
}
