package com.fasterNL.colorblocks;

import org.bukkit.Color;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/** custom_model_data takes colors since 1.21.4, and the plugin is built against the 1.20.4 API, hence the reflection */
final class ItemColorTintSupport {

    private static final String COMPONENT_CLASS_NAME =
            "org.bukkit.inventory.meta.components.CustomModelDataComponent";

    private final ColorBlocks plugin;
    private final Method getComponent;
    private final Method setComponent;
    private final Method getColors;
    private final Method setColors;
    private final AtomicBoolean failureLogged = new AtomicBoolean();

    ItemColorTintSupport(ColorBlocks plugin) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");

        Method resolvedGetComponent = null;
        Method resolvedSetComponent = null;
        Method resolvedGetColors = null;
        Method resolvedSetColors = null;
        try {
            Class<?> componentClass = Class.forName(
                    COMPONENT_CLASS_NAME,
                    false,
                    ItemMeta.class.getClassLoader()
            );
            resolvedGetComponent = ItemMeta.class.getMethod(
                    "getCustomModelDataComponent"
            );
            resolvedSetComponent = ItemMeta.class.getMethod(
                    "setCustomModelDataComponent",
                    componentClass
            );
            resolvedGetColors = componentClass.getMethod("getColors");
            resolvedSetColors = componentClass.getMethod("setColors", List.class);
        } catch (ClassNotFoundException | NoSuchMethodException ignored) {
            // Servers before 1.21.4 do not expose color custom model data
        }

        getComponent = resolvedGetComponent;
        setComponent = resolvedSetComponent;
        getColors = resolvedGetColors;
        setColors = resolvedSetColors;
    }

    boolean isAvailable() {
        return getComponent != null;
    }

    boolean apply(ItemStack item, int rgb) {
        Objects.requireNonNull(item, "item");
        if (!isAvailable()) {
            return false;
        }
        if (rgb < 0 || rgb > 0xFFFFFF) {
            throw new IllegalArgumentException("RGB is outside #000000..#FFFFFF");
        }

        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return false;
        }

        try {
            Object component = getComponent.invoke(meta);
            setListEntry(
                    component,
                    getColors,
                    setColors,
                    Color.fromRGB(rgb)
            );
            setComponent.invoke(meta, component);
            item.setItemMeta(meta);
            return true;
        } catch (IllegalAccessException | InvocationTargetException exception) {
            logFailure(exception);
            return false;
        }
    }

    private void setListEntry(
            Object component,
            Method getter,
            Method setter,
            Object value
    ) throws InvocationTargetException, IllegalAccessException {
        Object rawValues = getter.invoke(component);
        List<Object> values = rawValues instanceof List<?> list
                ? new ArrayList<>(list)
                : new ArrayList<>();
        if (values.isEmpty()) {
            values.add(value);
        } else {
            values.set(0, value);
        }
        setter.invoke(component, values);
    }

    private void logFailure(Exception exception) {
        if (!failureLogged.compareAndSet(false, true)) {
            return;
        }
        Throwable cause = exception instanceof InvocationTargetException invocation
                && invocation.getCause() != null
                ? invocation.getCause()
                : exception;
        plugin.getLogger().warning(
                "Could not show the item color of hex_texture: " + cause.getMessage()
        );
    }
}
