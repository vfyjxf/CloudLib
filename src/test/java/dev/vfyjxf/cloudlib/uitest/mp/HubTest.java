package dev.vfyjxf.cloudlib.uitest.mp;

import dev.vfyjxf.cloudlib.uitest.mp.MpMessages.Msg;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The hub is a relay with exactly one piece of its own logic, so the tests are about the wire: who
 * gets what, who does not, and when the run is released.
 */
class HubTest {

    private static final int gamePort = 25566;

    private static final Duration shortWait = Duration.ofMillis(400);

    private static final Duration longWait = Duration.ofSeconds(5);

    private final List<String> log = new CopyOnWriteArrayList<>();

    private final List<Hub> hubs = new CopyOnWriteArrayList<>();

    @AfterEach
    void closeHubs() {
        hubs.forEach(Hub::close);
    }

    @Test
    void answersAHelloWithTheRunsContent() throws Exception {
        Hub hub = start("group:sync", List.of("A", "B"));

        try (TestChannel server = new TestChannel(hub.port(), MpMessages.serverRole)) {
            Msg config = server.config();

            assertEquals(MpMessages.config, config.type());
            assertEquals("group:sync", config.selection());
            assertEquals(List.of("A", "B"), config.clientRoles());
            assertEquals(gamePort, config.port());
        }
    }

    @Test
    void relaysToOneChildWithoutEchoingToTheSender() throws Exception {
        Hub hub = start("all", List.of("A"));
        try (TestChannel server = new TestChannel(hub.port(), MpMessages.serverRole);
                TestChannel clientA = new TestChannel(hub.port(), "A")) {
            Msg sent = Msg.segmentDone("mp_sync_smoke", 2, "A", MpMessages.done);
            clientA.send(sent);

            Msg relayed = server.receiveOfType(MpMessages.segmentDone, longWait);
            assertNotNull(relayed, "the other child must see the segment");
            assertEquals("mp_sync_smoke", relayed.scenario());
            assertEquals(2, relayed.index());
            assertEquals("A", relayed.role());
            assertEquals(MpMessages.done, relayed.status());

            assertNull(
                clientA.receive(shortWait),
                "the hub must not echo to the sender - that is why the sender mirrors locally"
            );
        }
    }

    @Test
    void releasesTheRunOnlyOnceTheServerIsReadyAndEveryClientJoined() throws Exception {
        Hub hub = start("all", List.of("A", "B"));
        try (TestChannel server = new TestChannel(hub.port(), MpMessages.serverRole);
                TestChannel clientA = new TestChannel(hub.port(), "A");
                TestChannel clientB = new TestChannel(hub.port(), "B")) {
            clientA.send(Msg.joined("A"));
            assertNull(server.receiveOfType(MpMessages.begin, shortWait), "one client is not all of them");

            clientB.send(Msg.joined("B"));
            assertNull(clientA.receiveOfType(MpMessages.begin, shortWait), "the server is not ready yet");

            server.send(Msg.serverReady(gamePort));
            assertNotNull(server.receiveOfType(MpMessages.begin, longWait), "the server waits for its own begin too");
            assertNotNull(clientA.receiveOfType(MpMessages.begin, longWait), "client A");
            assertNotNull(clientB.receiveOfType(MpMessages.begin, longWait), "client B");
            assertTrue(hub.isBegun());
        }
    }

    @Test
    void releasesTheRunExactlyOnce() throws Exception {
        Hub hub = start("all", List.of("A"));
        try (TestChannel server = new TestChannel(hub.port(), MpMessages.serverRole);
                TestChannel clientA = new TestChannel(hub.port(), "A")) {
            server.send(Msg.serverReady(gamePort));
            clientA.send(Msg.joined("A"));
            assertNotNull(server.receiveOfType(MpMessages.begin, longWait), "the begin");

            server.send(Msg.serverReady(gamePort));
            assertNull(
                server.receiveOfType(MpMessages.begin, shortWait),
                "a second serverReady must not release the run twice"
            );
        }
    }

    @Test
    void announcesADroppedRoleAsFatal() throws Exception {
        Hub hub = start("all", List.of("A"));
        try (TestChannel server = new TestChannel(hub.port(), MpMessages.serverRole)) {
            TestChannel clientA = new TestChannel(hub.port(), "A");
            clientA.close();

            Msg fatal = server.receiveOfType(MpMessages.fatal, longWait);
            assertNotNull(fatal, "a dropped connection is a dead role, not a timeout");
            assertEquals("A", fatal.role());
            assertFalse(hub.awaitBegun(Duration.ofMillis(200)), "A is gone, so the run cannot begin");
        }
    }

    @Test
    void keepsRelayingProbesItDoesNotUnderstand() throws Exception {
        Hub hub = start("all", List.of("A"));
        try (TestChannel server = new TestChannel(hub.port(), MpMessages.serverRole);
                TestChannel clientA = new TestChannel(hub.port(), "A")) {
            clientA.send(Msg.probeRequest("A#1", MpMessages.serverRole, "mp_sync_smoke", 0));

            Msg request = server.receiveOfType(MpMessages.probeRequest, longWait);
            assertNotNull(request, "the server is the only process that services probes");
            assertEquals("A#1", request.probeId());

            server.send(Msg.probeResponse("A#1", "{\"count\":1}", null));

            Msg answer = clientA.receiveOfType(MpMessages.probeResponse, longWait);
            assertNotNull(answer, "the answer travels back through the same relay");
            assertEquals("{\"count\":1}", answer.valueJson());
            assertFalse(answer.hasError());
        }
    }

    @Test
    void ignoresAMalformedLineInsteadOfDroppingTheConnection() throws Exception {
        Hub hub = start("all", List.of("A"));
        try (TestChannel server = new TestChannel(hub.port(), MpMessages.serverRole);
                TestChannel clientA = new TestChannel(hub.port(), "A")) {
            clientA.sendRaw("this is not json");
            clientA.send(Msg.segmentDone("mp", 0, "A", MpMessages.error));

            Msg relayed = server.receiveOfType(MpMessages.segmentDone, longWait);
            assertNotNull(relayed, "the connection must survive a malformed line");
            assertEquals(MpMessages.error, relayed.status());
        }
    }

    @Test
    void closingTheHubDoesNotAccuseAnyone() throws Exception {
        Hub hub = start("all", List.of("A"));
        try (TestChannel server = new TestChannel(hub.port(), MpMessages.serverRole);
                TestChannel clientA = new TestChannel(hub.port(), "A")) {
            hub.close();

            assertNull(server.receive(shortWait), "closing the hub is not a role dying");
            assertEquals(1, log.stream().filter(line -> line.contains("hub closed")).count());
        }
    }

    private Hub start(String selection, List<String> clients) throws IOException {
        Hub hub = new Hub(selection, clients, gamePort, log::add);
        hubs.add(hub);
        return hub;
    }
}
