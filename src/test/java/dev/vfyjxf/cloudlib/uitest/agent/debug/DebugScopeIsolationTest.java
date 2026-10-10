package dev.vfyjxf.cloudlib.uitest.agent.debug;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.vfyjxf.cloudlib.uitest.agent.AgentErrors;
import dev.vfyjxf.cloudlib.uitest.agent.AgentResult;
import dev.vfyjxf.cloudlib.uitest.agent.AgentScopes;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServices;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The scope half of the agent surface, exercised without a client: the shared registry's token check
 * and TTL accounting, its reap-listener contract, the event ring's per-scope filter, and the debug
 * service's scope-level answers. This is the logic the {@code cloudlib.agentDebugScopes} scenario
 * pins end to end over HTTP; here it is pinned directly, so the isolation and expiry contracts keep a
 * fast regression check independent of a live client and a JDWP listener.
 *
 * <p>What is deliberately absent: probes and trackers need a {@code VirtualMachine} and the
 * Minecraft client respectively, and the attach reference count needs a JDWP listener, so those live
 * only in the scenario. Everything reachable without them is here.
 *
 * <p>{@link DebugServiceImpl} now draws scopes from the process-wide {@link AgentServices#scopes()},
 * so the scope tests that go through the service share one registry. {@link #clearSharedScopes()}
 * empties it after every test, which is what keeps the exact-count assertions independent of the
 * order JUnit happens to pick.
 */
class DebugScopeIsolationTest {

    /** Leaves the shared registry empty, so a test never inherits another test's open scope. */
    @AfterEach
    void clearSharedScopes() {
        AgentScopes shared = AgentServices.scopes();
        for (AgentScopes.Scope scope : shared.list()) {
            shared.close(scope.id(), scope.token());
        }
    }

    // region AgentScopes

    @Test
    void openHandsOutDistinctIdsAndTokensAndDefaultNames() {
        AgentScopes scopes = new AgentScopes();
        AgentScopes.Scope first = scopes.open(null, null);
        AgentScopes.Scope second = scopes.open("named", null);

        assertEquals(1, first.id());
        assertEquals(2, second.id());
        assertEquals("scope-1", first.name());
        assertEquals("named", second.name());
        assertFalse(first.token().isBlank());
        assertFalse(first.token().equals(second.token()));
        assertEquals(AgentScopes.defaultTtlSeconds * 1000L, first.ttlMs());
    }

    @Test
    void ttlIsClampedIntoTheAllowedRange() {
        AgentScopes scopes = new AgentScopes();
        assertEquals(0L, scopes.open("never", 0).ttlMs());
        assertEquals(0L, scopes.open("negative", -5).ttlMs());
        assertEquals(5_000L, scopes.open("five", 5).ttlMs());
        assertEquals(AgentScopes.maxTtlSeconds * 1000L, scopes.open("huge", 99_999).ttlMs());
    }

    @Test
    void validateRequiresTheTokenAndAcceptsTheImplicitScopes() {
        AgentScopes scopes = new AgentScopes();
        AgentScopes.Scope scope = scopes.open("A", null);

        assertTrue(scopes.validate(null, null));
        assertTrue(scopes.validate(AgentScopes.defaultScope, "anything"));
        assertTrue(scopes.validate(scope.id(), scope.token()));
        assertFalse(scopes.validate(scope.id(), "wrong"));
        assertFalse(scopes.validate(scope.id(), null));
        assertFalse(scopes.validate(9_999, scope.token()));
    }

    @Test
    void validateRefreshesTheLastSeenStamp() throws InterruptedException {
        AgentScopes scopes = new AgentScopes();
        AgentScopes.Scope scope = scopes.open("A", null);
        long before = scope.lastSeenAtMs();
        Thread.sleep(3L);
        assertTrue(scopes.validate(scope.id(), scope.token()));
        long after = scopes.list().get(0).lastSeenAtMs();
        assertTrue(after > before, "validate must touch the scope: " + before + " -> " + after);
    }

    @Test
    void closeNeedsTheTokenAndNeverTouchesTheDefaultScope() {
        AgentScopes scopes = new AgentScopes();
        AgentScopes.Scope scope = scopes.open("A", null);

        assertNull(scopes.close(scope.id(), "wrong"));
        assertNull(scopes.close(AgentScopes.defaultScope, null));
        assertNotNull(scopes.close(scope.id(), scope.token()));
        assertNull(scopes.close(scope.id(), scope.token()));
    }

    @Test
    void expireAllReapsOnlyTheLapsedScopes() throws InterruptedException {
        AgentScopes scopes = new AgentScopes();
        AgentScopes.Scope shortLived = scopes.open("short", 1);
        AgentScopes.Scope eternal = scopes.open("eternal", 0);

        Thread.sleep(1_100L);

        var expired = scopes.expireAll();
        assertEquals(1, expired.size());
        assertEquals(shortLived.id(), expired.get(0).id());
        assertNull(scopes.list().stream().filter(s -> s.id() == shortLived.id()).findFirst().orElse(null));
        assertNotNull(scopes.list().stream().filter(s -> s.id() == eternal.id()).findFirst().orElse(null));
        assertTrue(scopes.expireAll().isEmpty());
    }

    // endregion

    // region AgentScopes reap listeners

    @Test
    void aReapListenerHearsBothTheCloseAndTheTtlHarvest() throws InterruptedException {
        AgentScopes scopes = new AgentScopes();
        List<Integer> reaped = new CopyOnWriteArrayList<>();
        scopes.addReapListener(reaped::add);

        AgentScopes.Scope closed = scopes.open("closed", null);
        scopes.close(closed.id(), closed.token());
        assertEquals(List.of(closed.id()), reaped);

        AgentScopes.Scope lapsed = scopes.open("lapsed", 1);
        Thread.sleep(1_100L);
        scopes.expireAll();
        assertEquals(List.of(closed.id(), lapsed.id()), reaped);
    }

    @Test
    void aThrowingReapListenerDoesNotStopTheOthersOrTheClose() {
        AgentScopes scopes = new AgentScopes();
        List<Integer> heard = new CopyOnWriteArrayList<>();
        scopes.addReapListener(scopeId -> {
            throw new IllegalStateException("this namespace is broken");
        });
        scopes.addReapListener(heard::add);

        AgentScopes.Scope scope = scopes.open("A", null);
        assertNotNull(scopes.close(scope.id(), scope.token()));
        assertEquals(List.of(scope.id()), heard, "the healthy listener must still hear the reap");
    }

    /**
     * The registry fires listeners with its own lock released, which is what lets a listener take
     * the locks of its namespace — and is the whole point of moving the debug cleanup out of the
     * closed path. Proven by holding a listener inside its callback and showing another thread can
     * still read the registry: were the callback made under the lock, that read would block.
     */
    @Test
    void aReapListenerRunsWithoutTheRegistryLockHeld() throws Exception {
        AgentScopes scopes = new AgentScopes();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        scopes.addReapListener(scopeId -> {
            entered.countDown();
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        AgentScopes.Scope scope = scopes.open("A", null);
        AtomicReference<Exception> closerFailure = new AtomicReference<>();
        Thread closer = new Thread(() -> {
            try {
                scopes.close(scope.id(), scope.token());
            } catch (Exception e) {
                closerFailure.set(e);
            }
        });
        closer.start();

        assertTrue(entered.await(10, TimeUnit.SECONDS), "the listener must be called at all");
        assertEquals(0, scopes.list().size(), "reading the registry must not wait on the listener");
        release.countDown();
        closer.join(10_000L);
        assertNull(closerFailure.get());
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
        assertEquals(AgentScopes.defaultTtlSeconds, data.get("ttlSeconds").getAsInt());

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
        assertEquals(AgentErrors.notFound, debug.closeScope(AgentScopes.defaultScope, null).errorCode());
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
