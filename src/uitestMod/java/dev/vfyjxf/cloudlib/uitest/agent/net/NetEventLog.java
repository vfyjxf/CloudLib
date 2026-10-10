package dev.vfyjxf.cloudlib.uitest.agent.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vfyjxf.cloudlib.api.network.payload.PayloadTaps;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The {@code /net} namespace's payload history: a bounded, sequence-numbered ring of every payload
 * its taps matched, plus the per-scope type counters {@code /net/stats} serves.
 *
 * <p><b>Why a ring, and why the sequence survives an eviction.</b> Payloads arrive on whichever
 * network thread delivered them — the client thread for a clientbound payload, the server thread
 * for a serverbound one in a single-player world — while a poll reads the ring from an HTTP handler
 * thread, so the buffer is guarded rather than handed out live. A reader asks for what is newer
 * than the sequence it last saw ({@code after}), which makes polling a cursor rather than a drain;
 * the sequence never rewinds, so an evicted event leaves a gap a behind poller notices instead of
 * silently repeating history.
 *
 * <p><b>The tick stamp.</b> Events are stamped with the client tick they were observed at, and the
 * tap callback is not allowed to ask the client anything, so {@link dev.vfyjxf.cloudlib.uitest.agent.net.NetTickWatcher}
 * publishes the current tick once per client tick and every record reads the last published value.
 * A payload seen while the client is not ticking is stamped with the previous tick, which is the
 * honest answer available off-thread.
 *
 * <p><b>The scope stamp and the counters.</b> Every event carries the scope of the tap that
 * produced it and both reads filter on it — a scoped poll returns only that scope's events and an
 * unscoped one only the default scope's, exactly as {@code /debug/events} does. The counters are
 * keyed by scope too, but they are cumulative rather than windowed: they count every payload a
 * scope's taps have matched since the scope was opened, so they keep answering after the ring has
 * evicted the events themselves. A reaped scope's counters are dropped with its taps.
 */
public final class NetEventLog {

    /** Events kept before the oldest is dropped. */
    public static final int capacity = 500;

    /** The most events one poll returns, whatever {@code limit} asks for. */
    public static final int maxPage = 500;

    private final Deque<JsonObject> events = new ArrayDeque<>();

    private final Map<Integer, Map<String, Integer>> counts = new LinkedHashMap<>();

    private final Object lock = new Object();

    private final AtomicLong tick = new AtomicLong(-1L);

    private long nextSeq = 1L;

    private long latestSeq;

    /** Publishes the client tick that subsequent events are stamped with. */
    public void noteTick(long currentTick) {
        tick.set(currentTick);
    }

    /** The highest sequence number ever assigned. */
    public long latestSeq() {
        synchronized (lock) {
            return latestSeq;
        }
    }

    /**
     * Appends one event and returns its sequence number.
     *
     * @param direction the way the payload was travelling
     * @param type the payload's resource location, {@code namespace:path}
     * @param scope the owning tap's scope, stamped into the event and the key every read filters on
     * @param body the decoded body, or {@code null} for a tap that asked for no decoding — a
     *     requested body that could not be rendered is {@link com.google.gson.JsonNull}, so the
     *     event still says the decode was attempted
     */
    public long record(PayloadTaps.Direction direction, String type, int scope, @Nullable JsonElement body) {
        JsonObject event = new JsonObject();
        long seq;
        synchronized (lock) {
            seq = nextSeq++;
            event.addProperty("seq", seq);
            event.addProperty("tick", tick.get());
            event.addProperty("direction", direction.name());
            event.addProperty("type", type);
            event.addProperty("scope", scope);
            if (body != null) {
                event.add("body", body);
            }
            events.addLast(event);
            while (events.size() > capacity) {
                events.removeFirst();
            }
            latestSeq = seq;
            counts.computeIfAbsent(scope, ignored -> new LinkedHashMap<>()).merge(type, 1, Integer::sum);
        }
        return seq;
    }

    /**
     * The stored events owned by {@code scope} above {@code afterSeq}, oldest first, at most
     * {@code limit} of them, with the high-water sequence number.
     *
     * @param typePrefix when set, only events whose type starts with it are returned
     * @param direction when set, only events travelling that way are returned
     */
    public JsonObject page(
        long afterSeq,
        int limit,
        int scope,
        @Nullable String typePrefix,
        PayloadTaps.@Nullable Direction direction
    ) {
        int wanted = Math.clamp(limit, 1, maxPage);
        JsonArray page = new JsonArray();
        long latest;
        synchronized (lock) {
            for (JsonObject event : events) {
                if (page.size() >= wanted) {
                    break;
                }
                if (scopeOf(event) == scope
                        && event.get("seq").getAsLong() > afterSeq
                        && (typePrefix == null || typeOf(event).startsWith(typePrefix))
                        && (direction == null || directionOf(event) == direction)) {
                    page.add(event);
                }
            }
            latest = latestSeq;
        }
        JsonObject data = new JsonObject();
        data.add("events", page);
        data.addProperty("latestSeq", latest);
        return data;
    }

    /**
     * How many payloads {@code scope}'s taps have matched per type, cumulative since the scope was
     * opened. A type the scope never matched is absent rather than zero.
     */
    public JsonObject counts(int scope) {
        JsonObject countsObject = new JsonObject();
        synchronized (lock) {
            Map<String, Integer> byType = counts.get(scope);
            if (byType == null) {
                return countsObject;
            }
            for (Map.Entry<String, Integer> entry : byType.entrySet()) {
                countsObject.addProperty(entry.getKey(), entry.getValue());
            }
        }
        return countsObject;
    }

    /** Drops {@code scope}'s counters, as the reap does when its taps go. */
    public void dropScope(int scope) {
        synchronized (lock) {
            counts.remove(scope);
        }
    }

    /** Drops every recorded event and every counter; sequence numbers do not rewind. */
    public void clear() {
        synchronized (lock) {
            events.clear();
            counts.clear();
        }
    }

    /** The {@code scope} member of a stored event; every event this class records carries one. */
    private static int scopeOf(JsonObject event) {
        return event.get("scope").getAsInt();
    }

    /** The {@code type} member of a stored event. */
    private static String typeOf(JsonObject event) {
        return event.get("type").getAsString();
    }

    /** The {@code direction} member of a stored event, as the enum it was written from. */
    private static PayloadTaps.Direction directionOf(JsonObject event) {
        return PayloadTaps.Direction.valueOf(event.get("direction").getAsString());
    }
}
