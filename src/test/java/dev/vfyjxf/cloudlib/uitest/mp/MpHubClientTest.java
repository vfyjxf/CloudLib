package dev.vfyjxf.cloudlib.uitest.mp;

import dev.vfyjxf.cloudlib.uitest.mp.MpHubClient.Config;
import dev.vfyjxf.cloudlib.uitest.mp.MpMessages.Msg;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The mirror is the barrier mechanism: a step never blocks on the socket, it polls what this client
 * has already been told. So the tests are about what ends up in the mirror, and about which
 * messages a process deliberately keeps out of it.
 */
class MpHubClientTest {

    private static final String host = "127.0.0.1";

    private static final Duration connectBudget = Duration.ofSeconds(5);

    private static final Duration fiveSeconds = Duration.ofSeconds(5);

    private static final int gamePort = 25566;

    private final List<String> log = new CopyOnWriteArrayList<>();

    private final List<Hub> hubs = new CopyOnWriteArrayList<>();

    @AfterEach
    void closeHubs() {
        hubs.forEach(Hub::close);
    }

    @Test
    void mirrorsTheRunsContentAndStampsItsOwnSegmentLocally() throws Exception {
        Hub hub = start("group:sync", List.of("A", "B"));
        try (MpHubClient clientA = MpHubClient.spawn(host, hub.port(), "A", connectBudget)) {
            assertTrue(clientA.awaitConfig(fiveSeconds));
            Config config = configOf(clientA);
            assertEquals("group:sync", config.selection());
            assertEquals(List.of("A", "B"), config.clientRoles());
            assertEquals(gamePort, config.gamePort());

            clientA.sendSegmentDone("mp_sync_smoke", 1, "A", MpMessages.done);

            assertEquals(MpMessages.done, clientA.segmentStatus("mp_sync_smoke", 1, "A"));
            assertTrue(clientA.isSegmentDone("mp_sync_smoke", 1, "A"));
            assertNull(clientA.segmentStatus("mp_sync_smoke", 1, "B"));
        }
    }

    @Test
    void getsAnotherProcessesSegmentAndItsRunDoneThroughTheHub() throws Exception {
        Hub hub = start("all", List.of("A", "B"));
        try (MpHubClient clientA = MpHubClient.spawn(host, hub.port(), "A", connectBudget);
                TestChannel server = new TestChannel(hub.port(), MpMessages.serverRole);
                TestChannel clientB = new TestChannel(hub.port(), "B")) {
            assertTrue(clientA.awaitConfig(fiveSeconds));

            server.send(Msg.segmentDone("mp_sync_smoke", 0, MpMessages.serverRole, MpMessages.done));
            assertTrue(
                awaitTrue(() -> clientA.isSegmentDone("mp_sync_smoke", 0, MpMessages.serverRole), fiveSeconds),
                "a barrier on the server's segment polls this mirror"
            );
            assertFalse(clientA.isRoleFinished("B"));

            clientB.send(Msg.runDone("B"));
            assertTrue(awaitTrue(() -> clientA.isRoleFinished("B"), fiveSeconds));
        }
    }

    @Test
    void beginsOnlyOnceTheServerIsReadyAndEveryClientIsInTheWorld() throws Exception {
        Hub hub = start("all", List.of("A", "B"));
        try (MpHubClient clientA = MpHubClient.spawn(host, hub.port(), "A", connectBudget);
                TestChannel server = new TestChannel(hub.port(), MpMessages.serverRole);
                TestChannel clientB = new TestChannel(hub.port(), "B")) {
            assertTrue(clientA.awaitConfig(fiveSeconds));

            clientA.sendJoined();
            assertFalse(clientA.isBegun(), "one client is not all of them");

            clientB.send(Msg.joined("B"));
            assertFalse(clientA.isBegun(), "the server is not ready yet");

            server.send(Msg.serverReady(gamePort));
            assertTrue(awaitTrue(clientA::isBegun, fiveSeconds));
        }
    }

    @Test
    void queuesProbeRequestsOnlyInTheServerAndKeepsOnlyItsOwnAnswers() throws Exception {
        Hub hub = start("all", List.of("A", "B"));
        try (MpHubClient server = MpHubClient.spawn(host, hub.port(), MpMessages.serverRole, connectBudget);
                MpHubClient clientA = MpHubClient.spawn(host, hub.port(), "A", connectBudget);
                MpHubClient clientB = MpHubClient.spawn(host, hub.port(), "B", connectBudget)) {
            assertTrue(server.awaitConfig(fiveSeconds));
            assertTrue(clientA.awaitConfig(fiveSeconds));
            assertTrue(clientB.awaitConfig(fiveSeconds));

            String probeId = clientA.sendProbeRequest(MpMessages.serverRole, "mp_sync_smoke", 0);
            assertEquals("A#1", probeId, "the id is prefixed with the asking role, so answers can be told apart");

            Msg request = pollRequest(server, fiveSeconds);
            assertNotNull(request, "the server is the only role that services probes");
            assertEquals(probeId, request.probeId());
            assertEquals("mp_sync_smoke", request.scenario());
            assertEquals(0, request.index());
            assertNull(clientB.pollProbeRequest(), "a client that queued requests would accumulate them forever");

            server.sendProbeResponse(probeId, "{\"count\":3}", null);

            Msg answer = awaitProbeResponse(clientA, probeId, fiveSeconds);
            assertNotNull(answer);
            assertEquals("{\"count\":3}", answer.valueJson());
            assertNull(clientB.probeResponse(probeId), "another client must not read this answer");
        }
    }

    @Test
    void aDiedRoleIsDeadAndTheHubGoingAwayIsLost() throws Exception {
        Hub hub = start("all", List.of("A", "B"));
        try (MpHubClient clientA = MpHubClient.spawn(host, hub.port(), "A", connectBudget)) {
            assertTrue(clientA.awaitConfig(fiveSeconds));
            TestChannel clientB = new TestChannel(hub.port(), "B");
            clientB.close();

            assertTrue(awaitTrue(() -> clientA.isRoleDead("B"), fiveSeconds), "a dropped connection is a dead role");
            assertTrue(clientA.isRoleFinished("B"), "dead is finished: nothing more will come from it");
            assertFalse(clientA.isLost(), "one role dying does not end the channel");

            hub.close();
            assertTrue(
                awaitTrue(clientA::isLost, fiveSeconds),
                "children stop through their own finish path when the orchestrator's hub disappears"
            );
        }
    }

    @Test
    void aHubThatIsNotThereReadsAsLostRatherThanHanging() throws Exception {
        int nobodyIsListening = ChildBuilds.pickFreePort();

        try (MpHubClient clientA = MpHubClient.spawn(host, nobodyIsListening, "A", Duration.ofSeconds(2))) {
            assertTrue(awaitTrue(clientA::isLost, fiveSeconds));
            assertFalse(clientA.hasConfig());
            assertFalse(clientA.awaitConfig(Duration.ofMillis(100)));
        }
    }

    private Hub start(String selection, List<String> clients) throws IOException {
        Hub hub = new Hub(selection, clients, gamePort, log::add);
        hubs.add(hub);
        return hub;
    }

    private static Config configOf(MpHubClient client) {
        @Nullable
        Config config = client.config();
        if (config == null) {
            throw new AssertionError("the hub never sent its config");
        }
        return config;
    }

    private static @Nullable Msg pollRequest(MpHubClient client, Duration budget) throws InterruptedException {
        long deadline = System.nanoTime() + budget.toNanos();
        while (true) {
            Msg request = client.pollProbeRequest();
            if (request != null) {
                return request;
            }
            if (System.nanoTime() >= deadline) {
                return null;
            }
            Thread.sleep(20L);
        }
    }

    private static @Nullable Msg awaitProbeResponse(MpHubClient client, String probeId, Duration budget)
            throws InterruptedException {
        long deadline = System.nanoTime() + budget.toNanos();
        while (true) {
            Msg answer = client.probeResponse(probeId);
            if (answer != null) {
                return answer;
            }
            if (System.nanoTime() >= deadline) {
                return null;
            }
            Thread.sleep(20L);
        }
    }

    private static boolean awaitTrue(BooleanSupplier condition, Duration budget) throws InterruptedException {
        long deadline = System.nanoTime() + budget.toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() >= deadline) {
                return false;
            }
            Thread.sleep(20L);
        }
        return true;
    }
}
