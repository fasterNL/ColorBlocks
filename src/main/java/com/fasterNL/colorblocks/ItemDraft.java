package com.fasterNL.colorblocks;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Saving applies only the changes to a fresh copy of items.yml */
final class ItemDraft {

    private static final Object REMOVED = new Object();

    private final Map<String, Map<String, Object>> base = new LinkedHashMap<>();
    private final Map<String, Map<String, Object>> changes = new LinkedHashMap<>();
    private final Set<String> created = new LinkedHashSet<>();
    private final Set<String> deleted = new LinkedHashSet<>();

    private ItemDraft() {
    }

    static ItemDraft of(ConfigurationSection root) {
        ItemDraft draft = new ItemDraft();
        for (String id : root.getKeys(false)) {
            ConfigurationSection section = root.getConfigurationSection(id);
            if (section != null) {
                draft.base.put(id, new LinkedHashMap<>(section.getValues(false)));
            }
        }
        return draft;
    }

    /** Items of the file, then new ones */
    List<String> ids() {
        List<String> ids = new ArrayList<>();
        for (String id : base.keySet()) {
            if (!deleted.contains(id)) {
                ids.add(id);
            }
        }
        ids.addAll(created);
        return ids;
    }

    boolean exists(String id) {
        return created.contains(id) || (base.containsKey(id) && !deleted.contains(id));
    }

    /** A deleted item of the file still takes its id. Case does not matter */
    boolean takes(String id) {
        return base.keySet().stream().anyMatch(existing -> existing.equalsIgnoreCase(id))
                || created.stream().anyMatch(existing -> existing.equalsIgnoreCase(id));
    }

    Map<String, Object> values(String id) {
        requireExisting(id);
        Map<String, Object> values = new LinkedHashMap<>(base.getOrDefault(id, Map.of()));
        changes.getOrDefault(id, Map.of()).forEach((key, value) -> {
            if (value == REMOVED) {
                values.remove(key);
            } else {
                values.put(key, value);
            }
        });
        return values;
    }

    ConfigurationSection section(String id) {
        return new MemoryConfiguration().createSection(id, values(id));
    }

    ConfigurationSection root() {
        MemoryConfiguration root = new MemoryConfiguration();
        for (String id : ids()) {
            root.createSection(id, values(id));
        }
        return root;
    }

    void set(String id, String key, Object value) {
        requireExisting(id);
        Objects.requireNonNull(value, "value");
        changes.computeIfAbsent(id, ignored -> new LinkedHashMap<>()).put(key, value);
    }

    void remove(String id, String key) {
        requireExisting(id);
        changes.computeIfAbsent(id, ignored -> new LinkedHashMap<>()).put(key, REMOVED);
    }

    void replace(String id, Map<String, Object> values) {
        requireExisting(id);
        for (String key : values(id).keySet()) {
            if (!values.containsKey(key)) {
                remove(id, key);
            }
        }
        values.forEach((key, value) -> set(id, key, value));
    }

    void create(String id, Map<String, Object> values) {
        if (takes(id)) {
            throw new IllegalArgumentException("Item '" + id + "' already exists");
        }
        created.add(id);
        changes.put(id, new LinkedHashMap<>(values));
    }

    void delete(String id) {
        requireExisting(id);
        changes.remove(id);
        if (!created.remove(id)) {
            deleted.add(id);
        }
    }

    boolean isNew(String id) {
        return created.contains(id);
    }

    boolean isChanged(String id) {
        return !created.contains(id)
                && exists(id)
                && !values(id).equals(base.get(id));
    }

    Set<String> changedIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (String id : base.keySet()) {
            if (isChanged(id)) {
                ids.add(id);
            }
        }
        return Collections.unmodifiableSet(ids);
    }

    Set<String> createdIds() {
        return Collections.unmodifiableSet(created);
    }

    Set<String> deletedIds() {
        return Collections.unmodifiableSet(deleted);
    }

    boolean isDirty() {
        return !created.isEmpty() || !deleted.isEmpty() || !changedIds().isEmpty();
    }

    /** Existing keys are set in place, so their comments stay. Items nobody changed keep whatever the file has now */
    void applyTo(ConfigurationSection root) {
        for (String id : deleted) {
            root.set(id, null);
        }
        for (String id : changedIds()) {
            ConfigurationSection section = root.getConfigurationSection(id);
            if (section == null) {
                root.createSection(id, values(id));
                continue;
            }
            changes.get(id).forEach((key, value) -> section.set(key, value == REMOVED ? null : value));
        }
        for (String id : created) {
            root.set(id, null);
            root.createSection(id, values(id));
        }
    }

    private void requireExisting(String id) {
        if (!exists(id)) {
            throw new IllegalArgumentException("Item '" + id + "' is not in the draft");
        }
    }
}
