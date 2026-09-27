package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannelRegistry;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeLayerChannel;
import dev.vfyjxf.cloudlib.api.network.FlowHandler;
import dev.vfyjxf.cloudlib.api.network.UnaryFlowHandler;
import dev.vfyjxf.cloudlib.api.network.expose.ValueSupplier;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeCatalog;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeChannelBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeDelivery;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGate;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGates;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKind;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKindRegistry;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeLayerBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSession;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.SubscriptionTestSupport;
import dev.vfyjxf.cloudlib.api.network.payload.ClientboundPayload;
import dev.vfyjxf.cloudlib.api.network.payload.ServerboundPayload;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.network.payload.ExposeOfferPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeReleasePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRequestPayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeRevokePayload;
import dev.vfyjxf.cloudlib.network.payload.ExposeValuesPayload;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The world a runtime test works in: one loaded level, a recording outbox the server runtime sends
 * into, a recording outbox the client runtime sends into, and the channels, kinds and hosts a
 * handshake needs. A viewer made here has no connection, so everything either side sends has to go
 * through those recorders, which is what {@link #pump(ServerPlayer)} carries across.
 */
final class RuntimeTestSupport {

    static final StreamCodec<RegistryFriendlyByteBuf, Integer> locatorCodec = StreamCodec
            .of((buffer, value) -> buffer.writeVarInt(value), buffer -> buffer.readVarInt());

    /**
     * How a server's live text travels to a client that reads its length: the object the server holds
     * is never what arrives.
     */
    static final FlowHandler<String, Integer> textLengthCodec = new FlowHandler<>() {

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, String value) {
            buffer.writeUtf(value);
        }

        @Override
        public Integer decode(RegistryFriendlyByteBuf buffer) {
            return buffer.readUtf().length();
        }
    };

    private static final int maxPumpRounds = 64;

    private static final AtomicInteger names = new AtomicInteger();

    final ServerLevel level;
    final RecordingOutbox outbox = new RecordingOutbox();
    final ExposeServerRuntime runtime = new ExposeServerRuntime(outbox);
    final RecordingClientOutbox clientOutbox = new RecordingClientOutbox();
    final ExposeClientRuntime clientRuntime;
    final Map<Namespace, UnaryFlowHandler<Integer>> codecs = new LinkedHashMap<>();

    private final Map<Namespace, Host> hostsByKind = new LinkedHashMap<>();
    private int serverCursor;
    private int clientCursor;

    private RuntimeTestSupport(ServerLevel level) {
        this.level = level;
        this.clientRuntime = new ExposeClientRuntime(clientOutbox, level::registryAccess);
    }

    static RuntimeTestSupport of(MinecraftServer server) {
        return new RuntimeTestSupport(SubscriptionTestSupport.level(server, Level.OVERWORLD));
    }

    ServerPlayer viewer() {
        return SubscriptionTestSupport.player(level);
    }

    SubscriptionClient client(ServerPlayer viewer) {
        return new SubscriptionClient(runtime, outbox, viewer, codecs);
    }

    /**
     * Serves one server tick: the level clock moves first, because a viewer is sent at most one packet
     * per tick and a clock that stands still is one tick served over and over.
     */
    void tick() {
        SubscriptionTestSupport.advanceClock(level, level.getGameTime() + 1);
        runtime.tick(level);
    }

    /**
     * Carries what each side queued across to the other until both are quiet: the client's requests
     * and releases into the server runtime, the server's offers, values and revokes into the client
     * runtime, and whatever either produces in answer back again.
     *
     * @param viewer the player both halves belong to
     */
    void pump(ServerPlayer viewer) {
        for (int round = 0; round < maxPumpRounds; round++) {
            boolean moved = false;
            List<RecordingOutbox.Sent> sent = outbox.sent();
            for (int index = serverCursor; index < sent.size(); index++) {
                serverCursor = index + 1;
                RecordingOutbox.Sent entry = sent.get(index);
                if (entry.viewer() != viewer) continue;
                deliver(entry.payload(), viewer);
                moved = true;
            }
            List<ServerboundPayload> requested = clientOutbox.sent();
            for (int index = clientCursor; index < requested.size(); index++) {
                clientCursor = index + 1;
                deliver(requested.get(index), viewer);
                moved = true;
            }
            if (!moved) return;
        }
        throw new IllegalStateException("The handshake did not settle");
    }

    ExposeSession session(ExposeSubject<?> subject) {
        return clientRuntime.session(subject);
    }

    void deliver(ClientboundPayload payload, ServerPlayer viewer) {
        switch (payload) {
            case ExposeOfferPayload offer -> clientRuntime.onOffer(viewer, offer);
            case ExposeValuesPayload values -> clientRuntime.onValues(viewer, values);
            case ExposeRevokePayload revoke -> clientRuntime.onRevoke(viewer, revoke);
            default -> throw new IllegalStateException("Unexpected payload: " + payload);
        }
    }

    void deliver(ServerboundPayload payload, ServerPlayer viewer) {
        switch (payload) {
            case ExposeRequestPayload request -> runtime.onRequest(viewer, request);
            case ExposeReleasePayload release -> runtime.onRelease(viewer, release);
            default -> throw new IllegalStateException("Unexpected payload: " + payload);
        }
    }

    void join(ServerPlayer viewer) {
        level.players().add(viewer);
    }

    void leave(ServerPlayer viewer) {
        level.players().remove(viewer);
    }

    ExposeChannel<Integer> channel(String path) {
        UnaryFlowHandler<Integer> codec = UnaryFlowHandler.codecOf(locatorCodec);
        ExposeChannel<Integer> channel = ExposeChannelRegistry
                .register(ExposeChannel.of(Namespace.of("cloudlib-test", path + names.incrementAndGet()), codec));
        codecs.put(channel.id(), codec);
        return channel;
    }

    /**
     * @param path  the path of the channel, made unique with a counter
     * @param codec how the server's value travels: encoded on the server side, decoded on the client
     * @param <T>   the type the server holds
     * @param <E>   the type the client reads
     * @return a layer channel declared in the test namespace
     */
    <T, E> ExposeLayerChannel<T, E> layerChannel(String path, FlowHandler<T, E> codec) {
        return ExposeChannelRegistry
                .register(ExposeLayerChannel.of(Namespace.of("cloudlib-test", path + names.incrementAndGet()), codec));
    }

    ExposeKind<Integer> kind(int locator) {
        Namespace kindId = Namespace.of("cloudlib-test", "kind" + names.incrementAndGet());
        return ExposeKindRegistry.register(
            ExposeKind.of(
                kindId,
                locatorCodec,
                (player, value) -> value == locator ? hostsByKind.get(kindId) : null,
                ExposeGates.always()
            )
        );
    }

    Host host(ExposeKind<Integer> kind, int locator, ExposeBinding<?>... bindings) {
        return host(kind, locator, new Vec3(0.5, 64.5, 0.5), bindings);
    }

    Host host(ExposeKind<Integer> kind, int locator, Vec3 anchor, ExposeBinding<?>... bindings) {
        Host host = new Host(kind, locator, List.of(bindings), level, anchor);
        hostsByKind.put(kind.id(), host);
        return host;
    }

    static <T> ExposeChannelBinding<T> binding(
        ExposeChannel<T> channel,
        ValueSupplier<T> value,
        ExposeGate gate,
        ExposeDelivery delivery
    ) {
        return new ExposeChannelBinding<>(channel, value, gate, delivery);
    }

    static <T, E> ExposeLayerBinding<T, E> layerBinding(
        ExposeLayerChannel<T, E> channel,
        ValueSupplier<T> value,
        ExposeGate gate,
        ExposeDelivery delivery
    ) {
        return new ExposeLayerBinding<>(channel, value, gate, delivery);
    }

    static final class Host implements ExposeLocatedHost {

        private final ExposeKind<Integer> kind;
        private final int locator;
        private final ExposeCatalog catalog;
        private final ServerLevel level;
        private final Vec3 anchor;
        private boolean alive = true;

        private Host(
            ExposeKind<Integer> kind,
            int locator,
            List<ExposeBinding<?>> bindings,
            ServerLevel level,
            Vec3 anchor
        ) {
            this.kind = kind;
            this.locator = locator;
            ExposeCatalog.Builder builder = ExposeCatalog.builder();
            for (ExposeBinding<?> binding : bindings) builder.bind(binding);
            this.catalog = builder.build();
            this.level = level;
            this.anchor = anchor;
        }

        @Override
        public ExposeSubject<?> subject() {
            return ExposeSubject.of(kind, locator);
        }

        @Override
        public ExposeCatalog catalog() {
            return catalog;
        }

        @Override
        public boolean alive() {
            return alive;
        }

        @Override
        public ServerLevel level() {
            return level;
        }

        @Override
        public Vec3 anchor() {
            return anchor;
        }

        void kill() {
            alive = false;
        }
    }

    static final class Value<T> implements ValueSupplier<T> {

        private T value;

        Value(T initial) {
            this.value = initial;
        }

        @Override
        public T get() {
            return value;
        }

        void set(T value) {
            this.value = value;
        }
    }
}
