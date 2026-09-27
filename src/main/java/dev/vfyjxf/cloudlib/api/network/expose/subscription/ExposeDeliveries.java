package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import dev.vfyjxf.cloudlib.util.Checks;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The deliveries a binding is normally held to, and the combinator that composes them.
 * <p>
 * A delivery answers whether the server sends now, and it is the server's own clock and record that
 * decide: {@link #onRequest()} waits for the viewer to ask, {@link #eager()} does not wait at all,
 * {@link #once()} keeps one record per viewer, {@link #every(int)} follows the subject's level clock,
 * and {@link #constant()} declares that the frame sent when the channel was granted is its only send.
 */
public final class ExposeDeliveries {

    /**
     * @return a delivery that sends only once the viewer has asked for the channel, which is the
     *         default: a channel nobody asked for is never sent
     */
    public static ExposeDelivery onRequest() {
        return (view, requested) -> requested;
    }

    /**
     * @return a delivery that does not wait for a request, so a host the gate lets through is
     *         registered and sent on the server's initiative
     */
    public static ExposeDelivery eager() {
        return (view, requested) -> true;
    }

    /**
     * Due on its first ask for a viewer and not again, so the channel is flushed once per
     * subscription and then left alone. The record is per viewer; make a new delivery for a new
     * channel, and only ever call one from the server thread.
     *
     * @return a delivery that sends once per viewer
     */
    public static ExposeDelivery once() {
        Set<ServerPlayer> sent = Collections.newSetFromMap(new WeakHashMap<>());
        return (view, requested) -> sent.add(view.viewer());
    }

    /**
     * @param ticks how many ticks apart the sends are
     * @return a delivery that is due on the subject's level clock every {@code ticks} ticks
     */
    public static ExposeDelivery every(int ticks) {
        Checks.checkArgument(ticks > 0, "ticks must be positive, but was %s", ticks);
        return (view, requested) -> view.level().getGameTime() % ticks == 0;
    }

    /**
     * @return a delivery that never sends after the frame the channel was granted with, for a value
     *         the host declares constant
     */
    public static ExposeDelivery constant() {
        return (view, requested) -> false;
    }

    /**
     * @param first  a delivery
     * @param second another delivery
     * @return a delivery that is due while either is
     */
    public static ExposeDelivery either(ExposeDelivery first, ExposeDelivery second) {
        return (view, requested) -> first.due(view, requested) || second.due(view, requested);
    }

    private ExposeDeliveries() {}
}
