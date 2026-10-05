package dev.vfyjxf.cloudlib.uitest.agent;

/**
 * The seam that publishes an {@link AgentToolService} to the outside world.
 *
 * <p>v1 ships one implementation over HTTP; keeping the service behind this interface is what lets
 * that be swapped for a bare socket or an in-process pipe without touching the service or the
 * routes. Start and stop run on the client thread, and a transport never calls back into the
 * service on a thread of its own.
 */
public interface AgentTransport {

    /**
     * Starts listening on {@code port}.
     *
     * @param port the port to bind, or {@code 0} to let the OS pick a free one
     */
    void start(int port);

    /** Stops listening; a stopped transport can be started again. */
    void stop();

    /** Whether the transport is currently accepting requests. */
    boolean isRunning();

    /** The bound port, or {@code 0} while not running. */
    int port();
}
