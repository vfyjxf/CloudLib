package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import dev.vfyjxf.cloudlib.api.util.Namespace;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/**
 * One kind of subject a subscription can name: what its locator looks like on the wire, how the
 * server resolves that locator to a live {@link ExposeHost}, and the gate a channel of this kind is
 * held to unless its binding says otherwise.
 * <p>
 * A kind is declared once and kept as a constant, and the wire only ever carries its id next to the
 * locator bytes the kind itself wrote and reads, so a new kind needs no change to the payloads. The
 * resolver runs on the server for the player the subscription belongs to, and reports no host for a
 * locator that names nothing that player may be served.
 *
 * @param id           the identity of this kind
 * @param locatorCodec reads and writes the locator of this kind
 * @param resolver     resolves a locator of this kind to the host serving it
 * @param defaultGate  whether a channel of this kind may be sent unless its binding says otherwise
 * @param <S>          the locator type
 */
public record ExposeKind<S>(
    Namespace id,
    StreamCodec<RegistryFriendlyByteBuf, S> locatorCodec,
    Resolver<S> resolver,
    ExposeGate defaultGate
) {

    /**
     * @param id           the identity of the kind
     * @param locatorCodec reads and writes the locator of the kind
     * @param resolver     resolves a locator of the kind to its host
     * @param defaultGate  the gate a channel of the kind is held to by default
     * @param <S>          the locator type
     * @return a kind of subject
     */
    public static <S> ExposeKind<S> of(
        Namespace id,
        StreamCodec<RegistryFriendlyByteBuf, S> locatorCodec,
        Resolver<S> resolver,
        ExposeGate defaultGate
    ) {
        return new ExposeKind<>(id, locatorCodec, resolver, defaultGate);
    }

    /**
     * Turns a locator a request carried into the server-side host that serves it.
     *
     * @param <S> the locator type
     */
    @FunctionalInterface
    public interface Resolver<S> {

        /**
         * @param viewer  the player the subscription belongs to
         * @param locator the locator the request carried
         * @return the host serving that locator for that player, or null when none does
         */
        @Nullable
        ExposeHost resolve(ServerPlayer viewer, S locator);
    }
}
