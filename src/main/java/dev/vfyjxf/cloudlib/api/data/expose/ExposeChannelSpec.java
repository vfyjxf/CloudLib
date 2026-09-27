package dev.vfyjxf.cloudlib.api.data.expose;

import dev.vfyjxf.cloudlib.api.util.Namespace;

/**
 * A data point a scope may ask for, told apart by the shape of the server it comes from:
 * {@link ExposeChannel}, where the server holds a {@code T} and a client reads that same {@code T}, and
 * {@link ExposeLayerChannel}, where the server holds a live {@code T} and writes it in the form of the
 * {@code E} a client reads.
 * <p>
 * The two kinds' codecs have different shapes — one type's codec both ways against one object that
 * encodes a {@code T} and decodes an {@code E} — so only the identity is common here. A reader that
 * has to reach for a channel's codec tells the kinds apart instead of pretending they share one.
 */
public sealed interface ExposeChannelSpec permits ExposeChannel, ExposeLayerChannel {

    /**
     * @return the identity of this data point
     */
    Namespace id();
}
