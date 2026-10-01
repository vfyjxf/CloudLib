package dev.vfyjxf.cloudlib.uitest.mp;

import com.google.gson.JsonSyntaxException;
import dev.vfyjxf.cloudlib.uitest.mp.MpMessages.Msg;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The protocol is the only thing three different processes agree on, so every message is round
 * tripped: a field that does not survive {@code json} and {@code parse} is a field that will read
 * as absent in another process.
 */
class MpMessagesTest {

    @Test
    void helloRoundTripsItsRoleAndPid() {
        Msg msg = Msg.hello("clientA", 4242L);

        assertEquals(MpMessages.hello, msg.type());
        assertEquals("clientA", msg.role());
        assertEquals(4242L, msg.pid());
    }

    @Test
    void serverReadyRoundTripsItsPort() {
        Msg msg = Msg.serverReady(25566);

        assertEquals(MpMessages.serverReady, msg.type());
        assertEquals(25566, msg.port());
    }

    @Test
    void joinedRoundTripsItsRole() {
        Msg msg = Msg.joined("A");

        assertEquals(MpMessages.joined, msg.type());
        assertEquals("A", msg.role());
    }

    @Test
    void segmentDoneRoundTripsItsIdentityAndStatus() {
        Msg msg = Msg.segmentDone("mp_sync_smoke", 3, "server", MpMessages.done);

        assertEquals(MpMessages.segmentDone, msg.type());
        assertEquals("mp_sync_smoke", msg.scenario());
        assertEquals(3, msg.index());
        assertEquals("server", msg.role());
        assertEquals("DONE", msg.status());
    }

    @Test
    void scenarioDoneRoundTripsItsIdentity() {
        Msg msg = Msg.scenarioDone("mp_sync_smoke", 1, "A");

        assertEquals(MpMessages.scenarioDone, msg.type());
        assertEquals("mp_sync_smoke", msg.scenario());
        assertEquals(1, msg.index());
        assertEquals("A", msg.role());
    }

    @Test
    void probeRequestRoundTripsItsProbeIdentity() {
        Msg msg = Msg.probeRequest("A#7", "server", "mp_sync_smoke", 2);

        assertEquals(MpMessages.probeRequest, msg.type());
        assertEquals("A#7", msg.probeId());
        assertEquals("server", msg.role());
        assertEquals("mp_sync_smoke", msg.scenario());
        assertEquals(2, msg.index());
    }

    @Test
    void probeResponseCarriesEitherAValueOrDefault() {
        Msg value = Msg.probeResponse("A#7", "{\"count\":3}", null);
        Msg failure = Msg.probeResponse("A#8", null, "no such segment");

        assertEquals("{\"count\":3}", value.valueJson());
        assertNull(value.error());
        assertFalse(value.hasError());
        assertNull(failure.valueJson());
        assertEquals("no such segment", failure.error());
        assertTrue(failure.hasError());
    }

    @Test
    void runDoneRoundTripsItsRole() {
        Msg msg = Msg.runDone("B");

        assertEquals(MpMessages.runDone, msg.type());
        assertEquals("B", msg.role());
    }

    @Test
    void configRoundTripsTheWholeRunContent() {
        Msg msg = Msg.config("group:sync", List.of("A", "B"), 25566);

        assertEquals(MpMessages.config, msg.type());
        assertEquals("group:sync", msg.selection());
        assertEquals(List.of("A", "B"), msg.clientRoles());
        assertEquals(25566, msg.port());
    }

    @Test
    void theHubOnlyMessagesCarryNoPayload() {
        assertEquals(MpMessages.begin, Msg.begin().type());
        assertEquals(MpMessages.shutdown, Msg.shutdown().type());
        Msg fatal = Msg.fatal("A");
        assertEquals(MpMessages.fatal, fatal.type());
        assertEquals("A", fatal.role());
    }

    @Test
    void everyMessageSurvivesTheWire() {
        List<Msg> sent = List.of(
            Msg.hello("server", 7L),
            Msg.serverReady(25566),
            Msg.joined("A"),
            Msg.segmentDone("mp", 1, "A", MpMessages.aborted),
            Msg.scenarioDone("mp", 1, "A"),
            Msg.probeRequest("A#1", "server", "mp", 1),
            Msg.probeResponse("A#1", null, "boom"),
            Msg.runDone("A"),
            Msg.config("all", List.of("A", "B"), 25566),
            Msg.begin(),
            Msg.fatal("server"),
            Msg.shutdown()
        );

        for (Msg msg : sent) {
            Msg back = MpMessages.parse(MpMessages.json(msg));
            assertEquals(msg.type(), back.type(), msg.type());
            assertEquals(msg.role(), back.role(), msg.type());
            assertEquals(msg.port(), back.port(), msg.type());
            assertEquals(msg.selection(), back.selection(), msg.type());
            assertEquals(msg.clientRoles(), back.clientRoles(), msg.type());
            assertEquals(msg.scenario(), back.scenario(), msg.type());
            assertEquals(msg.index(), back.index(), msg.type());
            assertEquals(msg.status(), back.status(), msg.type());
            assertEquals(msg.probeId(), back.probeId(), msg.type());
            assertEquals(msg.valueJson(), back.valueJson(), msg.type());
            assertEquals(msg.error(), back.error(), msg.type());
        }
    }

    @Test
    void aLineWithAFieldFromTheFutureStillReads() {
        Msg msg = MpMessages.parse("{\"type\":\"begin\",\"somethingNew\":42}");

        assertEquals(MpMessages.begin, msg.type());
    }

    @Test
    void garbageIsRejectedRatherThanReadAsAnEmptyMessage() {
        assertThrows(JsonSyntaxException.class, () -> MpMessages.parse("not json at all"));
        assertThrows(JsonSyntaxException.class, () -> MpMessages.parse("null"));
    }

    @Test
    void aMessageWithoutATypeReadsAsAnEmptyType() {
        Msg msg = MpMessages.parse("{}");

        assertEquals("", msg.type());
        assertNull(msg.role());
        assertEquals(List.of(), msg.clientRoles());
    }

    @Test
    void theBarrierKeyIsScenarioSegmentRole() {
        assertEquals("mp#3#server", MpMessages.statusKey("mp", 3, MpMessages.serverRole));
    }

    @Test
    void theSegmentStatusVocabularyIsUpperCase() {
        assertEquals("DONE", MpMessages.done);
        assertEquals("ERROR", MpMessages.error);
        assertEquals("ABORTED", MpMessages.aborted);
    }
}
