package com.fasterNL.colorblocks;

import org.bstats.bukkit.Metrics;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

public final class ColorBlocks extends JavaPlugin {

    private static final int BSTATS_PLUGIN_ID = 35166;
    static final List<String> COMMAND_ALIASES = List.of("cb", "color");

    private ColorBlocksSettings settings;
    private BrushCatalog brushCatalog;
    private ItemColorTintSupport itemColorTintSupport;
    private ItemColorAppearance itemColorAppearance;
    private ColorBlocksApi api;
    private PaintItemData paintItemData;
    private PaintDisplayRegistry paintDisplayRegistry;
    private PaintCanvasManager paintCanvasManager;
    private TreePaint treePaint;
    private final PaintHistory paintHistory = new PaintHistory();
    private BrushRecipes brushRecipes;
    private RecipeEditor recipeEditor;
    private ItemMenu itemMenu;
    private ColorBlocksPermissions permissions;
    private Metrics metrics;
    private PackServer packServer;
    private PackDelivery packDelivery;
    private UpdateChecker updateChecker;
    private final LogCounter logCounter = new LogCounter();
    private Platform platform;
    private int packModels;
    private Command registeredCommand;

    @Override
    public void onEnable() {
        getLogger().removeHandler(logCounter);
        getLogger().addHandler(logCounter);
        getLogger().info("Starting");
        platform = Platform.detect();

        saveDefaultConfig();
        permissions = new ColorBlocksPermissions(getServer().getPluginManager());
        itemColorTintSupport = new ItemColorTintSupport(this);
        itemColorAppearance = new ItemColorAppearance(itemColorTintSupport);
        paintItemData = new PaintItemData(this);
        packServer = new PackServer(getLogger());
        packDelivery = new PackDelivery(this, packServer);
        updateChecker = new UpdateChecker(this);
        reloadPluginSettings();

        paintDisplayRegistry = new PaintDisplayRegistry(this);
        BlockGeometryResolver geometryResolver = new BlockGeometryResolver();
        paintCanvasManager = new PaintCanvasManager(this, paintDisplayRegistry, geometryResolver);
        treePaint = loadTreePaint();
        paintDisplayRegistry.treePaint(treePaint);
        brushRecipes = new BrushRecipes(this);
        brushRecipes.reload();
        recipeEditor = new RecipeEditor(this, brushRecipes);
        itemMenu = new ItemMenu(this);
        getServer().getPluginManager().registerEvents(brushRecipes, this);
        getServer().getPluginManager().registerEvents(itemMenu, this);
        getServer().getPluginManager().registerEvents(packDelivery, this);

        api = new ColorBlocksApi(this);
        getServer().getServicesManager().register(
                ColorBlocksApi.class,
                api,
                this,
                ServicePriority.Normal
        );

        registerCommands();
        getServer().getPluginManager().registerEvents(paintDisplayRegistry, this);
        platform.listen(this, itemMenu::answerFromChat, paintDisplayRegistry);
        getServer().getPluginManager().registerEvents(recipeEditor, this);
        getServer().getPluginManager().registerEvents(
                new PaintInteractionListener(
                        this,
                        geometryResolver,
                        paintCanvasManager
                ),
                this
        );
        paintDisplayRegistry.purgeExpiredLoadedDisplays();
        paintDisplayRegistry.enforceLimit(settings.maxColorBlocks());
        getServer().getPluginManager().registerEvents(
                new PaintBlockLifecycleListener(paintDisplayRegistry),
                this
        );
        PaintSurfaceValidator surfaceValidator = new PaintSurfaceValidator(
                paintDisplayRegistry,
                new PaintSurfaceStorage(this),
                geometryResolver,
                this::shaped
        );
        getServer().getScheduler().runTaskTimer(this, surfaceValidator::tick, 1L, 1L);

        getLogger().info("Started");
    }

    @Override
    public void onDisable() {
        // Craft windows save on close, while the listener still works
        if (recipeEditor != null) {
            recipeEditor.closeAll();
        }
        if (itemMenu != null) {
            itemMenu.closeAll();
        }
        itemMenu = null;
        if (permissions != null) {
            permissions.unregisterItems();
            permissions = null;
        }
        if (brushRecipes != null) {
            brushRecipes.unregisterAll();
        }
        recipeEditor = null;
        brushRecipes = null;
        if (metrics != null) {
            metrics.shutdown();
            metrics = null;
        }
        if (packServer != null) {
            packServer.stop();
            packServer = null;
        }
        packDelivery = null;
        if (updateChecker != null) {
            updateChecker.stop();
            updateChecker = null;
        }
        unregisterCommand();
        getServer().getServicesManager().unregisterAll(this);
        api = null;
        if (treePaint != null) {
            treePaint.stop();
            treePaint = null;
        }
        paintCanvasManager = null;
        paintDisplayRegistry = null;
        paintItemData = null;
        brushCatalog = null;
        itemColorAppearance = null;
        itemColorTintSupport = null;
        settings = null;

        getLogger().info("Stopped");
        getLogger().removeHandler(logCounter);
    }

    public void reloadPluginSettings() {
        reloadConfig();
        settings = ColorBlocksSettings.load(this);
        if (!platform.customFonts()) {
            settings = settings.withDefaultFontGlyphs();
        }
        applyPackServer();
        if (brushCatalog == null) {
            brushCatalog = new BrushCatalog(this);
            registerItemPermissions();
            buildResourcePack();
        } else {
            reloadItems();
        }
        for (String config : ConfigUpdater.CONFIGS) {
            if (ConfigUpdater.isOutdated(this, config)) {
                getLogger().info(config + " can be updated: /cb update " + config + " all");
            }
        }
        updateMetrics();
        updateChecker.restart(settings.updateCheck());
        getLogger().info("Color type: " + settings.colorType().configValue());
    }

    void reloadItems() {
        brushCatalog.reload();
        // Crafts make the items of items.yml
        if (brushRecipes != null) {
            brushRecipes.reload();
        }
        registerItemPermissions();
        buildResourcePack();
    }

    private void applyPackServer() {
        PackServer.Address address = PackServer.Address.of(settings.packServer(), getServer().getPort());
        if (!packServer.apply(address)) {
            return;
        }
        getLogger().info("Pack server listens on port " + address.port());
    }

    Platform getPlatform() {
        return platform;
    }

    LogCounter getLogCounter() {
        return logCounter;
    }

    int getPackModels() {
        return packModels;
    }

    PackServer getPackServer() {
        return packServer;
    }

    PackDelivery getPackDelivery() {
        return packDelivery;
    }

    UpdateChecker getUpdateChecker() {
        return updateChecker;
    }

    private void registerItemPermissions() {
        if (permissions != null) {
            permissions.registerItems(brushCatalog.ids());
        }
    }

    ItemMenu getItemMenu() {
        if (itemMenu == null) {
            throw new IllegalStateException("Item menu is not available");
        }
        return itemMenu;
    }

    // The models and color variants depend on items.yml, so the pack is built on every item load
    private void buildResourcePack() {
        ColorPackBuilder builder = new ColorPackBuilder(
                getDataFolder().toPath().resolve(ColorPackBuilder.FOLDER),
                getLogger(),
                !platform.customFonts()
        );
        try {
            int models = builder.build(brushCatalog.itemModels());
            packModels = models;
            getLogger().info("Built resourcepacks/ColorPack.zip with " + Chat.count(models, "model"));
            Path zip = getDataFolder().toPath().resolve(ColorPackBuilder.FOLDER).resolve("ColorPack.zip");
            if (packServer.update(Files.readAllBytes(zip))) {
                packDelivery.send(getServer().getOnlinePlayers());
            }
        } catch (IOException exception) {
            getLogger().log(Level.SEVERE, "Could not build resourcepacks/ColorPack", exception);
        }
    }

    // The library itself checks the global switch, plugins/bStats/config.yml
    private void updateMetrics() {
        if (settings.bstatsData() && metrics == null) {
            metrics = new Metrics(this, BSTATS_PLUGIN_ID);
        } else if (!settings.bstatsData() && metrics != null) {
            metrics.shutdown();
            metrics = null;
        }
    }

    public ColorBlocksSettings getPluginSettings() {
        if (settings == null) {
            throw new IllegalStateException("ColorBlocks settings are not available");
        }
        return settings;
    }

    public ColorBlocksApi getApi() {
        if (api == null) {
            throw new IllegalStateException("ColorBlocks API is not available");
        }
        return api;
    }

    PaintItemData getPaintItemData() {
        if (paintItemData == null) {
            throw new IllegalStateException("Paint item data is not available");
        }
        return paintItemData;
    }

    BrushCatalog getBrushCatalog() {
        if (brushCatalog == null) {
            throw new IllegalStateException("Brush catalog is not available");
        }
        return brushCatalog;
    }

    BrushRecipes getBrushRecipes() {
        if (brushRecipes == null) {
            throw new IllegalStateException("Brush recipes are not available");
        }
        return brushRecipes;
    }

    ItemColorAppearance getItemColorAppearance() {
        if (itemColorAppearance == null) {
            throw new IllegalStateException("Item color appearance is not available");
        }
        return itemColorAppearance;
    }

    RecipeEditor getRecipeEditor() {
        if (recipeEditor == null) {
            throw new IllegalStateException("Recipe editor is not available");
        }
        return recipeEditor;
    }

    ItemColorTintSupport getItemColorTintSupport() {
        if (itemColorTintSupport == null) {
            throw new IllegalStateException("Item color tint support is not available");
        }
        return itemColorTintSupport;
    }

    // Loaded by name: a direct reference could make the JVM load LogPhysics types on a server without LogPhysics
    private TreePaint loadTreePaint() {
        org.bukkit.plugin.Plugin logPhysics = getServer().getPluginManager().getPlugin("LogPhysics");
        if (logPhysics == null || !logPhysics.isEnabled()) {
            return null;
        }
        try {
            TreePaint link = (TreePaint) Class.forName("com.fasterNL.colorblocks.LogPhysicsTreePaint")
                    .getDeclaredConstructor(ColorBlocks.class)
                    .newInstance(this);
            getLogger().info("LogPhysics found: paint falls with trees in color type resourcepack");
            return link;
        } catch (java.lang.reflect.InvocationTargetException exception) {
            getLogger().warning("Paint on LogPhysics trees is off: " + exception.getCause().getMessage());
        } catch (ReflectiveOperationException | LinkageError exception) {
            getLogger().warning("Paint on LogPhysics trees is off: this LogPhysics has no paint API");
        }
        return null;
    }

    /** A log chopped in stages or a stump as its cubes, any other block as it is */
    Block shaped(Block block) {
        return treePaint == null ? block : treePaint.shaped(block);
    }

    /** null without LogPhysics */
    TreePaint getTreePaint() {
        return treePaint;
    }

    PaintCanvasManager getPaintCanvasManager() {
        if (paintCanvasManager == null) {
            throw new IllegalStateException("Paint canvas manager is not available");
        }
        return paintCanvasManager;
    }

    PaintHistory getPaintHistory() {
        return paintHistory;
    }

    PaintDisplayRegistry getPaintDisplayRegistry() {
        if (paintDisplayRegistry == null) {
            throw new IllegalStateException("Paint display registry is not available");
        }
        return paintDisplayRegistry;
    }

    private void registerCommands() {
        ColorBlocksCommand executor = new ColorBlocksCommand(this);
        Command colorBlocksCommand = new Command("colorblocks") {
            @Override
            public boolean execute(
                    org.bukkit.command.CommandSender sender,
                    String commandLabel,
                    String[] args
            ) {
                return executor.onCommand(sender, this, commandLabel, args);
            }

            @Override
            public List<String> tabComplete(
                    org.bukkit.command.CommandSender sender,
                    String alias,
                    String[] args
            ) throws IllegalArgumentException {
                return executor.onTabComplete(sender, this, alias, args);
            }
        };

        colorBlocksCommand.setAliases(COMMAND_ALIASES);
        colorBlocksCommand.setDescription("ColorBlocks administration command");
        colorBlocksCommand.setUsage("/colorblocks <reload|item|clear|undo|info|update>");

        CommandMap commandMap = platform.commandMap();
        registeredCommand = colorBlocksCommand;
        boolean primaryNameRegistered = commandMap.register("colorblocks", colorBlocksCommand);

        if (!primaryNameRegistered) {
            getLogger().warning(
                    "Command /colorblocks is already registered; use /colorblocks:colorblocks instead"
            );
        }
        for (String alias : COMMAND_ALIASES) {
            if (!colorBlocksCommand.getAliases().contains(alias)) {
                getLogger().warning(
                        "Command alias /" + alias + " is already registered by another plugin; use /colorblocks"
                );
            }
        }
    }

    private void unregisterCommand() {
        Command command = registeredCommand;
        registeredCommand = null;
        if (command == null) {
            return;
        }

        CommandMap commandMap = platform.commandMap();
        removeFromKnownCommands(platform.knownCommands(commandMap), command);
        command.unregister(commandMap);
    }

    // On Paper 1.20.6+ the map proxies Brigadier: the iterator of its entrySet() has no remove(), and removeIf would
    // fail on every disable
    static void removeFromKnownCommands(Map<String, Command> knownCommands, Command command) {
        List<String> labels = new ArrayList<>();
        for (Map.Entry<String, Command> entry : knownCommands.entrySet()) {
            if (entry.getValue() == command) {
                labels.add(entry.getKey());
            }
        }
        for (String label : labels) {
            knownCommands.remove(label);
        }
    }
}
