package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeLayerChannel;
import dev.vfyjxf.cloudlib.api.network.expose.ValueSupplier;

/**
 * The server's declaration for one layer channel: what to send, whether it may be sent to a viewer at
 * all, and when.
 * <p>
 * The supplier is of the type the server holds and the record's own type parameter is the type a
 * client reads, which is the asymmetry this kind carries: the server writes its live object through
 * the channel's codec, and what a client receives is the decoded form.
 *
 * @param channel  the channel being served
 * @param value    reads the server-side value of that channel
 * @param gate     whether a value may be sent to a viewer
 * @param delivery when the server sends
 * @param <T>      the type the server holds
 * @param <E>      the type the client reads
 */
public record ExposeLayerBinding<T, E>(
    ExposeLayerChannel<T, E> channel,
    ValueSupplier<T> value,
    ExposeGate gate,
    ExposeDelivery delivery
) implements ExposeBinding<E> {}
