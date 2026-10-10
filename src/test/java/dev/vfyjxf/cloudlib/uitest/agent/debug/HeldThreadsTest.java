package dev.vfyjxf.cloudlib.uitest.agent.debug;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The eval route's thread pick, which decides whose stopped thread an expression runs against. The
 * rule is plain arithmetic over ids and scopes, so it is pinned here instead of through a live
 * session: choosing another scope's thread would evaluate in a frame this caller has no business
 * reading, and choosing the wrong one of its own would silently answer about the wrong hit.
 */
class HeldThreadsTest {

    private static HeldThreads.Parked parked(long threadId, int scope) {
        return new HeldThreads.Parked(threadId, scope);
    }

    /** The picked thread's id, failing the test rather than returning when nothing was picked. */
    private static long pickedThreadId(List<HeldThreads.Parked> parked, int scope, @Nullable Long threadId) {
        return Objects.requireNonNull(HeldThreads.pick(parked, scope, threadId)).threadId();
    }

    @Test
    void anExplicitThreadIdSelectsThatThreadOfTheScope() {
        List<HeldThreads.Parked> parked = List.of(parked(11L, 1), parked(22L, 1), parked(33L, 1));

        assertEquals(11L, pickedThreadId(parked, 1, 11L));
        assertEquals(22L, pickedThreadId(parked, 1, 22L));
    }

    @Test
    void withoutAThreadIdTheMostRecentlyParkedThreadOfTheScopeWins() {
        List<HeldThreads.Parked> parked = List.of(parked(11L, 1), parked(22L, 2), parked(33L, 1));

        assertEquals(33L, pickedThreadId(parked, 1, null));
    }

    @Test
    void anotherScopesThreadIsNeverASecondChoice() {
        List<HeldThreads.Parked> parked = List.of(parked(11L, 2), parked(22L, 3));

        assertNull(HeldThreads.pick(parked, 1, null));
        assertNull(HeldThreads.pick(parked, 1, 11L));
    }

    @Test
    void askingForAnotherScopesThreadIsNotAMatch() {
        List<HeldThreads.Parked> parked = List.of(parked(11L, 1), parked(22L, 2));

        assertNull(HeldThreads.pick(parked, 1, 22L));
    }

    @Test
    void noParkedThreadAnswersNull() {
        assertNull(HeldThreads.pick(List.of(), 1, null));
        assertNull(HeldThreads.pick(List.of(), 1, 11L));
    }
}
