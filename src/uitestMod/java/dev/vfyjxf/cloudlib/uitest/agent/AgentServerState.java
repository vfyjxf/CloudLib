package dev.vfyjxf.cloudlib.uitest.agent;

/**
 * Identity of the running agent transport, published by the transport bootstrap and read by
 * {@link AgentToolService#health()} and the port-discovery file. The fields flip when the server
 * starts and stops, so readers see a snapshot, never a partial update.
 */
public final class AgentServerState {

    private static volatile int boundPort = -1;
    private static volatile long startedAtMs = -1;

    private AgentServerState() {}

    /** Publishes a newly bound port; the start timestamp latches on the first start after a stop. */
    public static void running(int port) {
        if (boundPort < 0) {
            startedAtMs = System.currentTimeMillis();
        }
        boundPort = port;
    }

    /** Clears the published identity after the server stopped. */
    public static void stopped() {
        boundPort = -1;
        startedAtMs = -1;
    }

    /** The bound port, or {@code -1} while no transport is running. */
    public static int boundPort() {
        return boundPort;
    }

    /** When the current transport started, or {@code -1}. */
    public static long startedAtMs() {
        return startedAtMs;
    }
}
