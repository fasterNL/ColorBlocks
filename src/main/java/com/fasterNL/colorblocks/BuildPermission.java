package com.fasterNL.colorblocks;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.Objects;

final class BuildPermission {

    private final Server server;

    BuildPermission(Server server) {
        this.server = Objects.requireNonNull(server, "server");
    }

    // Bukkit has no query "may one build here": protection plugins decide it in event handlers. So a trial placement of
    // the same block in its own place is called, canceled means no
    //
    // The block is the painted one, not its neighbor: paint on the outer wall of a region changes a protected block
    boolean allows(Player player, Block block, ItemStack item) {
        if (!gameModeAllowsBuilding(player.getGameMode())) {
            return false;
        }
        World world = block.getWorld();
        Location spawn = world.getSpawnLocation();
        boolean protectedSpawn = underSpawnProtection(
                server.getSpawnRadius(),
                world.equals(server.getWorlds().get(0)),
                server.getOperators().isEmpty(),
                player.isOp(),
                Math.abs(block.getX() - spawn.getBlockX()),
                Math.abs(block.getZ() - spawn.getBlockZ())
        );
        BlockPlaceEvent probe = new BlockPlaceEvent(
                block,
                block.getState(),
                block,
                item,
                player,
                !protectedSpawn,
                EquipmentSlot.HAND
        );
        server.getPluginManager().callEvent(probe);
        return !probe.isCancelled() && probe.canBuild();
    }

    static boolean gameModeAllowsBuilding(GameMode mode) {
        return mode == GameMode.SURVIVAL || mode == GameMode.CREATIVE;
    }

    // As vanilla: only in the main world and only when the server has operators
    static boolean underSpawnProtection(
            int radius,
            boolean mainWorld,
            boolean noOperators,
            boolean operator,
            int distanceX,
            int distanceZ
    ) {
        if (!mainWorld || noOperators || operator || radius <= 0) {
            return false;
        }
        return Math.max(distanceX, distanceZ) <= radius;
    }
}
