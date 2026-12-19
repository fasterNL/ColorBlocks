package com.fasterNL.colorblocks;

import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Map;

/**
 * Only the Paper implementation touches the API of Paper and Adventure, so on Spigot the JVM never loads those classes.
 * A test checks the bytecode of the rest
 */
interface Platform {

    /** The forks of Paper, such as Purpur, have it too */
    String PAPER_MARKER = "io.papermc.paper.event.player.AsyncChatEvent";

    static Platform detect() {
        try {
            Class.forName(PAPER_MARKER);
            return new PaperPlatform();
        } catch (ClassNotFoundException exception) {
            return new SpigotPlatform();
        }
    }

    /** Paper or Spigot, for /cb info */
    String name();

    /** Whether text can take the font of a resource pack. Without it the canvas glyphs go to the default font */
    boolean customFonts();

    void send(CommandSender receiver, Text text);

    void actionBar(Player player, Text text);

    Inventory inventory(InventoryHolder holder, int size, String title);

    void name(ItemMeta meta, Text name);

    void lore(ItemMeta meta, List<Text> lore);

    void addLore(ItemMeta meta, List<Text> lines);

    void text(TextDisplay display, Text text);

    /** The exact point on the clicked block, null outside a click on a block */
    Location interactionPoint(PlayerInteractEvent event);

    /** null when the client sent none */
    String joinHost(Player player);

    /** Only players who have joined before, without a request to Mojang. null for an unknown name */
    OfflinePlayer knownPlayer(String name);

    /** For example 1.21.4 */
    String minecraftVersion();

    String pluginVersion(JavaPlugin plugin);

    CommandMap commandMap();

    Map<String, Command> knownCommands(CommandMap commandMap);

    void listen(ColorBlocks plugin, ChatAnswers answers, PaintDisplayRegistry displays);

    interface ChatAnswers {

        /** true when the message was an answer and must not reach the chat */
        boolean answer(Player player, String message);
    }
}
