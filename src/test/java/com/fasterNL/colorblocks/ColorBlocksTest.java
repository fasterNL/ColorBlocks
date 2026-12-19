package com.fasterNL.colorblocks;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.Test;

import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class ColorBlocksTest {

    // The command map of Paper 1.20.6+: the iterator of entrySet() comes from a Stream and cannot remove(), only
    // Map.remove works
    private static final class BrigadierLikeMap extends AbstractMap<String, Command> {

        private final Map<String, Command> backing = new HashMap<>();

        @Override
        public Set<Entry<String, Command>> entrySet() {
            return new AbstractSet<>() {
                @Override
                public Iterator<Entry<String, Command>> iterator() {
                    return backing.entrySet().stream().iterator();
                }

                @Override
                public int size() {
                    return backing.size();
                }
            };
        }

        @Override
        public Command remove(Object key) {
            return backing.remove(key);
        }
    }

    private static Command command(String name) {
        return new Command(name) {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                return true;
            }
        };
    }

    @Test
    void removesEveryLabelOfTheCommandWithoutIteratorRemove() {
        BrigadierLikeMap known = new BrigadierLikeMap();
        Command ours = command("colorblocks");
        Command foreign = command("other");
        known.backing.put("colorblocks", ours);
        known.backing.put("colorblocks:colorblocks", ours);
        known.backing.put("cb", ours);
        known.backing.put("color", ours);
        known.backing.put("other", foreign);

        ColorBlocks.removeFromKnownCommands(known, ours);

        assertEquals(1, known.backing.size());
        assertSame(foreign, known.backing.get("other"));
    }

    @Test
    void commandHasCbAndColorAliases() {
        assertEquals(List.of("cb", "color"), ColorBlocks.COMMAND_ALIASES);
    }
}
