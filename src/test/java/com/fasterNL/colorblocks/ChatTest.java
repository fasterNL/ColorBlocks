package com.fasterNL.colorblocks;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChatTest {

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    private static NamedTextColor color(Component message, int child) {
        return (NamedTextColor) message.children().get(child).color();
    }

    @Test
    void successHasAGreenTagGrayTextAndWhiteValues() {
        Component message = PaperPlatform.component(Chat.success("Gave ", Chat.value("brush"), " to ", Chat.value("Steve")));

        assertEquals("[ColorBlocks] Gave brush to Steve", plain(message));
        assertEquals(NamedTextColor.DARK_GRAY, color(message, 0));
        assertEquals(NamedTextColor.GREEN, color(message, 1));
        assertEquals(NamedTextColor.GRAY, color(message, 3));
        assertEquals(NamedTextColor.WHITE, color(message, 4));
    }

    @Test
    void errorHasARedTag() {
        Component message = PaperPlatform.component(Chat.error("Player not found: ", Chat.value("Steve")));

        assertEquals("[ColorBlocks] Player not found: Steve", plain(message));
        assertEquals(NamedTextColor.RED, color(message, 1));
    }

    @Test
    void infoHasAYellowTag() {
        Component message = PaperPlatform.component(Chat.info("Nothing to undo"));

        assertEquals("[ColorBlocks] Nothing to undo", plain(message));
        assertEquals(NamedTextColor.YELLOW, color(message, 1));
        assertEquals(NamedTextColor.GRAY, color(message, 3));
    }

    @Test
    void countsUseThePluralForAnyNumberButOne() {
        assertEquals("1 display", Chat.count(1, "display"));
        assertEquals("0 displays", Chat.count(0, "display"));
        assertEquals("5 craft stages", Chat.count(5, "craft stage"));
    }

    @Test
    void aSkippedItemNamesTheKeyTheValueAndWhatWasExpected() throws Exception {
        YamlConfiguration items = new YamlConfiguration();
        items.loadFromString(String.join("\n",
                "broken_brush:",
                "  type: stick",
                "  material: STICK",
                "  radius: 20",
                "  color: \"#FFFFFF\"",
                "  effect: none",
                "no_color:",
                "  type: fill",
                "  material: STICK",
                "  effect: none",
                ""));

        assertEquals(List.of(
                "Invalid radius '20' in item 'broken_brush'. Expected an integer from 0 to 12; item skipped",
                "Missing color in item 'no_color'. Expected \"#RRGGBB\" or random for a stick or fill item;"
                        + " item skipped"
        ), BrushCatalog.load(items).warnings());
    }

    @Test
    void aRuleOfASectionHasNoValue() {
        InvalidValue invalid = InvalidValue.section("craft", "at least one item");

        assertEquals("Invalid craft. Expected at least one item", invalid.getMessage());
        assertEquals("Invalid craft in stage_1 of item 'brush' in recipes.yml. Expected at least one item; stage skipped",
                invalid.at("in stage_1 of item 'brush' in recipes.yml", "stage skipped"));
    }
}
