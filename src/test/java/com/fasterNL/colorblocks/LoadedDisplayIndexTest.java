package com.fasterNL.colorblocks;

import org.bukkit.entity.Display;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LoadedDisplayIndexTest {

    private record Fake(Display display, AtomicBoolean valid) {
    }

    private static Fake display() {
        UUID id = UUID.randomUUID();
        AtomicBoolean valid = new AtomicBoolean(true);
        Display display = (Display) Proxy.newProxyInstance(
                LoadedDisplayIndexTest.class.getClassLoader(),
                new Class<?>[]{Display.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getUniqueId" -> id;
                    case "isValid" -> valid.get();
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == arguments[0];
                    case "toString" -> "display " + id;
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );
        return new Fake(display, valid);
    }

    @Test
    void keepsInsertionOrderAndIgnoresDuplicates() {
        LoadedDisplayIndex index = new LoadedDisplayIndex();
        Fake first = display();
        Fake second = display();

        index.add(first.display());
        index.add(second.display());
        index.add(first.display());

        assertEquals(List.of(first.display(), second.display()), index.snapshot());
    }

    @Test
    void removeForgetsTheDisplay() {
        LoadedDisplayIndex index = new LoadedDisplayIndex();
        Fake kept = display();
        Fake removed = display();
        index.add(kept.display());
        index.add(removed.display());

        index.remove(removed.display());

        assertEquals(List.of(kept.display()), index.snapshot());
    }

    @Test
    void snapshotDropsDisplaysThatLeftTheWorld() {
        LoadedDisplayIndex index = new LoadedDisplayIndex();
        Fake alive = display();
        Fake gone = display();
        index.add(alive.display());
        index.add(gone.display());

        gone.valid().set(false);

        assertEquals(List.of(alive.display()), index.snapshot());
        assertEquals(1, index.size());
    }

    @Test
    void snapshotIsACopySafeToRemoveFrom() {
        LoadedDisplayIndex index = new LoadedDisplayIndex();
        Fake first = display();
        Fake second = display();
        index.add(first.display());
        index.add(second.display());

        for (Display display : index.snapshot()) {
            index.remove(display);
        }

        assertEquals(0, index.size());
    }
}
