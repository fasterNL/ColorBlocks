package com.fasterNL.colorblocks;

import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedSet;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Row 1 holds the item, rows 2-3 a button per items.yml key, row 4 the craft stages, row 5 the sticks of the chosen
 * number setting
 */
final class ItemSettingsWindow {

    private static final int SIZE = 54;
    private static final int SLOT_BACK = 0;
    private static final int SLOT_PREVIEW = 4;
    private static final int SLOT_DELETE = 8;
    private static final int FIRST_STAGE_SLOT = 27;
    private static final int STAGE_SLOTS = 9;
    private static final int SLOT_STICK_CENTER = 40;
    // The smallest step is next to the center
    private static final int[] DECREASE_SLOTS = {39, 38, 37};
    private static final int[] INCREASE_SLOTS = {41, 42, 43};
    private static final String[] AXES = {"X", "Y", "Z"};
    private static final Pattern SOUND_KEY = Pattern.compile("[a-z0-9_.:/-]+");

    enum Setting {
        TYPE(10, "Type"),
        MATERIAL(11, "Material"),
        NAME(12, "Name"),
        CMD(13, "Custom model data", 1, 10, 100),
        MODEL(14, "Model"),
        COLOR(15, "Color"),
        HEX_TEXTURE(16, "Color on the item"),
        COLOR_COPY(17, "Color copy"),
        LORE(19, "Lore"),
        RADIUS(20, "Radius", 1, 4),
        // The sticks change N of spray:N
        SHAPE(21, "Shape", 1, 5, 10),
        EFFECT(22, "Effect"),
        OFFSET(23, "Effect offset", 0.05, 0.1, 0.5),
        SOUND(24, "Sound"),
        CRAFTS(25, "Craft stages");

        final int slot;
        final String label;
        final double[] steps;

        Setting(int slot, String label, double... steps) {
            this.slot = slot;
            this.label = label;
            this.steps = steps;
        }

        static Setting at(int slot) {
            for (Setting setting : values()) {
                if (setting.slot == slot) {
                    return setting;
                }
            }
            return null;
        }
    }

    private final ColorBlocks plugin;
    private final ItemMenu menu;

    ItemSettingsWindow(ColorBlocks plugin, ItemMenu menu) {
        this.plugin = plugin;
        this.menu = menu;
    }

    void show(Player player, ItemMenu.Session session, String itemId) {
        boolean gone = session.edit
                ? !menu.draft(player).exists(itemId)
                : plugin.getBrushCatalog().find(itemId).isEmpty();
        if (gone) {
            menu.showList(player, session);
            return;
        }
        if (!itemId.equals(session.itemId)) {
            session.selected = null;
            session.axis = 0;
            session.crafts = false;
            session.deleteArmed = false;
        }
        session.itemId = itemId;
        Inventory inventory = menu.window(
                player,
                session,
                ItemMenu.Kind.SETTINGS,
                itemId,
                (session.edit ? "Edit: " : "Item: ") + itemId,
                SIZE
        );
        render(inventory, player, session);
    }

    private void render(Inventory inventory, Player player, ItemMenu.Session session) {
        String id = session.itemId;
        Map<String, Object> values;
        BrushDefinition brush;
        String problem = null;
        if (session.edit) {
            ItemDraft draft = menu.draft(player);
            values = draft.values(id);
            BrushCatalog.Load load = BrushCatalog.load(draft.root());
            brush = load.items().get(id.trim().toLowerCase(Locale.ROOT));
            problem = load.rejected().get(id);
        } else {
            // /cb reload may have removed the item
            brush = plugin.getBrushCatalog().find(id).orElse(null);
            if (brush == null) {
                menu.later(() -> menu.showList(player, session));
                return;
            }
            values = ItemEdits.values(brush);
        }

        inventory.clear();
        for (int slot = 0; slot < SIZE; slot++) {
            inventory.setItem(slot, ItemMenuIcons.filler());
        }
        inventory.setItem(SLOT_BACK, ItemMenuIcons.named(Material.ARROW, "Back to the list", List.of()));
        inventory.setItem(SLOT_PREVIEW, preview(player, id, brush, problem));
        if (session.edit) {
            inventory.setItem(SLOT_DELETE, ItemMenuIcons.named(Material.TNT, "Delete the item", List.of(
                    ItemMenuIcons.note("Its crafts go with it when items.yml is saved"),
                    ItemMenuIcons.action("Shift+RMB", session.deleteArmed ? "again to delete" : "delete")
            )));
        }
        for (Setting setting : Setting.values()) {
            inventory.setItem(setting.slot, icon(player, session, setting, values));
        }
        if (session.crafts) {
            renderStages(inventory, player, id);
        }
        if (session.selected != null) {
            inventory.setItem(SLOT_STICK_CENTER, icon(player, session, session.selected, values));
            for (int index = 0; index < session.selected.steps.length; index++) {
                String label = ItemEdits.number(session.selected.steps[index]);
                List<Text> lore = List.of(ItemMenuIcons.line(stickLabel(session), stickValue(session, values)));
                inventory.setItem(DECREASE_SLOTS[index], ItemMenuIcons.stick(label, false, lore));
                inventory.setItem(INCREASE_SLOTS[index], ItemMenuIcons.stick(label, true, lore));
            }
        }
    }

    private ItemStack preview(Player player, String id, BrushDefinition brush, String problem) {
        List<Text> lore = new ArrayList<>();
        ItemStack item;
        if (brush != null && problem == null) {
            item = plugin.getBrushCatalog().createItem(brush, plugin.getPaintItemData());
            lore.addAll(menu.summary(brush));
        } else {
            item = ItemMenuIcons.named(Material.BARRIER, id, List.of());
            lore.add(ItemMenuIcons.state("Rejected: " + problem, Text.RED));
        }
        lore.add(ItemMenuIcons.action("LMB", "back to the list"));
        if (menu.canGive(player, id)) {
            lore.add(ItemMenuIcons.action("RMB", "get the saved item"));
        }
        return ItemMenuIcons.withLore(item, lore);
    }

    private ItemStack icon(Player player, ItemMenu.Session session, Setting setting, Map<String, Object> values) {
        boolean edit = session.edit;
        boolean selected = session.selected == setting;
        List<Text> lore = new ArrayList<>();
        Material material;
        switch (setting) {
            case TYPE -> {
                String type = text(values.get("type")).toLowerCase(Locale.ROOT);
                material = switch (type) {
                    case "erase" -> Material.SPONGE;
                    case "fill" -> Material.BUCKET;
                    default -> Material.INK_SAC;
                };
                lore.add(value(setting, type, selected));
                lore.add(ItemMenuIcons.note("stick paints, erase removes paint"));
                lore.add(ItemMenuIcons.note("fill paints the area of one color on a face"));
                addAction(lore, edit, "Click", "next type");
            }
            case MATERIAL -> {
                String key = ItemEdits.materialKey(values);
                Material item = Material.matchMaterial(text(values.get(key)));
                material = item != null && item.isItem() && !item.isAir() ? item : Material.BARRIER;
                lore.add(value(setting, text(values.get(key)), selected));
                addAction(lore, edit, "Click with an item", "take its material");
            }
            case NAME -> {
                material = Material.NAME_TAG;
                lore.add(value(setting, values.containsKey("name") ? text(values.get("name")) : session.itemId, selected));
                addAction(lore, edit, "LMB", "type it in chat");
                addAction(lore, edit, "RMB", "the id as the name");
            }
            case CMD -> {
                material = Material.ITEM_FRAME;
                lore.add(value(setting, values.containsKey("cmd") ? text(values.get("cmd")) : "none", selected));
                lore.add(ItemMenuIcons.note("An item with a model needs 1 to 9999"));
                addAction(lore, edit, "LMB", "change with sticks");
                addAction(lore, edit, "RMB", "none");
            }
            case MODEL -> {
                material = Material.ARMOR_STAND;
                lore.add(value(setting, values.containsKey("model") ? text(values.get("model")) : "none", selected));
                List<String> models = models();
                lore.add(ItemMenuIcons.line("In resourcepacks/Resource", models.isEmpty() ? "none" : String.join(", ", models)));
                addAction(lore, edit, "LMB", "next model");
                addAction(lore, edit, "RMB", "none");
            }
            case COLOR -> {
                String color = text(values.get("color"));
                lore.add(value(setting, color.isEmpty() ? "none" : color, selected));
                addAction(lore, edit, "Click with a dye", "its color");
                addAction(lore, edit, "LMB", "pick with dyes");
                addAction(lore, edit, "RMB", "random on or off");
                var hex = ItemEdits.hexColor(color);
                if (hex.isPresent()) {
                    return ItemMenuIcons.colored(Integer.parseInt(hex.get().substring(1), 16), setting.label, lore);
                }
                material = Material.FIREWORK_STAR;
            }
            case HEX_TEXTURE -> {
                boolean on = Boolean.TRUE.equals(values.get("hex_texture"));
                material = on ? Material.LIME_DYE : Material.GRAY_DYE;
                lore.add(value(setting, Boolean.toString(on), selected));
                lore.add(ItemMenuIcons.note("The model shows the color of the item"));
                addAction(lore, edit, "Click", "switch");
            }
            case COLOR_COPY -> {
                boolean on = Boolean.TRUE.equals(values.get("color_copy"));
                material = on ? Material.LIME_DYE : Material.GRAY_DYE;
                lore.add(value(setting, Boolean.toString(on), selected));
                lore.add(ItemMenuIcons.note("Shift+RMB on a painted pixel takes its color"));
                addAction(lore, edit, "Click", "switch");
            }
            case LORE -> {
                material = Material.WRITABLE_BOOK;
                List<String> lines = loreLines(values.get("lore"));
                lore.add(value(setting, lines.isEmpty() ? "none" : Chat.count(lines.size(), "line"), selected));
                lines.forEach(line -> lore.add(ItemMenuIcons.note(line)));
                addAction(lore, edit, "LMB", "type it in chat");
                addAction(lore, edit, "RMB", "none");
            }
            case RADIUS -> {
                int radius = ItemEdits.whole(values.get("radius"), 1);
                material = Material.SLIME_BALL;
                lore.add(value(setting, Integer.toString(radius), selected));
                lore.add(ItemMenuIcons.line("Width", (radius + 1) + " pixels"));
                addFillNote(lore, values);
                addAction(lore, edit, "LMB", "change with sticks");
            }
            case SHAPE -> {
                String shape = text(values.get("shape"));
                material = Material.PAINTING;
                lore.add(value(setting, shape.isEmpty() ? "circle" : shape.toLowerCase(Locale.ROOT), selected));
                lore.add(ItemMenuIcons.note("spray covers " + Math.round(PaintSurfaceState.SPRAY_DENSITY * 100)
                        + "% of the circle"));
                lore.add(ItemMenuIcons.note("spray:N - a pixel fades toward the edge with the chance N%, by up to N%"));
                addFillNote(lore, values);
                addAction(lore, edit, "LMB", "next shape");
                if (isSpray(shape)) {
                    addAction(lore, edit, "RMB", "change N with sticks");
                }
            }
            case EFFECT -> {
                BrushDefinition.Effect effect = ItemEdits.parsedEffect(values.get("effect")).effect();
                material = switch (effect) {
                    case PIXEL -> Material.REDSTONE;
                    case ITEM -> Material.GLOWSTONE_DUST;
                    case NONE -> Material.GUNPOWDER;
                };
                lore.add(value(setting, effect.name().toLowerCase(Locale.ROOT), selected));
                lore.add(ItemMenuIcons.note("pixel: at the painted pixel, item: at the item in hand"));
                addAction(lore, edit, "Click", "next effect");
            }
            case OFFSET -> {
                BrushDefinition.EffectOffset offset = ItemEdits.parsedEffect(values.get("effect")).offset();
                double[] axes = {offset.x(), offset.y(), offset.z()};
                material = Material.COMPASS;
                for (int axis = 0; axis < AXES.length; axis++) {
                    String number = ItemEdits.number(axes[axis]);
                    lore.add(selected && session.axis == axis
                            ? ItemMenuIcons.selected(AXES[axis], number)
                            : ItemMenuIcons.line(AXES[axis], number));
                }
                addAction(lore, edit, "LMB", "change with sticks, again for the next axis");
            }
            case SOUND -> {
                String sound = text(values.get("sound"));
                material = Material.NOTE_BLOCK;
                lore.add(value(setting, sound.isEmpty() ? "none" : sound, selected));
                if (!sound.isEmpty()) {
                    lore.add(ItemMenuIcons.action("Shift+LMB", "listen"));
                }
                addAction(lore, edit, "LMB", "type the sound key in chat");
                addAction(lore, edit, "RMB", "none");
            }
            case CRAFTS -> {
                material = Material.CRAFTING_TABLE;
                SortedSet<Integer> stages = plugin.getBrushRecipes().stages(session.itemId);
                lore.add(value(setting, Integer.toString(stages.size()), selected));
                lore.add(ItemMenuIcons.note("Saved at once, not with items.yml"));
                if (player.hasPermission(ColorBlocksPermissions.CRAFT_EDITOR)) {
                    lore.add(ItemMenuIcons.action("Click", session.crafts ? "hide the stages" : "show the stages"));
                }
            }
            default -> throw new IllegalStateException("Unknown setting " + setting);
        }
        return ItemMenuIcons.named(material, setting.label, lore);
    }

    private void renderStages(Inventory inventory, Player player, String id) {
        if (plugin.getBrushCatalog().find(id).isEmpty()) {
            inventory.setItem(FIRST_STAGE_SLOT, ItemMenuIcons.named(Material.PAPER, "No crafts yet", List.of(
                    ItemMenuIcons.note("Save the item into items.yml first")
            )));
            return;
        }
        SortedSet<Integer> stages = plugin.getBrushRecipes().stages(id);
        int slot = FIRST_STAGE_SLOT;
        for (int stage : stages) {
            if (slot >= FIRST_STAGE_SLOT + STAGE_SLOTS - 1) {
                break;
            }
            ItemStack paper = ItemMenuIcons.named(Material.PAPER, "Stage " + stage, List.of(
                    ItemMenuIcons.note(stage == 1 ? "Makes the item" : "Takes the item of stage " + (stage - 1)),
                    ItemMenuIcons.action("LMB", "edit")
            ));
            paper.setAmount(Math.min(64, stage));
            inventory.setItem(slot++, paper);
        }
        int next = stages.isEmpty() ? 1 : stages.last() + 1;
        inventory.setItem(slot, ItemMenuIcons.named(Material.MAP, "New stage " + next, List.of(
                ItemMenuIcons.action("LMB", "lay it out")
        )));
    }

    private static Text value(Setting setting, String value, boolean selected) {
        return selected ? ItemMenuIcons.selected("Value", value) : ItemMenuIcons.line("Value", value);
    }

    private static void addFillNote(List<Text> lore, Map<String, Object> values) {
        if ("fill".equalsIgnoreCase(text(values.get("type")))) {
            lore.add(ItemMenuIcons.note("Not used by fill items"));
        }
    }

    private static void addAction(List<Text> lore, boolean edit, String click, String what) {
        if (edit) {
            lore.add(ItemMenuIcons.action(click, what));
        }
    }

    private static String stickLabel(ItemMenu.Session session) {
        return switch (session.selected) {
            case OFFSET -> "Offset " + AXES[session.axis];
            case SHAPE -> "Spray fade";
            default -> session.selected.label;
        };
    }

    private static String stickValue(ItemMenu.Session session, Map<String, Object> values) {
        return switch (session.selected) {
            case CMD -> Integer.toString(ItemEdits.whole(values.get("cmd"), 0));
            case RADIUS -> Integer.toString(ItemEdits.whole(values.get("radius"), 1));
            case SHAPE -> ItemEdits.sprayFade(text(values.get("shape"))) + "%";
            case OFFSET -> {
                BrushDefinition.EffectOffset offset = ItemEdits.parsedEffect(values.get("effect")).offset();
                yield ItemEdits.number(new double[]{offset.x(), offset.y(), offset.z()}[session.axis]);
            }
            default -> "";
        };
    }

    void click(
            Player player,
            ItemMenu.Session session,
            Inventory inventory,
            int slot,
            ClickType click,
            ItemStack cursor
    ) {
        String id = session.itemId;
        if (id == null) {
            return;
        }
        if (slot == SLOT_BACK || (slot == SLOT_PREVIEW && click.isLeftClick())) {
            menu.later(() -> menu.showList(player, session));
            return;
        }
        if (slot == SLOT_PREVIEW && click.isRightClick()) {
            menu.give(player, id);
            return;
        }
        Setting setting = Setting.at(slot);
        if (setting == Setting.SOUND && click == ClickType.SHIFT_LEFT) {
            listen(player, session);
            return;
        }
        if (setting == Setting.CRAFTS && player.hasPermission(ColorBlocksPermissions.CRAFT_EDITOR)) {
            session.crafts = !session.crafts;
            render(inventory, player, session);
            return;
        }
        if (session.crafts && slot >= FIRST_STAGE_SLOT && slot < FIRST_STAGE_SLOT + STAGE_SLOTS) {
            openStage(player, session, slot - FIRST_STAGE_SLOT);
            return;
        }
        if (!session.edit) {
            return;
        }
        if (!menu.draft(player).exists(id)) {
            menu.later(() -> menu.showList(player, session));
            return;
        }
        if (slot == SLOT_DELETE) {
            if (click == ClickType.SHIFT_RIGHT) {
                delete(player, session, inventory);
            }
            return;
        }
        session.deleteArmed = false;
        int step = stepIndex(slot, session);
        if (step >= 0) {
            boolean increase = slot == INCREASE_SLOTS[step];
            adjust(player, session, session.selected.steps[step] * (increase ? 1 : -1));
        } else if (setting != null) {
            press(player, session, setting, click, cursor);
        }
        if (session.itemId != null) {
            render(inventory, player, session);
        }
    }

    private void press(Player player, ItemMenu.Session session, Setting setting, ClickType click, ItemStack cursor) {
        boolean right = click.isRightClick();
        switch (setting) {
            case TYPE -> change(player, session, values -> {
                values.put("type", ItemEdits.nextType(text(values.get("type"))));
                return null;
            });
            case SHAPE -> {
                if (right) {
                    String shape = text(menu.draft(player).values(session.itemId).get("shape"));
                    if (isSpray(shape)) {
                        session.selected = session.selected == setting ? null : setting;
                    }
                } else {
                    if (session.selected == setting) {
                        session.selected = null;
                    }
                    change(player, session, values -> {
                        values.put("shape", ItemEdits.nextShape(text(values.get("shape"))));
                        return null;
                    });
                }
            }
            case MATERIAL -> change(player, session, values -> {
                if (cursor == null || cursor.getType().isAir()) {
                    return "Click with an item on the cursor to take its material";
                }
                values.put(ItemEdits.materialKey(values), cursor.getType().name());
                return null;
            });
            case NAME -> {
                if (right) {
                    change(player, session, values -> {
                        values.remove("name");
                        return null;
                    });
                } else {
                    menu.ask(player, session, new ItemMenu.Waiting(ItemMenu.Prompt.NAME, session.itemId),
                            "Type the name of the item in chat");
                }
            }
            case CMD, RADIUS -> {
                if (right && setting == Setting.CMD) {
                    change(player, session, values -> {
                        values.remove("cmd");
                        return null;
                    });
                } else {
                    session.selected = session.selected == setting ? null : setting;
                }
            }
            case OFFSET -> {
                if (session.selected != Setting.OFFSET) {
                    session.selected = Setting.OFFSET;
                    session.axis = 0;
                } else if (session.axis < AXES.length - 1) {
                    session.axis++;
                } else {
                    session.selected = null;
                }
            }
            case MODEL -> change(player, session, values -> {
                String next = right ? "" : ItemEdits.nextModel(models(), text(values.get("model")));
                if (next.isEmpty()) {
                    values.remove("model");
                } else {
                    values.put("model", next);
                }
                return null;
            });
            case COLOR -> {
                Optional<DyeColor> dye = cursor == null ? Optional.empty() : DyeMixing.dyeOf(cursor.getType());
                if (dye.isPresent()) {
                    change(player, session, values -> {
                        values.put("color", ItemEdits.hexColor(DyeMixing.rgb(dye.get())));
                        return null;
                    });
                } else if (right) {
                    change(player, session, values -> {
                        values.put("color", "random".equalsIgnoreCase(text(values.get("color"))) ? "#FFFFFF" : "random");
                        return null;
                    });
                } else {
                    menu.later(() -> menu.showColor(player, session));
                }
            }
            case HEX_TEXTURE -> change(player, session, values -> {
                values.put("hex_texture", !Boolean.TRUE.equals(values.get("hex_texture")));
                return null;
            });
            case COLOR_COPY -> change(player, session, values -> {
                values.put("color_copy", !Boolean.TRUE.equals(values.get("color_copy")));
                return null;
            });
            case LORE -> {
                if (right) {
                    change(player, session, values -> {
                        values.remove("lore");
                        return null;
                    });
                } else {
                    menu.ask(player, session, new ItemMenu.Waiting(ItemMenu.Prompt.LORE, session.itemId),
                            "Type the lore in chat, \\n starts a new line");
                }
            }
            case EFFECT -> change(player, session, values -> {
                BrushCatalog.ParsedEffect effect = ItemEdits.parsedEffect(values.get("effect"));
                values.put("effect", ItemEdits.effect(ItemEdits.nextEffect(effect.effect()), effect.offset()));
                return null;
            });
            case SOUND -> {
                if (right) {
                    change(player, session, values -> {
                        values.put("sound", "");
                        return null;
                    });
                } else {
                    menu.ask(player, session, new ItemMenu.Waiting(ItemMenu.Prompt.SOUND, session.itemId),
                            "Type the sound key in chat, for example block.wool.place");
                }
            }
            default -> {
            }
        }
    }

    private void adjust(Player player, ItemMenu.Session session, double delta) {
        switch (session.selected) {
            case CMD -> change(player, session, values -> {
                values.put("cmd", ItemEdits.customModelData(ItemEdits.whole(values.get("cmd"), 0), (int) delta));
                return null;
            });
            case RADIUS -> change(player, session, values -> {
                values.put("radius", ItemEdits.radius(ItemEdits.whole(values.get("radius"), 1), (int) delta));
                return null;
            });
            case SHAPE -> change(player, session, values -> {
                values.put("shape", ItemEdits.withSprayFade(text(values.get("shape")), (int) delta));
                return null;
            });
            case OFFSET -> change(player, session, values -> {
                BrushCatalog.ParsedEffect effect = ItemEdits.parsedEffect(values.get("effect"));
                if (effect.effect() == BrushDefinition.Effect.NONE) {
                    return "Pick the pixel or item effect first";
                }
                BrushDefinition.EffectOffset offset = effect.offset();
                double[] axes = {offset.x(), offset.y(), offset.z()};
                axes[session.axis] = ItemEdits.offset(axes[session.axis], delta);
                values.put("effect", ItemEdits.effect(
                        effect.effect(),
                        new BrushDefinition.EffectOffset(axes[0], axes[1], axes[2])
                ));
                return null;
            });
            default -> {
            }
        }
    }

    // An item that was already broken takes any change, so it can be fixed one key at a time
    void change(Player player, ItemMenu.Session session, Function<Map<String, Object>, String> edit) {
        ItemDraft draft = menu.draft(player);
        String id = session.itemId;
        Map<String, Object> before = draft.values(id);
        Map<String, Object> after = new LinkedHashMap<>(before);
        String problem = edit.apply(after);
        if (problem != null) {
            menu.error(player, problem);
            return;
        }
        boolean loaded = rejection(draft, id) == null;
        draft.replace(id, after);
        String rejection = rejection(draft, id);
        if (loaded && rejection != null) {
            draft.replace(id, before);
            menu.error(player, "Could not change the item: " + rejection);
        }
    }

    // A broken lore is shown as written
    private static List<String> loreLines(Object raw) {
        try {
            return BrushCatalog.lore(raw);
        } catch (InvalidValue invalid) {
            return List.of(String.valueOf(raw));
        }
    }

    private static String rejection(ItemDraft draft, String id) {
        return BrushCatalog.load(draft.root()).rejected().get(id);
    }

    /** null when the answer is taken, otherwise what is wrong */
    String answer(Player player, ItemDraft draft, ItemMenu.Waiting what, String answer) {
        String id = what.itemId();
        Map<String, Object> values = draft.values(id);
        switch (what.prompt()) {
            case NAME -> {
                Optional<String> problem = ItemEdits.nameError(answer);
                if (problem.isPresent()) {
                    return problem.get();
                }
                values.put("name", answer);
            }
            case LORE -> {
                List<String> lines = BrushCatalog.lore(answer);
                values.put("lore", lines.size() == 1 ? lines.get(0) : lines);
            }
            case COLOR -> {
                if (answer.equalsIgnoreCase("random")) {
                    values.put("color", "random");
                } else {
                    var hex = ItemEdits.hexColor(answer);
                    if (hex.isEmpty()) {
                        return "Invalid color '" + answer + "'. Expected #RRGGBB or random";
                    }
                    values.put("color", hex.get());
                }
            }
            case SOUND -> {
                String key = answer.toLowerCase(Locale.ROOT);
                if (!SOUND_KEY.matcher(key).matches()) {
                    return "Invalid sound '" + answer + "'. Expected a key like block.wool.place";
                }
                values.put("sound", key);
            }
            default -> {
                return "Unknown question";
            }
        }
        boolean loaded = rejection(draft, id) == null;
        Map<String, Object> before = draft.values(id);
        draft.replace(id, values);
        String rejection = rejection(draft, id);
        if (loaded && rejection != null) {
            draft.replace(id, before);
            return "Could not change the item: " + rejection;
        }
        return null;
    }

    private void listen(Player player, ItemMenu.Session session) {
        Map<String, Object> values = session.edit
                ? menu.draft(player).values(session.itemId)
                : ItemEdits.values(plugin.getBrushCatalog().find(session.itemId).orElseThrow());
        String sound = text(values.get("sound"));
        if (!sound.isEmpty()) {
            player.playSound(player.getLocation(), sound, 1.0f, 1.0f);
        }
    }

    private void delete(Player player, ItemMenu.Session session, Inventory inventory) {
        if (!session.deleteArmed) {
            session.deleteArmed = true;
            render(inventory, player, session);
            return;
        }
        String id = session.itemId;
        menu.draft(player).delete(id);
        menu.info(player, "Item '" + id + "' will be deleted when you save items.yml");
        menu.later(() -> menu.showList(player, session));
    }

    private void openStage(Player player, ItemMenu.Session session, int index) {
        BrushDefinition brush = plugin.getBrushCatalog().find(session.itemId).orElse(null);
        if (brush == null) {
            return;
        }
        SortedSet<Integer> stages = plugin.getBrushRecipes().stages(brush.id());
        List<Integer> shown = new ArrayList<>(stages);
        int stage;
        if (index < shown.size() && index < STAGE_SLOTS - 1) {
            stage = shown.get(index);
        } else if (index == Math.min(shown.size(), STAGE_SLOTS - 1)) {
            stage = stages.isEmpty() ? 1 : stages.last() + 1;
        } else {
            return;
        }
        menu.later(() -> {
            session.navigating = true;
            try {
                plugin.getRecipeEditor().open(player, brush, stage, () -> {
                    if (player.isOnline()) {
                        show(player, session, brush.id());
                    }
                });
            } finally {
                session.navigating = false;
            }
        });
    }

    private int stepIndex(int slot, ItemMenu.Session session) {
        if (session.selected == null) {
            return -1;
        }
        for (int index = 0; index < session.selected.steps.length; index++) {
            if (slot == DECREASE_SLOTS[index] || slot == INCREASE_SLOTS[index]) {
                return index;
            }
        }
        return -1;
    }

    private List<String> models() {
        return ItemEdits.models(plugin.getDataFolder().toPath().resolve(ColorPackBuilder.FOLDER).resolve("Resource"));
    }

    private static boolean isSpray(String shape) {
        return shape.toLowerCase(Locale.ROOT).startsWith("spray");
    }

    static String text(Object value) {
        return Objects.toString(value, "").trim();
    }
}
