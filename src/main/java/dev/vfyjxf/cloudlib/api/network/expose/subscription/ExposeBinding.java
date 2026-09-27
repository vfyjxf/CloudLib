package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import dev.vfyjxf.cloudlib.api.data.expose.ExposeChannelSpec;

/**
 * The server's declaration for one channel, whose type parameter is the type a client reads: the plain
 * kind reads back what the server holds, the layer kind a value the server derived from the object it
 * holds.
 * <p>
 * What the engine consults on every viewer is common and lives here — the channel it names, the gate
 * that decides whether that viewer may be told, and the delivery that decides when. What travels is
 * each kind's own business, and so is the shape of its codec, which is why the value stays on the
 * members and no codec is reachable from here.
 *
 * @param <T> the type a client reads
 */
public sealed interface ExposeBinding<T> permits ExposeChannelBinding, ExposeLayerBinding {

    /**
     * @return the channel being served
     */
    ExposeChannelSpec channel();

    /**
     * @return whether a value may be sent to a viewer
     */
    ExposeGate gate();

    /**
     * @return when the server sends
     */
    ExposeDelivery delivery();
}
