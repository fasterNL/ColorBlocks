package com.fasterNL.colorblocks;

import java.util.Locale;
import java.util.Optional;

public enum ColorType {
    DEFAULT("default"),
    RESOURCEPACK("resourcepack");

    private final String configValue;

    ColorType(String configValue) {
        this.configValue = configValue;
    }

    public String configValue() {
        return configValue;
    }

    public boolean usesResourcePack() {
        return this == RESOURCEPACK;
    }

    public static Optional<ColorType> fromConfig(String rawValue) {
        if (rawValue == null) {
            return Optional.empty();
        }

        String normalized = rawValue.trim()
                .toLowerCase(Locale.ROOT)
                .replace("-", "")
                .replace("_", "");

        return switch (normalized) {
            case "default" -> Optional.of(DEFAULT);
            case "resourcepack" -> Optional.of(RESOURCEPACK);
            default -> Optional.empty();
        };
    }
}
