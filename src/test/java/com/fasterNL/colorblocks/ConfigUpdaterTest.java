package com.fasterNL.colorblocks;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigUpdaterTest {

    private static final String CONFIG = "config.yml";
    private static final String ITEMS = "items.yml";

    private static final String TEMPLATE = lines(
            "#####--- config.yml ---#####",
            "",
            "# How paint is drawn",
            "color_type: default",
            "",
            "# Maximum number of displays",
            "max_color_blocks: 5000",
            "",
            "# Serves the pack",
            "pack_server: false",
            "",
            "# Service versions",
            "config_version: \"0.3.0:0.3.0\"");

    private static final String OLD = lines(
            "#####--- config.yml ---#####",
            "",
            "# How paint is drawn",
            "color_type: default",
            "",
            "# The most displays",
            "max_color_blocks: 3000",
            "",
            "# Service versions",
            "config_version: \"0.2.0:0.2.0\"");

    private static final String ITEMS_TEMPLATE = lines(
            "#####--- items.yml ---#####",
            "",
            "# Paints a spot",
            "brush:",
            "  type: stick",
            "  radius: 2",
            "",
            "# Removes paint",
            "eraser:",
            "  type: erase",
            "",
            "# Sprays paint",
            "spray_can:",
            "  type: stick",
            "",
            "# Service version",
            "config_version: \"0.3.0:0.3.0\"");

    private static final String ITEMS_OLD = lines(
            "#####--- items.yml ---#####",
            "",
            "# Paints a spot",
            "brush:",
            "  type: stick",
            "  radius: 1",
            "",
            "# Removes paint",
            "eraser:",
            "  type: erase",
            "",
            "# Service version",
            "config_version: \"0.2.0:0.2.0\"");

    private static final String HISTORY = """
            {
              "plugin": "ColorBlocks",
              "versions": [
                { "version": "0.2.0", "configs": ["config.yml", "items.yml"] },
                { "version": "0.2.1", "configs": [] },
                { "version": "0.3.0", "configs": ["config.yml", "items.yml"] }
              ],
              "new": [
                { "config": "config.yml", "key": "pack_server", "version": "0.3.0" },
                { "config": "items.yml", "key": "spray_can", "version": "0.3.0" }
              ],
              "outdated": [
                { "config": "config.yml", "key": "max_color_blocks", "change": "description", "version": "0.3.0" },
                { "config": "config.yml", "key": "max_color_blocks", "change": "value", "version": "0.3.0" },
                { "config": "items.yml", "key": "brush", "change": "value", "version": "0.3.0" }
              ]
            }
            """;

    private static String lines(String... lines) {
        return String.join("\n", lines) + "\n";
    }

    private static Map<String, ConfigText> texts(String... namesAndTexts) {
        Map<String, ConfigText> texts = new LinkedHashMap<>();
        for (int index = 0; index < namesAndTexts.length; index += 2) {
            texts.put(namesAndTexts[index], ConfigText.parse(namesAndTexts[index + 1]));
        }
        return texts;
    }

    private static ConfigUpdater.Context context(String config) {
        return new ConfigUpdater.Context(texts(CONFIG, config), texts(CONFIG, TEMPLATE), texts(CONFIG, OLD),
                ConfigHistory.parse(HISTORY));
    }

    private static ConfigUpdater.Context both(String config, String items) {
        return new ConfigUpdater.Context(texts(CONFIG, config, ITEMS, items),
                texts(CONFIG, TEMPLATE, ITEMS, ITEMS_TEMPLATE), texts(CONFIG, OLD, ITEMS, ITEMS_OLD),
                ConfigHistory.parse(HISTORY));
    }

    private static ConfigUpdater.Request request(ConfigUpdater.Action action, String key) {
        return new ConfigUpdater.Request(CONFIG, action, key, null);
    }

    private static Map<String, String> edit(ConfigUpdater.Request request, ConfigUpdater.Context context) {
        ConfigUpdater.Edit edit = ConfigUpdater.edit(request, context);
        assertNull(edit.refusal(), () -> edit.refusal() == null ? "" : Arrays.toString(edit.refusal().parts()));
        Map<String, String> rendered = new LinkedHashMap<>();
        edit.files().forEach((name, text) -> rendered.put(name, text.render()));
        return rendered;
    }

    private static String editConfig(String file, ConfigUpdater.Request request) {
        return edit(request, context(file)).get(CONFIG);
    }

    private static String bundled(String name) throws IOException {
        try (InputStream input = ConfigUpdaterTest.class.getResourceAsStream("/" + name)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void textRendersAsItWasRead() throws Exception {
        for (String name : ConfigUpdater.CONFIGS) {
            String config = bundled(name).replace("\r\n", "\n");
            assertEquals(config, ConfigText.parse(config).render(), name);
            assertEquals(config, ConfigText.parse(config.replace("\n", "\r\n")).render(), name);
        }
    }

    @Test
    void versionsAreNowAndStart() {
        assertEquals(new ConfigUpdater.Versions("0.3.0", "0.2.0"), ConfigUpdater.Versions.parse("\"0.3.0:0.2.0\""));
        assertEquals(new ConfigUpdater.Versions("0.2.0", "0.2.0"), ConfigUpdater.Versions.parse("0.2.0"));
        assertNull(ConfigUpdater.Versions.parse(null));
        assertEquals("\"0.3.0:0.2.0\"", new ConfigUpdater.Versions("0.3.0", "0.2.0").text());
    }

    @Test
    void planFindsNewKeysDescriptionsValuesAndRemovedKeys() {
        ConfigUpdater.Plan plan = ConfigUpdater.plan(CONFIG,
                context(OLD.replace("color_type: default", "color_type: default\nold_key: 1")));

        assertEquals(List.of("pack_server"), plan.added());
        assertEquals(List.of("max_color_blocks"), plan.descriptions());
        assertEquals(List.of("max_color_blocks"), plan.values());
        assertEquals(List.of("old_key"), plan.removed());
        assertFalse(plan.header());
    }

    // A value is replaced only while it equals the config of START, for all as well
    @Test
    void aValueSetOnTheServerIsNotOutdated() {
        String file = OLD.replace("max_color_blocks: 3000", "max_color_blocks: 800");

        assertEquals(List.of(), ConfigUpdater.plan(CONFIG, context(file)).values());
        assertTrue(editConfig(file, request(ConfigUpdater.Action.ALL, null)).contains("max_color_blocks: 800\n"));
        assertEquals("error", ConfigUpdater.edit(request(ConfigUpdater.Action.VALUE, "max_color_blocks"),
                context(file)).refusal().kind());
    }

    @Test
    void allBringsTheTemplateWithTheValuesOfTheServer() {
        String file = OLD.replace("color_type: default", "color_type: resourcepack\nold_key: 1");

        assertEquals(TEMPLATE.replace("color_type: default", "color_type: resourcepack"),
                editConfig(file, request(ConfigUpdater.Action.ALL, null)));
    }

    @Test
    void allOfAnUpToDateFileChangesNothing() {
        ConfigUpdater.Context context = new ConfigUpdater.Context(texts(CONFIG, TEMPLATE), texts(CONFIG, TEMPLATE),
                Map.of(), null);

        ConfigUpdater.Edit edit = ConfigUpdater.edit(request(ConfigUpdater.Action.ALL, null), context);

        assertEquals("info", edit.refusal().kind());
        assertEquals("config.yml is up to date", edit.refusal().parts()[0]);
    }

    @Test
    void newKeyGoesAfterItsNeighborAndKeepsTheOtherLines() {
        String file = OLD.replace("# How paint is drawn", "# My own note\n\n# How paint is drawn");

        assertEquals(file.replace("max_color_blocks: 3000\n",
                        "max_color_blocks: 3000\n\n# Serves the pack\npack_server: false\n"),
                editConfig(file, request(ConfigUpdater.Action.NEW, "pack_server")));
    }

    @Test
    void descriptionAndValueChangeOnlyTheirKey() {
        assertEquals(OLD.replace("# The most displays", "# Maximum number of displays"),
                editConfig(OLD, request(ConfigUpdater.Action.DESCRIPTION, "max_color_blocks")));
        // Taking the last outdated value moves START, NOW waits for the description and pack_server
        assertEquals(OLD.replace("max_color_blocks: 3000", "max_color_blocks: 5000")
                        .replace("\"0.2.0:0.2.0\"", "\"0.2.0:0.3.0\""),
                editConfig(OLD, request(ConfigUpdater.Action.VALUE, "max_color_blocks")));
    }

    // START stays while an outdated value is left, so the next versions still compare that value with START
    @Test
    void nowMovesWithDescriptionsAndStartWithValues() {
        String file = editConfig(OLD, request(ConfigUpdater.Action.NEW, "pack_server"));
        assertTrue(file.contains("config_version: \"0.2.0:0.2.0\"\n"), file);

        file = editConfig(file, request(ConfigUpdater.Action.DESCRIPTION, "max_color_blocks"));
        assertTrue(file.contains("config_version: \"0.3.0:0.2.0\"\n"), file);
        assertEquals(List.of("max_color_blocks"), ConfigUpdater.plan(CONFIG, context(file)).values());

        assertEquals(TEMPLATE, editConfig(file, request(ConfigUpdater.Action.VALUE, "max_color_blocks")));
    }

    @Test
    void refusalsNameTheKey() {
        ConfigUpdater.Edit edit = ConfigUpdater.edit(request(ConfigUpdater.Action.NEW, "color_type"), context(OLD));

        assertEquals("error", edit.refusal().kind());
        assertEquals(" is not a new key of config.yml", edit.refusal().parts()[1]);
    }

    // History names the new items, a default item is a value of its own section
    @Test
    void itemsHaveTheirOwnVersionAndKeepTheItemsOfTheServer() {
        String items = ITEMS_OLD.replace("  type: erase\n\n", "  type: erase\n\nmy_brush:\n  type: stick\n\n");
        ConfigUpdater.Context context = both(OLD, items);

        ConfigUpdater.Plan plan = ConfigUpdater.plan(ITEMS, context);
        assertEquals(List.of("spray_can"), plan.added());
        assertEquals(List.of("brush"), plan.values());
        assertEquals(List.of(), plan.removed());

        Map<String, String> result = edit(new ConfigUpdater.Request(ITEMS, ConfigUpdater.Action.ALL, null, null),
                context);
        assertEquals(lines("#####--- items.yml ---#####", "", "# Paints a spot", "brush:", "  type: stick",
                "  radius: 2", "", "# Removes paint", "eraser:", "  type: erase", "", "# Sprays paint",
                "spray_can:", "  type: stick", "", "my_brush:", "  type: stick", "", "# Service version",
                "config_version: \"0.3.0:0.3.0\""), result.get(ITEMS));
        assertEquals(OLD, result.get(CONFIG));

        Map<String, String> done = edit(request(ConfigUpdater.Action.ALL, null), both(OLD, ITEMS_OLD));
        assertEquals(TEMPLATE, done.get(CONFIG));
        assertEquals(ITEMS_OLD, done.get(ITEMS));
    }

    // The item may be deleted on purpose
    @Test
    void itemsWithoutVersionGetNoNewItems() {
        String items = ITEMS_OLD.replace("config_version: \"0.2.0:0.2.0\"\n", "");
        ConfigUpdater.Context context = new ConfigUpdater.Context(texts(CONFIG, OLD, ITEMS, items),
                texts(CONFIG, TEMPLATE, ITEMS, ITEMS_TEMPLATE), Map.of(), null);

        assertEquals(List.of(), ConfigUpdater.plan(ITEMS, context).added());
    }

    @Test
    void resetTakesTheVersionOfTheTemplate() {
        Map<String, String> result = edit(request(ConfigUpdater.Action.RESET, null), both(OLD, ITEMS_OLD));

        assertEquals(TEMPLATE, result.get(CONFIG));
        assertEquals(ITEMS_OLD, result.get(ITEMS));
    }

    @Test
    void languageSwapsTheHeaderAndDescriptionsAndKeepsValues() {
        // Unicode escapes: the published sources carry no Cyrillic
        String russian = lines("#####--- config.yml ---#####", "#  \u0422\u0435\u0440\u043c\u0438\u043d\u043e\u043b\u043e\u0433\u0438\u044f", "",
                "# \u041a\u0430\u043a \u0440\u0438\u0441\u0443\u0435\u0442\u0441\u044f \u043a\u0440\u0430\u0441\u043a\u0430", "color_type: default", "",
                "# \u041c\u0430\u043a\u0441\u0438\u043c\u0430\u043b\u044c\u043d\u043e\u0435 \u043a\u043e\u043b\u0438\u0447\u0435\u0441\u0442\u0432\u043e \u0434\u0438\u0441\u043f\u043b\u0435\u0435\u0432", "max_color_blocks: 5000", "",
                "# \u0420\u0430\u0437\u0434\u0430\u0435\u0442 \u043f\u0430\u043a", "pack_server: false", "",
                "# \u0421\u043b\u0443\u0436\u0435\u0431\u043d\u044b\u0435 \u0432\u0435\u0440\u0441\u0438\u0438", "config_version: \"0.3.0:0.3.0\"");
        String file = TEMPLATE.replace("max_color_blocks: 5000", "max_color_blocks: 700");
        ConfigUpdater.Context context = new ConfigUpdater.Context(texts(CONFIG, file), texts(CONFIG, russian),
                Map.of(), null);
        ConfigUpdater.Request request = new ConfigUpdater.Request(CONFIG, ConfigUpdater.Action.LANGUAGE, null, "ru");

        String result = edit(request, context).get(CONFIG);

        assertEquals(russian.replace("max_color_blocks: 5000", "max_color_blocks: 700"), result);
        assertEquals("ru", ConfigText.parse(result).language());
        assertEquals("info", ConfigUpdater.edit(request, new ConfigUpdater.Context(texts(CONFIG, result),
                texts(CONFIG, russian), Map.of(), null)).refusal().kind());
    }

    // The English header holds a note in Russian
    @Test
    void languageFollowsTheDescriptions() {
        String note = "#  Discord (\u043d\u0430 \u0440\u0443\u0441\u0441\u043a\u043e\u043c)";
        assertEquals("en", ConfigText.parse(TEMPLATE.replace("#####--- config.yml ---#####\n",
                "#####--- config.yml ---#####\n" + note + "\n")).language());
        assertEquals("ru", ConfigText.parse(lines("#####--- config.yml ---#####", note, "", "color_type: default"))
                .language());
        assertEquals("en", ConfigText.parse(lines("#####--- config.yml ---#####", "", "color_type: default"))
                .language());
    }

    @Test
    void requestsFollowTheCommandForms() {
        assertEquals(ConfigUpdater.Action.RESET, ColorBlocksCommand.updateRequest(args("update config.yml")).action());
        assertEquals(ConfigUpdater.Action.ALL, ColorBlocksCommand.updateRequest(args("update config.yml all")).action());
        assertEquals("items.yml", ColorBlocksCommand.updateRequest(args("update ITEMS.yml all")).config());
        assertEquals("pack_server", ColorBlocksCommand.updateRequest(args("update config.yml new pack_server")).key());
        assertEquals(ConfigUpdater.Action.VALUE,
                ColorBlocksCommand.updateRequest(args("update recipes.yml outdated brush value")).action());
        assertEquals(ConfigUpdater.Action.DESCRIPTION,
                ColorBlocksCommand.updateRequest(args("update config.yml outdated max_color_blocks description")).action());
        assertEquals("ru", ColorBlocksCommand.updateRequest(args("update config.yml language RU")).language());
        for (String wrong : List.of("update", "update plugin.yml", "update config.yml everything",
                "update config.yml language de", "update config.yml outdated max_color_blocks color",
                "update config.yml new")) {
            assertNull(ColorBlocksCommand.updateRequest(args(wrong)), wrong);
        }
    }

    private static String[] args(String command) {
        return command.split(" ");
    }

    @Test
    void aChangedValueStopsTheUpdate() throws Exception {
        IOException exception = assertThrows(IOException.class, () -> ConfigUpdater.verify(CONFIG,
                "max_color_blocks: 1", "max_color_blocks: 2", Set.of(ConfigUpdater.VERSION_KEY)));
        assertEquals("the value of max_color_blocks would change", exception.getMessage());

        ConfigUpdater.verify(ITEMS, "brush:\n  radius: 2\n", "brush:\n  radius: 1\n", Set.of("brush"));
    }

    @Test
    void historyPicksFoldersAndChangesByVersion() {
        ConfigHistory history = ConfigHistory.parse(HISTORY);

        assertEquals("0.2.0", history.configVersion("config.yml", "0.2.1").orElseThrow());
        assertEquals("0.3.0", history.configVersion("config.yml", "0.3.0-SNAPSHOT-4").orElseThrow());
        assertEquals(1, history.valueChanges("config.yml", "0.2.0", "0.3.0").size());
        assertEquals(0, history.valueChanges("config.yml", "0.3.0", "0.3.0").size());
        assertEquals("spray_can", history.addedKeys("items.yml", "0.2.0", "0.3.0").get(0).key());
        assertTrue(ConfigHistory.compare("0.10.0", "0.9.9") > 0);
        assertEquals(0, ConfigHistory.compare("0.2.0-SNAPSHOT-35", "0.2.0"));
        assertThrows(IllegalArgumentException.class, () -> ConfigHistory.parse("[]"));
    }

    // Every jar config is the en config of its config_version, the ru one matches it line by line below the header
    //
    // The working copies of the Russian configs are not published, and a clone of the public repository has no
    // versions/: the data is in floatdb
    @Test
    void versionsFolderMatchesTheJar() throws Exception {
        Assumptions.assumeTrue(Files.exists(Path.of("versions", VersionSource.HISTORY)));
        ConfigHistory history = ConfigHistory.parse(Files.readString(Path.of("versions", VersionSource.HISTORY)));
        Path russianCopies = Path.of("local", "docs", "configs-ru");
        for (String name : ConfigUpdater.CONFIGS) {
            String jar = bundled(name).replace("\r\n", "\n");
            List<String> keys = ConfigText.parse(jar).keys();
            assertEquals(ConfigUpdater.VERSION_KEY, keys.get(keys.size() - 1), name);
            ConfigUpdater.Versions versions = ConfigUpdater.versions(ConfigText.parse(jar));
            assertEquals(versions.now(), versions.start(), name);
            Path en = Path.of("versions", VersionSource.configPath(name, "en", versions.now()));
            Path ru = Path.of("versions", VersionSource.configPath(name, "ru", versions.now()));
            String russian = Files.readString(ru, StandardCharsets.UTF_8).replace("\r\n", "\n");

            assertEquals(jar, Files.readString(en, StandardCharsets.UTF_8).replace("\r\n", "\n"), name);
            if (Files.isDirectory(russianCopies)) {
                assertEquals(Files.readString(russianCopies.resolve(name.replace(".yml", "-ru.yml")),
                        StandardCharsets.UTF_8).replace("\r\n", "\n"), russian, name);
            }
            // language replaces the whole header, only the keys below it have to line up
            String[] enLines = jar.split("\n");
            String[] ruLines = russian.split("\n");
            int enHeader = ConfigText.parse(jar).header().size();
            int ruHeader = ConfigText.parse(russian).header().size();
            assertEquals(enLines.length - enHeader, ruLines.length - ruHeader, name);
            for (int index = enHeader; index < enLines.length; index++) {
                if (!enLines[index].startsWith("#")) {
                    assertEquals(enLines[index], ruLines[index - enHeader + ruHeader], name + " line " + (index + 1));
                }
            }
            assertEquals("en", ConfigText.parse(jar).language(), name);
            assertEquals("ru", ConfigText.parse(russian).language(), name);
            assertEquals(versions.now(), history.configVersion(name, versions.now()).orElseThrow(), name);
        }
    }

    // A clone of the public repository has no versions/
    @Test
    void sourceDownloadsOverHttpAndNamesAMissingFile() throws Exception {
        Map<String, String> files = Map.of(
                "/history.json", "{\"plugin\": \"ColorBlocks\"}",
                "/configs/ru/1.0.0/items-ru.yml", "brush:\n  item: STICK\n");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String file = files.get(exchange.getRequestURI().getPath());
            byte[] body = file == null ? new byte[0] : file.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(body.length > 0 ? 200 : 404, body.length > 0 ? body.length : -1);
            try (OutputStream output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.start();
        try {
            VersionSource source = new VersionSource("http://127.0.0.1:" + server.getAddress().getPort());

            assertTrue(source.read(VersionSource.HISTORY).contains("\"ColorBlocks\""));
            assertTrue(source.read(VersionSource.configPath("items.yml", "ru", "1.0.0")).contains("brush:"));
            IOException missing = assertThrows(IOException.class, () -> source.read("configs/ru/9.9.9/config-ru.yml"));
            assertEquals("Could not download versions/configs/ru/9.9.9/config-ru.yml: HTTP 404", missing.getMessage());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void infoShortensSnapshotVersions() {
        assertEquals("0.2.0-S29", InfoCommand.shortVersion("0.2.0-SNAPSHOT-29"));
        assertEquals("1.0.0", InfoCommand.shortVersion("1.0.0"));
        assertEquals("1 warning", Chat.count(1, "warning"));
        assertEquals("0 errors", Chat.count(0, "error"));
    }
}
