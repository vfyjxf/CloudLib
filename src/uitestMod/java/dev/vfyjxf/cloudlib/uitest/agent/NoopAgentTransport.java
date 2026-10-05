package dev.vfyjxf.cloudlib.uitest.agent;

/**
 * An {@link AgentTransport} that listens on nothing: the default when the agent server was not
 * requested, so callers can hold a transport unconditionally.
 */
public final class NoopAgentTransport implements AgentTransport {

    @Override
    public void start(int port) {}

    @Override
    public void stop() {}

    @Override
    public boolean isRunning() {
        return false;
    }

    @Override
    public int port() {
        return 0;
    }
}
