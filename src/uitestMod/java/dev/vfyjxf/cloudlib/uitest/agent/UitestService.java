package dev.vfyjxf.cloudlib.uitest.agent;

/**
 * The uitest bridge behind {@link AgentToolService#uitestRun(String)} and
 * {@link AgentToolService#uitestReport()}: running harness selections against the loaded world the
 * way the in-game {@code /cloudlib uitest run} command does, and reading the latest report back.
 * Implementations register through {@code META-INF/services} and are discovered by
 * {@link AgentServices#uitest()}; they run on the Minecraft client thread only.
 */
public interface UitestService {

    /**
     * Starts a run of a scenario selection.
     *
     * @param selection a selection expression the in-game command accepts
     */
    AgentResult run(String selection);

    /** The most recent report's totals, per-scenario statuses and file path. */
    AgentResult report();
}
