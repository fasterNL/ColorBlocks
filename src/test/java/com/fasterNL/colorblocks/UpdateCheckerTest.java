package com.fasterNL.colorblocks;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UpdateCheckerTest {

    private static ConfigHistory history(String... versions) {
        return ConfigHistory.parse("{ \"versions\": [" + String.join(", ", versions) + "] }");
    }

    private static String version(String version, String min, String max) {
        return "{ \"version\": \"" + version + "\", \"minecraft\": { \"min\": \"" + min + "\", \"max\": "
                + (max == null ? "null" : "\"" + max + "\"") + " }, \"configs\": [] }";
    }

    @Test
    void historyReadsTheServerVersionsOfEachRelease() {
        ConfigHistory.Version release = history(version("1.0.0", "1.20.4", null)).versions().get(0);

        assertEquals("1.20.4", release.minecraftMin());
        assertNull(release.minecraftMax());
    }

    @Test
    void noUpdateWhenTheCurrentVersionIsTheNewest() {
        assertNull(UpdateChecker.evaluate(history(version("1.0.0", "1.20.4", null)), "1.0.0", "1.21.4"));
    }

    @Test
    void newerSupportedVersionIsAnUpdate() {
        UpdateChecker.Update update = UpdateChecker.evaluate(
                history(version("1.0.0", "1.20.4", null), version("1.1.0", "1.20.4", null)), "1.0.0", "1.21.4");

        assertEquals(new UpdateChecker.Update("1.1.0", true, "1.20.4+", "1.1.0"), update);
    }

    @Test
    void newVersionWithoutTheServerNamesTheLatestForIt() {
        UpdateChecker.Update update = UpdateChecker.evaluate(
                history(version("1.0.0", "1.20.4", null), version("2.0.0", "1.21", "1.21.4")), "1.0.0", "1.20.4");

        assertEquals(new UpdateChecker.Update("2.0.0", false, "1.21-1.21.4", "1.0.0"), update);
    }

    @Test
    void snapshotIsOlderThanItsStableRelease() {
        assertTrue(UpdateChecker.compareVersions("1.1.0-SNAPSHOT-3", "1.1.0") < 0);
        assertTrue(UpdateChecker.compareVersions("1.1.0-SNAPSHOT-3", "1.1.0-SNAPSHOT-10") < 0);
        assertTrue(UpdateChecker.compareVersions("1.1.0-SNAPSHOT-0", "1.0.0") > 0);
    }

    @Test
    void failureReasonDropsThePath() {
        assertEquals("HTTP 404", VersionSource.reason(
                new IOException("Could not download versions/history.json: HTTP 404")));
        assertEquals("history.json is not a JSON object", VersionSource.reason(
                new IllegalArgumentException("history.json is not a JSON object")));
    }

    @Test
    void infoShowsTheNewVersionLast() {
        List<Text> lines = InfoCommand.updateLines(
                new UpdateChecker.Update("2.0.0", false, "1.21-1.21.4", null), "1.0.0", "1.20.4");

        assertEquals(List.of(
                "",
                "Worth knowing:",
                "- New version 2.0.0, installed 1.0.0",
                "  Needs Minecraft 1.21-1.21.4. Latest for 1.20.4: none"
        ), lines.stream().map(Text::plain).toList());
        assertEquals(List.of(), InfoCommand.updateLines(null, "1.0.0", "1.20.4"));
    }
}
