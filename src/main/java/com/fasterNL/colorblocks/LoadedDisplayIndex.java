package com.fasterNL.colorblocks;

import org.bukkit.entity.Display;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** So nothing has to walk every entity of a world */
final class LoadedDisplayIndex {

    private final Map<UUID, Display> displays = new LinkedHashMap<>();

    void add(Display display) {
        displays.put(display.getUniqueId(), display);
    }

    void remove(Display display) {
        displays.remove(display.getUniqueId());
    }

    // A copy: the caller removes displays, and the remove-from-world event changes the index at once
    //
    // Dead entries are dropped too, in case that event did not come
    List<Display> snapshot() {
        List<Display> result = new ArrayList<>(displays.size());
        Iterator<Display> iterator = displays.values().iterator();
        while (iterator.hasNext()) {
            Display display = iterator.next();
            if (display.isValid()) {
                result.add(display);
            } else {
                iterator.remove();
            }
        }
        return result;
    }

    int size() {
        return displays.size();
    }
}
