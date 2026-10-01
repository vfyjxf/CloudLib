package dev.vfyjxf.cloudlib.uitest;

import dev.vfyjxf.cloudlib.uitest.api.Status;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A run's verdict is a roll-up, so the roll-up has to be right: one hung scenario must not be
 * cancelled out by a passing one, and a skipped scenario must not fail the run.
 */
class StatusRollupTest {

    @Test
    void theWorstOutcomeWins() {
        assertEquals(Status.pass, Status.worst(Status.pass, Status.pass));
        assertEquals(Status.skipped, Status.worst(Status.pass, Status.skipped));
        assertEquals(Status.fail, Status.worst(Status.skipped, Status.fail));
        assertEquals(Status.error, Status.worst(Status.fail, Status.error));
        assertEquals(Status.hung, Status.worst(Status.error, Status.hung));
        assertEquals(Status.hung, Status.worst(Status.hung, Status.pass));
    }

    @Test
    void theRollUpIsSymmetricAndAssociative() {
        for (Status a : Status.values()) {
            for (Status b : Status.values()) {
                assertEquals(Status.worst(a, b), Status.worst(b, a), a + " vs " + b);
                for (Status c : Status.values()) {
                    Status left = Status.worst(Status.worst(a, b), c);
                    Status right = Status.worst(a, Status.worst(b, c));
                    assertEquals(left, right, a + " " + b + " " + c);
                }
            }
        }
    }

    @Test
    void onlyFailureErrorAndHungFailARun() {
        assertFalse(Status.pass.failed());
        assertFalse(Status.skipped.failed());
        assertTrue(Status.fail.failed());
        assertTrue(Status.error.failed());
        assertTrue(Status.hung.failed());
    }

    @Test
    void theReportSpellingRoundTrips() {
        for (Status status : Status.values()) {
            assertEquals(status, Status.fromWire(status.wire()));
        }
        assertEquals(Status.pass, Status.fromWire("PASS"));
        assertEquals(Status.hung, Status.fromWire("hung"));
    }
}
