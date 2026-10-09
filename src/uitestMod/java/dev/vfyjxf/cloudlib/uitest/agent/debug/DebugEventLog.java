package dev.vfyjxf.cloudlib.uitest.agent.debug;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The debugger's event history: a bounded, sequence-numbered ring of everything the debugger
 * observed — breakpoint and watchpoint hits with their captured snapshot, and tick-tracker value
 * changes.
 *
 * <p><b>Why a ring and why the sequence is kept after a hit ages out.</b> Hits arrive from the
 * session's event-reader thread while a poll reads them from the HTTP handler thread, so the buffer
 * is guarded rather than handed out live; a reader asks for what is newer than the sequence it last
 * saw ({@code after}), which makes polling a cursor rather than a drain. The sequence never rewinds
 * — an evicted event leaves a gap, so a poller that fell behind notices instead of silently
 * repeating history. {@link #latestSeq()} is the high-water mark a caller needs only for the
 * initial read: from then on it passes the last sequence it got back.
 *
 * <p><b>The tick stamp.</b> Events are stamped with the client tick they happened at, but only
 * breakpoint hits could ever be read on a thread that may ask the client: the reader is a plain
 * daemon thread. So the tick watcher publishes the current tick once per client tick and every
 * record reads the last published value; a hit recorded while the client is not ticking (a load, a
 * hard stall) is stamped with the previous tick, which is the honest answer available off-thread.
 */
public final class DebugEventLog {

    /** Kinds an event can carry; the wire values of the {@code kind} member. */
    static final String kindBreakpoint = "breakpoint";

    static final String kindWatchpoint = "watchpoint";

    static final String kindTrack = "track";

    /** Events kept before the oldest is dropped. */
    static final int capacity = 500;

    /** The most events one poll returns, whatever {@code limit} asks for. */
    static final int maxPage = 500;

    private final Deque<JsonObject> events = new ArrayDeque<>();

    private final Object lock = new Object();

    private final AtomicLong tick = new AtomicLong(-1L);

    private long nextSeq = 1L;

    private long latestSeq;

    /** Publishes the client tick that subsequent records are stamped with. */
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
     * Appends an event and returns its sequence number. {@code payload} is copied into the event
     * envelope, so the caller keeps no reference to a stored document.
     */
    public long record(String kind, JsonObject payload) {
        JsonObject event = new JsonObject();
        long seq;
        synchronized (lock) {
            seq = nextSeq++;
            event.addProperty("seq", seq);
            event.addProperty("kind", kind);
            event.addProperty("atMs", System.currentTimeMillis());
            event.addProperty("tick", tick.get());
            for (String name : payload.keySet()) {
                event.add(name, payload.get(name));
            }
            events.addLast(event);
            while (events.size() > capacity) {
                events.removeFirst();
            }
            latestSeq = seq;
        }
        return seq;
    }

    /**
     * The stored events above {@code afterSeq}, oldest first, at most {@code limit} of them, with
     * the high-water sequence number.
     */
    public JsonObject page(long afterSeq, int limit) {
        int wanted = Math.clamp(limit, 1, maxPage);
        JsonArray page = new JsonArray();
        long latest;
        synchronized (lock) {
            for (JsonObject event : events) {
                if (page.size() >= wanted) {
                    break;
                }
                if (event.get("seq").getAsLong() > afterSeq) {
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

    /** One stored event, or {@code null} when it has aged out or was never recorded. */
    public @Nullable JsonObject event(long seq) {
        synchronized (lock) {
            for (JsonObject event : events) {
                if (event.get("seq").getAsLong() == seq) {
                    return event;
                }
            }
        }
        return null;
    }

    /** Drops every recorded event, as a detach does. Sequence numbers do not rewind. */
    public void clear() {
        synchronized (lock) {
            events.clear();
        }
    }
}
