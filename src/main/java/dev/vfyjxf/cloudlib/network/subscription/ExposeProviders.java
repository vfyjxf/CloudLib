package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannelSpec;
import dev.vfyjxf.cloudlib.api.data.expose.ExposeLayerChannel;
import dev.vfyjxf.cloudlib.api.network.expose.ValueSupplier;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeCatalog;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeChannelBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeDeliveries;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeDelivery;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeGate;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeHost;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKind;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeKinds;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeLayerBinding;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeSubject;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.util.Checks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The world-level declarations of the block kind: a mod states that a block matching its extractor
 * serves a channel, and every block kind resolution asks these before it gives up. They are how a
 * vanilla block — a furnace, a chest — is served without it having to know anything about this
 * library.
 * <p>
 * A provider is declared once at startup and kept; declaring another under an id already taken is a
 * mistake and fails. Its extractor is read both when the host is built, where it decides whether the
 * channel is part of that subject's catalog at all, and again on every value read, where it produces
 * the value. An extractor that answers null declares the channel absent rather than sending nothing:
 * the client is answered {@code unknown}, so a machine that syncs only some of its data says so.
 * <p>
 * What an extractor returns is compared by identity against the value last sent, so it has to return
 * the same instance while the value stands still and a new one once it changes; an extractor that
 * rebuilds an equal value every read reports a change on every read, and the server sends every tick.
 */
public final class ExposeProviders {

    private static final Map<Namespace, Map<Namespace, ExposeProvider<?>>> declared = new LinkedHashMap<>();

    /**
     * Starts declaring a provider for the block kind.
     *
     * @param id the identity of the provider, which no other declaration of that kind may take
     * @return the declaration, waiting for the channel it serves
     */
    public static Declarations provider(Namespace id) {
        Checks.checkNotNull(id, "id");
        return new Declarations(id);
    }

    /**
     * Declares a provider of the block kind.
     *
     * @param kind     the kind of subject the provider serves
     * @param provider the declaration to keep
     * @param <T>      the value type of the channel it serves
     * @return the declared provider
     * @throws IllegalArgumentException if another provider of that kind already holds that id
     */
    public static <T> ExposeProvider<T> register(ExposeKind<BlockPos> kind, ExposeProvider<T> provider) {
        Checks.checkNotNull(kind, "kind");
        Checks.checkNotNull(provider, "provider");
        Map<Namespace, ExposeProvider<?>> forKind = declared.computeIfAbsent(kind.id(), id -> new LinkedHashMap<>());
        if (forKind.putIfAbsent(provider.id(), provider) != null) {
            throw new IllegalArgumentException(
                "Provider " + provider.id() + " is already declared for kind " + kind.id()
            );
        }
        return provider;
    }

    /**
     * The host the declared providers serve a block with: every provider whose extractor answers for
     * that block contributes one channel, in declaration order.
     *
     * @param kind  the kind of subject the block is asked about as
     * @param level the level the block lives in
     * @param pos   the block's position
     * @return the host serving the channels the block declares, or null when no provider answers
     * @throws IllegalArgumentException if two providers of the kind declare the same channel
     */
    public static @Nullable ExposeHost host(ExposeKind<BlockPos> kind, ServerLevel level, BlockPos pos) {
        Checks.checkNotNull(kind, "kind");
        Checks.checkNotNull(level, "level");
        Checks.checkNotNull(pos, "pos");
        @Nullable
        Map<Namespace, ExposeProvider<?>> forKind = declared.get(kind.id());
        if (forKind == null || forKind.isEmpty()) return null;
        BlockState state = level.getBlockState(pos);
        @Nullable
        BlockEntity blockEntity = level.getBlockEntity(pos);
        ExposeCatalog.Builder catalog = ExposeCatalog.builder();
        boolean served = false;
        for (ExposeProvider<?> provider : forKind.values()) {
            @Nullable
            ExposeBinding<?> binding = provider.bind(level, pos, state, blockEntity);
            if (binding == null) continue;
            catalog.bind(binding);
            served = true;
        }
        return served ? new ProviderHost(ExposeSubject.of(kind, pos), level, pos, catalog.build()) : null;
    }

    /**
     * Forgets every declaration, which a test world that declared its own has no use for once it ends.
     */
    static void reset() {
        declared.clear();
    }

    /**
     * Reads the server-side value one channel carries for a block, or answers null when the channel is
     * not part of that block's catalog. For a layer channel this is the value the server holds, the one
     * its codec then writes in the form a client reads.
     *
     * @param <T> the type the server holds
     */
    @FunctionalInterface
    public interface BlockSupply<T> {

        /**
         * @param level       the level the block lives in
         * @param pos         the block's position
         * @param state       the block state there
         * @param blockEntity the block entity there, or null when the block has none
         * @return the channel's current server-side value, or null when this block serves no such
         *         channel
         */
        @Nullable
        T supply(ServerLevel level, BlockPos pos, BlockState state, @Nullable BlockEntity blockEntity);
    }

    /**
     * A declared provider: the channel it serves, how that channel is gated and delivered, and the
     * extractor that produces its value. The channel is either kind, and the extractor answers the
     * type its server side holds.
     *
     * @param id       the provider's identity
     * @param channel  the channel the provider serves
     * @param gate     whether a value of the channel may be sent to a viewer
     * @param delivery when the server sends it
     * @param supply   reads the value from the block
     * @param <T>      the type the server holds
     */
    public record ExposeProvider<T>(
        Namespace id,
        ExposeChannelSpec channel,
        ExposeGate gate,
        ExposeDelivery delivery,
        BlockSupply<T> supply
    ) {

        private @Nullable ExposeBinding<?> bind(
            ServerLevel level,
            BlockPos pos,
            BlockState state,
            @Nullable BlockEntity blockEntity
        ) {
            if (supply.supply(level, pos, state, blockEntity) == null) return null;
            ValueSupplier<T> value = () -> supply
                    .supply(level, pos, level.getBlockState(pos), level.getBlockEntity(pos));
            return bindingOf(channel, value, gate, delivery);
        }

        @SuppressWarnings("unchecked")
        private static <T> ExposeBinding<?> bindingOf(
            ExposeChannelSpec channel,
            ValueSupplier<T> value,
            ExposeGate gate,
            ExposeDelivery delivery
        ) {
            // A declaration's extractor answers exactly the server-side type of the channel it named —
            // a plain channel's whole value type, a layer channel's held type — so telling the two
            // kinds apart is enough to reach that type again: the casts only republish what the
            // channel the declaration carries already holds.
            return switch (channel) {
                case ExposeChannel<?> plain ->
                    new ExposeChannelBinding<>((ExposeChannel<T>) plain, value, gate, delivery);
                case ExposeLayerChannel<?, ?> layer ->
                    new ExposeLayerBinding<>((ExposeLayerChannel<T, ?>) layer, value, gate, delivery);
            };
        }
    }

    /**
     * One provider being declared. Its channel is named first, which fixes the server-side type every
     * later step of the declaration is held to — a plain channel's whole value type, a layer channel's
     * held type.
     */
    public static final class Declarations {

        private final Namespace id;

        private Declarations(Namespace id) {
            this.id = id;
        }

        /**
         * @param channel the plain channel the provider serves
         * @param <T>     the value type of that channel
         * @return the declaration of that channel's provider
         */
        public <T> Builder<T> channel(ExposeChannel<T> channel) {
            Checks.checkNotNull(channel, "channel");
            return new Builder<>(id, channel);
        }

        /**
         * @param channel the layer channel the provider serves
         * @param <T>     the type the server holds
         * @param <E>     the type the client reads
         * @return the declaration of that channel's provider
         */
        public <T, E> Builder<T> channel(ExposeLayerChannel<T, E> channel) {
            Checks.checkNotNull(channel, "channel");
            return new Builder<>(id, channel);
        }
    }

    /**
     * The rest of a provider's declaration. What is left out falls back to the block kind's default
     * gate and to sending only once a viewer has asked.
     *
     * @param <T> the type the channel's server side holds
     */
    public static final class Builder<T> {

        private final Namespace id;
        private final ExposeChannelSpec channel;
        private @Nullable ExposeGate gate;
        private @Nullable ExposeDelivery delivery;
        private @Nullable BlockSupply<T> supply;

        private Builder(Namespace id, ExposeChannelSpec channel) {
            this.id = id;
            this.channel = channel;
        }

        /**
         * @param gate whether a value of the channel may be sent to a viewer
         * @return this declaration
         */
        public Builder<T> gate(ExposeGate gate) {
            this.gate = Checks.checkNotNull(gate, "gate");
            return this;
        }

        /**
         * @param delivery when the server sends the channel
         * @return this declaration
         */
        public Builder<T> delivery(ExposeDelivery delivery) {
            this.delivery = Checks.checkNotNull(delivery, "delivery");
            return this;
        }

        /**
         * @param supply reads the value from the block, answering null for a block that serves no
         *               such channel
         * @return this declaration
         */
        public Builder<T> supply(BlockSupply<T> supply) {
            this.supply = Checks.checkNotNull(supply, "supply");
            return this;
        }

        /**
         * @return the declared provider
         * @throws IllegalStateException if the declaration names no extractor
         */
        public ExposeProvider<T> build() {
            @Nullable
            BlockSupply<T> extractor = supply;
            if (extractor == null) throw new IllegalStateException("Provider " + id + " declares no extractor");
            @Nullable
            ExposeGate declared = gate;
            @Nullable
            ExposeDelivery declaredDelivery = delivery;
            return new ExposeProvider<>(
                id,
                channel,
                declared == null ? ExposeKinds.block().defaultGate() : declared,
                declaredDelivery == null ? ExposeDeliveries.onRequest() : declaredDelivery,
                extractor
            );
        }
    }

    private record ProviderHost(ExposeSubject<?> subject, ServerLevel level, BlockPos pos, ExposeCatalog catalog)
            implements
                ExposeLocatedHost {

        @Override
        public Vec3 anchor() {
            return Vec3.atCenterOf(pos);
        }

        @Override
        public boolean alive() {
            return level.isLoaded(pos);
        }
    }

    private ExposeProviders() {}
}
