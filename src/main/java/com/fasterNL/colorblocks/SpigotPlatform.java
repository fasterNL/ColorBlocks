package com.fasterNL.colorblocks;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Section-sign strings, Bukkit events and the CraftBukkit command map by reflection */
final class SpigotPlatform implements Platform {

    private static final char SECTION = '§';
    private static final int[] NAMED_COLORS = {
            0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
            0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF
    };
    private static final String NAMED_CODES = "0123456789abcdef";

    private final Map<UUID, String> joinHosts = new ConcurrentHashMap<>();

    @Override
    public String name() {
        return "Spigot";
    }

    @Override
    public boolean customFonts() {
        return false;
    }

    /** Upright text starts with a reset, which CraftBukkit reads as "not italic" */
    static String legacy(Text text) {
        StringBuilder out = new StringBuilder();
        if (text.isUpright()) {
            out.append(SECTION).append('r');
        }
        boolean colored = false;
        for (Text.Span span : text.spans()) {
            if (span.rgb() != Text.NO_COLOR) {
                out.append(code(span.rgb()));
                colored = true;
            } else if (colored && !span.text().equals("\n")) {
                out.append(SECTION).append('r');
                colored = false;
            }
            out.append(span.text());
        }
        return out.toString();
    }

    private static String code(int rgb) {
        for (int index = 0; index < NAMED_COLORS.length; index++) {
            if (NAMED_COLORS[index] == rgb) {
                return new String(new char[]{SECTION, NAMED_CODES.charAt(index)});
            }
        }
        StringBuilder hex = new StringBuilder().append(SECTION).append('x');
        for (char digit : String.format("%06x", rgb & 0xFFFFFF).toCharArray()) {
            hex.append(SECTION).append(digit);
        }
        return hex.toString();
    }

    private static List<String> legacy(List<Text> lines) {
        List<String> strings = new ArrayList<>(lines.size());
        for (Text line : lines) {
            strings.add(legacy(line));
        }
        return strings;
    }

    /** play.example.com:25565 to play.example.com, null when empty */
    static String hostOf(String hostname) {
        if (hostname == null) {
            return null;
        }
        // Mod loaders append their markers after a zero character
        int zero = hostname.indexOf('\0');
        String host = zero < 0 ? hostname : hostname.substring(0, zero);
        if (host.startsWith("[")) {
            int end = host.indexOf(']');
            host = end < 0 ? host.substring(1) : host.substring(1, end);
        } else if (host.indexOf(':') == host.lastIndexOf(':') && host.indexOf(':') >= 0) {
            host = host.substring(0, host.indexOf(':'));
        }
        return host.isBlank() ? null : host;
    }

    @Override
    public void send(CommandSender receiver, Text text) {
        receiver.sendMessage(legacy(text));
    }

    @Override
    public void actionBar(Player player, Text text) {
        player.spigot().sendMessage(ChatMessageType.ACTION_BAR, TextComponent.fromLegacyText(legacy(text)));
    }

    @Override
    public Inventory inventory(InventoryHolder holder, int size, String title) {
        return Bukkit.createInventory(holder, size, title);
    }

    @Override
    public void name(ItemMeta meta, Text name) {
        meta.setDisplayName(legacy(name));
    }

    @Override
    public void lore(ItemMeta meta, List<Text> lore) {
        meta.setLore(legacy(lore));
    }

    @Override
    public void addLore(ItemMeta meta, List<Text> lines) {
        List<String> lore = new ArrayList<>(meta.getLore() == null ? List.of() : meta.getLore());
        lore.addAll(legacy(lines));
        meta.setLore(lore);
    }

    @Override
    public void text(TextDisplay display, Text text) {
        display.setText(legacy(text));
    }

    @Override
    public Location interactionPoint(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        Vector position = event.getClickedPosition();
        return block == null || position == null ? null : block.getLocation().add(position);
    }

    @Override
    public String joinHost(Player player) {
        return joinHosts.get(player.getUniqueId());
    }

    @Override
    public OfflinePlayer knownPlayer(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online;
        }
        for (OfflinePlayer player : Bukkit.getOfflinePlayers()) {
            if (name.equalsIgnoreCase(player.getName())) {
                return player;
            }
        }
        return null;
    }

    @Override
    public String minecraftVersion() {
        String version = Bukkit.getBukkitVersion();
        int dash = version.indexOf('-');
        return dash < 0 ? version : version.substring(0, dash);
    }

    @Override
    @SuppressWarnings("deprecation")
    public String pluginVersion(JavaPlugin plugin) {
        return plugin.getDescription().getVersion();
    }

    @Override
    public CommandMap commandMap() {
        Object server = Bukkit.getServer();
        try {
            return (CommandMap) server.getClass().getMethod("getCommandMap").invoke(server);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("The server has no command map", exception);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public Map<String, Command> knownCommands(CommandMap commandMap) {
        for (Class<?> type = commandMap.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField("knownCommands");
                field.setAccessible(true);
                return (Map<String, Command>) field.get(commandMap);
            } catch (NoSuchFieldException exception) {
                // The field is declared by SimpleCommandMap, further up the class chain
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("The command map hides its commands", exception);
            }
        }
        throw new IllegalStateException("The command map has no known commands");
    }

    @Override
    public void listen(ColorBlocks plugin, ChatAnswers answers, PaintDisplayRegistry displays) {
        plugin.getServer().getPluginManager().registerEvents(new Listeners(answers, displays), plugin);
    }

    private final class Listeners implements Listener {

        private final ChatAnswers answers;
        private final PaintDisplayRegistry displays;

        Listeners(ChatAnswers answers, PaintDisplayRegistry displays) {
            this.answers = answers;
            this.displays = displays;
        }

        // Before chat plugins see it
        @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
        @SuppressWarnings("deprecation")
        public void onChat(AsyncPlayerChatEvent event) {
            if (answers.answer(event.getPlayer(), event.getMessage())) {
                event.setCancelled(true);
            }
        }

        // The registry drops expired displays first, at LOWEST, so a removed one is not tracked again
        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void onSpawn(EntitySpawnEvent event) {
            if (event.getEntity() instanceof Display display) {
                displays.track(display);
            }
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onEntitiesLoad(EntitiesLoadEvent event) {
            for (Entity entity : event.getEntities()) {
                if (entity instanceof Display display && !display.isDead()) {
                    displays.track(display);
                }
            }
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onRemove(EntityRemoveEvent event) {
            if (event.getEntity() instanceof Display display) {
                displays.untrack(display);
            }
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onLogin(PlayerLoginEvent event) {
            String host = hostOf(event.getHostname());
            if (host != null) {
                joinHosts.put(event.getPlayer().getUniqueId(), host);
            }
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onQuit(PlayerQuitEvent event) {
            joinHosts.remove(event.getPlayer().getUniqueId());
        }
    }
}
