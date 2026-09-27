package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannel;
import dev.vfyjxf.cloudlib.api.network.expose.ValueSupplier;

/**
 * The server's declaration for one channel: what to send, whether it may be sent to a viewer at all,
 * and when.
 * <p>
 * The record's type parameter ties the channel to its supplier, so a channel of one value type cannot
 * be bound to a supplier of another: a mismatched binding does not compile. This is the plain kind of
 * {@link ExposeBinding}, where what the server holds is what a client reads.
 *
 * @param channel  the channel being served
 * @param value    reads the server-side value of that channel
 * @param gate     whether a value may be sent to a viewer
 * @param delivery when the server sends
 * @param <T>      the value type
 */
public record ExposeChannelBinding<T>(
    ExposeChannel<T> channel,
    ValueSupplier<T> value,
    ExposeGate gate,
    ExposeDelivery delivery
) implements ExposeBinding<T> {}
