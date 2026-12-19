package com.fasterNL.colorblocks;

import org.bukkit.command.CommandSender;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class InfoCommand {

    private static final Pattern SNAPSHOT = Pattern.compile("-SNAPSHOT-(\\d+)$");

    private final ColorBlocks plugin;

    InfoCommand(ColorBlocks plugin) {
        this.plugin = plugin;
    }

    void send(CommandSender sender) {
        List<String> lines = lines();
        plugin.getPlatform().send(sender, Text.of(lines.get(0), Text.AQUA));
        for (String line : lines.subList(1, lines.size())) {
            plugin.getPlatform().send(sender, Text.of(line, Text.GRAY));
        }
        UpdateChecker checker = plugin.getUpdateChecker();
        for (Text line : updateLines(checker == null ? null : checker.update(),
                plugin.getPlatform().pluginVersion(plugin), plugin.getPlatform().minecraftVersion())) {
            plugin.getPlatform().send(sender, line);
        }
    }

    /** Empty without a new version, otherwise starts with an empty line */
    static List<Text> updateLines(UpdateChecker.Update update, String current, String server) {
        if (update == null) {
            return List.of();
        }
        List<Text> lines = new ArrayList<>();
        lines.add(Text.of(""));
        lines.add(Text.of("Worth knowing:", Text.GRAY));
        lines.add(Text.builder()
                .add("- New version ", Text.GRAY)
                .add(update.version(), update.supported() ? Text.GREEN : Text.RED)
                .add(", installed ", Text.GRAY)
                .add(current, Text.WHITE)
                .build());
        if (!update.supported()) {
            lines.add(Text.of("  Needs Minecraft " + update.requires()
                    + ". Latest for " + server + ": " + UpdateChecker.latestText(update), Text.RED));
        }
        return lines;
    }

    List<String> lines() {
        ColorBlocksSettings settings = plugin.getPluginSettings();
        BrushCatalog catalog = plugin.getBrushCatalog();
        List<String> lines = new ArrayList<>();
        lines.add("ColorBlocks " + shortVersion(plugin.getDescription().getVersion())
                + " / " + plugin.getServer().getName() + " " + plugin.getPlatform().minecraftVersion()
                + ", Java " + Runtime.version().feature());

        int loaded = catalog.ids().size();
        int stages = 0;
        for (String id : catalog.ids()) {
            stages += plugin.getBrushRecipes().stages(id).size();
        }
        lines.add("Items: " + loaded + "/" + (loaded + catalog.rejected().size()) + " loaded, "
                + count(stages, "craft stage"));

        Path zip = plugin.getDataFolder().toPath().resolve(ColorPackBuilder.FOLDER).resolve("ColorPack.zip");
        String pack = "Pack: " + count(plugin.getPackModels(), "model");
        try {
            pack += ", " + Math.max(1, Math.round(Files.size(zip) / 1024.0)) + " KB";
        } catch (IOException exception) {
            pack += ", not built";
        }
        PackServer server = plugin.getPackServer();
        pack += server.serves() ? ", served at " + plugin.getPackDelivery().url() : ", not served";
        lines.add(pack);

        PaintDisplayRegistry registry = plugin.getPaintDisplayRegistry();
        int displays = registry.loadedDisplays().size();
        lines.add("Paint: " + count(registry.loadedSurfaces(), "face") + ", "
                + (settings.maxColorBlocks() > 0 ? displays + "/" + settings.maxColorBlocks() : Integer.toString(displays))
                + " displays loaded, " + settings.pixelsPerSurface() + " pixels per face, color type "
                + settings.colorType().configValue());

        LogCounter log = plugin.getLogCounter();
        lines.add("Config: " + count(log.warnings(), "warning") + ", " + count(log.errors(), "error") + " " + log.since());
        lines.add("bStats: " + (settings.bstatsData() ? "on" : "off"));
        return lines;
    }

    /** 0.2.0-SNAPSHOT-29 to 0.2.0-S29 */
    static String shortVersion(String version) {
        Matcher matcher = SNAPSHOT.matcher(version);
        return matcher.find() ? version.substring(0, matcher.start()) + "-S" + matcher.group(1) : version;
    }

    private static String count(int number, String word) {
        return Chat.count(number, word);
    }
}
