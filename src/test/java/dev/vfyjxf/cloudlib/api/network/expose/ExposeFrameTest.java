package dev.vfyjxf.cloudlib.api.network.expose;

import dev.vfyjxf.cloudlib.api.data.CheckStrategy;
import dev.vfyjxf.cloudlib.api.data.snapshot.DiffObservable;
import dev.vfyjxf.cloudlib.api.data.snapshot.Snapshot;
import dev.vfyjxf.cloudlib.api.network.FlowHandler;
import dev.vfyjxf.cloudlib.api.network.UnaryFlowHandler;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The expose frame's byte format: the full, changes and difference verbs, the difference flag, the
 * {@code clearDirty} rule, and the per-observer delta a derived table makes possible.
 */
class ExposeFrameTest {

    private static final UnaryFlowHandler<Integer> intCodec = UnaryFlowHandler.codecOf(ByteBufCodecs.VAR_INT);

    private static final FlowHandler<Counter, Integer> counterCodec = new FlowHandler<>() {
        @Override
        public void encode(RegistryFriendlyByteBuf byteBuf, Counter value) {
            byteBuf.writeVarInt(value.value());
        }

        @Override
        public Integer decode(RegistryFriendlyByteBuf byteBuf) {
            return byteBuf.readVarInt();
        }
    };

    @BeforeAll
    static void bootMinecraft() {
        Bootstrap.bootStrap();
    }

    // region full

    @Test
    void fullFrameCarriesTheValueBehindASendAllFlag() {
        ExposeTable sender = new ExposeTable();
        sender.registerExpose(expose((short) 0, 7));

        RegistryFriendlyByteBuf byteBuf = buffer();
        new ExposeFrame(sender).writeFull(byteBuf, true);

        assertTrue(byteBuf.readBoolean(), "a full frame announces itself");
        assertEquals(0, byteBuf.readShort());
        assertEquals(7, byteBuf.readVarInt());
        assertEquals(Short.MIN_VALUE, byteBuf.readShort(), "the frame is terminated");
    }

    @Test
    void fullFrameRoundTripsEveryEntryThatHoldsAValue() {
        ExposeTable sender = new ExposeTable();
        sender.registerExpose(expose((short) 0, 7));
        sender.registerExpose(Expose.create("empty", (short) 1, Snapshot.noneOf(), () -> null, intCodec));
        sender.registerExpose(expose((short) 2, 9));

        Receiver receiver = roundTrip(byteBuf -> new ExposeFrame(sender).writeFull(byteBuf, true), 0, 1, 2);

        assertEquals(Map.of((short) 0, 7, (short) 2, 9), receiver.received(), "an entry without a value is not sent");
    }

    @Test
    void fullWriteClearsTheDirtyFlagsOnlyWhenAsked() {
        ExposeTable sender = new ExposeTable();
        sender.registerExpose(expose((short) 0, 3));
        ExposeFrame frame = new ExposeFrame(sender);

        frame.writeFull(buffer(), false);
        assertTrue(sender.anyToClient(), "a bootstrap write leaves the in-flight change to the live flush");

        frame.writeFull(buffer(), true);
        assertFalse(sender.anyToClient(), "the live flush consumed the change");
    }

    // endregion

    // region changes

    @Test
    void changesFrameCarriesOnlyTheEntriesThatMoved() {
        ExposeTable sender = new ExposeTable();
        AtomicReference<Integer> value = new AtomicReference<>(1);
        sender.registerExpose(
            Expose.create(
                "value",
                sender.nextId(),
                Snapshot.mutableRefOf(CheckStrategy.primitive()),
                value::get,
                intCodec
            )
        );
        ExposeFrame frame = new ExposeFrame(sender);

        assertEquals(Map.of((short) 0, 1), changesOf(frame), "the first delta carries the value that is already there");
        assertEquals(Map.of(), changesOf(frame), "nothing moved, so nothing travels");
        assertFalse(sender.anyToClient());

        value.set(2);

        assertEquals(Map.of((short) 0, 2), changesOf(frame));
        assertFalse(sender.anyToClient());
    }

    // endregion

    // region difference

    @Test
    void differenceFramePrefersADifferenceAndFallsBackToTheValue() {
        Counter counter = new Counter(0);
        counter.moveTo(4);
        ExposeFrame frame = new ExposeFrame(counterTable(counter));

        RegistryFriendlyByteBuf difference = buffer();
        frame.writeDifference(difference);

        assertFalse(difference.readBoolean(), "a difference frame is not a full frame");
        assertEquals(0, difference.readShort());
        assertTrue(difference.readBoolean(), "the difference travels in place of the value");
        assertEquals(4, difference.readVarInt());
        assertEquals(Short.MIN_VALUE, difference.readShort());

        assertFalse(counter.changed(), "writing the difference consumed it");

        RegistryFriendlyByteBuf fallback = buffer();
        frame.writeDifference(fallback);

        assertFalse(fallback.readBoolean());
        assertEquals(0, fallback.readShort());
        assertFalse(fallback.readBoolean(), "without a difference the whole value travels");
        assertEquals(4, fallback.readVarInt());
        assertEquals(Short.MIN_VALUE, fallback.readShort());
    }

    @Test
    void differenceFrameRoundTripsIntoAReaderThatWantsDifferences() {
        Counter counter = new Counter(0);
        counter.moveTo(11);
        RegistryFriendlyByteBuf byteBuf = buffer();
        new ExposeFrame(counterTable(counter)).writeDifference(byteBuf);

        ExposeTable mirror = new ExposeTable();
        DiffLayerExpose<Integer, Integer> reader = DiffLayerExpose
                .create("counter", (short) 0, Snapshot.noneOf(), () -> new Counter(0), counterCodec, intCodec);
        AtomicReference<Integer> difference = new AtomicReference<>();
        reader.whenDiffReceive(difference::set);
        mirror.registerExpose(reader);

        new ExposeFrame(mirror).read(byteBuf);

        assertEquals(Integer.valueOf(11), difference.get());
    }

    // endregion

    // region per-observer deltas

    @Test
    void twoViewersShareOneValueSourceAndEachGetsItsOwnDelta() {
        ExposeTable host = new ExposeTable();
        AtomicReference<Integer> shared = new AtomicReference<>(1);
        host.registerExpose(
            Expose.create(
                "shared",
                host.nextId(),
                Snapshot.mutableRefOf(CheckStrategy.primitive()),
                shared::get,
                intCodec
            )
        );

        ExposeFrame viewerA = new ExposeFrame(host.subTable(host.exposes()));
        ExposeFrame viewerB = new ExposeFrame(host.subTable(host.exposes()));

        assertEquals(Map.of((short) 0, 1), changesOf(viewerA));
        assertEquals(Map.of((short) 0, 1), changesOf(viewerB), "a viewer's flush must not consume another's change");
        assertEquals(Map.of(), changesOf(viewerA));
        assertEquals(Map.of(), changesOf(viewerB));

        shared.set(2);

        assertEquals(Map.of((short) 0, 2), changesOf(viewerA));
        assertEquals(Map.of((short) 0, 2), changesOf(viewerB));
    }

    // endregion

    private static Expose<Integer> expose(short id, int value) {
        return Expose.create("value" + id, id, Snapshot.mutableRefOf(CheckStrategy.primitive()), () -> value, intCodec);
    }

    private static ExposeTable counterTable(Counter counter) {
        ExposeTable sender = new ExposeTable();
        sender.registerExpose(
            DiffLayerExpose.create(
                "counter",
                sender.nextId(),
                Snapshot.mutableRefOf(CheckStrategy.neverEqual()),
                () -> counter,
                counterCodec,
                intCodec
            )
        );
        return sender;
    }

    private static Map<Short, Integer> changesOf(ExposeFrame frame) {
        return roundTrip(frame::writeChanges, 0).received();
    }

    private static Receiver roundTrip(Consumer<RegistryFriendlyByteBuf> write, int... ids) {
        RegistryFriendlyByteBuf byteBuf = buffer();
        write.accept(byteBuf);
        Receiver receiver = new Receiver(ids);
        new ExposeFrame(receiver.table()).read(byteBuf);
        return receiver;
    }

    private static RegistryFriendlyByteBuf buffer() {
        return new RegistryFriendlyByteBuf(
            new FriendlyByteBuf(Unpooled.buffer()),
            RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)
        );
    }

    private static final class Counter implements DiffObservable<Integer> {
        private int value;
        private boolean changed;

        Counter(int value) {
            this.value = value;
        }

        void moveTo(int value) {
            this.value = value;
            this.changed = true;
        }

        int value() {
            return value;
        }

        @Override
        public boolean changed() {
            return changed;
        }

        @Override
        public Integer difference() {
            changed = false;
            return value;
        }
    }

    /** A receiving table: an entry per id a frame may name, recording whatever each one decodes. */
    private static final class Receiver {

        private final ExposeTable table = new ExposeTable();
        private final Map<Short, Integer> received = new HashMap<>();

        Receiver(int... ids) {
            for (int id : ids) {
                Expose<Integer> entry = Expose
                        .create("value" + id, (short) id, Snapshot.noneOf(), () -> null, intCodec);
                entry.whenReceive(value -> received.put((short) id, value));
                table.registerExpose(entry);
            }
        }

        ExposeTable table() {
            return table;
        }

        Map<Short, Integer> received() {
            return received;
        }
    }
}
