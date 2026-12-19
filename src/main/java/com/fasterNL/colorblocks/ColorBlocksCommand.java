package com.fasterNL.colorblocks;

import org.bukkit.FluidCollisionMode;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.SortedSet;

final class ColorBlocksCommand implements CommandExecutor, TabCompleter {

    private static final int TARGET_BLOCK_DISTANCE = 8;
    private static final String ITEM_USAGE =
            "Usage: /cb item menu [-e, --edit], /cb item <item> give [player] or /cb item <item> craft [stage]";
    private static final String EDIT_FLAG = "--edit";
    private static final String EDIT_LETTER = "-e";
    private static final long RESET_CONFIRM_MILLIS = 30_000;

    private final ColorBlocks plugin;
    /** "sender config" to the time of the first reset call */
    private final Map<String, Long> resetRequests = new HashMap<>();

    ColorBlocksCommand(ColorBlocks plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sendUsage(sender, label);
            return true;
        }

        return switch (args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> executeReload(sender);
            case "item" -> executeItem(sender, args);
            case "clear" -> executeClear(sender, args);
            case "undo" -> executeUndo(sender, args);
            case "info" -> executeInfo(sender);
            case "update" -> executeUpdate(sender, args);
            default -> {
                sendUsage(sender, label);
                yield true;
            }
        };
    }

    private boolean executeReload(CommandSender sender) {
        if (!require(sender, ColorBlocksPermissions.RELOAD)) {
            return true;
        }

        plugin.getLogCounter().restart();
        plugin.reloadPluginSettings();
        plugin.getPaintDisplayRegistry().purgeExpiredLoadedDisplays();
        plugin.getPaintDisplayRegistry().enforceLimit(
                plugin.getPluginSettings().maxColorBlocks()
        );
        send(sender, Chat.success("Reloaded config.yml, items.yml and recipes.yml. Color type: ",
                Chat.value(plugin.getPluginSettings().colorType().configValue())));
        return true;
    }

    private boolean executeItem(CommandSender sender, String[] args) {
        if (!sender.hasPermission(ColorBlocksPermissions.ITEM_MENU)
                && !sender.hasPermission(ColorBlocksPermissions.GIVE)
                && !sender.hasPermission(ColorBlocksPermissions.CRAFT_EDITOR)) {
            sendError(sender, "No permission");
            return true;
        }
        if (args.length >= 2 && args[1].equalsIgnoreCase(BrushCatalog.RESERVED_ID)) {
            return executeMenu(sender, args);
        }
        if (args.length < 3) {
            sendError(sender, ITEM_USAGE);
            return true;
        }

        BrushDefinition brush = plugin.getBrushCatalog().find(args[1]).orElse(null);
        if (brush == null) {
            sendError(sender, "Item not found: ", Chat.value(args[1]), ". Available: ",
                    Chat.value(String.join(", ", plugin.getBrushCatalog().ids())));
            return true;
        }

        return switch (args[2].toLowerCase(Locale.ROOT)) {
            case "give" -> !require(sender, ColorBlocksPermissions.GIVE) || executeGive(sender, brush, args);
            case "craft" -> !require(sender, ColorBlocksPermissions.CRAFT_EDITOR) || executeCraft(sender, brush, args);
            default -> {
                sendError(sender, ITEM_USAGE);
                yield true;
            }
        };
    }

    private boolean executeMenu(CommandSender sender, String[] args) {
        if (!require(sender, ColorBlocksPermissions.ITEM_MENU)) {
            return true;
        }
        String unknown = unknownMenuFlag(args);
        if (unknown != null) {
            sendError(sender, "Unknown flag: ", Chat.value(unknown));
            return true;
        }
        boolean edit = args.length > 2;
        if (edit && !require(sender, ColorBlocksPermissions.ITEM_EDIT)) {
            return true;
        }
        if (!(sender instanceof Player player)) {
            sendError(sender, "Only a player can open the item menu");
            return true;
        }
        plugin.getItemMenu().open(player, edit);
        return true;
    }

    /** null when every word after /cb item menu is a flag of it */
    static String unknownMenuFlag(String[] args) {
        return Arrays.stream(args).skip(2)
                .filter(flag -> !flag.equals(EDIT_FLAG) && !flag.equals(EDIT_LETTER))
                .findFirst().orElse(null);
    }

    // Stage 1 makes the item
    private boolean executeCraft(CommandSender sender, BrushDefinition brush, String[] args) {
        if (args.length > 4) {
            sendError(sender, "Usage: /cb item <item> craft [stage]");
            return true;
        }
        int stage = 1;
        if (args.length == 4) {
            try {
                stage = Integer.parseInt(args[3]);
            } catch (NumberFormatException exception) {
                stage = 0;
            }
            if (stage < 1) {
                sendError(sender, "Invalid stage '", Chat.value(args[3]), "'. Expected an integer from 1");
                return true;
            }
        }
        if (!(sender instanceof Player player)) {
            sendError(sender, "Only a player can open the craft window");
            return true;
        }
        plugin.getRecipeEditor().open(player, brush, stage);
        return true;
    }

    private boolean executeGive(CommandSender sender, BrushDefinition brush, String[] args) {
        if (args.length > 4) {
            sendError(sender, "Usage: /cb item <item> give [player]");
            return true;
        }

        Player target;
        if (args.length == 4) {
            target = plugin.getServer().getPlayerExact(args[3]);
            if (target == null) {
                sendError(sender, "Player not online: ", Chat.value(args[3]));
                return true;
            }
        } else if (sender instanceof Player player) {
            target = player;
        } else {
            sendError(sender, "Name the player from the console: /cb item <item> give <player>");
            return true;
        }

        ItemStack item = plugin.getBrushCatalog().createItem(
                brush,
                plugin.getPaintItemData()
        );
        Map<Integer, ItemStack> leftovers = target.getInventory().addItem(item);
        for (ItemStack leftover : leftovers.values()) {
            target.getWorld().dropItemNaturally(target.getLocation(), leftover);
        }
        send(sender, Chat.success("Gave ", Chat.value(brush.id()), " to ", Chat.value(target.getName())));
        return true;
    }

    private boolean executeInfo(CommandSender sender) {
        if (require(sender, ColorBlocksPermissions.INFO)) {
            new InfoCommand(plugin).send(sender);
        }
        return true;
    }

    // Downloads off the main thread, the config is written on it
    private boolean executeUpdate(CommandSender sender, String[] args) {
        if (!require(sender, ColorBlocksPermissions.UPDATE)) {
            return true;
        }
        ConfigUpdater.Request request = updateRequest(args);
        if (request == null) {
            updateUsage().forEach(line -> send(sender, line));
            return true;
        }
        if (request.action() == ConfigUpdater.Action.RESET && !confirmReset(sender, request.config())) {
            return true;
        }
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
            ConfigUpdater.Context sources;
            try {
                sources = ConfigUpdater.prepare(ConfigUpdater.readAll(plugin), ConfigUpdater.jarTemplates(plugin),
                        request, VersionSource.configured());
            } catch (IOException exception) {
                later(() -> sendError(sender, exception.getMessage()));
                return;
            }
            later(() -> finishUpdate(sender, request, sources));
        });
        return true;
    }

    /** null for any other form of /cb update */
    static ConfigUpdater.Request updateRequest(String[] args) {
        if (args.length < 2) {
            return null;
        }
        String config = ConfigUpdater.CONFIGS.stream().filter(name -> name.equalsIgnoreCase(args[1]))
                .findFirst().orElse(null);
        if (config == null) {
            return null;
        }
        String action = args.length >= 3 ? args[2].toLowerCase(Locale.ROOT) : "";
        String argument = args.length >= 4 ? args[3] : "";
        String language = argument.toLowerCase(Locale.ROOT);
        String part = args.length == 5 ? args[4].toLowerCase(Locale.ROOT) : "";
        return switch (args.length) {
            case 2 -> new ConfigUpdater.Request(config, ConfigUpdater.Action.RESET, null, null);
            case 3 -> action.equals("all") ? new ConfigUpdater.Request(config, ConfigUpdater.Action.ALL, null, null)
                    : null;
            case 4 -> action.equals("new") ? new ConfigUpdater.Request(config, ConfigUpdater.Action.NEW, argument, null)
                    : action.equals("language") && (language.equals("ru") || language.equals("en"))
                    ? new ConfigUpdater.Request(config, ConfigUpdater.Action.LANGUAGE, null, language) : null;
            case 5 -> !action.equals("outdated") ? null
                    : part.equals("description")
                    ? new ConfigUpdater.Request(config, ConfigUpdater.Action.DESCRIPTION, argument, null)
                    : part.equals("value")
                    ? new ConfigUpdater.Request(config, ConfigUpdater.Action.VALUE, argument, null)
                    : null;
            default -> null;
        };
    }

    // The first call only warns, the same command within 30s resets the file
    private boolean confirmReset(CommandSender sender, String config) {
        long now = System.currentTimeMillis();
        String request = sender.getName() + " " + config;
        Long requested = resetRequests.remove(request);
        if (requested != null && now - requested <= RESET_CONFIRM_MILLIS) {
            return true;
        }
        resetRequests.put(request, now);
        send(sender, Chat.info("Enter the command again within 30s to reset " + config
                + ". The old file is kept in legacy_configs/"));
        return false;
    }

    private void finishUpdate(CommandSender sender, ConfigUpdater.Request request, ConfigUpdater.Context sources) {
        ConfigUpdater.Outcome outcome;
        try {
            outcome = ConfigUpdater.apply(plugin, request, sources);
        } catch (IOException exception) {
            sendError(sender, "Could not update " + request.config() + ": ", Chat.value(exception.getMessage()));
            return;
        }
        if (outcome.kind().equals("success")) {
            // Everything is read again, whichever config changed
            plugin.getLogCounter().restart();
            plugin.reloadPluginSettings();
        }
        send(sender, switch (outcome.kind()) {
            case "success" -> Chat.success(outcome.parts());
            case "info" -> Chat.info(outcome.parts());
            default -> Chat.error(outcome.parts());
        });
    }

    private void later(Runnable task) {
        if (plugin.isEnabled()) {
            plugin.getServer().getScheduler().runTask(plugin, task);
        }
    }

    // New keys are in the template but not in the file, the others are in both
    private List<String> updateKeys(String config, boolean newKeys) {
        try {
            ConfigText file = ConfigUpdater.read(plugin, config);
            ConfigText template = ConfigUpdater.jarTemplate(plugin, config);
            return template.keys().stream().filter(key -> file.has(key) != newKeys).toList();
        } catch (IOException exception) {
            return Collections.emptyList();
        }
    }

    // A line of joined clicks is one stroke
    private boolean executeUndo(CommandSender sender, String[] args) {
        if (!require(sender, ColorBlocksPermissions.UNDO)) {
            return true;
        }
        if (!(sender instanceof Player player)) {
            sendError(sender, "Only a player can undo strokes");
            return true;
        }
        int count = args.length == 2 ? parseUndoCount(args[1]) : 1;
        if (args.length > 2 || count < 1) {
            sendError(sender, "Usage: /cb undo [1-" + PaintHistory.MAX_STROKES + "]");
            return true;
        }
        List<PaintHistory.Stroke> strokes = plugin.getPaintHistory().takeLast(player.getUniqueId(), count);
        if (strokes.isEmpty()) {
            send(sender, Chat.info("Nothing to undo"));
            return true;
        }
        for (PaintHistory.Stroke stroke : strokes) {
            plugin.getPaintCanvasManager().undo(stroke);
        }
        send(sender, Chat.success("Undid ", Chat.value(Chat.count(strokes.size(), "stroke"))));
        return true;
    }

    static int parseUndoCount(String raw) {
        try {
            int count = Integer.parseInt(raw);
            return count >= 1 && count <= PaintHistory.MAX_STROKES ? count : 0;
        } catch (NumberFormatException exception) {
            return 0;
        }
    }

    private boolean executeClear(CommandSender sender, String[] args) {
        if (!require(sender, ColorBlocksPermissions.CLEAR)) {
            return true;
        }
        if (args.length == 3 && args[1].equalsIgnoreCase("player")) {
            return executeClearPlayer(sender, args[2]);
        }
        if (args.length != 2) {
            sendClearUsage(sender);
            return true;
        }

        PaintDisplayRegistry registry = plugin.getPaintDisplayRegistry();
        String target = args[1].toLowerCase(Locale.ROOT);
        if (target.equals("all")) {
            sendClearResult(sender, registry.clearAll(), "all loaded worlds");
            return true;
        }

        if (!(sender instanceof Player player)) {
            sendError(sender, "From the console only /cb clear all and /cb clear player work");
            return true;
        }

        if (target.equals("block")) {
            Block block = player.getTargetBlockExact(
                    TARGET_BLOCK_DISTANCE,
                    FluidCollisionMode.NEVER
            );
            if (block == null) {
                send(sender, Chat.info("No block in sight within ", Chat.value(TARGET_BLOCK_DISTANCE), " blocks"));
                return true;
            }
            sendClearResult(sender, registry.clearBlock(block), "the targeted block");
            return true;
        }

        if (target.equals("chunk")) {
            sendClearResult(sender, registry.clearChunk(player.getLocation().getChunk()), "the current chunk");
            return true;
        }

        if (target.startsWith("radius:")) {
            Double radius = parseRadius(target.substring("radius:".length()));
            if (radius == null) {
                sendError(sender, "Invalid radius '", Chat.value(target.substring("radius:".length())),
                        "'. Expected a number above 0, for example radius:10");
                return true;
            }

            Block targetBlock = player.getTargetBlockExact(
                    TARGET_BLOCK_DISTANCE,
                    FluidCollisionMode.NEVER
            );
            if (targetBlock == null) {
                send(sender, Chat.info("No block in sight within ", Chat.value(TARGET_BLOCK_DISTANCE), " blocks"));
                return true;
            }

            int removed = registry.clearRadius(
                    targetBlock.getLocation().add(0.5, 0.5, 0.5),
                    radius
            );
            sendClearResult(
                    sender,
                    removed,
                    "radius " + formatRadius(radius) + " around the targeted block"
            );
            return true;
        }

        sendClearUsage(sender);
        return true;
    }

    // Paint belongs to the player who painted the face first. An offline player is found by the name the server has
    // seen
    private boolean executeClearPlayer(CommandSender sender, String name) {
        OfflinePlayer target = plugin.getServer().getPlayerExact(name);
        if (target == null) {
            target = plugin.getPlatform().knownPlayer(name);
        }
        if (target == null) {
            sendError(sender, "Player not found: ", Chat.value(name));
            return true;
        }
        int removed = plugin.getPaintCanvasManager().clearAuthor(target.getUniqueId());
        send(sender, Chat.success("Removed ", Chat.value(Chat.count(removed, "display")), " of ",
                Chat.value(target.getName() == null ? name : target.getName())));
        return true;
    }

    @Override
    public List<String> onTabComplete(
            CommandSender sender,
            Command command,
            String alias,
            String[] args
    ) {
        boolean menu = sender.hasPermission(ColorBlocksPermissions.ITEM_MENU);
        boolean give = sender.hasPermission(ColorBlocksPermissions.GIVE);
        boolean craft = sender.hasPermission(ColorBlocksPermissions.CRAFT_EDITOR);
        if (args.length == 1) {
            List<String> roots = new ArrayList<>();
            if (sender.hasPermission(ColorBlocksPermissions.RELOAD)) {
                roots.add("reload");
            }
            if (menu || give || craft) {
                roots.add("item");
            }
            if (sender.hasPermission(ColorBlocksPermissions.CLEAR)) {
                roots.add("clear");
            }
            if (sender.hasPermission(ColorBlocksPermissions.UNDO)) {
                roots.add("undo");
            }
            if (sender.hasPermission(ColorBlocksPermissions.INFO)) {
                roots.add("info");
            }
            if (sender.hasPermission(ColorBlocksPermissions.UPDATE)) {
                roots.add("update");
            }
            return filterByPrefix(args[0], roots);
        }

        if (args[0].equalsIgnoreCase("item")) {
            if (args.length == 2) {
                List<String> items = new ArrayList<>();
                if (menu) {
                    items.add(BrushCatalog.RESERVED_ID);
                }
                if (give || craft) {
                    items.addAll(plugin.getBrushCatalog().ids());
                }
                return filterByPrefix(args[1], items);
            }
            if (args[1].equalsIgnoreCase(BrushCatalog.RESERVED_ID)) {
                return args.length == 3 && sender.hasPermission(ColorBlocksPermissions.ITEM_EDIT)
                        ? filterByPrefix(args[2], List.of(EDIT_FLAG))
                        : Collections.emptyList();
            }
            if (args.length == 3) {
                List<String> actions = new ArrayList<>();
                if (give) {
                    actions.add("give");
                }
                if (craft) {
                    actions.add("craft");
                }
                return filterByPrefix(args[2], actions);
            }
            if (args.length == 4 && args[2].equalsIgnoreCase("craft") && craft) {
                List<String> stages = new ArrayList<>();
                SortedSet<Integer> existing = plugin.getBrushRecipes().stages(args[1]);
                existing.forEach(stage -> stages.add(Integer.toString(stage)));
                stages.add(Integer.toString(existing.isEmpty() ? 1 : existing.last() + 1));
                return filterByPrefix(args[3], stages.stream().distinct().toList());
            }
            if (args.length == 4 && args[2].equalsIgnoreCase("give") && give) {
                return filterByPrefix(
                        args[3],
                        plugin.getServer().getOnlinePlayers().stream()
                                .map(Player::getName)
                                .toList()
                );
            }
        }

        if (args[0].equalsIgnoreCase("clear") && args.length == 2
                && sender.hasPermission(ColorBlocksPermissions.CLEAR)) {
            return filterByPrefix(
                    args[1],
                    List.of("block", "chunk", "radius:5", "radius:10", "radius:25", "radius:50", "all", "player")
            );
        }
        if (args[0].equalsIgnoreCase("clear") && args.length == 3 && args[1].equalsIgnoreCase("player")
                && sender.hasPermission(ColorBlocksPermissions.CLEAR)) {
            return filterByPrefix(
                    args[2],
                    plugin.getServer().getOnlinePlayers().stream().map(Player::getName).toList()
            );
        }

        if (args[0].equalsIgnoreCase("update") && sender.hasPermission(ColorBlocksPermissions.UPDATE)) {
            if (args.length == 2) {
                return filterByPrefix(args[1], ConfigUpdater.CONFIGS);
            }
            String config = ConfigUpdater.CONFIGS.stream().filter(name -> name.equalsIgnoreCase(args[1]))
                    .findFirst().orElse(null);
            if (config == null) {
                return Collections.emptyList();
            }
            String action = args[2].toLowerCase(Locale.ROOT);
            if (args.length == 3) {
                return filterByPrefix(args[2], List.of("all", "new", "outdated", "language"));
            }
            if (args.length == 4) {
                return switch (action) {
                    case "new" -> filterByPrefix(args[3], updateKeys(config, true));
                    case "outdated" -> filterByPrefix(args[3], updateKeys(config, false));
                    case "language" -> filterByPrefix(args[3], List.of("ru", "en"));
                    default -> Collections.emptyList();
                };
            }
            if (args.length == 5 && action.equals("outdated")) {
                return filterByPrefix(args[4], List.of("description", "value"));
            }
            return Collections.emptyList();
        }
        if (args[0].equalsIgnoreCase("undo") && args.length == 2
                && sender.hasPermission(ColorBlocksPermissions.UNDO)) {
            return filterByPrefix(args[1], List.of("1", "5", Integer.toString(PaintHistory.MAX_STROKES)));
        }

        return Collections.emptyList();
    }

    private boolean require(CommandSender sender, String permission) {
        if (sender.hasPermission(permission)) {
            return true;
        }

        sendError(sender, "No permission: ", Chat.value(permission));
        return false;
    }

    private Double parseRadius(String rawValue) {
        try {
            double radius = Double.parseDouble(rawValue.replace(',', '.'));
            if (!Double.isFinite(radius) || radius <= 0.0) {
                return null;
            }
            return radius;
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private List<String> filterByPrefix(String prefix, List<String> values) {
        String normalizedPrefix = prefix.toLowerCase(Locale.ROOT);
        return values.stream()
                .filter(value -> value.toLowerCase(Locale.ROOT).startsWith(normalizedPrefix))
                .toList();
    }

    private String formatRadius(double radius) {
        if (radius == Math.rint(radius)) {
            return Long.toString((long) radius);
        }
        return Double.toString(radius);
    }

    private void sendClearResult(CommandSender sender, int removed, String target) {
        send(sender, Chat.success("Removed ", Chat.value(Chat.count(removed, "display")), " from " + target));
    }

    private void sendUsage(CommandSender sender, String label) {
        send(sender, Chat.info("Commands:"));
        List<String> lines = new ArrayList<>();
        if (sender.hasPermission(ColorBlocksPermissions.RELOAD)) {
            lines.add("reload");
        }
        if (sender.hasPermission(ColorBlocksPermissions.ITEM_MENU)) {
            lines.add(sender.hasPermission(ColorBlocksPermissions.ITEM_EDIT) ? "item menu [-e, --edit]" : "item menu");
        }
        if (sender.hasPermission(ColorBlocksPermissions.GIVE)) {
            lines.add("item <item> give [player]");
        }
        if (sender.hasPermission(ColorBlocksPermissions.CRAFT_EDITOR)) {
            lines.add("item <item> craft [stage]");
        }
        if (sender.hasPermission(ColorBlocksPermissions.CLEAR)) {
            lines.add("clear <block|chunk|radius:<blocks>|all>");
            lines.add("clear player <player>");
        }
        if (sender.hasPermission(ColorBlocksPermissions.UNDO)) {
            lines.add("undo [1-" + PaintHistory.MAX_STROKES + "]");
        }
        if (sender.hasPermission(ColorBlocksPermissions.INFO)) {
            lines.add("info");
        }
        if (sender.hasPermission(ColorBlocksPermissions.UPDATE)) {
            lines.add("update <config> [all|new <key>|outdated <key> description|value|language ru|en]");
        }
        lines.forEach(line -> send(sender, Text.of("/" + label + " " + line, Text.GRAY)));
    }

    static List<Text> updateUsage() {
        return List.of(
                Chat.error("Usage: /cb update <config> [action]"),
                usageLine("<config>", ": " + String.join(", ", ConfigUpdater.CONFIGS)),
                usageLine("", "Without an action: resets the file, asks to repeat the command"),
                usageLine("all", ": updates descriptions and values, adds new keys, removes old ones"),
                usageLine("outdated <key> description|value", ": only one of them"),
                usageLine("new <key>", ": adds one key"),
                usageLine("language ru|en", ": language of the descriptions"),
                usageLine("", "Your values and items stay, except on reset")
        );
    }

    private static Text usageLine(String argument, String description) {
        return Text.of(" - ", Text.DARK_GRAY).then(argument, Text.WHITE).then(description, Text.GRAY);
    }

    private void sendClearUsage(CommandSender sender) {
        sendError(sender, "Usage: /cb clear <block|chunk|radius:<blocks>|all> or /cb clear player <player>");
    }

    private void sendError(CommandSender sender, Object... parts) {
        send(sender, Chat.error(parts));
    }

    private void send(CommandSender sender, Text text) {
        plugin.getPlatform().send(sender, text);
    }
}
