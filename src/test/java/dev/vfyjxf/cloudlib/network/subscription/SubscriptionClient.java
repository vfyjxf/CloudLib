package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.data.handle.Handle;
import dev.vfyjxf.cloudlib.api.network.UnaryFlowHandler;
import dev.vfyjxf.cloudlib.api.network.expose.Expose;
import dev.vfyjxf.cloudlib.api.network.expose.ExposeFrame;
import dev.vfyjxf.cloudlib.api.network.expose.ExposeTable;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKind;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeOffer;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.payload.ExposeOfferPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeReleasePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRequestPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRevokePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeValuesPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The other end of the handshake, as the client half will be built: it reads what the recording
 * outbox caught, mirrors every granted channel into a table of its own, and applies the frames that
 * arrive under the generation it currently holds. Nothing here may be shared with the server tables,
 * which is what makes the frames in the test prove the wire contract rather than the bookkeeping.
 */
final class SubscriptionClient {

    private final ExposeServerRuntime runtime;
    private final RecordingOutbox outbox;
    private final ServerPlayer player;
    private final Map<Namespace, UnaryFlowHandler<Integer>> codecs;
    private final Map<Namespace, Session> sessions = new LinkedHashMap<>();
    private int cursor;
    private int discarded;
    private int requestId;

    SubscriptionClient(
        ExposeServerRuntime runtime,
        RecordingOutbox outbox,
        ServerPlayer player,
        Map<Namespace, UnaryFlowHandler<Integer>> codecs
    ) {
        this.runtime = runtime;
        this.outbox = outbox;
        this.player = player;
        this.codecs = codecs;
    }

    void request(ExposeKind<Integer> kind, int locator, List<Namespace> wanted) {
        runtime.onRequest(player, new ExposeRequestPayload(kind.id(), locator(kind, locator), requestId++, wanted));
        pump();
    }

    void release(ExposeKind<Integer> kind, int locator) {
        runtime.onRelease(player, new ExposeReleasePayload(kind.id(), locator(kind, locator)));
        pump();
    }

    void pump() {
        List<RecordingOutbox.Sent> sent = outbox.sent();
        int from = Math.max(cursor, outbox.mark());
        for (int index = from; index < sent.size(); index++) {
            RecordingOutbox.Sent entry = sent.get(index);
            if (entry.viewer() != player) continue;
            switch (entry.payload()) {
                case ExposeOfferPayload offer -> onOffer(offer);
                case ExposeValuesPayload values -> onValues(values);
                case ExposeRevokePayload revoke -> onRevoke(revoke);
                default -> throw new IllegalStateException("Unexpected payload: " + entry.payload());
            }
        }
        cursor = sent.size();
    }

    int generation(Namespace kindId) {
        return session(kindId).generation;
    }

    boolean holds(Namespace kindId, Namespace channel) {
        @Nullable
        Session session = sessions.get(kindId);
        return session != null && session.granted.containsKey(channel);
    }

    int index(Namespace kindId, Namespace channel) {
        @Nullable
        Integer index = session(kindId).granted.get(channel);
        return index == null ? -1 : index;
    }

    int value(Namespace kindId, Namespace channel) {
        @Nullable
        Handle<Integer> handle = session(kindId).handles.get(channel);
        if (handle == null) return -1;
        @Nullable
        Integer value = handle.get();
        return value == null ? -1 : value;
    }

    List<Namespace> revoked(Namespace kindId) {
        return List.copyOf(session(kindId).revoked);
    }

    int discarded() {
        return discarded;
    }

    private void onOffer(ExposeOfferPayload offer) {
        Session session = sessions.computeIfAbsent(offer.kindId(), id -> new Session());
        session.generation = offer.generation();
        session.granted.clear();
        session.handles.clear();
        session.table = new ExposeTable();
        for (ExposeOffer decision : offer.offers()) {
            if (decision.decision() != ExposeOffer.Decision.granted) continue;
            Handle<Integer> handle = Handle.of();
            Expose<Integer> expose = Expose
                    .create(decision.id().toString(), (short) decision.index(), handle, codec(decision.id()));
            expose.whenReceive(handle::apply);
            session.table.registerExpose(expose);
            session.granted.put(decision.id(), decision.index());
            session.handles.put(decision.id(), handle);
        }
    }

    private void onValues(ExposeValuesPayload values) {
        for (ExposeValuesPayload.Entry entry : values.entries()) {
            @Nullable
            Session session = sessions.get(entry.kindId());
            if (session == null) continue;
            if (entry.generation() != session.generation) {
                discarded++;
                continue;
            }
            new ExposeFrame(session.table).read(frameBuffer(entry.frame()));
        }
    }

    private void onRevoke(ExposeRevokePayload revoke) {
        @Nullable
        Session session = sessions.get(revoke.kindId());
        if (session == null) return;
        session.generation = revoke.generation();
        for (Namespace id : revoke.ids()) {
            @Nullable
            Integer index = session.granted.remove(id);
            if (index != null) session.table.remove((short) (int) index);
            session.handles.remove(id);
            session.revoked.add(id);
        }
    }

    private Session session(Namespace kindId) {
        @Nullable
        Session session = sessions.get(kindId);
        if (session == null) throw new IllegalStateException("The client holds no session for " + kindId);
        return session;
    }

    private UnaryFlowHandler<Integer> codec(Namespace channel) {
        @Nullable
        UnaryFlowHandler<Integer> codec = codecs.get(channel);
        if (codec == null) throw new IllegalStateException("The client was given no codec for " + channel);
        return codec;
    }

    private byte[] locator(ExposeKind<Integer> kind, int locator) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(
            Unpooled.buffer(),
            player.registryAccess(),
            ConnectionType.OTHER
        );
        kind.locatorCodec().encode(buffer, locator);
        byte[] bytes = new byte[buffer.readableBytes()];
        buffer.readBytes(bytes);
        return bytes;
    }

    private RegistryFriendlyByteBuf frameBuffer(byte[] frame) {
        return new RegistryFriendlyByteBuf(
            Unpooled.wrappedBuffer(frame),
            player.registryAccess(),
            ConnectionType.OTHER
        );
    }

    private static final class Session {
        private int generation;
        private final Map<Namespace, Integer> granted = new LinkedHashMap<>();
        private final Map<Namespace, Handle<Integer>> handles = new LinkedHashMap<>();
        private final List<Namespace> revoked = new ArrayList<>();
        private ExposeTable table = new ExposeTable();
    }
}
