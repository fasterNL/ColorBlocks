package com.fasterNL.colorblocks;

import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;

public record ColorBlockLifetime(Mode mode, long seconds) {

    public ColorBlockLifetime {
        if (mode == null || (mode == Mode.SECONDS && seconds < 1)) {
            throw new IllegalArgumentException("Invalid color block lifetime");
        }
    }

    static ColorBlockLifetime restart() {
        return new ColorBlockLifetime(Mode.RESTART, 0);
    }

    static Optional<ColorBlockLifetime> parse(Object raw) {
        if (raw == null) {
            return Optional.empty();
        }
        if (raw instanceof Number) {
            // Or 1.5 would be cut to one second
            OptionalLong whole = ConfigValues.integer(raw);
            return whole.isPresent() ? seconds(whole.getAsLong()) : Optional.empty();
        }

        String value = raw.toString().trim().toLowerCase(Locale.ROOT);
        if (value.equals("restart")) {
            return Optional.of(restart());
        }
        if (value.equals("infinity") || value.equals("infinite")) {
            return Optional.of(new ColorBlockLifetime(Mode.INFINITY, 0));
        }
        try {
            return seconds(Long.parseLong(value));
        } catch (NumberFormatException exception) {
            return Optional.empty();
        }
    }

    private static Optional<ColorBlockLifetime> seconds(long value) {
        return value < 1
                ? Optional.empty()
                : Optional.of(new ColorBlockLifetime(Mode.SECONDS, value));
    }

    public enum Mode {
        RESTART,
        INFINITY,
        SECONDS
    }
}
