package dev.vfyjxf.cloudlib.uitest.agent.expose;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * The expose namespace's value-change history: one entry per channel value that actually moved,
 * whatever session it belonged to, in the order the client observed the moves.
 *
 * <p><b>Why a ring, and why the sequence never rewinds.</b> A change is recorded by the client tick
 * pump and read by an HTTP handler thread, so the buffer is guarded rather than handed out live; a
 * reader asks for what is newer than the sequence it last saw ({@code after}), which makes polling a
 * cursor rather than a drain. The sequence never rewinds — an evicted change leaves a gap, so a
 * poller that fell behind notices instead of silently repeating history.
 *
 * <p><b>Why values are rendered on the way in.</b> A record keeps no reference to the sampled
 * object: it renders both sides to a bounded string immediately, so a 500-entry history cannot pin
 * live game objects and a value mutated in place cannot change what a past change claims it was.
 * {@link #render(Object)} is also what the sessions view renders through, so one value reads the
 * same in a history entry and in a snapshot — and it truncates where a log would otherwise carry a
 * whole inventory dump.
 */
public final class ExposeValueRing {

    /** How many changes are kept before the oldest is dropped. */
    static final int capacity = 500;

    /** The most changes one page returns, whatever {@code limit} asks for. */
    static final int maxPage = 500;

    /** The longest rendering of one value a record keeps. */
    static final int maxRenderedChars = 200;

    private final Deque<JsonObject> changes = new ArrayDeque<>();

    private final Object lock = new Object();

    private long nextSeq = 1L;

    private long latestSeq;

    /**
     * Appends one observed change and returns its sequence number.
     *
     * @param tick    the client tick the change was observed at, {@code -1} while no level is loaded
     * @param kindId  the rendered kind id of the subject the value belongs to
     * @param locator the rendered locator of that subject
     * @param channel the rendered channel id of the value
     * @param from    the value before the change, as it was last sampled
     * @param to      the value after the change
     */
    public long record(
        long tick,
        String kindId,
        String locator,
        String channel,
        @Nullable Object from,
        @Nullable Object to
    ) {
        JsonObject change = new JsonObject();
        long seq;
        synchronized (lock) {
            seq = nextSeq++;
            change.addProperty("seq", seq);
            change.addProperty("tick", tick);
            change.addProperty("kindId", kindId);
            change.addProperty("locator", locator);
            change.addProperty("channel", channel);
            change.add("from", jsonValue(from));
            change.add("to", jsonValue(to));
            changes.addLast(change);
            while (changes.size() > capacity) {
                changes.removeFirst();
            }
            latestSeq = seq;
        }
        return seq;
    }

    /**
     * The recorded changes above {@code afterSeq}, oldest first, at most {@code limit} of them, with
     * the high-water sequence number. Both explicit nulls are serialized, so a change from or to "no
     * value" is distinguishable from a member the ring never wrote.
     *
     * @param kindId  a rendered kind id to keep, or {@code null} to keep every kind; the match is on
     *     the rendered string, so a malformed filter simply matches nothing
     * @param afterSeq the last sequence the caller already saw; {@code 0} reads from the start
     * @param limit    how many changes to return, clamped to {@code [1, }{@value #maxPage}{@code ]}
     */
    public JsonObject page(@Nullable String kindId, long afterSeq, int limit) {
        int wanted = Math.clamp(limit, 1, maxPage);
        JsonArray events = new JsonArray();
        long latest;
        synchronized (lock) {
            for (JsonObject change : changes) {
                if (events.size() >= wanted) {
                    break;
                }
                if (change.get("seq").getAsLong() <= afterSeq) {
                    continue;
                }
                if (kindId != null && !kindId.equals(change.get("kindId").getAsString())) {
                    continue;
                }
                events.add(change);
            }
            latest = latestSeq;
        }
        JsonObject data = new JsonObject();
        data.add("events", events);
        data.addProperty("latestSeq", latest);
        return data;
    }

    /** The highest sequence number ever assigned; {@code 0} before anything was recorded. */
    public long latestSeq() {
        synchronized (lock) {
            return latestSeq;
        }
    }

    /** Drops every recorded change. Sequence numbers do not rewind. */
    public void clear() {
        synchronized (lock) {
            changes.clear();
        }
    }

    /**
     * How one value is rendered for the wire: {@code String.valueOf}, cut at
     * {@value #maxRenderedChars} characters, or {@code null} for a value that reads as none.
     *
     * <p>The truncation is silent — no marker is appended — so the rendering of a short value is
     * byte-for-byte what the caller asked for and a full one is a prefix of the value rather than a
     * different string with a decoration. A reader that needs the honest length of a rendering reads
     * it off the rendering itself.
     */
    static @Nullable String render(@Nullable Object value) {
        if (value == null) {
            return null;
        }
        String rendered = String.valueOf(value);
        return rendered.length() <= maxRenderedChars ? rendered : rendered.substring(0, maxRenderedChars);
    }

    /** A rendered value as an explicit JSON member: the string, or JSON null for "no value". */
    static JsonElement jsonValue(@Nullable Object value) {
        @Nullable
        String rendered = render(value);
        return rendered == null ? JsonNull.INSTANCE : new JsonPrimitive(rendered);
    }
}
