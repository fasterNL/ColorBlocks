package com.fasterNL.colorblocks;

import org.bukkit.permissions.Permissible;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.PluginManager;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * Command nodes are declared in plugin.yml, the use and craft nodes of every item are registered when items.yml loads
 */
final class ColorBlocksPermissions {

    static final String RELOAD = "colorblocks.command.reload";
    static final String ITEM_MENU = "colorblocks.command.item";
    static final String ITEM_EDIT = "colorblocks.command.item.edit";
    static final String GIVE = "colorblocks.command.give";
    static final String CRAFT_EDITOR = "colorblocks.command.craft";
    static final String CLEAR = "colorblocks.command.clear";
    static final String UNDO = "colorblocks.command.undo";
    static final String INFO = "colorblocks.command.info";
    static final String UPDATE = "colorblocks.command.update";
    static final String ERASE_OTHERS = "colorblocks.erase.others";
    static final String ALL_USE = "colorblocks.use.*";
    static final String ALL_CRAFT = "colorblocks.craft.*";

    private static final String USE_PREFIX = "colorblocks.use.";
    private static final String CRAFT_PREFIX = "colorblocks.craft.";
    private static final String LIMIT_PREFIX = "colorblocks.limit.";

    private final PluginManager pluginManager;
    private final List<Permission> itemPermissions = new ArrayList<>();

    ColorBlocksPermissions(PluginManager pluginManager) {
        this.pluginManager = pluginManager;
    }

    /** The highest colorblocks.limit.<N>, 0 for no limit */
    static int surfaceLimit(Permissible player) {
        List<String> granted = new ArrayList<>();
        for (PermissionAttachmentInfo info : player.getEffectivePermissions()) {
            if (info.getValue()) {
                granted.add(info.getPermission());
            }
        }
        return surfaceLimit(granted);
    }

    static int surfaceLimit(Collection<String> grantedNodes) {
        int limit = 0;
        for (String node : grantedNodes) {
            String lowerCase = node.toLowerCase(Locale.ROOT);
            if (!lowerCase.startsWith(LIMIT_PREFIX)) {
                continue;
            }
            try {
                limit = Math.max(limit, Integer.parseInt(lowerCase.substring(LIMIT_PREFIX.length())));
            } catch (NumberFormatException ignored) {
                // colorblocks.limit.* and other names without a number set no limit
            }
        }
        return limit;
    }

    static String use(String itemId) {
        return USE_PREFIX + itemId.toLowerCase(Locale.ROOT);
    }

    static String craft(String itemId) {
        return CRAFT_PREFIX + itemId.toLowerCase(Locale.ROOT);
    }

    /** Nodes are children of their wildcard, so a negated wildcard takes them all */
    void registerItems(Collection<String> itemIds) {
        unregisterItems();
        for (String id : itemIds) {
            register(use(id), "Paints or erases with item " + id, ALL_USE);
            register(craft(id), "Crafts the stages of item " + id, ALL_CRAFT);
        }
    }

    void unregisterItems() {
        for (Permission permission : itemPermissions) {
            for (String wildcard : List.of(ALL_USE, ALL_CRAFT)) {
                Permission parent = pluginManager.getPermission(wildcard);
                if (parent != null && parent.getChildren().remove(permission.getName()) != null) {
                    parent.recalculatePermissibles();
                }
            }
            pluginManager.removePermission(permission);
        }
        itemPermissions.clear();
    }

    private void register(String name, String description, String wildcard) {
        if (pluginManager.getPermission(name) != null) {
            return;
        }
        Permission permission = new Permission(name, description, PermissionDefault.TRUE);
        pluginManager.addPermission(permission);
        permission.addParent(wildcard, true);
        itemPermissions.add(permission);
    }
}
