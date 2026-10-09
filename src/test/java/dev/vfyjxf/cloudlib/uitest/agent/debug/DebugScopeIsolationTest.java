package dev.vfyjxf.cloudlib.uitest.agent.debug;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.vfyjxf.cloudlib.uitest.agent.AgentErrors;
import dev.vfyjxf.cloudlib.uitest.agent.AgentResult;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The scope half of the debug surface, exercised without a client: the registry's token check and
 * TTL accounting, the event ring's per-scope filter, and the service's scope-level answers. This is
 * the logic the {@code cloudlib.agentDebugScopes} scenario pins end to end over HTTP; here it is
 * pinned directly, so the isolation and expiry contracts keep a fast regression check independent of
 * a live client and a JDWP listener.
 *
 * <p>What is deliberately absent: probes and trackers need a {@code VirtualMachine} and the
 * Minecraft client respectively, and the attach reference count needs a JDWP listener, so those live
 * only in the scenario. Everything reachable without them is here.
 */
class DebugScopeIsolationTest {

    // region DebugScopes

    @Test
    void openHandsOutDistinctIdsAndTokensAndDefaultNames() {
        DebugScopes scopes = new DebugScopes();
        DebugScopes.DebugScope first = scopes.open(null, null);
        DebugScopes.DebugScope second = scopes.open("named", null);

        assertEquals(1, first.id());
        assertEquals(2, second.id());
        assertEquals("scope-1", first.name());
        assertEquals("named", second.name());
        assertFalse(first.token().isBlank());
        assertFalse(first.token().equals(second.token()));
        assertEquals(DebugScopes.defaultTtlSeconds * 1000L, first.ttlMs());
    }

    @Test
    void ttlIsClampedIntoTheAllowedRange() {
        DebugScopes scopes = new DebugScopes();
        assertEquals(0L, scopes.open("never", 0).ttlMs());
        assertEquals(0L, scopes.open("negative", -5).ttlMs());
        assertEquals(5_000L, scopes.open("five", 5).ttlMs());
        assertEquals(DebugScopes.maxTtlSeconds * 1000L, scopes.open("huge", 99_999).ttlMs());
    }

    @Test
    void validateRequiresTheTokenAndAcceptsTheImplicitScopes() {
        DebugScopes scopes = new DebugScopes();
        DebugScopes.DebugScope scope = scopes.open("A", null);

        assertTrue(scopes.validate(null, null));
        assertTrue(scopes.validate(DebugScopes.defaultScope, "anything"));
        assertTrue(scopes.validate(scope.id(), scope.token()));
        assertFalse(scopes.validate(scope.id(), "wrong"));
        assertFalse(scopes.validate(scope.id(), null));
        assertFalse(scopes.validate(9_999, scope.token()));
    }

    @Test
    void validateRefreshesTheLastSeenStamp() throws InterruptedException {
        DebugScopes scopes = new DebugScopes();
        DebugScopes.DebugScope scope = scopes.open("A", null);
        long before = scope.lastSeenAtMs();
        Thread.sleep(3L);
        assertTrue(scopes.validate(scope.id(), scope.token()));
        long after = scopes.list().get(0).lastSeenAtMs();
        assertTrue(after > before, "validate must touch the scope: " + before + " -> " + after);
    }

    @Test
    void closeNeedsTheTokenAndNeverTouchesTheDefaultScope() {
        DebugScopes scopes = new DebugScopes();
        DebugScopes.DebugScope scope = scopes.open("A", null);

        assertNull(scopes.close(scope.id(), "wrong"));
        assertNull(scopes.close(DebugScopes.defaultScope, null));
        assertNotNull(scopes.close(scope.id(), scope.token()));
        assertNull(scopes.close(scope.id(), scope.token()));
    }

    @Test
    void expireAllReapsOnlyTheLapsedScopes() throws InterruptedException {
        DebugScopes scopes = new DebugScopes();
        DebugScopes.DebugScope shortLived = scopes.open("short", 1);
        DebugScopes.DebugScope eternal = scopes.open("eternal", 0);

        Thread.sleep(1_100L);

        var expired = scopes.expireAll();
        assertEquals(1, expired.size());
        assertEquals(shortLived.id(), expired.get(0).id());
        assertNull(scopes.list().stream().filter(s -> s.id() == shortLived.id()).findFirst().orElse(null));
        assertNotNull(scopes.list().stream().filter(s -> s.id() == eternal.id()).findFirst().orElse(null));
        assertTrue(scopes.expireAll().isEmpty());
    }

    // endregion

    // region DebugEventLog scope filter

    @Test
    void theEventRingOnlyPagesAndReadsTheCallersScope() {
        DebugEventLog log = new DebugEventLog();
        JsonObject mine = new JsonObject();
        mine.addProperty("name", "mine");
        long mySeq = log.record(DebugEventLog.kindTrack, 1, mine);
        long otherSeq = log.record(DebugEventLog.kindBreakpoint, 2, new JsonObject());

        JsonArray minePage = log.page(0L, 64, 1).getAsJsonArray("events");
        assertEquals(1, minePage.size());
        assertEquals(1, minePage.get(0).getAsJsonObject().get("scope").getAsInt());
        assertEquals(mySeq, minePage.get(0).getAsJsonObject().get("seq").getAsLong());

        JsonArray otherPage = log.page(0L, 64, 2).getAsJsonArray("events");
        assertEquals(1, otherPage.size());
        assertEquals(otherSeq, otherPage.get(0).getAsJsonObject().get("seq").getAsLong());

        assertEquals(0, log.page(0L, 64, 3).getAsJsonArray("events").size());

        assertNotNull(log.event(mySeq, 1));
        assertNull(log.event(mySeq, 2));
        assertNull(log.event(otherSeq, 1));
        assertNotNull(log.event(otherSeq, 2));
    }

    // endregion

    // region DebugServiceImpl scope-level answers

    @Test
    void openScopeReturnsTheHandleAndTheOnlyCopyOfTheToken() {
        DebugServiceImpl debug = new DebugServiceImpl();
        AgentResult opened = debug.openScope(null, null);
        assertTrue(opened.ok());
        JsonObject data = Objects.requireNonNull(opened.data());
        int scope = data.get("scope").getAsInt();
        assertTrue(scope > 0);
        assertEquals("scope-" + scope, data.get("name").getAsString());
        assertFalse(data.get("token").getAsString().isBlank());
        assertEquals(DebugScopes.defaultTtlSeconds, data.get("ttlSeconds").getAsInt());

        JsonArray listed = Objects.requireNonNull(debug.scopes().data()).getAsJsonArray("scopes");
        assertEquals(1, listed.size());
        JsonObject entry = listed.get(0).getAsJsonObject();
        assertEquals(scope, entry.get("scope").getAsInt());
        assertFalse(entry.has("token"));
        assertFalse(entry.get("attachHeld").getAsBoolean());
    }

    @Test
    void aWrongTokenOrUnknownScopeReadsAsNotFound() {
        DebugServiceImpl debug = new DebugServiceImpl();
        AgentResult opened = debug.openScope("A", null);
        JsonObject openedData = Objects.requireNonNull(opened.data());
        int scope = openedData.get("scope").getAsInt();
        String token = openedData.get("token").getAsString();

        assertEquals(AgentErrors.notFound, debug.status(scope, "wrong").errorCode());
        assertEquals(AgentErrors.notFound, debug.status(9_999, token).errorCode());
        assertEquals(AgentErrors.notFound, debug.events(0L, 64, scope, "wrong").errorCode());
        assertEquals(AgentErrors.notFound, debug.tracks(scope, "wrong").errorCode());
        assertEquals(AgentErrors.notFound, debug.removeTrack(scope, "wrong", "n").errorCode());
        assertEquals(AgentErrors.notFound, debug.detach(scope, "wrong").errorCode());
    }

    @Test
    void unscopedCallsActInTheDefaultScope() {
        DebugServiceImpl debug = new DebugServiceImpl();
        AgentResult status = debug.status(null, null);
        assertTrue(status.ok());
        assertFalse(Objects.requireNonNull(status.data()).get("attached").getAsBoolean());
        assertTrue(debug.events(0L, 64, null, null).ok());
        assertTrue(debug.tracks(null, null).ok());
    }

    @Test
    void closeScopeReportsTheSummaryAndRemovesTheScope() {
        DebugServiceImpl debug = new DebugServiceImpl();
        AgentResult opened = debug.openScope("A", null);
        JsonObject openedData = Objects.requireNonNull(opened.data());
        int scope = openedData.get("scope").getAsInt();
        String token = openedData.get("token").getAsString();

        assertEquals(AgentErrors.notFound, debug.closeScope(scope, "wrong").errorCode());

        AgentResult closed = debug.closeScope(scope, token);
        assertTrue(closed.ok());
        JsonObject data = Objects.requireNonNull(closed.data());
        assertEquals(scope, data.get("scope").getAsInt());
        assertTrue(data.get("closed").getAsBoolean());
        assertEquals(0, data.get("probesRemoved").getAsInt());
        assertEquals(0, data.get("trackersRemoved").getAsInt());
        assertFalse(data.get("attachReleased").getAsBoolean());

        assertEquals(0, Objects.requireNonNull(debug.scopes().data()).getAsJsonArray("scopes").size());
        assertEquals(AgentErrors.notFound, debug.status(scope, token).errorCode());
    }

    @Test
    void theDefaultScopeCannotBeClosed() {
        DebugServiceImpl debug = new DebugServiceImpl();
        assertEquals(AgentErrors.notFound, debug.closeScope(DebugScopes.defaultScope, null).errorCode());
    }

    @Test
    void attachWithoutAListenerNamesTheLaunchFlag() {
        DebugServiceImpl debug = new DebugServiceImpl();
        AgentResult attached = debug.attach(null, null);
        assertFalse(attached.ok());
        assertEquals(AgentErrors.internal, attached.errorCode());
        assertTrue(Objects.requireNonNull(attached.errorMessage()).contains(DebugServiceImpl.jdwpPortProperty));
    }

    // endregion
}
