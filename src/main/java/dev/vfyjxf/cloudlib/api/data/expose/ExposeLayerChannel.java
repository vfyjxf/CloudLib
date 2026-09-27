package dev.vfyjxf.cloudlib.api.data.expose;

import dev.vfyjxf.cloudlib.api.network.FlowHandler;
import dev.vfyjxf.cloudlib.api.util.Namespace;

/**
 * A data point whose two ends hold different things: the server holds a live {@code T} it owns and a
 * client reads a derived {@code E} — the server writes the {@code T} in the form of an {@code E}. A
 * machine's item handler, its energy buffer or its cook clock is the usual shape, and the value that
 * travels is a figure worked out from the object rather than the object itself.
 * <p>
 * Its codec is one object holding both halves: it encodes the server's {@code T} and decodes the
 * {@code E} a client reads. A client never sees a {@code T}, which is why this kind is a different
 * type from {@link ExposeChannel}: a channel that promises to decode what the server holds promises
 * something else than one whose value is derived on the way out.
 *
 * @param id    the identity of this data point
 * @param codec how the server's value travels: encoding the {@code T} on the server side, decoding the
 *              {@code E} on the client
 * @param <T>   the type the server holds
 * @param <E>   the type the client reads
 */
public record ExposeLayerChannel<T, E>(Namespace id, FlowHandler<T, E> codec) implements ExposeChannelSpec {

    /**
     * @param id    the identity of the data point
     * @param codec how the server's value travels: encoding the {@code T} on the server side, decoding
     *              the {@code E} on the client
     * @param <T>   the type the server holds
     * @param <E>   the type the client reads
     * @return a layer channel for {@code id}
     */
    public static <T, E> ExposeLayerChannel<T, E> of(Namespace id, FlowHandler<T, E> codec) {
        return new ExposeLayerChannel<>(id, codec);
    }
}
