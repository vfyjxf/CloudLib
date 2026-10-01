package dev.vfyjxf.cloudlib.uitest.gametest;

import com.mojang.authlib.GameProfile;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.data.handle.Handle;
import dev.vfyjxf.cloudlib.api.network.UnaryFlowHandler;
import dev.vfyjxf.cloudlib.api.network.expose.Expose;
import dev.vfyjxf.cloudlib.api.network.expose.ExposeFrame;
import dev.vfyjxf.cloudlib.api.network.expose.ExposeTable;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeOffer;
import dev.vfyjxf.cloudlib.api.network.payload.ClientboundPayload;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.payload.ExposeOfferPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRevokePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeValuesPayload;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A viewer of the game-test server: a real {@link ServerPlayer} joined to the level through a netty
 * embedded channel, so a subscription can be exercised on the dedicated dist with no client present.
 *
 * <p>A player object alone carries the runtime's own bookkeeping, but not the path a value actually
 * travels: the engine hands each payload to the packet distributor, which writes it to the player's
 * connection. The embedded channel is that connection, and {@link PayloadRecorder} sits at the tail
 * of its pipeline, ahead of the protocol encoder, which is what lets a test read the payloads as the
 * objects the library sent rather than as encoded bytes. The engine's own outbox is the one under
 * test here, so nothing is substituted: a payload the recorder never saw was never sent.
 *
 * <p>The join itself is the one the framework's own mock player performs — a
 * {@link CommonListenerCookie} and {@link net.minecraft.server.players.PlayerList#placeNewPlayer} —
 * with the channel kept by the test instead of being handed to the player list alone.
 */
final class TestViewer {

    private final ServerPlayer player;
    private final List<ClientboundPayload> received = new ArrayList<>();

    private TestViewer(ServerPlayer player) {
        this.player = player;
    }

    /**
     * Joins a player to the level the game test runs in.
     *
     * @param helper the test's helper, for its level
     * @return the joined viewer, with an empty record of what it has been sent
     */
    static TestViewer join(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        CommonListenerCookie cookie = CommonListenerCookie
                .createInitial(new GameProfile(UUID.randomUUID(), "cloudlib-gametest"), false);
        ServerPlayer player = new ServerPlayer(server, level, cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        TestViewer viewer = new TestViewer(player);
        channel.pipeline().addLast(new PayloadRecorder(viewer.received));
        // the connection carries no handshake of its own, so NeoForge has to be told what the far
        // side would have registered - without it the payload filter refuses to send anything modded
        NetworkRegistry.configureMockConnection(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        return viewer;
    }

    /**
     * @return the player the server sends to
     */
    ServerPlayer player() {
        return player;
    }

    /**
     * Stands the viewer on top of a block, which is what puts it inside the reach the standard
     * block gates measure. The placement is a plain move: a viewer of a game test is not tracked by
     * any chunk map, and every gate reads the position rather than the tracking view.
     *
     * @param pos the block to stand on
     */
    void standOn(BlockPos pos) {
        player.moveTo(pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D);
    }

    /**
     * Moves the viewer out of every standard reach, which is how a gate that stops holding is staged.
     *
     * @param blocks how far to carry the viewer away
     */
    void walkAway(int blocks) {
        player.moveTo(player.getX() + blocks, player.getY(), player.getZ() + blocks);
    }

    /**
     * @return the offers the server sent, in the order they arrived
     */
    List<ExposeOfferPayload> offers() {
        List<ExposeOfferPayload> offers = new ArrayList<>();
        for (ClientboundPayload payload : received) {
            if (payload instanceof ExposeOfferPayload offer) offers.add(offer);
        }
        return List.copyOf(offers);
    }

    /**
     * @return the last offer the server sent, or null when it sent none
     */
    @Nullable
    ExposeOfferPayload lastOffer() {
        List<ExposeOfferPayload> offers = offers();
        return offers.isEmpty() ? null : offers.get(offers.size() - 1);
    }

    /**
     * @param id the channel to look for
     * @return what the last offer answered for that channel, or null when it answered nothing
     */
    @Nullable
    ExposeOffer offered(Namespace id) {
        ExposeOfferPayload offer = lastOffer();
        if (offer == null) return null;
        for (ExposeOffer entry : offer.offers()) {
            if (entry.id().equals(id)) return entry;
        }
        return null;
    }

    /**
     * @return the value frames the server sent, in the order they arrived
     */
    List<ExposeValuesPayload> values() {
        List<ExposeValuesPayload> values = new ArrayList<>();
        for (ClientboundPayload payload : received) {
            if (payload instanceof ExposeValuesPayload frame) values.add(frame);
        }
        return List.copyOf(values);
    }

    /**
     * @return the last value frame the server sent, or null when it sent none
     */
    @Nullable
    ExposeValuesPayload lastValues() {
        List<ExposeValuesPayload> values = values();
        return values.isEmpty() ? null : values.get(values.size() - 1);
    }

    /**
     * @return the generation the last value frame was written under, or -1 when none arrived
     */
    int lastGeneration() {
        ExposeValuesPayload values = lastValues();
        if (values == null || values.entries().isEmpty()) return -1;
        return values.entries().get(0).generation();
    }

    /**
     * @return the last revocation the server sent, or null when it sent none
     */
    @Nullable
    ExposeRevokePayload lastRevoke() {
        for (int index = received.size() - 1; index >= 0; index--) {
            if (received.get(index) instanceof ExposeRevokePayload revoke) return revoke;
        }
        return null;
    }

    /**
     * Reads every value frame received so far into a client-side table of the channels the last
     * offer granted. The table is the receiving half of the frame format: one entry per granted
     * channel, at the index the offer assigned it, so a frame the server writes for this viewer
     * reads back exactly as that viewer's own client half would read it.
     *
     * @param codecs the channel codecs to read with, by channel id
     * @return the table, or null when the server sent no offer yet
     */
    @Nullable
    ClientTable openTable(Map<Namespace, ExposeChannel<?>> codecs) {
        ExposeOfferPayload offer = lastOffer();
        if (offer == null) return null;
        ClientTable table = new ClientTable();
        for (ExposeOffer entry : offer.offers()) table.register(entry, codecs);
        for (ExposeValuesPayload frame : values()) table.read(frame, player.registryAccess());
        return table;
    }

    /**
     * The channels one offer granted, holding the last value each frame carried for them.
     */
    static final class ClientTable {

        private final ExposeTable table = new ExposeTable();
        private final Map<Namespace, Handle<Object>> handles = new LinkedHashMap<>();

        private void register(ExposeOffer offer, Map<Namespace, ExposeChannel<?>> codecs) {
            if (offer.decision() != ExposeOffer.Decision.granted) return;
            ExposeChannel<?> channel = codecs.get(offer.id());
            if (channel == null) return;
            Handle<Object> handle = Handle.of();
            Expose<Object> expose = Expose
                    .create(channel.id().toString(), (short) offer.index(), handle, codecOf(channel));
            expose.whenReceive(handle::apply);
            table.registerExpose(expose);
            handles.put(channel.id(), handle);
        }

        private void read(ExposeValuesPayload frame, RegistryAccess registries) {
            ExposeFrame reader = new ExposeFrame(table);
            for (ExposeValuesPayload.Entry entry : frame.entries()) {
                reader.read(
                    new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(entry.frame()), registries, ConnectionType.OTHER)
                );
            }
        }

        /**
         * @param id the channel to read
         * @return the last value received for it, or null when no frame carried one
         */
        @Nullable
        Object value(Namespace id) {
            Handle<Object> handle = handles.get(id);
            return handle == null ? null : handle.get();
        }

        @SuppressWarnings("unchecked")
        private static UnaryFlowHandler<Object> codecOf(ExposeChannel<?> channel) {
            return (UnaryFlowHandler<Object>) channel.codec();
        }
    }

    /**
     * Records every cloudlib payload written to the connection, before the encoder turns it into
     * bytes. It sits at the tail of the pipeline, so an outbound write reaches it first.
     */
    private static final class PayloadRecorder extends ChannelOutboundHandlerAdapter {

        private final List<ClientboundPayload> recorded;

        private PayloadRecorder(List<ClientboundPayload> recorded) {
            this.recorded = recorded;
        }

        @Override
        public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
            if (message instanceof ClientboundCustomPayloadPacket packet
                    && packet.payload() instanceof ClientboundPayload payload) {
                recorded.add(payload);
            }
            context.write(message, promise);
        }
    }
}
