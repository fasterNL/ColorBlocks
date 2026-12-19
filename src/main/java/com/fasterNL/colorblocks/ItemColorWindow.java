package com.fasterNL.colorblocks;

import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

final class ItemColorWindow {

    private static final int SIZE = 36;
    private static final int SLOT_BACK = 27;
    private static final int SLOT_CHAT = 29;
    private static final int SLOT_PREVIEW = 31;
    private static final int SLOT_RANDOM = 33;
    private static final int DYES_PER_ROW = 8;
    private static final int ROW = 9;

    private final ColorBlocks plugin;
    private final ItemMenu menu;
    private final ItemSettingsWindow settingsWindow;

    ItemColorWindow(ColorBlocks plugin, ItemMenu menu, ItemSettingsWindow settingsWindow) {
        this.plugin = plugin;
        this.menu = menu;
        this.settingsWindow = settingsWindow;
    }

    void show(Player player, ItemMenu.Session session) {
        String id = session.itemId;
        if (id == null || !menu.draft(player).exists(id)) {
            menu.showList(player, session);
            return;
        }
        Inventory inventory = menu.window(player, session, ItemMenu.Kind.COLOR, id, "Color: " + id, SIZE);
        render(inventory, player, session);
    }

    private void render(Inventory inventory, Player player, ItemMenu.Session session) {
        String id = session.itemId;
        ItemDraft draft = menu.draft(player);
        Map<String, Object> values = draft.values(id);
        String color = ItemSettingsWindow.text(values.get("color"));
        inventory.clear();
        for (int slot = 0; slot < SIZE; slot++) {
            inventory.setItem(slot, ItemMenuIcons.filler());
        }
        for (DyeColor dye : DyeColor.values()) {
            inventory.setItem(dyeSlot(dye), dyeIcon(dye, color));
        }
        inventory.setItem(SLOT_BACK, ItemMenuIcons.named(Material.ARROW, "Back to the item", List.of()));
        inventory.setItem(SLOT_CHAT, ItemMenuIcons.named(Material.NAME_TAG, "Type HEX in chat", List.of(
                ItemMenuIcons.action("Click", "#RRGGBB or random")
        )));
        inventory.setItem(SLOT_PREVIEW, preview(draft, id, color, values));
        boolean random = "random".equalsIgnoreCase(color);
        Material randomIcon = random ? Material.LIME_DYE : Material.GRAY_DYE;
        inventory.setItem(SLOT_RANDOM, ItemMenuIcons.named(randomIcon, "Random color", List.of(
                ItemMenuIcons.line("Value", Boolean.toString(random)),
                ItemMenuIcons.note("Every stroke takes a new color"),
                ItemMenuIcons.action("Click", "switch")
        )));
    }

    private static ItemStack dyeIcon(DyeColor dye, String color) {
        int own = DyeMixing.rgb(dye);
        List<Text> lore = new ArrayList<>();
        lore.add(ItemMenuIcons.action("LMB", "mix in to get " + ItemEdits.mixColor(color, dye)));
        lore.add(ItemMenuIcons.action("RMB", "set " + ItemEdits.hexColor(own)));
        Material material = DyeMixing.DYES.entrySet().stream()
                .filter(entry -> entry.getValue() == dye)
                .map(Map.Entry::getKey)
                .findFirst()
                .orElse(Material.WHITE_DYE);
        return ItemMenuIcons.named(material, dyeName(dye), lore);
    }

    private ItemStack preview(ItemDraft draft, String id, String color, Map<String, Object> values) {
        List<Text> lore = new ArrayList<>();
        lore.add(ItemMenuIcons.line("Color", color.isEmpty() ? "none" : color));
        if (!Boolean.TRUE.equals(values.get("hex_texture"))) {
            lore.add(ItemMenuIcons.note("Color on the item is off, so the model keeps its own color"));
        }
        BrushCatalog.Load load = BrushCatalog.load(draft.root());
        BrushDefinition brush = load.items().get(id.trim().toLowerCase(Locale.ROOT));
        String problem = load.rejected().get(id);
        if (brush == null || problem != null) {
            lore.add(ItemMenuIcons.state("Rejected: " + problem, Text.RED));
            return ItemMenuIcons.named(Material.BARRIER, id, lore);
        }
        ItemStack item = plugin.getBrushCatalog().createItem(brush, plugin.getPaintItemData());
        return ItemMenuIcons.withLore(item, lore);
    }

    void click(Player player, ItemMenu.Session session, Inventory inventory, int slot, ClickType click) {
        String id = session.itemId;
        if (id == null || !menu.draft(player).exists(id)) {
            menu.later(() -> menu.showList(player, session));
            return;
        }
        if (slot == SLOT_BACK) {
            menu.later(() -> settingsWindow.show(player, session, id));
            return;
        }
        if (slot == SLOT_CHAT) {
            menu.ask(player, session, new ItemMenu.Waiting(ItemMenu.Prompt.COLOR, id),
                    "Type the color in chat: #RRGGBB or random");
            return;
        }
        if (slot == SLOT_RANDOM) {
            settingsWindow.change(player, session, values -> {
                String color = ItemSettingsWindow.text(values.get("color"));
                values.put("color", "random".equalsIgnoreCase(color) ? "#FFFFFF" : "random");
                return null;
            });
        } else {
            Optional<DyeColor> dye = dyeAt(slot);
            if (dye.isEmpty()) {
                return;
            }
            settingsWindow.change(player, session, values -> {
                String color = ItemSettingsWindow.text(values.get("color"));
                values.put("color", click.isRightClick()
                        ? ItemEdits.hexColor(DyeMixing.rgb(dye.get()))
                        : ItemEdits.mixColor(color, dye.get()));
                return null;
            });
        }
        render(inventory, player, session);
    }

    static int dyeSlot(DyeColor dye) {
        int index = dye.ordinal();
        return index / DYES_PER_ROW * ROW + index % DYES_PER_ROW;
    }

    static Optional<DyeColor> dyeAt(int slot) {
        int row = slot / ROW;
        int column = slot % ROW;
        if (slot < 0 || row > 1 || column >= DYES_PER_ROW) {
            return Optional.empty();
        }
        int index = row * DYES_PER_ROW + column;
        DyeColor[] dyes = DyeColor.values();
        return index < dyes.length ? Optional.of(dyes[index]) : Optional.empty();
    }

    private static String dyeName(DyeColor dye) {
        String name = dye.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(name.charAt(0)) + name.substring(1) + " dye";
    }
}
