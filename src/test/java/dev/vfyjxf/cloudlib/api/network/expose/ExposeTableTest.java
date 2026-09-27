package dev.vfyjxf.cloudlib.api.network.expose;

import dev.vfyjxf.cloudlib.api.data.CheckStrategy;
import dev.vfyjxf.cloudlib.api.data.snapshot.Snapshot;
import dev.vfyjxf.cloudlib.api.network.UnaryFlowHandler;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The expose kernel's id registry: allocation, registration, lookup, derivation and removal, and the
 * snapshot independence a derived table exists for.
 */
class ExposeTableTest {

    private static final UnaryFlowHandler<Integer> intCodec = new UnaryFlowHandler<>() {
        @Override
        public void encode(RegistryFriendlyByteBuf byteBuf, Integer value) {
            byteBuf.writeVarInt(value);
        }

        @Override
        public Integer decode(RegistryFriendlyByteBuf byteBuf) {
            return byteBuf.readVarInt();
        }
    };

    @Test
    void nextIdCountsUpFromZero() {
        ExposeTable table = new ExposeTable();
        assertEquals(0, table.nextId());
        assertEquals(1, table.nextId());
        assertEquals(2, table.nextId());
    }

    @Test
    void registeringASecondExposeUnderOneIdIsRejected() {
        ExposeTable table = new ExposeTable();
        table.registerExpose(expose("first", 0, 1));

        IllegalArgumentException failure = assertThrows(
            IllegalArgumentException.class,
            () -> table.registerExpose(expose("second", 0, 2))
        );

        assertEquals("Expose with id 0 already exists", failure.getMessage());
        assertTrue(table.hasExpose());
    }

    @Test
    void registeringAReversedChannelUnderATakenIdIsRejected() {
        ExposeTable table = new ExposeTable();
        table.registerExpose(expose("first", 0, 1));

        IllegalArgumentException failure = assertThrows(
            IllegalArgumentException.class,
            () -> table.registerReversed(ReversedOnly.create("action", (short) 0, intCodec))
        );

        assertEquals("Reversed with id 0 already exists", failure.getMessage());
    }

    @Test
    void subTableNumbersTheDerivedEntriesFromZero() {
        ExposeTable host = new ExposeTable();
        Expose<Integer> first = host.registerExpose(expose("first", 4, 10));
        Expose<Integer> second = host.registerExpose(expose("second", 9, 20));

        ExposeTable derived = host.subTable(List.of(second, first));

        assertEquals(0, entry(derived, (short) 0).id());
        assertEquals(1, entry(derived, (short) 1).id());
        assertEquals("second", entry(derived, (short) 0).name());
        assertEquals("first", entry(derived, (short) 1).name());
        assertNull(derived.get((short) 4), "the source id is not reused by the derived table");
        assertNull(derived.get((short) 9));
        assertNotSame(second, entry(derived, (short) 0), "a derived entry is a fork of its source");
    }

    @Test
    void subTableUsesTheGivenIdMapping() {
        ExposeTable host = new ExposeTable();
        host.registerExpose(expose("first", 0, 10));
        host.registerExpose(expose("second", 1, 20));

        ExposeTable derived = host.subTable(host.exposes(), i -> (short) (i + 10));

        assertEquals(10, entry(derived, (short) 10).id());
        assertEquals(11, entry(derived, (short) 11).id());
        assertNull(derived.get((short) 0));
    }

    @Test
    void subTableRejectsADerivedIdCollision() {
        ExposeTable host = new ExposeTable();
        host.registerExpose(expose("first", 0, 10));
        host.registerExpose(expose("second", 1, 20));

        assertThrows(IllegalArgumentException.class, () -> host.subTable(host.exposes(), i -> (short) 0));
    }

    @Test
    void aDerivedTableKeepsItsOwnSnapshots() {
        ExposeTable host = new ExposeTable();
        host.registerExpose(expose("shared", 0, 1));

        ExposeTable first = host.subTable(host.exposes());
        ExposeTable second = host.subTable(host.exposes());

        assertTrue(first.anyToClient());
        assertTrue(second.anyToClient());

        first.updateSnapshotState();

        assertFalse(first.anyToClient());
        assertTrue(second.anyToClient(), "recording one table's values must not clear another's change");
    }

    @Test
    void removeAndClearDropTheEntries() {
        ExposeTable table = new ExposeTable();
        assertFalse(table.hasExpose());

        table.registerExpose(expose("first", 0, 1));
        table.registerExpose(expose("second", 1, 2));
        table.registerReversed(ReversedOnly.create("action", (short) 2, intCodec));
        assertTrue(table.anyToClient());

        table.remove((short) 0);
        table.remove((short) 1);

        assertNull(table.get((short) 0));
        assertNull(table.get((short) 1));
        assertFalse(table.anyToClient(), "the dropped entries are gone from the change ledger");
        assertTrue(table.hasExpose(), "the reversed channel is still registered");

        table.clear();

        assertFalse(table.hasExpose());
        assertNull(table.get((short) 2));
    }

    private static Expose<Integer> expose(String name, int id, int value) {
        return Expose.create(name, (short) id, Snapshot.mutableRefOf(CheckStrategy.primitive()), () -> value, intCodec);
    }

    private static ExposeCommon entry(ExposeTable table, short id) {
        return Objects.requireNonNull(table.get(id));
    }
}
