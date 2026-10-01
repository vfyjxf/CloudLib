package dev.vfyjxf.cloudlib.uitest.scenarios;

/**
 * A per-process mark the broadcast teardown sets, so a client can assert that <em>its own</em> teardown
 * ran.
 *
 * <p>It is a plain harness class with no client types on purpose: an MP scenario's classes are loaded by
 * the dedicated server to build the segment list, and a client-only type anywhere the JVM resolves while
 * linking them takes that server down. The mark is a boolean in the process that ran the teardown, which
 * is exactly the observable a broadcast needs — each client sees its own.
 */
final class MpTeardownMark {

    private static boolean marked;

    private MpTeardownMark() {}

    static void mark() {
        marked = true;
    }

    static boolean marked() {
        return marked;
    }
}
