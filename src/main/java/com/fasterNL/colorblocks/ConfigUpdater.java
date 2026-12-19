package com.fasterNL.colorblocks;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * config_version is "NOW:START": NOW is the plugin version of the descriptions and keys, START of the initial values
 *
 * A value is outdated while it equals the config of START and the plugin changed it since. A value set on the server
 * stays, a change the server has not taken keeps START behind NOW
 *
 * The entries of items.yml and recipes.yml belong to the server: only history.json names their new keys, and nothing is
 * removed
 */
final class ConfigUpdater {

    static final String CONFIG_FILE = "config.yml";
    static final List<String> CONFIGS = List.of(CONFIG_FILE, "items.yml", "recipes.yml");
    static final String VERSION_KEY = "config_version";
    private static final String LEGACY_FOLDER = "legacy_configs";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    enum Action { RESET, ALL, NEW, DESCRIPTION, VALUE, LANGUAGE }

    /** key is set for new and outdated, language for language */
    record Request(String config, Action action, String key, String language) {
    }

    /** A single version stands for both */
    record Versions(String now, String start) {

        static Versions parse(String raw) {
            if (raw == null) {
                return null;
            }
            String value = raw.strip();
            if (value.length() >= 2 && (value.startsWith("\"") || value.startsWith("'"))) {
                value = value.substring(1, value.length() - 1).strip();
            }
            if (value.isEmpty()) {
                return null;
            }
            int colon = value.indexOf(':');
            return colon < 0 ? new Versions(value, value)
                    : new Versions(value.substring(0, colon).strip(), value.substring(colon + 1).strip());
        }

        String text() {
            return "\"" + now + ":" + start + "\"";
        }
    }

    /** olds are the configs of START. olds and history are empty when nothing needs them */
    record Context(Map<String, ConfigText> files, Map<String, ConfigText> templates, Map<String, ConfigText> olds,
                   ConfigHistory history) {

        Versions fileVersions(String config) {
            ConfigText file = files.get(config);
            return file == null ? null : versions(file);
        }

        Versions templateVersions(String config) {
            ConfigText template = templates.get(config);
            return template == null ? null : versions(template);
        }

        Context with(String config, ConfigText text) {
            Map<String, ConfigText> copy = new LinkedHashMap<>(files);
            copy.put(config, text);
            return new Context(copy, templates, olds, history);
        }
    }

    /** addedKnown and valuesKnown are false when versions/ was not read for them */
    record Plan(List<String> added, boolean addedKnown, List<String> descriptions, List<String> values,
                boolean valuesKnown, List<String> removed, boolean header) {

        boolean empty() {
            return added.isEmpty() && descriptions.isEmpty() && values.isEmpty() && removed.isEmpty() && !header;
        }
    }

    /** kind is success, info or error */
    record Outcome(String kind, Object... parts) {
    }

    /** refusal explains why nothing changes */
    record Edit(Map<String, ConfigText> files, Outcome refusal) {
    }

    private ConfigUpdater() {
    }

    /** The top-level keys of items.yml and recipes.yml belong to the server */
    static boolean holdsData(String config) {
        return !config.equals(CONFIG_FILE);
    }

    static Path file(Plugin plugin, String config) {
        return plugin.getDataFolder().toPath().resolve(config);
    }

    static ConfigText jarTemplate(Plugin plugin, String config) throws IOException {
        try (InputStream input = plugin.getResource(config)) {
            if (input == null) {
                throw new IOException(config + " is missing in the plugin jar");
            }
            return ConfigText.parse(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    static ConfigText read(Plugin plugin, String config) throws IOException {
        return ConfigText.parse(Files.readString(file(plugin, config), StandardCharsets.UTF_8));
    }

    static Map<String, ConfigText> readAll(Plugin plugin) throws IOException {
        Map<String, ConfigText> files = new LinkedHashMap<>();
        for (String config : CONFIGS) {
            if (Files.isRegularFile(file(plugin, config))) {
                files.put(config, read(plugin, config));
            }
        }
        return files;
    }

    static Map<String, ConfigText> jarTemplates(Plugin plugin) throws IOException {
        Map<String, ConfigText> templates = new LinkedHashMap<>();
        for (String config : CONFIGS) {
            templates.put(config, jarTemplate(plugin, config));
        }
        return templates;
    }

    /** null when the config has no config_version */
    static Versions versions(ConfigText text) {
        return Versions.parse(text.entry(VERSION_KEY).map(ConfigText.Entry::value).orElse(null));
    }

    /** Downloads from versions/, so it runs off the main thread */
    static Context prepare(Map<String, ConfigText> files, Map<String, ConfigText> jars, Request request,
                           VersionSource source) throws IOException {
        Map<String, ConfigText> templates = new LinkedHashMap<>();
        for (Map.Entry<String, ConfigText> jar : jars.entrySet()) {
            String config = jar.getKey();
            Versions jarVersions = versions(jar.getValue());
            if (jarVersions == null) {
                throw new IOException(config + " of the plugin jar has no " + VERSION_KEY);
            }
            ConfigText file = files.get(config);
            String language = request.action() == Action.LANGUAGE && request.config().equals(config)
                    ? request.language() : file == null ? "en" : file.language();
            templates.put(config, language.equals("en") ? jar.getValue()
                    : ConfigText.parse(source.read(VersionSource.configPath(config, language, jarVersions.now()))));
        }
        String config = request.config();
        Versions current = versions(jars.get(config));
        ConfigText file = files.get(config);
        Versions fileVersions = file == null ? null : versions(file);
        boolean behind = fileVersions != null && (ConfigHistory.compare(fileVersions.now(), current.now()) < 0
                || ConfigHistory.compare(fileVersions.start(), current.now()) < 0);
        if (!behind || request.action() == Action.RESET) {
            return new Context(files, templates, Map.of(), null);
        }
        ConfigHistory history;
        try {
            history = ConfigHistory.parse(source.read(VersionSource.HISTORY));
        } catch (IllegalArgumentException exception) {
            throw new IOException("versions/history.json cannot be read: " + exception.getMessage(), exception);
        }
        Map<String, ConfigText> olds = new LinkedHashMap<>();
        boolean values = request.action() == Action.ALL || request.action() == Action.VALUE;
        if (values && ConfigHistory.compare(fileVersions.start(), current.now()) < 0) {
            olds.put(config, ConfigText.parse(source.read(
                    VersionSource.configPath(config, "en", fileVersions.start()))));
        }
        return new Context(files, templates, olds, history);
    }

    static Plan plan(String config, Context context) {
        ConfigText file = context.files().get(config);
        ConfigText template = context.templates().get(config);
        Versions fileVersions = context.fileVersions(config);
        Versions templateVersions = context.templateVersions(config);
        List<String> descriptions = new ArrayList<>();
        for (String key : template.keys()) {
            if (file.has(key) && !file.entry(key).orElseThrow().description()
                    .equals(template.entry(key).orElseThrow().description())) {
                descriptions.add(key);
            }
        }
        List<String> added;
        boolean addedKnown = true;
        if (!holdsData(config)) {
            added = template.keys().stream().filter(key -> !file.has(key)).toList();
        } else if (fileVersions == null || templateVersions == null
                || ConfigHistory.compare(fileVersions.now(), templateVersions.now()) >= 0) {
            // Files without config_version have no known origin: a missing item may be deleted on purpose
            added = List.of();
        } else if (context.history() == null) {
            added = List.of();
            addedKnown = false;
        } else {
            added = context.history().addedKeys(config, fileVersions.now(), templateVersions.now()).stream()
                    .map(ConfigHistory.Change::key)
                    .filter(key -> template.has(key) && !file.has(key))
                    .distinct()
                    .toList();
        }
        List<String> values = List.of();
        boolean valuesKnown = true;
        if (fileVersions != null && templateVersions != null
                && ConfigHistory.compare(fileVersions.start(), templateVersions.now()) < 0) {
            ConfigText old = context.olds().get(config);
            if (old == null || context.history() == null) {
                valuesKnown = false;
            } else {
                values = values(config, file, template, old, context.history(), fileVersions.start(),
                        templateVersions.now());
            }
        }
        List<String> removed = holdsData(config) ? List.of()
                : file.keys().stream().filter(key -> !template.has(key)).toList();
        return new Plan(added, addedKnown, List.copyOf(descriptions), values, valuesKnown, removed,
                !file.header().equals(template.header()));
    }

    // Changed by the plugin after START, while the file still has the value of START
    private static List<String> values(String config, ConfigText file, ConfigText template, ConfigText old,
                                       ConfigHistory history, String start, String now) {
        Set<String> keys = new LinkedHashSet<>();
        for (ConfigHistory.Change change : history.valueChanges(config, start, now)) {
            String key = change.key();
            if (key.equals(VERSION_KEY) || !file.has(key) || !template.has(key) || !old.has(key)) {
                continue;
            }
            String fileValue = file.entry(key).orElseThrow().content();
            String oldValue = old.entry(key).orElseThrow().content();
            String newValue = template.entry(key).orElseThrow().content();
            if (fileValue.equals(oldValue) && !newValue.equals(oldValue)) {
                keys.add(key);
            }
        }
        return List.copyOf(keys);
    }

    /** Compares with the jar only: the startup check runs without versions/ */
    static boolean isOutdated(Plugin plugin, String config) {
        try {
            if (!Files.isRegularFile(file(plugin, config))) {
                return false;
            }
            Map<String, ConfigText> files = readAll(plugin);
            Map<String, ConfigText> jars = jarTemplates(plugin);
            Context context = new Context(files, jars, Map.of(), null);
            Versions fileVersions = context.fileVersions(config);
            Versions jarVersions = context.templateVersions(config);
            if (fileVersions == null || jarVersions == null
                    || ConfigHistory.compare(fileVersions.now(), jarVersions.now()) < 0
                    || ConfigHistory.compare(fileVersions.start(), jarVersions.now()) < 0) {
                return true;
            }
            ConfigText file = files.get(config);
            if (file.language().equals("en")) {
                return !plan(config, context).empty();
            }
            return !holdsData(config) && !new LinkedHashSet<>(file.keys()).equals(new LinkedHashSet<>(jars.get(config).keys()));
        } catch (IOException exception) {
            return false;
        }
    }

    static Edit edit(Request request, Context context) {
        String config = request.config();
        ConfigText file = context.files().get(config);
        ConfigText template = context.templates().get(config);
        Plan plan = plan(config, context);
        String key = request.key();
        ConfigText result = switch (request.action()) {
            case RESET -> template;
            case ALL -> plan.empty() ? null : all(file, template, plan);
            case NEW -> plan.added().contains(key) ? addKey(file, template, key) : null;
            case DESCRIPTION -> plan.descriptions().contains(key)
                    ? file.withDescription(key, template.entry(key).orElseThrow().description()) : null;
            case VALUE -> plan.values().contains(key) ? file.withContent(key, template.entry(key).orElseThrow()) : null;
            case LANGUAGE -> file.language().equals(request.language()) ? null : translate(file, template);
        };
        if (result == null && request.action() != Action.ALL) {
            return new Edit(null, refusal(request));
        }
        Map<String, ConfigText> files = stamp(context.with(config, result == null ? file : result), config);
        boolean changed = files.entrySet().stream()
                .anyMatch(entry -> !entry.getValue().render().equals(context.files().get(entry.getKey()).render()));
        if (!changed) {
            return new Edit(null, new Outcome("info", config + " is up to date"));
        }
        return new Edit(files, null);
    }

    private static Outcome refusal(Request request) {
        String config = request.config();
        Chat.Value key = Chat.value(request.key());
        return switch (request.action()) {
            case NEW -> new Outcome("error", key, " is not a new key of " + config);
            case DESCRIPTION -> new Outcome("error", key, " has no outdated description in " + config);
            case VALUE -> new Outcome("error", key, " has no outdated value in " + config);
            case LANGUAGE -> new Outcome("info", config + " descriptions are already in ",
                    Chat.value(languageName(request.language())));
            default -> new Outcome("info", config + " is up to date");
        };
    }

    // In the file itself, so the comments and entries of the server stay
    private static ConfigText all(ConfigText file, ConfigText template, Plan plan) {
        ConfigText result = file.withHeader(template.header());
        for (String key : plan.descriptions()) {
            result = result.withDescription(key, template.entry(key).orElseThrow().description());
        }
        for (String key : plan.values()) {
            result = result.withContent(key, template.entry(key).orElseThrow());
        }
        for (String key : plan.added()) {
            result = addKey(result, template, key);
        }
        for (String key : plan.removed()) {
            result = result.without(key);
        }
        return result;
    }

    // After the nearest previous key of the template that the file has
    private static ConfigText addKey(ConfigText file, ConfigText template, String key) {
        String after = null;
        for (String templateKey : template.keys()) {
            if (templateKey.equals(key)) {
                break;
            }
            if (file.has(templateKey)) {
                after = templateKey;
            }
        }
        return file.withEntry(template.entry(key).orElseThrow(), after);
    }

    private static ConfigText translate(ConfigText file, ConfigText template) {
        ConfigText result = file.withHeader(template.header());
        for (String key : file.keys()) {
            if (template.has(key) && !key.equals(VERSION_KEY)) {
                result = result.withDescription(key, template.entry(key).orElseThrow().description());
            }
        }
        if (template.has(VERSION_KEY) && file.has(VERSION_KEY)) {
            result = result.withDescription(VERSION_KEY, template.entry(VERSION_KEY).orElseThrow().description());
        }
        return result;
    }

    // NOW moves once the file has no new key or outdated description, START once it has no outdated value
    static Map<String, ConfigText> stamp(Context context, String config) {
        Map<String, ConfigText> files = new LinkedHashMap<>(context.files());
        ConfigText file = files.get(config);
        Versions fileVersions = context.fileVersions(config);
        Versions templateVersions = context.templateVersions(config);
        if (file == null || fileVersions == null || templateVersions == null) {
            return files;
        }
        Plan plan = plan(config, context);
        boolean descriptionsDone = plan.addedKnown() && plan.added().isEmpty() && plan.descriptions().isEmpty();
        boolean valuesDone = plan.valuesKnown() && plan.values().isEmpty();
        String now = descriptionsDone && ConfigHistory.compare(templateVersions.now(), fileVersions.now()) > 0
                ? templateVersions.now() : fileVersions.now();
        String start = valuesDone && ConfigHistory.compare(templateVersions.start(), fileVersions.start()) > 0
                ? templateVersions.start() : fileVersions.start();
        Versions versions = new Versions(now, start);
        if (!versions.equals(fileVersions)) {
            files.put(config, file.withKeyLine(VERSION_KEY, VERSION_KEY + ": " + versions.text()));
        }
        return files;
    }

    static String languageName(String language) {
        return language.equals("ru") ? "Russian" : "English";
    }

    /** Main thread only */
    static Outcome apply(Plugin plugin, Request request, Context prepared) throws IOException {
        String config = request.config();
        Context context = new Context(readAll(plugin), prepared.templates(), prepared.olds(), prepared.history());
        if (!context.files().containsKey(config)) {
            throw new IOException(config + " is missing in the plugin folder");
        }
        Plan plan = plan(config, context);
        Edit edit = edit(request, context);
        if (edit.refusal() != null) {
            return edit.refusal();
        }
        // An edit that changes nothing is refused above
        String text = edit.files().get(config).render();
        verify(config, text, context.files().get(config).render(), allowedChanges(request, plan));
        String legacy = write(plugin, config, text);
        Chat.Value key = Chat.value(request.key());
        Chat.Value oldFile = Chat.value(legacy);
        return switch (request.action()) {
            case RESET -> success(oldFile, config + " is reset.");
            case ALL -> success(oldFile, config + " updated: ",
                    Chat.value(Chat.count(plan.descriptions().size(), "description")), ", ",
                    Chat.value(Chat.count(plan.values().size(), "value")), ", ",
                    Chat.value(Chat.count(plan.added().size(), "new key")),
                    holdsData(config) ? "" : ", ",
                    holdsData(config) ? "" : Chat.value(plan.removed().size() + " removed"
                            + (plan.removed().isEmpty() ? "" : " (" + String.join(", ", plan.removed()) + ")")),
                    ".");
            case NEW -> success(oldFile, "Added ", key, " to " + config + ".");
            case DESCRIPTION -> success(oldFile, "Description of ", key, " updated.");
            case VALUE -> success(oldFile, "Value of ", key, " updated.");
            case LANGUAGE -> success(oldFile, config + " descriptions are now in ",
                    Chat.value(languageName(request.language())), ".");
        };
    }

    private static Outcome success(Chat.Value oldFile, Object... parts) {
        Object[] all = Arrays.copyOf(parts, parts.length + 2);
        all[parts.length] = " Old file: ";
        all[parts.length + 1] = oldFile;
        return new Outcome("success", all);
    }

    // Every other value of the file must stay
    private static Set<String> allowedChanges(Request request, Plan plan) {
        Set<String> allowed = new LinkedHashSet<>(List.of(VERSION_KEY));
        switch (request.action()) {
            case RESET -> allowed.add("*");
            case ALL -> {
                allowed.addAll(plan.values());
                allowed.addAll(plan.removed());
            }
            case VALUE -> allowed.add(request.key());
            default -> {
            }
        }
        return allowed;
    }

    private static String write(Plugin plugin, String config, String text) throws IOException {
        Path file = file(plugin, config);
        Path legacyFolder = plugin.getDataFolder().toPath().resolve(LEGACY_FOLDER);
        Files.createDirectories(legacyFolder);
        String legacyName = config.replace(".yml", "") + "-" + plugin.getDescription().getVersion() + "-"
                + LocalDateTime.now().format(STAMP) + ".yml";
        Path written = file.resolveSibling(config + ".new");
        Files.writeString(written, text, StandardCharsets.UTF_8);
        Files.copy(file, legacyFolder.resolve(legacyName), StandardCopyOption.REPLACE_EXISTING);
        Files.move(written, file, StandardCopyOption.REPLACE_EXISTING);
        return LEGACY_FOLDER + "/" + legacyName;
    }

    /** The result must be valid YAML and keep every value outside the allowed keys and their sections */
    static void verify(String config, String result, String current, Set<String> allowed) throws IOException {
        YamlConfiguration updated = new YamlConfiguration();
        YamlConfiguration source = new YamlConfiguration();
        try {
            updated.loadFromString(result);
            source.loadFromString(current);
        } catch (InvalidConfigurationException exception) {
            throw new IOException("the updated " + config + " is not valid YAML: " + exception.getMessage(), exception);
        }
        if (allowed.contains("*")) {
            return;
        }
        for (String path : source.getKeys(true)) {
            String root = path.contains(".") ? path.substring(0, path.indexOf('.')) : path;
            if (allowed.contains(root) || source.isConfigurationSection(path)) {
                continue;
            }
            if (!Objects.equals(updated.get(path), source.get(path))) {
                throw new IOException("the value of " + path + " would change");
            }
        }
    }
}
