package dev.vfyjxf.cloudlib.uitest.agent.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vfyjxf.cloudlib.api.network.payload.PayloadTaps;
import dev.vfyjxf.cloudlib.uitest.agent.AgentErrors;
import dev.vfyjxf.cloudlib.uitest.agent.AgentResult;
import dev.vfyjxf.cloudlib.uitest.agent.AgentScopes;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@code /net} namespace's logic, exercised without a client or a world: pattern matching, the
 * ring's capacity and cursor behaviour, the per-scope filter and the {@code NOT_FOUND} it produces,
 * the reap listener that clears a scope's taps, and the rendering rules a body obeys.
 *
 * <p>The payload seam is driven directly here — {@link NetProbe} is itself a
 * {@link PayloadTaps.PayloadTap}, so a test calls {@link NetProbe#onPayload} exactly the way the
 * installed seam would from a network thread — which is the same path the {@code cloudlib.agentNet}
 * scenario pins end to end over HTTP against real CloudLib traffic. What is deliberately absent: the
 * client tick watcher, a NeoForge subscriber that only exists in a loaded client, and the route
 * provider, which registers into the static route table of
 * {@link dev.vfyjxf.cloudlib.uitest.agent.AgentHttpServer}.
 *
 * <p>Each test opens its own scope in a private registry and closes it again, so no test inherits
 * another's taps regardless of the order JUnit picks.
 */
class NetProbeTest {

    /** A container-shaped payload with a primitive, a list and a byte array to render. */
    private record SamplePayload(String name, int count, List<String> tags, byte[] blob) {}

    private static CustomPacketPayload.Type<CustomPacketPayload> type(String id) {
        return new CustomPacketPayload.Type<>(ResourceLocation.parse(id));
    }

    /** Delivers one payload to {@code probe} the way the installed seam would. */
    private static void deliver(NetProbe probe, PayloadTaps.Direction direction, String typeId, Object payload) {
        probe.onPayload(direction, type(typeId), payload);
    }

    // region pattern matching

    @Test
    void anExactPatternNamesOneTypeAndAPrefixNamesTheNamespace() {
        assertTrue(NetTaps.matches("cloudlib:container_contents", "cloudlib:container_contents"));
        assertFalse(NetTaps.matches("cloudlib:container_contents", "cloudlib:container_query"));
        assertFalse(NetTaps.matches("cloudlib:container", "cloudlib:container_contents"));

        assertTrue(NetTaps.matches("cloudlib:*", "cloudlib:container_contents"));
        assertFalse(NetTaps.matches("cloudlib:*", "minecraft:container_contents"));

        assertTrue(NetTaps.matches("*", "minecraft:anything"));
        assertTrue(NetTaps.matches("cloudlib:container_*", "cloudlib:container_query"));
        assertFalse(NetTaps.matches("cloudlib:container_*", "cloudlib:expose_offer"));
    }

    @Test
    void aTapMatchesWhenAnyOfItsPatternsDoes() {
        NetTaps.Tap tap = new NetTaps.Tap(1, 0, List.of("cloudlib:container_query", "minecraft:*"), false);

        assertTrue(tap.matches("cloudlib:container_query"));
        assertTrue(tap.matches("minecraft:chat"));
        assertFalse(tap.matches("cloudlib:container_contents"));
    }

    @Test
    void aTapRecordsOneEventPerMatchingPayloadAndNothingForTheRest() {
        AgentScopes scopes = new AgentScopes();
        NetProbe probe = new NetProbe(scopes);
        try (OpenScope scope = new OpenScope(scopes, "wire")) {
            AgentResult opened = probe.openTap(scope.id, scope.token, List.of("cloudlib:*"), true);
            assertTrue(opened.ok());
            assertEquals(1, Objects.requireNonNull(opened.data()).get("id").getAsInt());

            deliver(probe, PayloadTaps.Direction.clientbound, "cloudlib:container_contents", "body");
            deliver(probe, PayloadTaps.Direction.clientbound, "minecraft:chat", "ignored");

            JsonArray events = events(probe.packets(0L, 64, null, null, scope.id, scope.token));
            assertEquals(1, events.size());
            assertEquals("cloudlib:container_contents", text(event(events, 0), "type"));
            assertEquals(scope.id, intValue(event(events, 0), "scope"));
        }
    }

    @Test
    void twoScopesTappingTheSameTypeEachGetTheirOwnEvent() {
        AgentScopes scopes = new AgentScopes();
        NetProbe probe = new NetProbe(scopes);
        try (OpenScope a = new OpenScope(scopes, "A"); OpenScope b = new OpenScope(scopes, "B")) {
            probe.openTap(a.id, a.token, List.of("cloudlib:*"), false);
            probe.openTap(b.id, b.token, List.of("cloudlib:*"), false);

            deliver(probe, PayloadTaps.Direction.clientbound, "cloudlib:container_contents", "shared");

            JsonArray aEvents = events(probe.packets(0L, 64, null, null, a.id, a.token));
            JsonArray bEvents = events(probe.packets(0L, 64, null, null, b.id, b.token));
            JsonArray defaultEvents = events(probe.packets(0L, 64, null, null, null, null));

            assertEquals(1, aEvents.size(), "the first scope gets its own event");
            assertEquals(1, bEvents.size(), "so does the second, stacked on the same payload");
            assertEquals(a.id, intValue(event(aEvents, 0), "scope"));
            assertEquals(b.id, intValue(event(bEvents, 0), "scope"));
            assertEquals(0, defaultEvents.size(), "the unscoped poll sees the default scope only");
        }
    }

    // endregion

    // region the ring

    @Test
    void theRingKeepsTheLatestFiveHundredAndGapsAnEvictedSequence() {
        NetEventLog log = new NetEventLog();
        for (int i = 0; i < 600; i++) {
            log.record(PayloadTaps.Direction.clientbound, "cloudlib:test", 0, null);
        }
        assertEquals(600L, log.latestSeq());

        JsonArray kept = pageFrom(log, 0L, NetEventLog.maxPage);
        assertEquals(NetEventLog.capacity, kept.size());
        assertEquals(101L, longValue(event(kept, 0), "seq"), "the first hundred must have been evicted");

        JsonArray fromCursor = pageFrom(log, 100L, NetEventLog.maxPage);
        assertEquals(500, fromCursor.size());
        assertEquals(101L, longValue(event(fromCursor, 0), "seq"));
        assertEquals(0, pageFrom(log, 600L, NetEventLog.maxPage).size(), "a cursor at the mark is empty");
    }

    @Test
    void aPageHonoursItsLimitAndTheFiltersItIsGiven() {
        NetEventLog log = new NetEventLog();
        log.record(PayloadTaps.Direction.serverbound, "cloudlib:container_query", 0, null);
        log.record(PayloadTaps.Direction.clientbound, "cloudlib:container_contents", 0, null);
        log.record(PayloadTaps.Direction.clientbound, "minecraft:chat", 0, null);

        assertEquals(3, log.page(0L, 64, 0, null, null).getAsJsonArray("events").size());
        assertEquals(1, log.page(0L, 1, 0, null, null).getAsJsonArray("events").size());
        assertEquals(1, log.page(0L, 64, 0, null, PayloadTaps.Direction.serverbound).getAsJsonArray("events").size());
        assertEquals(2, log.page(0L, 64, 0, "cloudlib:", null).getAsJsonArray("events").size());
        assertEquals(2, log.page(0L, 64, 0, "cloudlib:container_", null).getAsJsonArray("events").size());
        assertEquals(1, log.page(0L, 64, 0, "cloudlib:container_q", null).getAsJsonArray("events").size());
        assertEquals(0, log.page(0L, 64, 0, "nimbus:", null).getAsJsonArray("events").size());
    }

    @Test
    void thePageSizeIsClampedRatherThanTrusted() {
        NetEventLog log = new NetEventLog();
        log.record(PayloadTaps.Direction.clientbound, "cloudlib:test", 0, null);

        assertEquals(1, log.page(0L, 0, 0, null, null).getAsJsonArray("events").size());
        assertEquals(1, log.page(0L, -5, 0, null, null).getAsJsonArray("events").size());
        assertEquals(1, log.page(0L, 99_999, 0, null, null).getAsJsonArray("events").size());
    }

    @Test
    void theStatsCountWhatTheScopesTapsSaw() {
        AgentScopes scopes = new AgentScopes();
        NetProbe probe = new NetProbe(scopes);
        try (OpenScope scope = new OpenScope(scopes, "stats")) {
            probe.openTap(scope.id, scope.token, List.of("cloudlib:*"), false);
            deliver(probe, PayloadTaps.Direction.clientbound, "cloudlib:container_contents", "a");
            deliver(probe, PayloadTaps.Direction.serverbound, "cloudlib:container_query", "b");
            deliver(probe, PayloadTaps.Direction.clientbound, "cloudlib:container_contents", "c");

            JsonObject counts = Objects.requireNonNull(probe.stats(scope.id, scope.token).data())
                    .getAsJsonObject("counts");
            assertEquals(2, counts.get("cloudlib:container_contents").getAsInt());
            assertEquals(1, counts.get("cloudlib:container_query").getAsInt());
            assertFalse(counts.has("minecraft:chat"));
        }
    }

    // endregion

    // region scope isolation

    @Test
    void aForeignScopeOrAStaleTokenReadsAsNotFound() {
        AgentScopes scopes = new AgentScopes();
        NetProbe probe = new NetProbe(scopes);
        try (OpenScope a = new OpenScope(scopes, "A"); OpenScope b = new OpenScope(scopes, "B")) {
            AgentResult opened = probe.openTap(a.id, a.token, List.of("cloudlib:*"), false);
            int tapId = Objects.requireNonNull(opened.data()).get("id").getAsInt();

            assertEquals(AgentErrors.notFound, probe.taps(b.id, "wrong-token").errorCode());
            assertEquals(AgentErrors.notFound, probe.packets(0L, 64, null, null, b.id, "wrong-token").errorCode());
            assertEquals(AgentErrors.notFound, probe.stats(9_999, a.token).errorCode());
            assertEquals(AgentErrors.notFound, probe.removeTap(a.id, "wrong-token", tapId).errorCode());
            assertEquals(
                AgentErrors.notFound,
                probe.removeTap(b.id, b.token, tapId).errorCode(),
                "another scope's tap must read as absent"
            );

            assertEquals(1, probe.tapRegistry().list(a.id).size(), "the foreign removal must not have deleted it");
        }
    }

    @Test
    void theListingShowsThePatternsAndTheFlagButNeverTheOwner() {
        AgentScopes scopes = new AgentScopes();
        NetProbe probe = new NetProbe(scopes);
        try (OpenScope scope = new OpenScope(scopes, "list")) {
            probe.openTap(scope.id, scope.token, List.of("cloudlib:container_query"), true);

            JsonArray taps = Objects.requireNonNull(probe.taps(scope.id, scope.token).data()).getAsJsonArray("taps");
            assertEquals(1, taps.size());
            JsonObject only = event(taps, 0);
            assertEquals("cloudlib:container_query", only.getAsJsonArray("types").get(0).getAsString());
            assertTrue(only.get("decode").getAsBoolean());
            assertFalse(only.has("scope"));
        }
    }

    @Test
    void closingAScopeRemovesItsTapsAndStopsTheFeed() {
        AgentScopes scopes = new AgentScopes();
        NetProbe probe = new NetProbe(scopes);
        OpenScope scope = new OpenScope(scopes, "reap");
        probe.openTap(scope.id, scope.token, List.of("cloudlib:*"), true);
        deliver(probe, PayloadTaps.Direction.clientbound, "cloudlib:container_contents", "before");
        assertEquals(1, events(probe.packets(0L, 64, null, null, scope.id, scope.token)).size());
        assertFalse(probe.tapRegistry().isEmpty());

        scopes.close(scope.id, scope.token);

        assertEquals(
            AgentErrors.notFound,
            probe.taps(scope.id, scope.token).errorCode(),
            "the reaped scope answers like an unknown one"
        );
        assertTrue(probe.tapRegistry().isEmpty(), "the reap listener must have deleted the scope's tap");

        long sequence = probe.eventRing().latestSeq();
        deliver(probe, PayloadTaps.Direction.clientbound, "cloudlib:container_contents", "after");
        assertEquals(sequence, probe.eventRing().latestSeq(), "with no tap left, the feed records nothing");
    }

    @Test
    void aTtlLapseClearsTheScopeWithoutAnExplicitCall() throws InterruptedException {
        AgentScopes scopes = new AgentScopes();
        NetProbe probe = new NetProbe(scopes);
        AgentScopes.Scope lapsed = scopes.open("lapsed", 1);
        probe.openTap(lapsed.id(), lapsed.token(), List.of("cloudlib:*"), false);
        assertFalse(probe.tapRegistry().isEmpty());

        Thread.sleep(1_100L);
        scopes.expireAll();

        assertTrue(probe.tapRegistry().isEmpty(), "the harvest must drop a lapsed scope's taps");
        assertFalse(probe.eventRing().counts(lapsed.id()).has("cloudlib:container_contents"));
    }

    // endregion

    // region bodies

    @Test
    void aDecodedEventCarriesThePayloadAsJsonAndAByteArrayAsItsLength() {
        AgentScopes scopes = new AgentScopes();
        NetProbe probe = new NetProbe(scopes);
        try (OpenScope scope = new OpenScope(scopes, "decode")) {
            probe.openTap(scope.id, scope.token, List.of("cloudlib:*"), true);
            deliver(
                probe,
                PayloadTaps.Direction.clientbound,
                "cloudlib:container_contents",
                new SamplePayload("blob", 3, List.of("a", "b"), new byte[]{1, 2, 3, 4})
            );

            JsonObject event = event(events(probe.packets(0L, 64, null, null, scope.id, scope.token)), 0);
            assertTrue(event.has("body"));
            JsonElement body = event.get("body");
            assertTrue(body.isJsonPrimitive(), "the body is the rendered text, not a live object");

            JsonObject decoded = JsonParser.parseString(body.getAsString()).getAsJsonObject();
            assertEquals("blob", decoded.get("name").getAsString());
            assertEquals(3, decoded.get("count").getAsInt());
            assertEquals(2, decoded.getAsJsonArray("tags").size());
            assertEquals(4, decoded.getAsJsonObject("blob").get("bytes").getAsInt());
        }
    }

    @Test
    void aTapThatAskedForNoDecodeLeavesTheEventWithoutABody() {
        AgentScopes scopes = new AgentScopes();
        NetProbe probe = new NetProbe(scopes);
        try (OpenScope scope = new OpenScope(scopes, "shallow")) {
            probe.openTap(scope.id, scope.token, List.of("cloudlib:*"), false);
            deliver(probe, PayloadTaps.Direction.serverbound, "cloudlib:container_query", new Object());

            JsonObject event = event(events(probe.packets(0L, 64, null, null, scope.id, scope.token)), 0);
            assertFalse(event.has("body"), "no decode means no body member at all");
            assertEquals("serverbound", text(event, "direction"));
        }
    }

    @Test
    void anOversizedBodyIsCutAtTheBudget() {
        StringBuilder huge = new StringBuilder();
        for (int i = 0; i < 500; i++) {
            huge.append("this payload field is a long string that keeps going and going and going. ");
        }

        JsonElement rendered = NetPayloadRenderer.render(new SamplePayload(huge.toString(), 1, List.of(), new byte[0]));

        assertTrue(rendered.isJsonPrimitive());
        String text = rendered.getAsString();
        assertEquals(NetPayloadRenderer.maxBodyChars, text.length());
        assertTrue(text.startsWith("{\"name\":\""), "the cut body is still the start of the rendering");
    }

    @Test
    void aSelfReferencingPayloadDoesNotRunAway() {
        JsonElement rendered = NetPayloadRenderer.render(new SelfReferencing());
        assertTrue(rendered.isJsonPrimitive(), "a payload that points at itself must still render");
        assertTrue(rendered.getAsString().length() <= NetPayloadRenderer.maxBodyChars);
    }

    @Test
    void aMutualCycleIsCutByTheBudget() {
        Mutual first = new Mutual("first");
        Mutual second = new Mutual("second");
        first.peer = second;
        second.peer = first;

        JsonElement rendered = NetPayloadRenderer.render(first);
        assertTrue(rendered.isJsonPrimitive(), "the budget is what ends a walk that would not end");
        assertEquals(NetPayloadRenderer.maxBodyChars, rendered.getAsString().length());
    }

    /**
     * The JDK's closed packages are the one thing Gson cannot walk: an {@code Optional} inside a
     * payload must render as its contents rather than take the whole body down, and a closed type
     * with no useful shape renders as a named summary.
     */
    @Test
    void aJdkValueGsonCannotReflectRendersAsItsContentsOrASummary() {
        JsonElement rendered = NetPayloadRenderer
                .render(new JdkPayload(Optional.of("present"), Optional.empty(), Duration.ofSeconds(5)));

        assertTrue(rendered.isJsonPrimitive(), "the closed JDK types must not fail the render");
        String text = rendered.getAsString();
        assertTrue(text.contains("\"present\""), "an Optional renders as what it holds: " + text);
        assertTrue(text.contains("\"empty\":null"), "an empty Optional renders as null: " + text);
        assertTrue(text.contains("java.time.Duration"), "a closed type renders as a summary: " + text);
        assertTrue(text.contains("PT5S"), "the summary carries the value's own text: " + text);
    }

    /**
     * The subclass declares no field of its own while inheriting a closed one, which is the case a
     * declared-fields-only probe would miss — and the case a payload hits through, for instance, a
     * reference type.
     */
    @Test
    void aSubclassInheritingAClosedFieldIsSummarisedToo() {
        JsonElement rendered = NetPayloadRenderer.render(new ClosedSubclass());

        assertTrue(rendered.isJsonPrimitive(), "an inherited closed field must not fail the render");
        String text = rendered.getAsString();
        assertTrue(text.startsWith("{\"type\":\""), "a closed type renders as a summary: " + text);
        assertTrue(text.contains("ClosedSubclass"), "the summary names the runtime class: " + text);
    }

    @Test
    void anAbsentPayloadAnswersWithAnExplicitNull() {
        assertTrue(NetPayloadRenderer.render(null).isJsonNull());
    }

    @Test
    void aSmallBodyIsRenderedWhole() {
        JsonElement rendered = NetPayloadRenderer.render(new SamplePayload("tiny", 7, List.of("x"), new byte[]{9}));
        String text = rendered.getAsString();
        assertTrue(text.contains("\"tiny\""));
        assertTrue(text.contains("\"bytes\":1"));
        assertTrue(text.length() < NetPayloadRenderer.maxBodyChars);
    }

    @Test
    void aRecordedNullBodyStaysAnExplicitNull() {
        NetEventLog log = new NetEventLog();
        log.record(PayloadTaps.Direction.clientbound, "cloudlib:test", 0, JsonNull.INSTANCE);

        JsonObject stored = event(pageFrom(log, 0L, 64), 0);
        assertTrue(stored.has("body"));
        assertTrue(stored.get("body").isJsonNull());
    }

    // endregion

    // region helpers

    private static JsonArray events(AgentResult result) {
        assertTrue(result.ok(), () -> "the call failed: " + result.errorCode() + " " + result.errorMessage());
        return Objects.requireNonNull(result.data()).getAsJsonArray("events");
    }

    private static JsonArray pageFrom(NetEventLog log, long after, int limit) {
        return log.page(after, limit, 0, null, null).getAsJsonArray("events");
    }

    private static JsonObject event(JsonArray events, int index) {
        return events.get(index).getAsJsonObject();
    }

    private static long longValue(JsonObject object, String member) {
        return object.get(member).getAsLong();
    }

    private static int intValue(JsonObject object, String member) {
        return object.get(member).getAsInt();
    }

    private static @Nullable String text(JsonObject object, String member) {
        JsonElement value = object.get(member);
        return value == null || value.isJsonNull() ? null : value.getAsString();
    }

    /** A payload whose one field points back at the payload, so a reflective walk would never end. */
    private static final class SelfReferencing {

        private final String name = "loop";

        @SuppressWarnings("unused")
        private final SelfReferencing self = this;
    }

    /** One half of a two-object cycle, which Gson has no self-reference guard for. */
    private static final class Mutual {

        private final String name;

        @SuppressWarnings("unused")
        private @Nullable Mutual peer;

        Mutual(String name) {
            this.name = name;
        }
    }

    /** A payload carrying the JDK values whose packages are closed to reflection. */
    private record JdkPayload(Optional<String> present, Optional<String> empty, Duration span) {}

    /**
     * A subclass that declares nothing while inheriting a field the JDK keeps closed —
     * {@code AtomicReference#value} — so only a hierarchy-wide probe sees it.
     */
    private static final class ClosedSubclass extends AtomicReference<String> {

        @SuppressWarnings("unused")
        private final String own = "own";
    }

    /** An open scope that closes itself, so a test's taps never outlive the test. */
    private static final class OpenScope implements AutoCloseable {

        private final AgentScopes scopes;

        private final int id;

        private final String token;

        OpenScope(AgentScopes scopes, String name) {
            this.scopes = scopes;
            AgentScopes.Scope opened = scopes.open(name, null);
            this.id = opened.id();
            this.token = opened.token();
        }

        @Override
        public void close() {
            scopes.close(id, token);
        }
    }

    // endregion
}
