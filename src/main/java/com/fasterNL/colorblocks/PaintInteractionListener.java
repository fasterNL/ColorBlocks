package com.fasterNL.colorblocks;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.logging.Level;

final class PaintInteractionListener implements Listener {

    private static final Particle DUST_PARTICLE = resolveDustParticle();
    /** Clicks of one brush on one plane this close in time join into one line */
    static final long JOIN_MILLIS = 300L;

    private final ColorBlocks plugin;
    private final BlockGeometryResolver geometryResolver;
    private final PaintCanvasManager canvasManager;
    private final BuildPermission buildPermission;
    private final Map<UUID, LastClick> lastClicks = new HashMap<>();

    PaintInteractionListener(
            ColorBlocks plugin,
            BlockGeometryResolver geometryResolver,
            PaintCanvasManager canvasManager
    ) {
        this.plugin = plugin;
        this.geometryResolver = geometryResolver;
        this.canvasManager = canvasManager;
        this.buildPermission = new BuildPermission(plugin.getServer());
    }

    enum Role {
        IGNORE,
        PAINT,
        DENY_OFF_HAND
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) {
            return;
        }
        interact(event, false);
    }

    // A fallen tree is made of displays: a click at it with nothing behind comes as RIGHT_CLICK_AIR. A click at the
    // shulker LogPhysics puts under a stopped tree comes as RIGHT_CLICK_BLOCK on the block behind, with the block
    // already denied
    //
    // Bukkit marks both canceled, so they come here and paint only LogPhysics blocks. Another plugin refuses them by
    // denying the item
    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerUseItem(PlayerInteractEvent event) {
        boolean air = event.getAction() == Action.RIGHT_CLICK_AIR;
        boolean itemOnly = event.getAction() == Action.RIGHT_CLICK_BLOCK
                && event.useInteractedBlock() == Event.Result.DENY;
        if (!air && !itemOnly
                || event.useItemInHand() == Event.Result.DENY
                || plugin.getTreePaint() == null) {
            return;
        }
        interact(event, true);
    }

    private void interact(PlayerInteractEvent event, boolean logPhysicsOnly) {
        BrushDefinition configuredBrush = event.getItem() == null ? null : findBrush(event.getItem());
        boolean mainHandHoldsBrush = event.getHand() == EquipmentSlot.HAND
                ? configuredBrush != null
                : findBrush(event.getPlayer().getInventory().getItemInMainHand()) != null;
        Role role = classify(event.getHand(), configuredBrush != null, mainHandHoldsBrush);
        if (role == Role.IGNORE) {
            return;
        }
        // LogPhysics stops its ray at a world block in front of the tree, so a found tree is the nearer one
        TreePaint.Target tree = role == Role.PAINT ? treeTarget(event.getPlayer()) : null;
        if ((logPhysicsOnly || event.getClickedBlock() == null) && tree == null) {
            return;
        }

        event.setUseInteractedBlock(Event.Result.DENY);
        event.setUseItemInHand(Event.Result.DENY);
        event.setCancelled(true);
        if (role == Role.DENY_OFF_HAND) {
            return;
        }
        if (!event.getPlayer().hasPermission(ColorBlocksPermissions.use(configuredBrush.id()))) {
            plugin.getPlatform().actionBar(event.getPlayer(), Text.of("You cannot use this item", Text.RED));
            return;
        }
        if (tree != null) {
            paintTree(event, configuredBrush, tree);
            return;
        }

        Location interactionPoint = plugin.getPlatform().interactionPoint(event);
        if (interactionPoint == null) {
            return;
        }
        Player player = event.getPlayer();
        Block block = event.getClickedBlock();
        // A chopped log is a barrier for the client, its cubes were already tried by the own ray above
        if (TreeCellBlock.from(plugin.shaped(block)) != null) {
            return;
        }
        BlockGeometryHit hit = geometryResolver.resolve(
                block,
                event.getBlockFace(),
                interactionPoint.toVector()
        ).orElse(null);
        if (hit == null) {
            return;
        }

        try {
            // The pipette only reads the paint, so it works where the player cannot build
            if (player.isSneaking() && configuredBrush.colorCopy() && pickColor(player, configuredBrush, block, hit)) {
                return;
            }
            if (!buildPermission.allows(player, block, event.getItem())) {
                plugin.getPlatform().actionBar(player, Text.of("You cannot paint here", Text.RED));
                return;
            }
            use(event, configuredBrush, block, event.getBlockFace(), hit, interactionPoint,
                    surroundings(player, block.getWorld(), event.getItem()));
        } catch (RuntimeException exception) {
            plugin.getLogger().log(
                    Level.SEVERE,
                    "Could not paint the block at " + block.getWorld().getName() + " "
                            + block.getX() + "," + block.getY() + "," + block.getZ(),
                    exception
            );
        }
    }

    // A fallen tree takes paint only with color type resourcepack, a chopped log stays a world block and takes it with
    // either
    private TreePaint.Target treeTarget(Player player) {
        TreePaint treePaint = plugin.getTreePaint();
        if (treePaint == null) {
            return null;
        }
        TreePaint.Target fallen = plugin.getPluginSettings().colorType() == ColorType.RESOURCEPACK
                ? treePaint.target(player)
                : null;
        TreePaint.Target standing = treePaint.choppedTarget(player);
        if (fallen == null || standing == null) {
            return fallen == null ? standing : fallen;
        }
        return fallen.distance() <= standing.distance() ? fallen : standing;
    }

    // A tree block is painted in the cell where it stood, but the right to paint is checked in the cell where it is now
    private void paintTree(PlayerInteractEvent event, BrushDefinition brush, TreePaint.Target tree) {
        Player player = event.getPlayer();
        Block cell = tree.cell();
        BlockGeometryHit hit = geometryResolver.resolve(cell, tree.face(), tree.point()).orElse(null);
        if (hit == null) {
            return;
        }
        Block lying = worldBlock(cell);
        try {
            if (player.isSneaking() && brush.colorCopy() && pickColor(player, brush, cell, hit)) {
                return;
            }
            if (!buildPermission.allows(player, lying, event.getItem())) {
                plugin.getPlatform().actionBar(player, Text.of("You cannot paint here", Text.RED));
                return;
            }
            use(event, brush, cell, facing(player), hit, tree.hitPoint(), tree.cells() == null
                    ? surroundings(player, lying.getWorld(), event.getItem())
                    : treeSurroundings(player, tree.cells(), event.getItem()));
        } catch (RuntimeException exception) {
            plugin.getLogger().log(
                    Level.SEVERE,
                    "Could not paint the LogPhysics block at " + lying.getWorld().getName() + " "
                            + lying.getX() + "," + lying.getY() + "," + lying.getZ(),
                    exception
            );
        }
    }

    private static Block worldBlock(Block cell) {
        TreeCellBlock logPhysics = TreeCellBlock.from(cell);
        return logPhysics == null ? cell : logPhysics.worldBlock();
    }

    // The face of a tree block is in its standing pose, so effects take the side toward the player
    private static BlockFace facing(Player player) {
        Vector back = player.getEyeLocation().getDirection().multiply(-1.0);
        double x = Math.abs(back.getX());
        double y = Math.abs(back.getY());
        double z = Math.abs(back.getZ());
        if (y >= x && y >= z) {
            return back.getY() > 0.0 ? BlockFace.UP : BlockFace.DOWN;
        }
        if (x >= z) {
            return back.getX() > 0.0 ? BlockFace.EAST : BlockFace.WEST;
        }
        return back.getZ() > 0.0 ? BlockFace.SOUTH : BlockFace.NORTH;
    }

    // On a clean pixel the click paints as usual
    private boolean pickColor(Player player, BrushDefinition brush, Block block, BlockGeometryHit hit) {
        OptionalInt color = canvasManager.colorAt(block, hit);
        if (color.isEmpty()) {
            return false;
        }
        int rgb = color.getAsInt();
        ItemStack item = player.getInventory().getItemInMainHand();
        plugin.getPaintItemData().setColor(item, rgb);
        if (brush.hexTexture()) {
            plugin.getItemColorAppearance().show(item, brush, rgb);
        }
        plugin.getPlatform().actionBar(player, Text.of("Picked color ", Text.GRAY).then(ItemEdits.hexColor(rgb), rgb));
        return true;
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        lastClicks.remove(event.getPlayer().getUniqueId());
        plugin.getPaintHistory().forget(event.getPlayer().getUniqueId());
    }

    private void use(
            PlayerInteractEvent event,
            BrushDefinition brush,
            Block block,
            BlockFace face,
            BlockGeometryHit hit,
            Location interactionPoint,
            PaintStroke.Surroundings surroundings
    ) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();
        ItemStack brushItem = player.getInventory().getItemInMainHand();
        int pixelsPerSurface = plugin.getPluginSettings().pixelsPerSurface();

        // Holding RMB repeats the click every 4 ticks. A click soon after the last one of the same brush on the same
        // plane draws the line between them, undo takes the whole line
        long now = System.currentTimeMillis();
        PaintStroke.PlanePoint point = PaintStroke.center(block, hit, brush.radius(), pixelsPerSurface);
        LastClick last = lastClicks.get(playerId);
        boolean joined = brush.type() != BrushDefinition.ToolType.FILL
                && last != null
                && last.continuedBy(block.getWorld().getUID(), brush.id(), point, now);
        lastClicks.put(playerId, new LastClick(block.getWorld().getUID(), brush.id(), point, now));
        PaintHistory.Stroke stroke = plugin.getPaintHistory().begin(playerId, joined);
        PaintCanvasManager.Painter painter = new PaintCanvasManager.Painter(
                playerId,
                player.hasPermission(ColorBlocksPermissions.ERASE_OTHERS),
                () -> ColorBlocksPermissions.surfaceLimit(player),
                stroke
        );
        List<PaintStroke.Target> targets = brush.type() == BrushDefinition.ToolType.FILL
                ? List.of()
                : targets(block, brush, hit, joined ? last.point() : null, pixelsPerSurface, surroundings);

        // An item dyed in a craft paints with its own color
        int feedbackRgb = plugin.getPaintItemData().readColor(brushItem)
                .orElseGet(brush::nextRgb);
        if (brush.paintsColor() && brush.hexTexture()) {
            plugin.getItemColorAppearance().show(brushItem, brush, feedbackRgb);
        }
        PaintCanvasManager.PaintResult result = switch (brush.type()) {
            case FILL -> canvasManager.fill(block, hit, feedbackRgb, painter);
            case ERASE -> canvasManager.erase(targets, brush.radius(), brush.shape(), painter);
            case STICK -> canvasManager.paint(
                    targets, feedbackRgb, brush.radius(), brush.shape(), brush.sprayFade(), painter);
        };
        plugin.getPaintHistory().commit(playerId, stroke);
        if (result == PaintCanvasManager.PaintResult.UNCHANGED && painter.skippedForeignPaint()) {
            plugin.getPlatform().actionBar(player, Text.of("You cannot erase the paint of other players", Text.RED));
        }
        if (result != PaintCanvasManager.PaintResult.UNCHANGED) {
            playFeedback(event, brush, interactionPoint, face, feedbackRgb);
        }
    }

    private List<PaintStroke.Target> targets(
            Block block,
            BrushDefinition brush,
            BlockGeometryHit hit,
            PaintStroke.PlanePoint previous,
            int pixelsPerSurface,
            PaintStroke.Surroundings world
    ) {
        return previous == null
                ? PaintStroke.plan(block, hit, brush.radius(), brush.shape(), pixelsPerSurface, geometryResolver, world)
                : PaintStroke.planLine(
                        block, hit, previous, brush.radius(), brush.shape(), pixelsPerSurface, geometryResolver, world);
    }

    private record LastClick(UUID world, String brushId, PaintStroke.PlanePoint point, long at) {

        boolean continuedBy(UUID nextWorld, String nextBrushId, PaintStroke.PlanePoint next, long now) {
            return world.equals(nextWorld)
                    && brushId.equals(nextBrushId)
                    && now - at <= JOIN_MILLIS
                    && PaintStroke.joins(point, next);
        }
    }

    // After a click with the main hand the client uses the off hand separately. The brush click is already consumed, so
    // the off-hand item (a block, a bucket, flint and steel) must not act
    static Role classify(EquipmentSlot hand, boolean heldItemIsBrush, boolean mainHandHoldsBrush) {
        if (hand == EquipmentSlot.OFF_HAND) {
            return mainHandHoldsBrush ? Role.DENY_OFF_HAND : Role.IGNORE;
        }
        return heldItemIsBrush ? Role.PAINT : Role.IGNORE;
    }

    // Neighbors come only from loaded chunks, or a click at the edge would load one
    //
    // Only an opaque full block hides a face: behind glass, leaves or a slab it is visible
    private PaintStroke.Surroundings surroundings(Player player, World world, ItemStack item) {
        return new PaintStroke.Surroundings() {
            @Override
            public Block blockAt(int x, int y, int z) {
                return world.isChunkLoaded(x >> 4, z >> 4) ? plugin.shaped(world.getBlockAt(x, y, z)) : null;
            }

            // A chopped log is cut open
            @Override
            public boolean hidesFace(Block front) {
                return TreeCellBlock.from(front) == null && front.getType().isOccluding();
            }

            @Override
            public boolean mayPaint(Block block) {
                return buildPermission.allows(player, worldBlock(block), item);
            }
        };
    }

    // By the cells of the tree, the ones it does not fill are air
    private PaintStroke.Surroundings treeSurroundings(Player player, TreePaint.Cells cells, ItemStack item) {
        return new PaintStroke.Surroundings() {
            @Override
            public Block blockAt(int x, int y, int z) {
                return cells.at(x, y, z);
            }

            @Override
            public boolean hidesFace(Block front) {
                return front.getType().isOccluding();
            }

            @Override
            public boolean mayPaint(Block block) {
                TreeCellBlock cell = TreeCellBlock.from(block);
                return cell != null && cell.id() != null && buildPermission.allows(player, worldBlock(block), item);
            }
        };
    }

    private BrushDefinition findBrush(ItemStack item) {
        return plugin.getPaintItemData().readBrushId(item)
                .flatMap(plugin.getBrushCatalog()::find)
                .orElse(null);
    }

    private void playFeedback(
            PlayerInteractEvent event,
            BrushDefinition brush,
            Location pixelLocation,
            BlockFace face,
            int rgb
    ) {
        Location effectLocation = null;
        if (brush.effect() == BrushDefinition.Effect.PIXEL) {
            effectLocation = offsetPixelEffect(pixelLocation, face, brush.effectOffset());
        } else if (brush.effect() == BrushDefinition.Effect.ITEM) {
            effectLocation = offsetItemEffect(event, brush.effectOffset());
        }

        if (effectLocation != null) {
            effectLocation.getWorld().spawnParticle(
                    DUST_PARTICLE,
                    effectLocation,
                    6,
                    0.025,
                    0.025,
                    0.025,
                    0.0,
                    new Particle.DustOptions(org.bukkit.Color.fromRGB(rgb), 1.0f)
            );
        }
        if (!brush.sound().isEmpty()) {
            pixelLocation.getWorld().playSound(pixelLocation, brush.sound(), 1.0f, 1.0f);
        }
    }

    private Location offsetPixelEffect(
            Location pixelLocation,
            BlockFace face,
            BrushDefinition.EffectOffset offset
    ) {
        Vector forward = face.getDirection().normalize();
        Vector right;
        Vector up;
        if (face == BlockFace.UP) {
            right = new Vector(1.0, 0.0, 0.0);
            up = new Vector(0.0, 0.0, -1.0);
        } else if (face == BlockFace.DOWN) {
            right = new Vector(1.0, 0.0, 0.0);
            up = new Vector(0.0, 0.0, 1.0);
        } else {
            up = new Vector(0.0, 1.0, 0.0);
            right = up.clone().crossProduct(forward);
        }

        return pixelLocation.clone()
                .add(forward.clone().multiply(0.04))
                .add(right.multiply(offset.x()))
                .add(up.multiply(offset.y()))
                .add(forward.multiply(offset.z()));
    }

    private Location offsetItemEffect(
            PlayerInteractEvent event,
            BrushDefinition.EffectOffset offset
    ) {
        Location eye = event.getPlayer().getEyeLocation();
        Vector forward = eye.getDirection().normalize();
        Vector right = forward.clone().crossProduct(new Vector(0.0, 1.0, 0.0));
        if (right.lengthSquared() < 1.0e-8) {
            double yaw = Math.toRadians(eye.getYaw());
            right = new Vector(Math.cos(yaw), 0.0, Math.sin(yaw));
        } else {
            right.normalize();
        }
        Vector up = right.clone().crossProduct(forward).normalize();

        return eye.clone()
                .add(forward.clone().multiply(0.65))
                .subtract(0.0, 0.35, 0.0)
                .add(right.multiply(offset.x()))
                .add(up.multiply(offset.y()))
                .add(forward.multiply(offset.z()));
    }

    private static Particle resolveDustParticle() {
        try {
            return Particle.valueOf("DUST");
        } catch (IllegalArgumentException ignored) {
            return Particle.valueOf("REDSTONE");
        }
    }
}
