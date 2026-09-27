package dev.vfyjxf.cloudlib.api.network.expose;

import dev.vfyjxf.cloudlib.api.data.CheckStrategy;
import dev.vfyjxf.cloudlib.api.data.snapshot.Snapshot;
import dev.vfyjxf.cloudlib.api.network.FlowDecoder;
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
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The expose frame's byte format: the full and changes verbs, the {@code clearDirty} rule, the
 * per-observer delta a derived table makes possible, and the round trip of a derived layer entry.
 */
class ExposeFrameTest {

    private static final UnaryFlowHandler<Integer> intCodec = UnaryFlowHandler.codecOf(ByteBufCodecs.VAR_INT);

    private static final FlowDecoder<String> stringDecoder = byteBuf -> "value" + byteBuf.readVarInt();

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

    // region derived layer entries

    @Test
    void aDerivedLayerEntryRoundTripsThroughTheWire() {
        ExposeTable source = new ExposeTable();
        source.registerExpose(counterLayer(source.nextId(), 7));
        ExposeTable reader = source.subTable(source.exposes());

        AtomicReference<String> received = new AtomicReference<>();
        layer(reader, (short) 0).whenReceive(received::set);

        RegistryFriendlyByteBuf byteBuf = buffer();
        new ExposeFrame(source).writeFull(byteBuf, true);
        new ExposeFrame(reader).read(byteBuf);

        assertEquals("value7", received.get(), "the derived entry decodes with its source's decoder");
    }

    @Test
    void aDerivedLayerEntryWritesWhatItsSourceWrites() {
        ExposeTable source = new ExposeTable();
        source.registerExpose(counterLayer(source.nextId(), 7));

        RegistryFriendlyByteBuf fromSource = buffer();
        new ExposeFrame(source).writeFull(fromSource, true);
        RegistryFriendlyByteBuf fromDerived = buffer();
        new ExposeFrame(source.subTable(source.exposes())).writeFull(fromDerived, true);

        assertArrayEquals(bytesOf(fromSource), bytesOf(fromDerived), "the derived entry keeps its source's encoder");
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

    private static LayerExpose<String> counterLayer(short id, int value) {
        return LayerExpose.create(
            "counter",
            id,
            Snapshot.mutableRefOf(CheckStrategy.neverEqual()),
            () -> value,
            intCodec,
            stringDecoder
        );
    }

    @SuppressWarnings("unchecked")
    private static LayerExpose<String> layer(ExposeTable table, short id) {
        return (LayerExpose<String>) Objects.requireNonNull(table.get(id));
    }

    private static byte[] bytesOf(RegistryFriendlyByteBuf byteBuf) {
        byte[] bytes = new byte[byteBuf.readableBytes()];
        byteBuf.readBytes(bytes);
        return bytes;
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
