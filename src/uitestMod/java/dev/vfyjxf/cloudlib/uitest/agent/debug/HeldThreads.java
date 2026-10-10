package dev.vfyjxf.cloudlib.uitest.agent.debug;

import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Picking the thread an eval runs against among a session's parked threads.
 *
 * <p><b>The rule.</b> A caller names a scope, and optionally a thread id. The answer is the parked
 * thread of that scope whose id matches, or — when the id was omitted — the last thread that scope
 * parked, which is the one most likely to be the hit just read about. A thread another scope parked
 * is never a candidate, so one caller cannot evaluate against another's stopped thread.
 *
 * <p><b>Why it is a class of its own.</b> The rule is plain arithmetic over ids and scopes, but the
 * session holds live {@code ThreadReference}s, which need the {@code jdk.jdi} module. Reducing the
 * selection to a list of id/scope pairs keeps the one part a caller can get wrong unit-testable on a
 * JVM without a debugger.
 */
final class HeldThreads {

    private HeldThreads() {}

    /**
     * The thread {@code scope} should evaluate against.
     *
     * @param parkedInOrder every parked thread, oldest first, as plain ids and owning scopes
     * @param scope the caller's scope; only threads this scope parked are candidates
     * @param threadId the exact thread asked for, or {@code null} for "the most recent one"
     * @return the chosen parked thread, or {@code null} when this scope holds no matching thread
     */
    static @Nullable Parked pick(List<Parked> parkedInOrder, int scope, @Nullable Long threadId) {
        @Nullable
        Parked picked = null;
        for (Parked parked : parkedInOrder) {
            if (parked.scope() != scope) {
                continue;
            }
            if (threadId != null && parked.threadId() != threadId) {
                continue;
            }
            picked = parked;
        }
        return picked;
    }

    /**
     * One parked thread: its JDI unique id and the scope whose probe parked it.
     *
     * @param threadId {@code ThreadReference.uniqueID()} of the parked thread
     * @param scope the scope of the probe that parked it
     */
    record Parked(long threadId, int scope) {}
}
