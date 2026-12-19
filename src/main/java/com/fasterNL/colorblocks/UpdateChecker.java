package com.fasterNL.colorblocks;

import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Reads versions/history.json in floatdb every 5 minutes, without server data */
final class UpdateChecker {

    private static final long PERIOD_TICKS = 5L * 60L * 20L;
    private static final String SNAPSHOT_MARKER = "-SNAPSHOT-";

    /**
     * requires is the server versions it supports, "1.20.4+" or "1.20.4-1.20.6". latestForServer is null when no plugin
     * version supports the server
     */
    record Update(String version, boolean supported, String requires, String latestForServer) {
    }

    private final ColorBlocks plugin;
    private volatile Update update;
    private BukkitTask task;
    // Changed only inside synchronized check()
    private boolean failureLogged;
    private String announcedVersion;

    UpdateChecker(ColorBlocks plugin) {
        this.plugin = plugin;
    }

    void restart(boolean enabled) {
        stop();
        if (!enabled) {
            update = null;
            return;
        }
        task = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::check, 20L, PERIOD_TICKS);
    }

    void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    /** From the last successful check, or null */
    Update update() {
        return update;
    }

    /** A failure is logged once until the next successful check, each new version once */
    private synchronized void check() {
        String current = plugin.getPlatform().pluginVersion(plugin);
        String server = plugin.getPlatform().minecraftVersion();
        try {
            Update found = evaluate(ConfigHistory.parse(VersionSource.configured().read(VersionSource.HISTORY)),
                    current, server);
            update = found;
            failureLogged = false;
            if (found != null && !found.version().equals(announcedVersion)) {
                announcedVersion = found.version();
                logUpdate(found, current, server);
            }
        } catch (IOException | RuntimeException exception) {
            if (!failureLogged) {
                failureLogged = true;
                plugin.getLogger().warning("Update check failed: " + VersionSource.reason(exception)
                        + ". Next attempt in 5 minutes");
            }
        }
    }

    private void logUpdate(Update found, String current, String server) {
        if (found.supported()) {
            plugin.getLogger().info("New version " + found.version() + " has been released. Current: " + current);
            return;
        }
        plugin.getLogger().warning(
                "New version " + found.version() + " has been released, but it does not support Minecraft " + server
                        + " (requires " + found.requires() + "). Latest for " + server + ": "
                        + latestText(found) + ". Current: " + current
        );
    }

    static String latestText(Update found) {
        return found.latestForServer() == null ? "none" : found.latestForServer();
    }

    /**
     * null when no version is newer. Server support comes from any entry of the newest version: one version may have
     * more than one jar
     */
    static Update evaluate(ConfigHistory history, String current, String server) {
        List<ConfigHistory.Version> versions = history.versions();
        String newest = null;
        String latestForServer = null;
        for (ConfigHistory.Version version : versions) {
            if (newest == null || compareVersions(version.version(), newest) > 0) {
                newest = version.version();
            }
            if (supports(version, server)
                    && (latestForServer == null || compareVersions(version.version(), latestForServer) > 0)) {
                latestForServer = version.version();
            }
        }
        if (newest == null || compareVersions(newest, current) <= 0) {
            return null;
        }
        boolean supported = false;
        Set<String> ranges = new LinkedHashSet<>();
        for (ConfigHistory.Version version : versions) {
            if (version.version().equals(newest)) {
                supported |= supports(version, server);
                ranges.add(range(version));
            }
        }
        return new Update(newest, supported, String.join(", ", ranges), latestForServer);
    }

    private static boolean supports(ConfigHistory.Version version, String server) {
        return (version.minecraftMin().isEmpty() || compareNumbers(server, version.minecraftMin()) >= 0)
                && (version.minecraftMax() == null || compareNumbers(server, version.minecraftMax()) <= 0);
    }

    private static String range(ConfigHistory.Version version) {
        String min = version.minecraftMin().isEmpty() ? "any" : version.minecraftMin();
        if (version.minecraftMax() == null) {
            return version.minecraftMin().isEmpty() ? min : min + "+";
        }
        return min.equals(version.minecraftMax()) ? min : min + "-" + version.minecraftMax();
    }

    /** A snapshot is older than its stable release, snapshots go by N */
    static int compareVersions(String left, String right) {
        int compared = compareNumbers(base(left), base(right));
        return compared != 0 ? compared : Integer.compare(snapshot(left), snapshot(right));
    }

    private static String base(String version) {
        int marker = version.indexOf(SNAPSHOT_MARKER);
        return marker < 0 ? version : version.substring(0, marker);
    }

    private static int snapshot(String version) {
        int marker = version.indexOf(SNAPSHOT_MARKER);
        return marker < 0 ? Integer.MAX_VALUE : parsePart(version.substring(marker + SNAPSHOT_MARKER.length()));
    }

    /** 1.21.11 is older than 26.3, missing parts count as zero */
    private static int compareNumbers(String left, String right) {
        String[] leftParts = left.trim().split("\\.");
        String[] rightParts = right.trim().split("\\.");
        for (int index = 0; index < Math.max(leftParts.length, rightParts.length); index++) {
            int compared = Integer.compare(
                    index < leftParts.length ? parsePart(leftParts[index]) : 0,
                    index < rightParts.length ? parsePart(rightParts[index]) : 0
            );
            if (compared != 0) {
                return compared;
            }
        }
        return 0;
    }

    private static int parsePart(String part) {
        try {
            return Integer.parseInt(part.trim());
        } catch (NumberFormatException exception) {
            return 0;
        }
    }
}
