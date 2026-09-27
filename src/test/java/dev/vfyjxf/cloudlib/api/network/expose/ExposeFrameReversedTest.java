package dev.vfyjxf.cloudlib.api.network.expose;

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

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The frame's client-to-server direction: a reversed channel queues a value, the frame carries it, and
 * the server side reads it back against its own table.
 */
class ExposeFrameReversedTest {

    private static final UnaryFlowHandler<Integer> intCodec = UnaryFlowHandler.codecOf(ByteBufCodecs.VAR_INT);

    @BeforeAll
    static void bootMinecraft() {
        Bootstrap.bootStrap();
    }

    @Test
    void aQueuedValueReachesTheServerSide() {
        ExposeTable client = new ExposeTable();
        UnaryReversed<Integer> action = UnaryReversed.create("action", client.nextId(), intCodec);
        client.registerReversed(action);
        assertFalse(client.anyToServer());

        action.sendToServer(5);
        assertTrue(client.anyToServer());

        RegistryFriendlyByteBuf byteBuf = buffer();
        new ExposeFrame(client).writeReversed(byteBuf);
        assertFalse(client.anyToServer(), "writing the frame consumed the queued value");

        ExposeTable server = new ExposeTable();
        AtomicReference<Integer> received = new AtomicReference<>();
        UnaryReversed<Integer> serverAction = UnaryReversed.create("action", server.nextId(), intCodec);
        server.registerReversed(serverAction);
        serverAction.whenReceiveFromClient(received::set);

        new ExposeFrame(server).readReversed(byteBuf);

        assertEquals(Integer.valueOf(5), received.get());
    }

    @Test
    void aFrameWithoutAQueuedValueCarriesOnlyTheTerminator() {
        ExposeTable client = new ExposeTable();
        client.registerReversed(UnaryReversed.create("action", client.nextId(), intCodec));

        RegistryFriendlyByteBuf byteBuf = buffer();
        new ExposeFrame(client).writeReversed(byteBuf);

        assertEquals(Short.MIN_VALUE, byteBuf.readShort());
        assertEquals(0, byteBuf.readableBytes(), "an empty frame holds nothing but its terminator");
    }

    @Test
    void aFrameNamingAnUnknownIdIsRejected() {
        RegistryFriendlyByteBuf byteBuf = buffer();
        byteBuf.writeShort(3);
        byteBuf.writeShort(Short.MIN_VALUE);

        assertThrows(IllegalStateException.class, () -> new ExposeFrame(new ExposeTable()).readReversed(byteBuf));
    }

    private static RegistryFriendlyByteBuf buffer() {
        return new RegistryFriendlyByteBuf(
            new FriendlyByteBuf(Unpooled.buffer()),
            RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY)
        );
    }
}
