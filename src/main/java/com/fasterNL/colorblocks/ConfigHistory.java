package com.fasterNL.colorblocks;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * versions/history.json in floatdb
 *
 * Versions compare by MAJOR.FEATURE.PATCH, so a snapshot belongs to the version it leads to
 */
record ConfigHistory(List<Version> versions, List<Change> outdated, List<Change> added) {

    /**
     * configs are the ones this version changed, only they are in versions/configs/TYPE/VERSION/. An empty minecraftMin
     * or a null minecraftMax is no bound
     */
    record Version(String version, List<String> configs, String minecraftMin, String minecraftMax) {
    }

    /** change is description or value, empty for a new key */
    record Change(String config, String key, String change, String version) {
    }

    static ConfigHistory parse(String json) {
        JsonObject root;
        try {
            root = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("history.json is not a JSON object", exception);
        }
        List<Version> versions = new ArrayList<>();
        for (JsonElement element : array(root, "versions")) {
            JsonObject version = element.getAsJsonObject();
            List<String> configs = new ArrayList<>();
            array(version, "configs").forEach(config -> configs.add(config.getAsString()));
            String min = "";
            String max = null;
            if (version.get("minecraft") instanceof JsonObject minecraft) {
                min = minecraft.has("min") ? text(minecraft, "min") : "";
                max = minecraft.get("max") != null && minecraft.get("max").isJsonPrimitive()
                        ? minecraft.get("max").getAsString()
                        : null;
            }
            versions.add(new Version(text(version, "version"), List.copyOf(configs), min, max));
        }
        return new ConfigHistory(List.copyOf(versions), changes(root, "outdated"), changes(root, "new"));
    }

    private static List<Change> changes(JsonObject root, String name) {
        List<Change> changes = new ArrayList<>();
        for (JsonElement element : array(root, name)) {
            JsonObject change = element.getAsJsonObject();
            changes.add(new Change(text(change, "config"), text(change, "key"),
                    change.has("change") ? text(change, "change") : "", text(change, "version")));
        }
        return List.copyOf(changes);
    }

    private static JsonArray array(JsonObject object, String name) {
        JsonElement element = object.get(name);
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : new JsonArray();
    }

    private static String text(JsonObject object, String name) {
        JsonElement element = object.get(name);
        if (element == null || !element.isJsonPrimitive()) {
            throw new IllegalArgumentException("history.json has an entry without " + name);
        }
        return element.getAsString();
    }

    /**
     * The newest version up to the plugin version that changed the config: its folder holds the config of the plugin
     */
    Optional<String> configVersion(String config, String pluginVersion) {
        return versions.stream()
                .filter(version -> version.configs().contains(config))
                .map(Version::version)
                .filter(version -> compare(version, pluginVersion) <= 0)
                .max(ConfigHistory::compare);
    }

    List<Change> valueChanges(String config, String fileVersion, String pluginVersion) {
        return between(outdated, config, fileVersion, pluginVersion).stream()
                .filter(change -> change.change().equals("value"))
                .toList();
    }

    List<Change> addedKeys(String config, String fileVersion, String pluginVersion) {
        return between(added, config, fileVersion, pluginVersion);
    }

    private static List<Change> between(List<Change> changes, String config, String from, String to) {
        return changes.stream()
                .filter(change -> change.config().equals(config))
                .filter(change -> compare(change.version(), from) > 0 && compare(change.version(), to) <= 0)
                .sorted(Comparator.comparing(Change::version, ConfigHistory::compare))
                .toList();
    }

    /** -SNAPSHOT-N and missing parts do not count */
    static int compare(String first, String second) {
        int[] a = numbers(first);
        int[] b = numbers(second);
        for (int index = 0; index < 3; index++) {
            if (a[index] != b[index]) {
                return Integer.compare(a[index], b[index]);
            }
        }
        return 0;
    }

    private static int[] numbers(String version) {
        int[] numbers = new int[3];
        String base = version.strip();
        int snapshot = base.indexOf('-');
        if (snapshot >= 0) {
            base = base.substring(0, snapshot);
        }
        String[] parts = base.split("\\.");
        for (int index = 0; index < Math.min(3, parts.length); index++) {
            try {
                numbers[index] = Integer.parseInt(parts[index]);
            } catch (NumberFormatException exception) {
                numbers[index] = 0;
            }
        }
        return numbers;
    }
}
