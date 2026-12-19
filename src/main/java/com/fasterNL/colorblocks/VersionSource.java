package com.fasterNL.colorblocks;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;

/**
 * The versions/ folder of ColorBlocks in floatdb, the data repository of the plugins. The system property
 * colorblocks.versions points it elsewhere, for example to a local copy with file:///
 */
final class VersionSource {

    static final String DEFAULT_BASE = "https://raw.githubusercontent.com/fasterNL/floatdb/main/gigabay/ColorBlocks/versions/";
    static final String BASE_PROPERTY = "colorblocks.versions";
    static final String HISTORY = "history.json";
    private static final int TIMEOUT_MILLIS = 10_000;
    private static final int MAX_BYTES = 1 << 20;

    private final String base;

    VersionSource(String base) {
        this.base = base.endsWith("/") ? base : base + "/";
    }

    static VersionSource configured() {
        return new VersionSource(System.getProperty(BASE_PROPERTY, DEFAULT_BASE));
    }

    /** For example configs/ru/1.0.0/config-ru.yml */
    static String configPath(String config, String language, String version) {
        String name = language.equals("en") ? config : config.replace(".yml", "-" + language + ".yml");
        return "configs/" + language + "/" + version + "/" + name;
    }

    /** "HTTP 404" from "Could not download versions/...: HTTP 404" */
    static String reason(Exception exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) {
            return exception.getClass().getSimpleName();
        }
        int separator = message.startsWith("Could not download versions/") ? message.indexOf(": ") : -1;
        return separator < 0 ? message : message.substring(separator + 2);
    }

    /** The message of the exception names the path and the reason */
    String read(String path) throws IOException {
        URLConnection connection;
        try {
            connection = URI.create(base + path).toURL().openConnection();
        } catch (IllegalArgumentException exception) {
            throw new IOException("Could not download versions/" + path + ": " + exception.getMessage(), exception);
        }
        connection.setConnectTimeout(TIMEOUT_MILLIS);
        connection.setReadTimeout(TIMEOUT_MILLIS);
        try {
            if (connection instanceof HttpURLConnection http && http.getResponseCode() != 200) {
                throw new IOException("Could not download versions/" + path + ": HTTP " + http.getResponseCode());
            }
            try (InputStream input = connection.getInputStream()) {
                byte[] bytes = input.readNBytes(MAX_BYTES + 1);
                if (bytes.length > MAX_BYTES) {
                    throw new IOException("Could not download versions/" + path + ": the file is larger than 1MB");
                }
                return new String(bytes, StandardCharsets.UTF_8);
            }
        } catch (IOException exception) {
            if (exception.getMessage() != null && exception.getMessage().startsWith("Could not download")) {
                throw exception;
            }
            throw new IOException("Could not download versions/" + path + ": " + exception, exception);
        } finally {
            if (connection instanceof HttpURLConnection http) {
                http.disconnect();
            }
        }
    }
}
