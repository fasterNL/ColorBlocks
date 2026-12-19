package com.fasterNL.colorblocks;

import java.util.OptionalLong;

final class ConfigValues {

    private ConfigValues() {
    }

    // YAML gives 16.7 as a Double and abc as a String. Bukkit getInt truncates the first and replaces the second with
    // the default
    static OptionalLong integer(Object raw) {
        if (raw instanceof Integer || raw instanceof Long
                || raw instanceof Short || raw instanceof Byte) {
            return OptionalLong.of(((Number) raw).longValue());
        }
        return OptionalLong.empty();
    }
}
