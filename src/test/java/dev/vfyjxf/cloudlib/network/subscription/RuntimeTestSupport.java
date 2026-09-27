package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.network.UnaryFlowHandler;
import dev.vfyjxf.cloudlib.api.network.expose.ValueSupplier;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeCatalog;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeChannelBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeDelivery;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGate;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGates;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKind;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKindRegistry;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.SubscriptionTestSupport;
import dev.vfyjxf.cloudlib.api.util.Namespace;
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
 * The server-side world a runtime test works in: one loaded level, a recording outbox, a runtime that
 * sends into it, and the channels, kinds and hosts a handshake needs. A viewer made here has no
 * connection, so everything the runtime sends has to go through the recording outbox.
 */
final class RuntimeTestSupport {

    static final StreamCodec<RegistryFriendlyByteBuf, Integer> locatorCodec = StreamCodec
            .of((buffer, value) -> buffer.writeVarInt(value), buffer -> buffer.readVarInt());

    private static final AtomicInteger names = new AtomicInteger();

    final ServerLevel level;
    final RecordingOutbox outbox = new RecordingOutbox();
    final ExposeServerRuntime runtime = new ExposeServerRuntime(outbox);
    final Map<Namespace, UnaryFlowHandler<Integer>> codecs = new LinkedHashMap<>();

    private final Map<Namespace, Host> hostsByKind = new LinkedHashMap<>();

    private RuntimeTestSupport(ServerLevel level) {
        this.level = level;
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

    void join(ServerPlayer viewer) {
        level.players().add(viewer);
    }

    void leave(ServerPlayer viewer) {
        level.players().remove(viewer);
    }

    ExposeChannel<Integer> channel(String path) {
        UnaryFlowHandler<Integer> codec = UnaryFlowHandler.codecOf(locatorCodec);
        ExposeChannel<Integer> channel = ExposeChannel
                .of(Namespace.of("cloudlib-test", path + names.incrementAndGet()), codec);
        codecs.put(channel.id(), codec);
        return channel;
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

    Host host(ExposeKind<Integer> kind, int locator, ExposeChannelBinding<?>... bindings) {
        return host(kind, locator, new Vec3(0.5, 64.5, 0.5), bindings);
    }

    Host host(ExposeKind<Integer> kind, int locator, Vec3 anchor, ExposeChannelBinding<?>... bindings) {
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
            List<ExposeChannelBinding<?>> bindings,
            ServerLevel level,
            Vec3 anchor
        ) {
            this.kind = kind;
            this.locator = locator;
            ExposeCatalog.Builder builder = ExposeCatalog.builder();
            for (ExposeChannelBinding<?> binding : bindings) builder.bind(binding);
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
