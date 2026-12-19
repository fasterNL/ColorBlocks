package com.fasterNL.colorblocks;

import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Display;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * The pixels of a whole face are in the data of one of its displays, the owner. With color type default every display
 * also stores its rectangle
 */
final class PaintSurfaceStorage {

    private static final int SCHEMA = 4;
    private static final byte OWNER = 1;

    private final NamespacedKey schemaKey;
    private final NamespacedKey ownerKey;
    private final NamespacedKey partKey;
    private final NamespacedKey faceKey;
    private final NamespacedKey colorTypeKey;
    private final NamespacedKey pixelWidthKey;
    private final NamespacedKey pixelHeightKey;
    private final NamespacedKey pixelsKey;
    private final NamespacedKey displayCountKey;
    private final NamespacedKey minXKey;
    private final NamespacedKey minYKey;
    private final NamespacedKey minZKey;
    private final NamespacedKey maxXKey;
    private final NamespacedKey maxYKey;
    private final NamespacedKey maxZKey;
    private final NamespacedKey rectangleKey;
    private final NamespacedKey authorKey;

    PaintSurfaceStorage(Plugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        schemaKey = new NamespacedKey(plugin, "surface_schema");
        ownerKey = new NamespacedKey(plugin, "surface_state_owner");
        partKey = new NamespacedKey(plugin, "surface_part");
        faceKey = new NamespacedKey(plugin, "surface_face");
        colorTypeKey = new NamespacedKey(plugin, "surface_color_type");
        pixelWidthKey = new NamespacedKey(plugin, "surface_pixel_width");
        pixelHeightKey = new NamespacedKey(plugin, "surface_pixel_height");
        pixelsKey = new NamespacedKey(plugin, "surface_pixels");
        displayCountKey = new NamespacedKey(plugin, "surface_display_count");
        minXKey = new NamespacedKey(plugin, "surface_min_x");
        minYKey = new NamespacedKey(plugin, "surface_min_y");
        minZKey = new NamespacedKey(plugin, "surface_min_z");
        maxXKey = new NamespacedKey(plugin, "surface_max_x");
        maxYKey = new NamespacedKey(plugin, "surface_max_y");
        maxZKey = new NamespacedKey(plugin, "surface_max_z");
        rectangleKey = new NamespacedKey(plugin, "surface_rectangle");
        authorKey = new NamespacedKey(plugin, "surface_author");
    }

    void write(
            Display display,
            PaintSurfaceState state,
            boolean stateOwner,
            int displayCount,
            UUID author
    ) {
        if (displayCount < 1) {
            throw new IllegalArgumentException("displayCount must be positive");
        }
        PersistentDataContainer data = display.getPersistentDataContainer();
        BoundingBox bounds = state.bounds();

        data.set(schemaKey, PersistentDataType.INTEGER, SCHEMA);
        data.set(partKey, PersistentDataType.STRING, state.partId());
        data.set(faceKey, PersistentDataType.STRING, state.face().name());
        data.set(colorTypeKey, PersistentDataType.STRING, state.colorType().configValue());
        data.set(pixelWidthKey, PersistentDataType.INTEGER, state.pixelWidth());
        data.set(pixelHeightKey, PersistentDataType.INTEGER, state.pixelHeight());
        data.set(displayCountKey, PersistentDataType.INTEGER, displayCount);
        data.set(minXKey, PersistentDataType.DOUBLE, bounds.getMinX());
        data.set(minYKey, PersistentDataType.DOUBLE, bounds.getMinY());
        data.set(minZKey, PersistentDataType.DOUBLE, bounds.getMinZ());
        data.set(maxXKey, PersistentDataType.DOUBLE, bounds.getMaxX());
        data.set(maxYKey, PersistentDataType.DOUBLE, bounds.getMaxY());
        data.set(maxZKey, PersistentDataType.DOUBLE, bounds.getMaxZ());
        // Every display carries the author, so /cb clear player and the face limit read it from any of them
        if (author == null) {
            data.remove(authorKey);
        } else {
            data.set(authorKey, PersistentDataType.STRING, author.toString());
        }

        if (stateOwner) {
            data.set(ownerKey, PersistentDataType.BYTE, OWNER);
            data.set(pixelsKey, PersistentDataType.INTEGER_ARRAY, state.pixels());
        } else {
            data.remove(ownerKey);
            data.remove(pixelsKey);
        }
    }

    void writeRectangle(Display display, DefaultSurfaceRenderer.Rectangle rectangle) {
        display.getPersistentDataContainer().set(
                rectangleKey,
                PersistentDataType.INTEGER_ARRAY,
                new int[]{
                        rectangle.x(),
                        rectangle.y(),
                        rectangle.width(),
                        rectangle.height(),
                        rectangle.pixel()
                }
        );
    }

    Optional<DefaultSurfaceRenderer.Rectangle> readRectangle(Display display) {
        int[] raw = display.getPersistentDataContainer().get(
                rectangleKey,
                PersistentDataType.INTEGER_ARRAY
        );
        if (raw == null || raw.length != 5) {
            return Optional.empty();
        }
        try {
            return Optional.of(new DefaultSurfaceRenderer.Rectangle(
                    raw[0],
                    raw[1],
                    raw[2],
                    raw[3],
                    raw[4]
            ));
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    /** Who painted the face first */
    Optional<UUID> readAuthor(Display display) {
        String raw = display.getPersistentDataContainer().get(authorKey, PersistentDataType.STRING);
        if (raw == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(raw));
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    /** The part and the face, null without data of the current schema */
    String readSurfaceKey(Display display) {
        String partId = readPartId(display);
        String face = display.getPersistentDataContainer().get(faceKey, PersistentDataType.STRING);
        return partId == null || face == null ? null : partId + "|" + face;
    }

    /** null without face data */
    ColorType readColorType(Display display) {
        String raw = display.getPersistentDataContainer().get(colorTypeKey, PersistentDataType.STRING);
        return raw == null ? null : ColorType.fromConfig(raw).orElse(null);
    }

    /** null without face data of the current schema */
    String readPartId(Display display) {
        PersistentDataContainer data = display.getPersistentDataContainer();
        Integer schema = data.get(schemaKey, PersistentDataType.INTEGER);
        return schema != null && schema == SCHEMA
                ? data.get(partKey, PersistentDataType.STRING)
                : null;
    }

    boolean belongsTo(Display display, String partId, BlockFace face) {
        PersistentDataContainer data = display.getPersistentDataContainer();
        Integer schema = data.get(schemaKey, PersistentDataType.INTEGER);
        String storedPart = data.get(partKey, PersistentDataType.STRING);
        String storedFace = data.get(faceKey, PersistentDataType.STRING);
        return schema != null
                && schema == SCHEMA
                && partId.equals(storedPart)
                && face.name().equals(storedFace);
    }

    /**
     * A missing or unreadable owner makes the face damaged, so a new stroke does not silently replace the old picture
     *
     * With color type default a display without a rectangle damages it too: the rectangles decide which displays stay
     */
    SurfaceRead readSurface(List<Display> displays) {
        if (displays.isEmpty()) {
            return SurfaceRead.NONE;
        }
        for (Display display : displays) {
            PersistentDataContainer data = display.getPersistentDataContainer();
            Byte owner = data.get(ownerKey, PersistentDataType.BYTE);
            if (owner == null || owner != OWNER) {
                continue;
            }
            try {
                PaintSurfaceState state = parseState(data);
                if (state.colorType() == ColorType.DEFAULT
                        && displays.stream().anyMatch(other -> readRectangle(other).isEmpty())) {
                    return new SurfaceRead(display, null, "a display has no valid rectangle");
                }
                return new SurfaceRead(display, state, null);
            } catch (RuntimeException exception) {
                String reason = exception.getMessage();
                return new SurfaceRead(
                        display,
                        null,
                        reason == null ? exception.getClass().getSimpleName() : reason
                );
            }
        }
        return new SurfaceRead(null, null, "no display holds the pixel data");
    }

    private PaintSurfaceState parseState(PersistentDataContainer data) {
        String partId = require(data, partKey, PersistentDataType.STRING);
        String faceName = require(data, faceKey, PersistentDataType.STRING);
        BlockFace face;
        try {
            face = BlockFace.valueOf(faceName);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("unknown face '" + faceName + "'");
        }
        String rawColorType = require(data, colorTypeKey, PersistentDataType.STRING);
        ColorType colorType = ColorType.fromConfig(rawColorType).orElseThrow(
                () -> new IllegalStateException("unknown color type '" + rawColorType + "'")
        );
        int pixelWidth = require(data, pixelWidthKey, PersistentDataType.INTEGER);
        int pixelHeight = require(data, pixelHeightKey, PersistentDataType.INTEGER);
        int[] pixels = require(data, pixelsKey, PersistentDataType.INTEGER_ARRAY);
        BoundingBox bounds = new BoundingBox(
                require(data, minXKey, PersistentDataType.DOUBLE),
                require(data, minYKey, PersistentDataType.DOUBLE),
                require(data, minZKey, PersistentDataType.DOUBLE),
                require(data, maxXKey, PersistentDataType.DOUBLE),
                require(data, maxYKey, PersistentDataType.DOUBLE),
                require(data, maxZKey, PersistentDataType.DOUBLE)
        );
        return new PaintSurfaceState(
                partId,
                bounds,
                face,
                pixelWidth,
                pixelHeight,
                colorType,
                pixels
        );
    }

    private static <T> T require(
            PersistentDataContainer data,
            NamespacedKey key,
            PersistentDataType<?, T> type
    ) {
        T value = data.get(key, type);
        if (value == null) {
            throw new IllegalStateException(key.getKey() + " is missing");
        }
        return value;
    }

    /** Nothing painted, a readable state with its owner, or the reason the data cannot be used */
    record SurfaceRead(Display owner, PaintSurfaceState state, String damage) {

        static final SurfaceRead NONE = new SurfaceRead(null, null, null);

        boolean damaged() {
            return damage != null;
        }
    }

    OptionalInt readExpectedDisplayCount(Display display) {
        Integer count = display.getPersistentDataContainer().get(
                displayCountKey,
                PersistentDataType.INTEGER
        );
        return count == null || count < 1 ? OptionalInt.empty() : OptionalInt.of(count);
    }
}
