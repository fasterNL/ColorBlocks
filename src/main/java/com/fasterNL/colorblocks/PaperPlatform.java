package com.fasterNL.colorblocks;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class PaperPlatform implements Platform {

    @Override
    public String name() {
        return "Paper";
    }

    @Override
    public boolean customFonts() {
        return true;
    }

    static Component component(Text text) {
        List<Component> parts = new ArrayList<>(text.spans().size());
        for (Text.Span span : text.spans()) {
            parts.add(span.rgb() == Text.NO_COLOR
                    ? Component.text(span.text())
                    : Component.text(span.text(), color(span.rgb())));
        }
        Component component = parts.size() == 1 && text.font() == null
                ? parts.get(0)
                : Component.empty().children(parts);
        if (text.font() != null) {
            component = component.font(Key.key(text.font()));
        }
        return text.isUpright() ? component.decoration(TextDecoration.ITALIC, false) : component;
    }

    private static TextColor color(int rgb) {
        NamedTextColor named = NamedTextColor.namedColor(rgb);
        return named != null ? named : TextColor.color(rgb);
    }

    private static List<Component> components(List<Text> lines) {
        List<Component> components = new ArrayList<>(lines.size());
        for (Text line : lines) {
            components.add(component(line));
        }
        return components;
    }

    @Override
    public void send(CommandSender receiver, Text text) {
        receiver.sendMessage(component(text));
    }

    @Override
    public void actionBar(Player player, Text text) {
        player.sendActionBar(component(text));
    }

    @Override
    public Inventory inventory(InventoryHolder holder, int size, String title) {
        return Bukkit.createInventory(holder, size, Component.text(title));
    }

    @Override
    public void name(ItemMeta meta, Text name) {
        meta.displayName(component(name));
    }

    @Override
    public void lore(ItemMeta meta, List<Text> lore) {
        meta.lore(components(lore));
    }

    @Override
    public void addLore(ItemMeta meta, List<Text> lines) {
        List<Component> lore = new ArrayList<>(meta.lore() == null ? List.of() : meta.lore());
        lore.addAll(components(lines));
        meta.lore(lore);
    }

    @Override
    public void text(TextDisplay display, Text text) {
        display.text(component(text));
    }

    @Override
    public Location interactionPoint(PlayerInteractEvent event) {
        return event.getInteractionPoint();
    }

    @Override
    public String joinHost(Player player) {
        InetSocketAddress virtualHost = player.getVirtualHost();
        return virtualHost == null ? null : virtualHost.getHostString();
    }

    @Override
    public OfflinePlayer knownPlayer(String name) {
        return Bukkit.getOfflinePlayerIfCached(name);
    }

    @Override
    public String minecraftVersion() {
        return Bukkit.getMinecraftVersion();
    }

    @Override
    public String pluginVersion(JavaPlugin plugin) {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public CommandMap commandMap() {
        return Bukkit.getCommandMap();
    }

    @Override
    public Map<String, Command> knownCommands(CommandMap commandMap) {
        return commandMap.getKnownCommands();
    }

    @Override
    public void listen(ColorBlocks plugin, ChatAnswers answers, PaintDisplayRegistry displays) {
        plugin.getServer().getPluginManager().registerEvents(new Listeners(answers, displays), plugin);
    }

    private static final class Listeners implements Listener {

        private final ChatAnswers answers;
        private final PaintDisplayRegistry displays;

        Listeners(ChatAnswers answers, PaintDisplayRegistry displays) {
            this.answers = answers;
            this.displays = displays;
        }

        // Before chat plugins see it
        @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
        public void onChat(AsyncChatEvent event) {
            String message = PlainTextComponentSerializer.plainText().serialize(event.message());
            if (answers.answer(event.getPlayer(), message)) {
                event.setCancelled(true);
            }
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onEntityAddToWorld(EntityAddToWorldEvent event) {
            if (event.getEntity() instanceof Display display) {
                displays.track(display);
            }
        }

        @EventHandler(priority = EventPriority.MONITOR)
        public void onEntityRemoveFromWorld(EntityRemoveFromWorldEvent event) {
            if (event.getEntity() instanceof Display display) {
                displays.untrack(display);
            }
        }
    }
}
