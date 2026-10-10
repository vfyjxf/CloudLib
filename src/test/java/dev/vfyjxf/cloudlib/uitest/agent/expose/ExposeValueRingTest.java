package dev.vfyjxf.cloudlib.uitest.agent.expose;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The value-change ring's own contract, exercised without a client: the sequence a poller cursors on,
 * the page bounds, what happens when the ring fills up, the kind filter, and the rendering every
 * recorded side goes through.
 *
 * <p>The ring holds no client state, so none of this needs a world or a runtime — which is the point
 * of keeping the ring separate from the tick pump that feeds it. The pump's half (when a change is
 * recorded at all) lives in {@link ExposeSessionWatcherTest}, which drives a real client runtime.
 */
class ExposeValueRingTest {

    @Test
    void aRecordedChangeCarriesItsSequenceTickAndIdentity() {
        ExposeValueRing ring = new ExposeValueRing();

        assertEquals(1L, ring.record(5L, "cloudlib-test:kind", "7", "cloudlib-test:progress", 1, 2));
        assertEquals(2L, ring.record(6L, "cloudlib-test:kind", "7", "cloudlib-test:progress", 2, 3));

        JsonObject page = ring.page(null, 0L, 64);
        JsonArray events = events(page);
        assertEquals(2, events.size());
        assertEquals(2L, page.get("latestSeq").getAsLong());
        assertEquals(2L, ring.latestSeq());

        JsonObject first = events.get(0).getAsJsonObject();
        assertEquals(1L, first.get("seq").getAsLong());
        assertEquals(5L, first.get("tick").getAsLong());
        assertEquals("cloudlib-test:kind", first.get("kindId").getAsString());
        assertEquals("7", first.get("locator").getAsString());
        assertEquals("cloudlib-test:progress", first.get("channel").getAsString());
        assertEquals("1", first.get("from").getAsString());
        assertEquals("2", first.get("to").getAsString());
        assertEquals(2L, events.get(1).getAsJsonObject().get("seq").getAsLong());
    }

    @Test
    void aPageReadsOnlyWhatIsNewerThanTheCursor() {
        ExposeValueRing ring = new ExposeValueRing();
        ring.record(1L, "a:kind", "7", "a:progress", 0, 1);
        ring.record(2L, "a:kind", "7", "a:progress", 1, 2);
        ring.record(3L, "a:kind", "7", "a:progress", 2, 3);

        assertEquals(seqs(2L, 3L), seqs(events(ring.page(null, 1L, 64))));
        assertEquals(seqs(3L), seqs(events(ring.page(null, 2L, 64))));
        assertEquals(0, events(ring.page(null, 3L, 64)).size(), "a poll from the high-water mark reads nothing");
    }

    @Test
    void aPageClampsItsLimitIntoTheRingsOwnBounds() {
        ExposeValueRing ring = new ExposeValueRing();
        ring.record(1L, "a:kind", "7", "a:progress", 0, 1);
        ring.record(2L, "a:kind", "7", "a:progress", 1, 2);
        ring.record(3L, "a:kind", "7", "a:progress", 2, 3);

        assertEquals(1, events(ring.page(null, 0L, 0)).size(), "a zero limit still returns one change");
        assertEquals(1, events(ring.page(null, 0L, -5)).size());
        assertEquals(3, events(ring.page(null, 0L, Integer.MAX_VALUE)).size());
    }

    @Test
    void theOldestChangeLeavesOnceTheRingIsFullWithoutRewindingTheSequence() {
        ExposeValueRing ring = new ExposeValueRing();
        for (int change = 0; change < ExposeValueRing.capacity + 1; change++) {
            ring.record(change, "a:kind", "7", "a:progress", change, change + 1);
        }

        JsonArray events = events(ring.page(null, 0L, ExposeValueRing.maxPage));
        assertEquals(ExposeValueRing.capacity, events.size());
        assertEquals(2L, events.get(0).getAsJsonObject().get("seq").getAsLong(), "the first change aged out");
        assertEquals(
            ExposeValueRing.capacity + 1L,
            ring.latestSeq(),
            "the sequence keeps counting where it was, so a poller can see the gap"
        );
    }

    @Test
    void aPageCanBeNarrowedToOneKind() {
        ExposeValueRing ring = new ExposeValueRing();
        ring.record(1L, "a:kind", "7", "a:progress", 0, 1);
        ring.record(2L, "b:kind", "8", "b:progress", 0, 1);
        ring.record(3L, "a:kind", "7", "a:progress", 1, 2);

        assertEquals(2, events(ring.page("a:kind", 0L, 64)).size());
        assertEquals(1, events(ring.page("b:kind", 0L, 64)).size());
        assertEquals(0, events(ring.page("missing:kind", 0L, 64)).size());
        assertEquals(3, events(ring.page(null, 0L, 64)).size(), "no filter keeps every kind");
    }

    @Test
    void clearDropsTheHistoryButNotTheCursorTheSequenceIsOn() {
        ExposeValueRing ring = new ExposeValueRing();
        ring.record(1L, "a:kind", "7", "a:progress", 0, 1);
        ring.clear();

        assertEquals(0, events(ring.page(null, 0L, 64)).size());
        assertEquals(1L, ring.latestSeq());
        assertEquals(2L, ring.record(1L, "a:kind", "7", "a:progress", 1, 2));
    }

    @Test
    void bothSidesOfAChangeAreRenderedAndATruncatedOneIsAPrefix() {
        ExposeValueRing ring = new ExposeValueRing();
        String longValue = "s".repeat(ExposeValueRing.maxRenderedChars * 2);
        ring.record(1L, "a:kind", "7", "a:name", null, longValue);
        ring.record(2L, "a:kind", "7", "a:name", 5, null);

        JsonObject grown = events(ring.page(null, 0L, 64)).get(0).getAsJsonObject();
        assertTrue(grown.get("from").isJsonNull(), "a value that read as none stays an explicit null");
        assertEquals(ExposeValueRing.maxRenderedChars, grown.get("to").getAsString().length());
        assertEquals(longValue.substring(0, ExposeValueRing.maxRenderedChars), grown.get("to").getAsString());

        JsonObject shrunk = events(ring.page(null, 1L, 64)).get(0).getAsJsonObject();
        assertEquals("5", shrunk.get("from").getAsString());
        assertTrue(shrunk.get("to").isJsonNull());
    }

    @Test
    void renderIsStringValueOfAndNothingElseUntilTheBound() {
        assertEquals("5", ExposeValueRing.render(5));
        assertEquals("cloudlib-test:progress", ExposeValueRing.render("cloudlib-test:progress"));
        assertNull(ExposeValueRing.render(null));
        assertEquals(
            "x".repeat(ExposeValueRing.maxRenderedChars),
            ExposeValueRing.render("x".repeat(ExposeValueRing.maxRenderedChars))
        );
    }

    private static JsonArray events(JsonObject page) {
        JsonArray events = page.getAsJsonArray("events");
        assertTrue(events != null, "the page always carries an events array: " + page);
        return events;
    }

    /** The sequence numbers of a page, in the order the page carries them. */
    private static List<Long> seqs(JsonArray events) {
        List<Long> seqs = new ArrayList<>(events.size());
        for (int index = 0; index < events.size(); index++) {
            seqs.add(events.get(index).getAsJsonObject().get("seq").getAsLong());
        }
        return seqs;
    }

    private static List<Long> seqs(Long... values) {
        return Arrays.asList(values);
    }
}
