package com.fasterNL.colorblocks;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlatformTest {

    @Test
    void spigotGetsChatColorsAsSectionCodes() {
        assertEquals("§8[§aColorBlocks§8] §7Gave §fbrush",
                SpigotPlatform.legacy(Chat.success("Gave ", Chat.value("brush"))));
    }

    @Test
    void spigotGetsOtherColorsInTheHexFormOfCraftBukkit() {
        assertEquals("§7Picked color §x§1§2§3§4§a§b#1234AB",
                SpigotPlatform.legacy(Text.of("Picked color ", Text.GRAY).then("#1234AB", 0x1234AB)));
    }

    // CraftBukkit reads a reset as "not italic". A span without a color starts from a reset too, or it would take the
    // color before it
    @Test
    void spigotUprightTextStartsWithAResetAndColorlessSpansDoNotInheritColors() {
        assertEquals("§r§fName", SpigotPlatform.legacy(Text.of("Name", Text.WHITE).upright()));
        assertEquals("§cred§rplain", SpigotPlatform.legacy(Text.of("red", Text.RED).then("plain", Text.NO_COLOR)));
        assertEquals("§ca\n§cb", SpigotPlatform.legacy(Text.of("a", Text.RED).then("\n", Text.NO_COLOR).then("b", Text.RED)));
    }

    @Test
    void paperGetsTheSameTextAsAdventure() {
        Component upright = PaperPlatform.component(ItemMenuIcons.note("Saved at once"));
        assertEquals(TextDecoration.State.FALSE, upright.decoration(TextDecoration.ITALIC));
        assertEquals(" - Saved at once", ItemMenuIcons.note("Saved at once").plain());

        Component font = PaperPlatform.component(Text.of("x", Text.WHITE).font("colorblocks:pixels"));
        assertEquals(Key.key("colorblocks:pixels"), font.font());
        assertEquals(Component.text("plain"), PaperPlatform.component(Text.of("plain")));
    }

    @Test
    void theJoinHostDropsThePortAndTheMarkersOfModLoaders() {
        assertEquals("play.example.com", SpigotPlatform.hostOf("play.example.com:25565"));
        assertEquals("example.com", SpigotPlatform.hostOf("example.com\0FML3\0:25565"));
        assertEquals("::1", SpigotPlatform.hostOf("[::1]:25565"));
        assertEquals("localhost", SpigotPlatform.hostOf("localhost"));
        assertNull(SpigotPlatform.hostOf(":25565"));
        assertNull(SpigotPlatform.hostOf(null));
    }

    // On Spigot the JVM must never load a class of Paper or Adventure
    @Test
    void onlyThePaperPlatformNamesPaperAndAdventure() throws IOException, URISyntaxException {
        Path classes = Path.of(ColorBlocks.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<String> offenders = new ArrayList<>();
        int checked = 0;
        try (Stream<Path> files = Files.walk(classes)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                checked++;
                if (file.getFileName().toString().startsWith("PaperPlatform")) {
                    continue;
                }
                String bytes = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
                for (String api : List.of("io/papermc/", "com/destroystokyo/", "net/kyori/")) {
                    if (bytes.contains(api)) {
                        offenders.add(classes.relativize(file) + " names " + api);
                    }
                }
            }
        }
        assertTrue(checked > 40, "classes found: " + checked);
        assertEquals(List.of(), offenders);
    }
}
