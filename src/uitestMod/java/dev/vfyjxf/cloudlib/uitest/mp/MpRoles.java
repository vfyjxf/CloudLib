package dev.vfyjxf.cloudlib.uitest.mp;

/**
 * How a multi-process run names its participants.
 *
 * <p>A role is a short label — {@code A}, {@code B} — that appears in the report, in the barrier
 * keys and on the client's command line as the suffix of its Gradle task
 * ({@code runMpClientA}). The dedicated server is always {@link MpMessages#serverRole}.
 *
 * <p>The username is separate: the clients join in offline mode, so each one needs a distinct name
 * the server can be asked for by role.
 */
public final class MpRoles {

    /** The profile name prefix every MP client joins under. */
    public static final String usernamePrefix = "ClTest";

    private MpRoles() {}

    /** The profile name a client with the given role joins under. */
    public static String usernameFor(String role) {
        return usernamePrefix + role;
    }
}
