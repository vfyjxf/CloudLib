package dev.vfyjxf.cloudlib.api.data.expose;

import dev.vfyjxf.cloudlib.api.network.expose.ValueSupplier;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeBinding;

/**
 * Where the value of a channel comes from. Whoever asks for a channel never learns which of the two
 * it is: both paths converge on the same handle.
 *
 * @param <T> the type a reader of the channel ends up with
 */
public sealed interface ExposeSource<T> permits ExposeSource.Computed, ExposeSource.Served {

    /**
     * The value is computed locally, from what the client already has: no request, no traffic.
     *
     * @param supplier reads the current value, and reports none while it has none yet
     * @param <T>      the value type
     */
    record Computed<T>(ValueSupplier<T> supplier) implements ExposeSource<T> {}

    /**
     * The value comes from the server, through the handshake subscription the binding declares. The
     * binding's type parameter is the type this source yields: what a client reads back, which is the
     * channel's own type for a plain one and the decoded form for a layer one.
     *
     * @param binding the server's declaration for this channel
     * @param <T>     the type a client reads
     */
    record Served<T>(ExposeBinding<T> binding) implements ExposeSource<T> {}
}
