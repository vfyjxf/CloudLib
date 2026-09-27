package dev.vfyjxf.cloudlib.api.data.expose;

import dev.vfyjxf.cloudlib.api.network.expose.ValueSupplier;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeChannelBinding;

/**
 * Where the value of a channel comes from. Whoever asks for a channel never learns which of the two
 * it is: both paths converge on the same handle.
 *
 * @param <T> the value type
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
     * The value comes from the server, through the handshake subscription the binding declares.
     *
     * @param binding the server's declaration for this channel
     * @param <T>     the value type
     */
    record Served<T>(ExposeChannelBinding<T> binding) implements ExposeSource<T> {}
}
