package dev.vfyjxf.cloudlib.uitest.mp;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The structural half of the multi-process scenario API, without a game and without a hub.
 *
 * <p>Who runs a segment and who a barrier on it waits for is the one thing every process has to
 * agree on, because it is the whole barrier identity. Getting it wrong does not fail loudly — it
 * leaves somebody parked until a scenario budget runs out — so it is worth pinning here rather than
 * discovering it as a timeout.
 */
class MpScenarioApiTest {

    private static MpScenarioPlan plan(Consumer<MpScenarioBuilder> define) {
        MpScenarioOptions options = new MpScenarioOptions();
        options.clients("A", "B").scenarioTimeoutMs(30_000);
        MpScenarioBuilder builder = new MpScenarioBuilder(options);
        define.accept(builder);
        return new MpScenarioPlan(
            "demo",
            "mp",
            List.of("demo"),
            options,
            builder.segments(),
            builder.teardownSegments()
        );
    }

    @Test
    void aServerSegmentIsRunAndReportedByTheServerAlone() {
        MpScenarioPlan plan = plan(build -> build.server("place a block", context -> {}));

        MPSegment segment = plan.segments().get(0);
        assertTrue(segment.ownedByServer());
        assertFalse(segment.ownedByClient("A"));
        assertFalse(segment.ownedByClient("B"));
        assertEquals(Set.of(MpMessages.serverRole), segment.reporters(plan.clients()));
    }

    @Test
    void aClientSegmentIsRunByOneRoleAndWaitedOnByTheOthers() {
        MpScenarioPlan plan = plan(build -> build.client("A", steps -> {}));

        MPSegment segment = plan.segments().get(0);
        assertTrue(segment.ownedByClient("A"));
        assertFalse(segment.ownedByClient("B"));
        assertEquals(Set.of("A"), segment.reporters(plan.clients()));
    }

    @Test
    void anAllClientsSegmentIsRunAndReportedByEveryClient() {
        MpScenarioPlan plan = plan(build -> build.allClients("everybody looks", steps -> {}));

        MPSegment segment = plan.segments().get(0);
        assertTrue(segment.ownedByClient("A"));
        assertTrue(segment.ownedByClient("B"));
        assertEquals(Set.of("A", "B"), segment.reporters(plan.clients()));
    }

    @Test
    void anUnboundSyncRunsOnEveryClientAndABoundOneOnItsRole() {
        MpScenarioPlan plan = plan(
            build -> build.syncAll("the same everywhere", context -> "server", () -> "client")
                    .sync("only A asks", "A", context -> "server", () -> "client")
        );

        MPSegment everywhere = plan.segments().get(0);
        assertTrue(everywhere.ownedByClient("A"));
        assertTrue(everywhere.ownedByClient("B"));
        assertEquals(Set.of("A", "B"), everywhere.reporters(plan.clients()));

        MPSegment onlyA = plan.segments().get(1);
        assertTrue(onlyA.ownedByClient("A"));
        assertFalse(onlyA.ownedByClient("B"));
        assertEquals(Set.of("A"), onlyA.reporters(plan.clients()));
    }

    @Test
    void aFetchCarriesItsStateKeyAndValueType() {
        MpScenarioPlan plan = plan(
            build -> build.fetch("spawn", "the server's spawn", String.class, context -> "0, -60, 0")
        );

        MPSegment segment = plan.segments().get(0);
        assertEquals(MPSegment.Kind.fetch, segment.kind());
        assertEquals("spawn", segment.stateKey());
        assertEquals(String.class, segment.valueType());
        assertTrue(segment.ownedByClient("A"));
        assertEquals(Set.of("A", "B"), segment.reporters(plan.clients()));
    }

    @Test
    void teardownSegmentsAreKeptApartAndOwnedLikeTheSegmentsTheyClean() {
        MpScenarioPlan plan = plan(
            build -> build.server("do something", context -> {}).teardownServer("put it back", context -> {})
                    .teardownClient("B", steps -> {}).teardownAllClients(steps -> {})
        );

        assertEquals(1, plan.segments().size());
        assertEquals(3, plan.teardownSegments().size());
        assertFalse(plan.teardownSegments().get(0).ownedByClient("A"), "a server teardown is nobody's");
        assertEquals("B", plan.teardownSegments().get(1).role());
        assertTrue(plan.teardownSegments().get(2).ownedByClient("A"));
        assertTrue(plan.teardownSegments().get(2).ownedByClient("B"));
    }

    @Test
    void segmentsAreIndexedInDeclarationOrder() {
        MpScenarioPlan plan = plan(
            build -> build.server("one", context -> {}).allClients("two", steps -> {})
                    .fetch("three", "three", String.class, context -> null)
        );

        List<MPSegment> segments = plan.segments();
        for (int i = 0; i < segments.size(); i++) {
            assertEquals(i, segments.get(i).index(), "segment " + i + " carries its own position");
        }
    }

    @Test
    void aSegmentNamingARoleTheScenarioNeverDeclaredIsRejectedWhileDefining() {
        IllegalArgumentException thrown = assertThrows(
            IllegalArgumentException.class,
            () -> plan(build -> build.client("C", steps -> {}))
        );

        String message = String.valueOf(thrown.getMessage());
        assertTrue(message.contains("'C'"), message);
        assertTrue(message.contains("[A, B]"), message);
    }

    @Test
    void aScenarioDeclaresItsClientsAndItsOwnBudget() {
        MpScenarioPlan plan = plan(build -> build.server("noop", context -> {}));

        assertEquals(List.of("A", "B"), plan.clients());
        assertEquals(30_000, plan.scenarioTimeoutMs());
    }
}
