package com.fasterNL.colorblocks;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.UUID;

final class PackDelivery implements Listener {

    // Once the player is in the world
    private static final long JOIN_DELAY_TICKS = 20L;

    // setResourcePack would remove the other server packs of the client, such as the stage pack of LogPhysics. With one
    // id a new version replaces the old one
    private static final UUID PACK_ID = UUID.nameUUIDFromBytes("ColorBlocks:ColorPack".getBytes(StandardCharsets.UTF_8));

    private final ColorBlocks plugin;
    private final PackServer server;

    PackDelivery(ColorBlocks plugin, PackServer server) {
        this.plugin = plugin;
        this.server = server;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                send(java.util.List.of(player));
            }
        }, JOIN_DELAY_TICKS);
    }

    void send(Collection<? extends Player> players) {
        if (!server.serves()) {
            return;
        }
        byte[] hash = server.hash();
        for (Player player : players) {
            player.addResourcePack(PACK_ID, server.url(host(player)), hash, null, false);
        }
    }

    // The host the player joined with leads to the pack server too. server-ip and localhost stand in when the client
    // sent none
    private String host(Player player) {
        String joinHost = plugin.getPlatform().joinHost(player);
        return joinHost == null || joinHost.isBlank() ? fallbackHost() : joinHost;
    }

    /** For /cb info, players get it with their own join host */
    String url() {
        return server.url(fallbackHost());
    }

    String fallbackHost() {
        String ip = plugin.getServer().getIp();
        return ip == null || ip.isBlank() ? "localhost" : ip;
    }
}
