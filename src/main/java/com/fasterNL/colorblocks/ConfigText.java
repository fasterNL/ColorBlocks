package com.fasterNL.colorblocks;

import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The header, then top-level keys: the comment lines right above a key are its description, the indented lines under it
 * its body
 *
 * Edits keep every other line as it is, so the comments of the server stay
 */
final class ConfigText {

    private static final Pattern KEY_LINE = Pattern.compile("^([A-Za-z0-9_.-]+):(?: (.*))?$");
    private static final Pattern CYRILLIC = Pattern.compile("[\\u0400-\\u04FF]");
    private static final Pattern UNQUOTED_VERSION = Pattern.compile(
            "(?m)^" + ConfigUpdater.VERSION_KEY + ": ([^\"'\\s][^\\r\\n]*)$");
    /** before holds blank lines and comments apart from the key */
    record Entry(String key, List<String> before, List<String> description, String keyLine, List<String> body) {

        String value() {
            Matcher matcher = KEY_LINE.matcher(keyLine);
            return matcher.matches() && matcher.group(2) != null ? matcher.group(2).strip() : "";
        }

        /** A value of a section changes together with the lines under the key */
        String content() {
            return value() + "\n" + String.join("\n", body);
        }
    }

    private final List<String> header;
    private final Map<String, Entry> entries;
    private final List<String> trailer;

    private ConfigText(List<String> header, Map<String, Entry> entries, List<String> trailer) {
        this.header = List.copyOf(header);
        this.entries = entries;
        this.trailer = List.copyOf(trailer);
    }

    static ConfigText parse(String text) {
        List<String> lines = new ArrayList<>(List.of(text.replace("\r\n", "\n").split("\n", -1)));
        if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        List<Integer> keyLines = new ArrayList<>();
        for (int index = 0; index < lines.size(); index++) {
            if (KEY_LINE.matcher(lines.get(index)).matches()) {
                keyLines.add(index);
            }
        }
        Map<String, Entry> entries = new LinkedHashMap<>();
        List<String> header = new ArrayList<>();
        if (keyLines.isEmpty()) {
            header.addAll(lines);
            return new ConfigText(header, entries, List.of());
        }
        int position = 0;
        for (int number = 0; number < keyLines.size(); number++) {
            int keyIndex = keyLines.get(number);
            int descriptionStart = keyIndex;
            while (descriptionStart > position && lines.get(descriptionStart - 1).startsWith("#")) {
                descriptionStart--;
            }
            List<String> before = new ArrayList<>(lines.subList(position, descriptionStart));
            if (number == 0) {
                header.addAll(before);
                before.clear();
            }
            int bodyEnd = keyIndex + 1;
            int next = number + 1 < keyLines.size() ? keyLines.get(number + 1) : lines.size();
            while (bodyEnd < next && (lines.get(bodyEnd).startsWith(" ") || lines.get(bodyEnd).startsWith("-"))) {
                bodyEnd++;
            }
            Matcher matcher = KEY_LINE.matcher(lines.get(keyIndex));
            matcher.matches();
            entries.put(matcher.group(1), new Entry(matcher.group(1), List.copyOf(before),
                    List.copyOf(lines.subList(descriptionStart, keyIndex)), lines.get(keyIndex),
                    List.copyOf(lines.subList(keyIndex + 1, bodyEnd))));
            position = bodyEnd;
        }
        return new ConfigText(header, entries, lines.subList(position, lines.size()));
    }

    String render() {
        List<String> lines = new ArrayList<>(header);
        for (Entry entry : entries.values()) {
            lines.addAll(entry.before());
            lines.addAll(entry.description());
            lines.add(entry.keyLine());
            lines.addAll(entry.body());
        }
        lines.addAll(trailer);
        return String.join("\n", lines) + "\n";
    }

    List<String> header() {
        return header;
    }

    List<String> keys() {
        return List.copyOf(entries.keySet());
    }

    Optional<Entry> entry(String key) {
        return Optional.ofNullable(entries.get(key));
    }

    boolean has(String key) {
        return entries.containsKey(key);
    }

    /**
     * "ru" when a description has Cyrillic letters, otherwise "en". The header decides only in a file without
     * descriptions: the English header holds a note in Russian
     */
    String language() {
        List<String> comments = new ArrayList<>();
        entries.values().forEach(entry -> comments.addAll(entry.description()));
        if (comments.isEmpty()) {
            comments.addAll(header);
        }
        return comments.stream().anyMatch(line -> CYRILLIC.matcher(line).find()) ? "ru" : "en";
    }

    ConfigText withHeader(List<String> newHeader) {
        return new ConfigText(newHeader, new LinkedHashMap<>(entries), trailer);
    }

    ConfigText withDescription(String key, List<String> description) {
        Map<String, Entry> copy = new LinkedHashMap<>(entries);
        Entry entry = copy.get(key);
        copy.put(key, new Entry(key, entry.before(), List.copyOf(description), entry.keyLine(), entry.body()));
        return new ConfigText(header, copy, trailer);
    }

    ConfigText withKeyLine(String key, String keyLine) {
        Map<String, Entry> copy = new LinkedHashMap<>(entries);
        Entry entry = copy.get(key);
        copy.put(key, new Entry(key, entry.before(), entry.description(), keyLine, entry.body()));
        return new ConfigText(header, copy, trailer);
    }

    ConfigText withContent(String key, Entry from) {
        Map<String, Entry> copy = new LinkedHashMap<>(entries);
        Entry entry = copy.get(key);
        copy.put(key, new Entry(key, entry.before(), entry.description(), from.keyLine(), from.body()));
        return new ConfigText(header, copy, trailer);
    }

    /** First when after is null or missing */
    ConfigText withEntry(Entry added, String after) {
        Map<String, Entry> copy = new LinkedHashMap<>();
        if (after == null || !entries.containsKey(after)) {
            copy.put(added.key(), new Entry(added.key(), List.of(), added.description(), added.keyLine(),
                    added.body()));
            entries.forEach((key, value) -> copy.put(key, copy.size() == 1 && value.before().isEmpty()
                    ? new Entry(key, List.of(""), value.description(), value.keyLine(), value.body()) : value));
            return new ConfigText(header, copy, trailer);
        }
        Entry entry = new Entry(added.key(), List.of(""), added.description(), added.keyLine(), added.body());
        entries.forEach((key, value) -> {
            copy.put(key, value);
            if (key.equals(after)) {
                copy.put(entry.key(), entry);
            }
        });
        return new ConfigText(header, copy, trailer);
    }

    ConfigText without(String key) {
        Map<String, Entry> copy = new LinkedHashMap<>(entries);
        copy.remove(key);
        return new ConfigText(header, copy, trailer);
    }

    /**
     * As Bukkit reads it: comments and blank lines before the last blank line ahead of the first key
     *
     * Bukkit writes header lines as "# " + text and would turn the "#####" frame into "# ####"
     */
    static List<String> rawHeader(String text) {
        List<String> lines = List.of(text.replace("\r\n", "\n").split("\n", -1));
        int first = 0;
        while (first < lines.size() && (lines.get(first).startsWith("#") || lines.get(first).isBlank())) {
            first++;
        }
        int blank = -1;
        for (int index = 0; index < first; index++) {
            if (lines.get(index).isBlank()) {
                blank = index;
            }
        }
        return blank <= 0 ? List.of() : List.copyOf(lines.subList(0, blank));
    }

    /** Bukkit rewrites the frame of the header */
    static String saveKeepingHeader(YamlConfiguration config, String original) {
        keepVersionLast(config);
        List<String> header = rawHeader(original);
        if (header.isEmpty()) {
            return quoteVersion(config.saveToString());
        }
        config.options().setHeader(List.of());
        return String.join("\n", header) + "\n\n" + quoteVersion(config.saveToString());
    }

    // Bukkit writes "NOW:START" without quotes
    private static String quoteVersion(String text) {
        return UNQUOTED_VERSION.matcher(text).replaceAll(ConfigUpdater.VERSION_KEY + ": \"$1\"");
    }

    // Bukkit adds new items and crafts at the end of the file, and config_version has to stay the last key
    static void keepVersionLast(YamlConfiguration config) {
        String key = ConfigUpdater.VERSION_KEY;
        List<String> keys = new ArrayList<>(config.getKeys(false));
        if (!keys.contains(key) || keys.get(keys.size() - 1).equals(key)) {
            return;
        }
        Object value = config.get(key);
        List<String> comments = config.getComments(key);
        config.set(key, null);
        config.set(key, value);
        config.setComments(key, comments);
    }
}
