package dev.vfyjxf.cloudlib.api.network.payload;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jspecify.annotations.Nullable;

/**
 * The observation seam for every CloudLib payload that is sent or received: a single, optional
 * callback the dev-only {@code cloudlibuitest} harness installs to watch the mod's whole network
 * traffic without any payload having to know about it.
 *
 * <p><b>Zero cost when nobody is watching.</b> The tap is one {@code volatile} reference, null in
 * an ordinary game — the production jar ships this class with the field never assigned, so the only
 * price a payload pays is the null check and the volatile read in front of its handler. Nothing is
 * allocated, no list is walked and no codec is re-wrapped to observe a payload; installing a tap is
 * what turns the feed on, and clearing it (or never setting it) turns it off completely.
 *
 * <p><b>Callers must null-check.</b> {@link #get()} is nullable by design: there is no no-op
 * instance to install, because a shared no-op would still cost a virtual call per payload. Read the
 * tap once into a local, test it, and only then call it — the pattern {@link ClientPayloadInfo} and
 * {@link ServerPayloadInfo} use at their delegation points.
 *
 * <p><b>Observation only.</b> The tap runs on the thread that received the payload, immediately
 * before the payload's own {@code handle} — it cannot reorder, delay or suppress the delivery, and
 * nothing here catches an exception on the payload's behalf. A tap that throws therefore fails the
 * delivery, exactly as a throwing handler would, which is the honest contract for a debug tool: a
 * broken observer must not be able to look like a healthy network.
 */
public final class PayloadTaps {

    private static volatile @Nullable PayloadTap tap;

    private PayloadTaps() {}

    /** The installed tap, or {@code null} when nothing is watching — the ordinary case. */
    public static @Nullable PayloadTap get() {
        return tap;
    }

    /**
     * Installs a tap, or clears it by passing {@code null}. The harness sets this once at startup
     * and clears it on shutdown; production code never calls it, which is what keeps the feed inert
     * in a shipped game.
     */
    public static void set(@Nullable PayloadTap tap) {
        PayloadTaps.tap = tap;
    }

    /** The direction a tapped payload was travelling, named for the side that receives it. */
    public enum Direction {

        /** A payload arriving at the client, delivered through {@link ClientPayloadInfo}. */
        clientbound,

        /** A payload arriving at the server, delivered through {@link ServerPayloadInfo}. */
        serverbound
    }

    /**
     * One observed payload: which way it went, which registered type it carried, and the payload
     * instance itself.
     *
     * <p>The instance is passed as {@link Object} rather than as the payload base type on purpose —
     * a tap sees both directions through one callback, and the two base interfaces are unrelated —
     * so a tap that wants a field must narrow it itself.
     */
    @FunctionalInterface
    public interface PayloadTap {

        /** Called once per received payload, before that payload's own {@code handle}. */
        void onPayload(Direction direction, CustomPacketPayload.Type<?> type, Object payload);
    }
}
