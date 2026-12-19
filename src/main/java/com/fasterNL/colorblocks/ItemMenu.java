package com.fasterNL.colorblocks;

import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/** With --edit the changes go to a draft, and closing the menu asks whether to save it to items.yml */
final class ItemMenu implements Listener {

    private static final int LIST_SIZE = 54;
    private static final int PAGE_SIZE = 45;
    private static final int SLOT_PREVIOUS = 45;
    private static final int SLOT_NEW_ITEM = 47;
    private static final int SLOT_INFO = 49;
    private static final int SLOT_NEXT = 53;
    private static final int SAVE_SIZE = 27;
    private static final int SLOT_SAVE = 11;
    private static final int SLOT_BACK = 13;
    private static final int SLOT_DISCARD = 15;
    private static final int MAX_SAVE_LINES = 12;

    enum Kind {
        LIST,
        SETTINGS,
        COLOR,
        SAVE
    }

    enum Prompt {
        NAME,
        LORE,
        COLOR,
        SOUND,
        NEW_ID
    }

    record Waiting(Prompt prompt, String itemId) {
    }

    private final ColorBlocks plugin;
    private final ItemSettingsWindow settingsWindow;
    private final ItemColorWindow colorWindow;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, ItemDraft> drafts = new HashMap<>();
    // The chat event reads it from its own thread
    private final Map<UUID, Waiting> waiting = new ConcurrentHashMap<>();
    private boolean closingAll;

    ItemMenu(ColorBlocks plugin) {
        this.plugin = plugin;
        this.settingsWindow = new ItemSettingsWindow(plugin, this);
        this.colorWindow = new ItemColorWindow(plugin, this, settingsWindow);
    }

    /** In edit mode the last unsaved draft comes back */
    void open(Player player, boolean edit) {
        UUID id = player.getUniqueId();
        waiting.remove(id);
        if (edit && !drafts.containsKey(id)) {
            YamlConfiguration file = readItemsFile(player);
            if (file == null) {
                return;
            }
            drafts.put(id, ItemDraft.of(file));
        }
        Session session = new Session(edit);
        sessions.put(id, session);
        showList(player, session);
        if (edit && drafts.get(id).isDirty()) {
            info(player, "Your unsaved changes are back");
        }
    }

    /** Drafts are not kept over a restart */
    void closeAll() {
        closingAll = true;
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (player.getOpenInventory().getTopInventory().getHolder() instanceof Window) {
                player.closeInventory();
            }
        }
        sessions.clear();
        drafts.clear();
        waiting.clear();
    }

    void showList(Player player, Session session) {
        session.itemId = null;
        session.selected = null;
        session.crafts = false;
        session.deleteArmed = false;
        Inventory inventory = window(player, session, Kind.LIST, "", session.edit ? "Items: edit" : "Items", LIST_SIZE);
        renderList(inventory, player, session);
    }

    void showSettings(Player player, Session session, String itemId) {
        settingsWindow.show(player, session, itemId);
    }

    void showColor(Player player, Session session) {
        colorWindow.show(player, session);
    }

    /** The open window of this kind and key is drawn again in place, so an item on the cursor stays */
    Inventory window(Player player, Session session, Kind kind, String key, String title, int size) {
        Inventory top = player.getOpenInventory().getTopInventory();
        if (top.getHolder() instanceof Window open && open.kind == kind && open.key.equals(key)) {
            return top;
        }
        Window holder = new Window(kind, key);
        Inventory inventory = plugin.getPlatform().inventory(holder, size, title);
        holder.inventory = inventory;
        session.navigating = true;
        try {
            player.openInventory(inventory);
        } finally {
            session.navigating = false;
        }
        return inventory;
    }

    private void renderList(Inventory inventory, Player player, Session session) {
        inventory.clear();
        List<String> ids = listIds(player, session);
        int pages = Math.max(1, (ids.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        session.page = Math.max(0, Math.min(pages - 1, session.page));
        BrushCatalog.Load load = session.edit ? BrushCatalog.load(draft(player).root()) : null;
        int first = session.page * PAGE_SIZE;
        for (int index = first; index < Math.min(first + PAGE_SIZE, ids.size()); index++) {
            inventory.setItem(index - first, listIcon(player, session, load, ids.get(index)));
        }
        for (int slot = PAGE_SIZE; slot < LIST_SIZE; slot++) {
            inventory.setItem(slot, ItemMenuIcons.filler());
        }

        List<Text> info = new ArrayList<>();
        info.add(ItemMenuIcons.line("Items", Integer.toString(ids.size())));
        if (session.edit) {
            ItemDraft draft = draft(player);
            info.add(ItemMenuIcons.line("Changed", Integer.toString(draft.changedIds().size())));
            info.add(ItemMenuIcons.line("New", Integer.toString(draft.createdIds().size())));
            info.add(ItemMenuIcons.line("Deleted", Integer.toString(draft.deletedIds().size())));
            info.add(ItemMenuIcons.note("Closing the menu asks to save items.yml"));
            inventory.setItem(SLOT_NEW_ITEM, ItemMenuIcons.named(Material.LIME_BANNER, "New item", List.of(
                    ItemMenuIcons.note("The id is typed in chat"),
                    ItemMenuIcons.action("LMB", "create")
            )));
        } else {
            int rejected = plugin.getBrushCatalog().rejected().size();
            if (rejected > 0) {
                info.add(ItemMenuIcons.state("Rejected by items.yml: " + rejected, Text.RED));
            }
            if (player.hasPermission(ColorBlocksPermissions.ITEM_EDIT)) {
                info.add(ItemMenuIcons.note("/cb item menu --edit changes them"));
            }
        }
        inventory.setItem(SLOT_INFO, ItemMenuIcons.named(Material.BOOK, "items.yml", info));
        if (pages > 1) {
            List<Text> page = List.of(ItemMenuIcons.line("Page", (session.page + 1) + "/" + pages));
            inventory.setItem(SLOT_PREVIOUS, ItemMenuIcons.named(Material.ARROW, "Previous page", page));
            inventory.setItem(SLOT_NEXT, ItemMenuIcons.named(Material.ARROW, "Next page", page));
        }
    }

    private ItemStack listIcon(Player player, Session session, BrushCatalog.Load load, String id) {
        BrushDefinition brush;
        String problem = null;
        if (session.edit) {
            brush = load.items().get(id.trim().toLowerCase(Locale.ROOT));
            problem = load.rejected().get(id);
        } else {
            brush = plugin.getBrushCatalog().find(id).orElse(null);
        }
        List<Text> lore = new ArrayList<>();
        ItemStack icon;
        if (brush != null && problem == null) {
            icon = plugin.getBrushCatalog().createItem(brush, plugin.getPaintItemData());
            lore.addAll(summary(brush));
        } else {
            icon = ItemMenuIcons.named(Material.BARRIER, id, List.of());
            lore.add(ItemMenuIcons.state("Rejected: " + problem, Text.RED));
        }
        if (session.edit && draft(player).isNew(id)) {
            lore.add(ItemMenuIcons.state("New", Text.GREEN));
        } else if (session.edit && draft(player).isChanged(id)) {
            lore.add(ItemMenuIcons.state("Changed", Text.YELLOW));
        }
        lore.add(ItemMenuIcons.action("LMB", "settings"));
        if (canGive(player, id)) {
            lore.add(ItemMenuIcons.action("RMB", "get the item"));
        }
        return ItemMenuIcons.withLore(icon, lore);
    }

    List<Text> summary(BrushDefinition brush) {
        List<Text> lines = new ArrayList<>();
        lines.add(ItemMenuIcons.line("Id", brush.id()));
        lines.add(ItemMenuIcons.line("Type", switch (brush.type()) {
            case STICK -> "brush";
            case ERASE -> "eraser";
            case FILL -> "fill";
        }));
        if (brush.paintsColor()) {
            lines.add(ItemMenuIcons.line("Color", brush.randomColor() ? "random" : ItemEdits.hexColor(brush.rgb())));
        }
        if (brush.type() != BrushDefinition.ToolType.FILL) {
            lines.add(ItemMenuIcons.line("Radius", Integer.toString(brush.radius())));
            lines.add(ItemMenuIcons.line("Shape", brush.shape().name().toLowerCase(Locale.ROOT)));
        }
        if (brush.hasModel()) {
            lines.add(ItemMenuIcons.line("Model", brush.model()));
        }
        lines.add(ItemMenuIcons.line("Craft stages", Integer.toString(plugin.getBrushRecipes().stages(brush.id()).size())));
        return lines;
    }

    private void showSave(Player player, Session session) {
        Inventory inventory = window(player, session, Kind.SAVE, "", "Save items.yml?", SAVE_SIZE);
        renderSave(inventory, player, savingProblems(player));
    }

    private void renderSave(Inventory inventory, Player player, List<String> problems) {
        inventory.clear();
        for (int slot = 0; slot < SAVE_SIZE; slot++) {
            inventory.setItem(slot, ItemMenuIcons.filler());
        }
        ItemDraft draft = draft(player);
        List<Text> lore = new ArrayList<>();
        draft.changedIds().forEach(id -> lore.add(ItemMenuIcons.line("Changed", id)));
        draft.createdIds().forEach(id -> lore.add(ItemMenuIcons.line("New", id)));
        draft.deletedIds().forEach(id -> lore.add(ItemMenuIcons.line("Deleted", id + ", with its crafts")));
        if (lore.size() > MAX_SAVE_LINES) {
            int hidden = lore.size() - MAX_SAVE_LINES;
            lore.subList(MAX_SAVE_LINES, lore.size()).clear();
            lore.add(ItemMenuIcons.note("and " + hidden + " more"));
        }
        problems.forEach(problem -> lore.add(ItemMenuIcons.state(problem, Text.RED)));
        lore.add(ItemMenuIcons.action("LMB", problems.isEmpty() ? "save" : "fix the items first"));
        inventory.setItem(SLOT_SAVE, ItemMenuIcons.named(Material.LIME_CONCRETE, "Save items.yml", lore));
        inventory.setItem(SLOT_BACK, ItemMenuIcons.named(Material.ARROW, "Back to editing", List.of()));
        inventory.setItem(SLOT_DISCARD, ItemMenuIcons.named(Material.RED_CONCRETE, "Discard the changes", List.of(
                ItemMenuIcons.note("items.yml stays as it is")
        )));
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof Window window) || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= top.getSize()) {
            // Shift moves and double click collecting in the player's own inventory would reach the menu
            InventoryAction action = event.getAction();
            if (action == InventoryAction.MOVE_TO_OTHER_INVENTORY || action == InventoryAction.COLLECT_TO_CURSOR) {
                event.setCancelled(true);
            }
            return;
        }
        event.setCancelled(true);
        Session session = sessions.get(player.getUniqueId());
        if (session == null) {
            later(player::closeInventory);
            return;
        }
        switch (window.kind) {
            case LIST -> clickList(player, session, top, slot, event.getClick());
            case SETTINGS -> settingsWindow.click(player, session, top, slot, event.getClick(), event.getCursor());
            case COLOR -> colorWindow.click(player, session, top, slot, event.getClick());
            case SAVE -> clickSave(player, session, top, slot);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (top.getHolder() instanceof Window
                && event.getRawSlots().stream().anyMatch(slot -> slot < top.getSize())) {
            event.setCancelled(true);
        }
    }

    private void clickList(Player player, Session session, Inventory inventory, int slot, ClickType click) {
        if (slot == SLOT_PREVIOUS || slot == SLOT_NEXT) {
            session.page += slot == SLOT_NEXT ? 1 : -1;
            renderList(inventory, player, session);
            return;
        }
        if (slot == SLOT_NEW_ITEM && session.edit) {
            ask(player, session, new Waiting(Prompt.NEW_ID, null), "Type the id of the new item in chat");
            return;
        }
        List<String> ids = listIds(player, session);
        int index = session.page * PAGE_SIZE + slot;
        if (slot >= PAGE_SIZE || index >= ids.size()) {
            return;
        }
        String id = ids.get(index);
        if (click.isRightClick()) {
            give(player, id);
        } else if (click.isLeftClick()) {
            later(() -> showSettings(player, session, id));
        }
    }

    private void clickSave(Player player, Session session, Inventory inventory, int slot) {
        if (slot == SLOT_SAVE) {
            save(player, session, inventory);
        } else if (slot == SLOT_BACK) {
            later(() -> {
                if (session.itemId != null && draft(player).exists(session.itemId)) {
                    showSettings(player, session, session.itemId);
                } else {
                    showList(player, session);
                }
            });
        } else if (slot == SLOT_DISCARD) {
            drafts.remove(player.getUniqueId());
            sessions.remove(player.getUniqueId());
            later(player::closeInventory);
            info(player, "Changes discarded");
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof Window window)
                || !(event.getPlayer() instanceof Player player)) {
            return;
        }
        UUID id = player.getUniqueId();
        Session session = sessions.get(id);
        if (session == null || session.navigating || closingAll) {
            return;
        }
        if (window.kind == Kind.SAVE) {
            sessions.remove(id);
            info(player, "Changes are not saved yet. Save or discard them: /cb item menu --edit");
            return;
        }
        ItemDraft draft = drafts.get(id);
        if (session.edit && draft != null && draft.isDirty() && plugin.isEnabled()) {
            later(() -> {
                if (player.isOnline() && sessions.get(id) == session) {
                    showSave(player, session);
                }
            });
            return;
        }
        sessions.remove(id);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        sessions.remove(id);
        drafts.remove(id);
        waiting.remove(id);
    }

    /** The answer opens the menu again */
    void ask(Player player, Session session, Waiting what, String question) {
        waiting.put(player.getUniqueId(), what);
        later(() -> {
            session.navigating = true;
            try {
                player.closeInventory();
            } finally {
                session.navigating = false;
            }
        });
        info(player, question + ". " + ItemEdits.CANCEL_WORD + " cancels");
    }

    // Chat comes on its own thread, the answer is handled on the main one
    boolean answerFromChat(Player player, String message) {
        Waiting what = waiting.get(player.getUniqueId());
        if (what == null) {
            return false;
        }
        String answer = message.trim();
        plugin.getServer().getScheduler().runTask(plugin, () -> answer(player, what, answer));
        return true;
    }

    private void answer(Player player, Waiting what, String answer) {
        UUID id = player.getUniqueId();
        Session session = sessions.get(id);
        ItemDraft draft = drafts.get(id);
        if (waiting.get(id) != what || !player.isOnline() || session == null || draft == null) {
            return;
        }
        if (answer.equalsIgnoreCase(ItemEdits.CANCEL_WORD)) {
            waiting.remove(id);
            reopen(player, session, what);
            return;
        }
        String problem;
        if (what.prompt() == Prompt.NEW_ID) {
            problem = createItem(draft, answer.toLowerCase(Locale.ROOT));
        } else if (!draft.exists(what.itemId())) {
            waiting.remove(id);
            reopen(player, session, what);
            return;
        } else {
            problem = settingsWindow.answer(player, draft, what, answer);
        }
        if (problem != null) {
            error(player, problem + ". Type it again or " + ItemEdits.CANCEL_WORD);
            return;
        }
        waiting.remove(id);
        reopen(player, session, what.prompt() == Prompt.NEW_ID
                ? new Waiting(Prompt.NEW_ID, answer.toLowerCase(Locale.ROOT))
                : what);
    }

    private String createItem(ItemDraft draft, String itemId) {
        Optional<String> problem = ItemEdits.newIdError(itemId);
        if (problem.isPresent()) {
            return problem.get();
        }
        if (draft.takes(itemId)) {
            return "Item '" + itemId + "' already exists";
        }
        draft.create(itemId, ItemEdits.newItem());
        return null;
    }

    private void reopen(Player player, Session session, Waiting what) {
        if (what.itemId() != null && draft(player).exists(what.itemId())) {
            session.itemId = what.itemId();
            if (what.prompt() == Prompt.COLOR) {
                showColor(player, session);
            } else {
                showSettings(player, session, what.itemId());
            }
        } else {
            showList(player, session);
        }
    }

    /** New items, and ones that loaded before but would be rejected now */
    private List<String> savingProblems(Player player) {
        YamlConfiguration disk = readItemsFile(player);
        if (disk == null) {
            return List.of("items.yml cannot be read");
        }
        return savingProblems(draft(player), disk);
    }

    static List<String> savingProblems(ItemDraft draft, YamlConfiguration disk) {
        BrushCatalog.Load before = BrushCatalog.load(disk);
        draft.applyTo(disk);
        BrushCatalog.Load after = BrushCatalog.load(disk);
        Set<String> touched = new LinkedHashSet<>(draft.changedIds());
        touched.addAll(draft.createdIds());
        List<String> problems = new ArrayList<>();
        for (String id : touched) {
            String reason = after.rejected().get(id);
            if (reason != null && (draft.isNew(id) || !before.rejected().containsKey(id))) {
                problems.add(id + ": " + reason);
            }
        }
        return problems;
    }

    private void save(Player player, Session session, Inventory inventory) {
        UUID id = player.getUniqueId();
        ItemDraft draft = drafts.get(id);
        YamlConfiguration disk = readItemsFile(player);
        if (draft == null || disk == null) {
            return;
        }
        List<String> problems = savingProblems(draft, disk);
        if (!problems.isEmpty()) {
            problems.forEach(problem -> error(player, "Could not save items.yml: " + problem));
            renderSave(inventory, player, problems);
            return;
        }
        try {
            // Bukkit would write the frame of the header as "# ####"
            java.nio.file.Path itemsFile = plugin.getBrushCatalog().file().toPath();
            String original = java.nio.file.Files.readString(itemsFile, java.nio.charset.StandardCharsets.UTF_8);
            java.nio.file.Files.writeString(itemsFile, ConfigText.saveKeepingHeader(disk, original),
                    java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException exception) {
            plugin.getLogger().log(Level.SEVERE, "Could not save items.yml", exception);
            error(player, "Could not save items.yml. Check the console");
            return;
        }
        for (String deleted : draft.deletedIds()) {
            try {
                plugin.getBrushRecipes().removeItem(deleted);
            } catch (IOException exception) {
                plugin.getLogger().log(Level.SEVERE, "Could not remove the crafts of '" + deleted + "'", exception);
                error(player, "Could not remove the crafts of '" + deleted + "'. Check the console");
            }
        }
        String summary = draft.changedIds().size() + " changed, " + draft.createdIds().size() + " new, "
                + draft.deletedIds().size() + " deleted";
        drafts.remove(id);
        sessions.remove(id);
        later(player::closeInventory);
        plugin.reloadItems();
        success(player, "Saved items.yml: " + summary);
    }

    ItemDraft draft(Player player) {
        return Objects.requireNonNull(drafts.get(player.getUniqueId()), "draft");
    }

    private List<String> listIds(Player player, Session session) {
        return session.edit ? draft(player).ids() : plugin.getBrushCatalog().ids();
    }

    boolean canGive(Player player, String itemId) {
        return player.hasPermission(ColorBlocksPermissions.GIVE) && plugin.getBrushCatalog().find(itemId).isPresent();
    }

    /** The saved item, without the changes of the draft */
    void give(Player player, String itemId) {
        if (!player.hasPermission(ColorBlocksPermissions.GIVE)) {
            return;
        }
        BrushDefinition brush = plugin.getBrushCatalog().find(itemId).orElse(null);
        if (brush == null) {
            error(player, "Item not found in the saved items.yml: " + itemId);
            return;
        }
        ItemStack item = plugin.getBrushCatalog().createItem(brush, plugin.getPaintItemData());
        player.getInventory().addItem(item).values()
                .forEach(rest -> player.getWorld().dropItemNaturally(player.getLocation(), rest));
    }

    private YamlConfiguration readItemsFile(CommandSender sender) {
        YamlConfiguration config = new YamlConfiguration();
        try {
            config.load(plugin.getBrushCatalog().file());
            return config;
        } catch (IOException | InvalidConfigurationException exception) {
            String message = Objects.toString(exception.getMessage(), exception.getClass().getSimpleName());
            error(sender, "Could not read items.yml: " + message.lines().findFirst().orElse(message));
            return null;
        }
    }

    void later(Runnable task) {
        if (plugin.isEnabled()) {
            plugin.getServer().getScheduler().runTask(plugin, task);
        }
    }

    void success(CommandSender sender, String message) {
        plugin.getPlatform().send(sender, Chat.success(message));
    }

    void info(CommandSender sender, String message) {
        plugin.getPlatform().send(sender, Chat.info(message));
    }

    void error(CommandSender sender, String message) {
        plugin.getPlatform().send(sender, Chat.error(message));
    }

    static final class Session {

        final boolean edit;
        int page;
        /** null while the item list is open */
        String itemId;
        /** The number setting the sticks change, null without sticks */
        ItemSettingsWindow.Setting selected;
        /** The offset axis the sticks change: 0, 1, 2 for X, Y, Z */
        int axis;
        boolean crafts;
        boolean deleteArmed;
        /** Set when the menu itself closes or switches the window, so no save question comes */
        boolean navigating;

        Session(boolean edit) {
            this.edit = edit;
        }
    }

    static final class Window implements InventoryHolder {

        final Kind kind;
        final String key;
        private Inventory inventory;

        Window(Kind kind, String key) {
            this.kind = kind;
            this.key = key;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
