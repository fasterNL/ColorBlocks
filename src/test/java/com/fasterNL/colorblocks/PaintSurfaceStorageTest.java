package com.fasterNL.colorblocks;

import com.fasterNL.colorblocks.PaintSurfaceStorage.SurfaceRead;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Display;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.fasterNL.colorblocks.TestBlocks.box;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaintSurfaceStorageTest {

    private static final Plugin PLUGIN = (Plugin) Proxy.newProxyInstance(
            PaintSurfaceStorageTest.class.getClassLoader(),
            new Class<?>[]{Plugin.class},
            (proxy, method, arguments) -> {
                if (method.getName().equals("getName")) {
                    return "ColorBlocks";
                }
                throw new UnsupportedOperationException(method.getName());
            }
    );

    private final PaintSurfaceStorage storage = new PaintSurfaceStorage(PLUGIN);

    /** The storage needs only the data container */
    private record Fake(Display display, Map<NamespacedKey, Object> data) {
    }

    private static Fake display() {
        Map<NamespacedKey, Object> data = new HashMap<>();
        ClassLoader loader = PaintSurfaceStorageTest.class.getClassLoader();
        PersistentDataContainer container = (PersistentDataContainer) Proxy.newProxyInstance(
                loader,
                new Class<?>[]{PersistentDataContainer.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "get" -> data.get((NamespacedKey) arguments[0]);
                    case "set" -> data.put((NamespacedKey) arguments[0], arguments[2]);
                    case "remove" -> data.remove((NamespacedKey) arguments[0]);
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );
        Display display = (Display) Proxy.newProxyInstance(
                loader,
                new Class<?>[]{Display.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getPersistentDataContainer" -> container;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == arguments[0];
                    case "toString" -> "display";
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );
        return new Fake(display, data);
    }

    private static NamespacedKey key(String name) {
        return new NamespacedKey(PLUGIN, name);
    }

    private static final java.util.UUID AUTHOR = java.util.UUID.fromString("00000000-0000-0000-0000-000000000007");

    private static PaintSurfaceState state() {
        int[] pixels = {0xFF0000, PaintSurfaceState.EMPTY, 0x00FF00, PaintSurfaceState.EMPTY,
                PaintSurfaceState.EMPTY, 0x0000FF, PaintSurfaceState.EMPTY, 0xFFFFFF};
        return new PaintSurfaceState("part", box(0, 0, 0, 1, 0.5, 1), BlockFace.NORTH, 4, 2,
                ColorType.RESOURCEPACK, pixels);
    }

    private Fake owner() {
        Fake fake = display();
        storage.write(fake.display(), state(), true, 1, AUTHOR);
        return fake;
    }

    @Test
    void authorIsReadBackFromEveryDisplay() {
        Fake owner = owner();
        Fake rectangle = display();
        storage.write(rectangle.display(), state(), false, 2, AUTHOR);
        Fake unsigned = display();
        storage.write(unsigned.display(), state(), true, 1, null);

        assertEquals(java.util.Optional.of(AUTHOR), storage.readAuthor(owner.display()));
        assertEquals(java.util.Optional.of(AUTHOR), storage.readAuthor(rectangle.display()));
        assertEquals(java.util.Optional.empty(), storage.readAuthor(unsigned.display()));
    }

    @Test
    void writtenStateIsReadBack() {
        Fake fake = owner();

        SurfaceRead read = storage.readSurface(List.of(fake.display()));

        assertFalse(read.damaged());
        assertSame(fake.display(), read.owner());
        PaintSurfaceState expected = state();
        assertEquals(expected.partId(), read.state().partId());
        assertEquals(expected.bounds(), read.state().bounds());
        assertEquals(expected.face(), read.state().face());
        assertEquals(expected.pixelWidth(), read.state().pixelWidth());
        assertEquals(expected.pixelHeight(), read.state().pixelHeight());
        assertEquals(expected.colorType(), read.state().colorType());
        assertArrayEquals(expected.pixels(), read.state().pixels());
    }

    @Test
    void noDisplaysMeansNothingIsPainted() {
        SurfaceRead read = storage.readSurface(List.of());

        assertFalse(read.damaged());
        assertNull(read.owner());
        assertNull(read.state());
    }

    @Test
    void ownerIsFoundAmongTheOtherDisplaysOfTheSurface() {
        Fake rectangle = display();
        storage.write(rectangle.display(), state(), false, 2, AUTHOR);
        Fake owner = display();
        storage.write(owner.display(), state(), true, 2, AUTHOR);

        SurfaceRead read = storage.readSurface(List.of(rectangle.display(), owner.display()));

        assertFalse(read.damaged());
        assertSame(owner.display(), read.owner());
    }

    @Test
    void surfaceWithoutAnOwnerIsDamaged() {
        Fake rectangle = display();
        storage.write(rectangle.display(), state(), false, 2, AUTHOR);

        SurfaceRead read = storage.readSurface(List.of(rectangle.display()));

        assertTrue(read.damaged());
        assertEquals("no display holds the pixel data", read.damage());
        assertNull(read.state());
    }

    @Test
    void missingPixelsAreReported() {
        Fake fake = owner();
        fake.data().remove(key("surface_pixels"));

        assertEquals("surface_pixels is missing", storage.readSurface(List.of(fake.display())).damage());
    }

    @Test
    void pixelCountThatDoesNotMatchTheSizeIsReported() {
        Fake fake = owner();
        fake.data().put(key("surface_pixel_width"), 5);

        assertEquals("Pixel array does not match its dimensions",
                storage.readSurface(List.of(fake.display())).damage());
    }

    @Test
    void unknownFaceIsReported() {
        Fake fake = owner();
        fake.data().put(key("surface_face"), "SIDEWAYS");

        assertEquals("unknown face 'SIDEWAYS'", storage.readSurface(List.of(fake.display())).damage());
    }

    @Test
    void unknownColorTypeIsReported() {
        Fake fake = owner();
        fake.data().put(key("surface_color_type"), "hologram");

        assertEquals("unknown color type 'hologram'", storage.readSurface(List.of(fake.display())).damage());
    }

    private static PaintSurfaceState defaultState() {
        PaintSurfaceState state = state();
        return new PaintSurfaceState(state.partId(), state.bounds(), state.face(), state.pixelWidth(),
                state.pixelHeight(), ColorType.DEFAULT, state.pixels());
    }

    @Test
    void rectangleIsReadBack() {
        Fake fake = display();
        DefaultSurfaceRenderer.Rectangle rectangle = new DefaultSurfaceRenderer.Rectangle(1, 0, 2, 1, 0x00FF00);

        storage.writeRectangle(fake.display(), rectangle);

        assertEquals(Optional.of(rectangle), storage.readRectangle(fake.display()));
    }

    @Test
    void invalidRectangleIsNotRead() {
        Fake fake = display();
        fake.data().put(key("surface_rectangle"), new int[]{0, 0, 0, 1, 0xFF0000});

        assertEquals(Optional.empty(), storage.readRectangle(fake.display()));
    }

    @Test
    void defaultSurfaceWithRectanglesIsRead() {
        Fake owner = display();
        storage.write(owner.display(), defaultState(), true, 2, AUTHOR);
        storage.writeRectangle(owner.display(), new DefaultSurfaceRenderer.Rectangle(0, 0, 1, 1, 0xFF0000));
        Fake other = display();
        storage.write(other.display(), defaultState(), false, 2, AUTHOR);
        storage.writeRectangle(other.display(), new DefaultSurfaceRenderer.Rectangle(2, 0, 1, 1, 0x00FF00));

        SurfaceRead read = storage.readSurface(List.of(owner.display(), other.display()));

        assertFalse(read.damaged());
        assertSame(owner.display(), read.owner());
    }

    // The rectangles decide which displays stay
    @Test
    void defaultSurfaceDisplayWithoutARectangleIsDamaged() {
        Fake owner = display();
        storage.write(owner.display(), defaultState(), true, 2, AUTHOR);
        storage.writeRectangle(owner.display(), new DefaultSurfaceRenderer.Rectangle(0, 0, 1, 1, 0xFF0000));
        Fake other = display();
        storage.write(other.display(), defaultState(), false, 2, AUTHOR);

        SurfaceRead read = storage.readSurface(List.of(owner.display(), other.display()));

        assertEquals("a display has no valid rectangle", read.damage());
        assertNull(read.state());
    }

    @Test
    void invalidPixelColorIsReported() {
        Fake fake = owner();
        int[] pixels = state().pixels();
        // Fade levels stop at 7, so level 8 is no pixel
        pixels[0] = 0x8000000;
        fake.data().put(key("surface_pixels"), pixels);

        assertEquals("Invalid stored pixel color: 134217728",
                storage.readSurface(List.of(fake.display())).damage());
    }
}
