package dev.vfyjxf.cloudlib.uitest.mp;

import java.util.ArrayList;
import java.util.List;

/**
 * What a multi-process scenario declares about itself before it declares its segments: which client
 * roles take part, and how long the whole scenario may take.
 *
 * <p>Deliberately mutable, unlike the rest of the harness's options types: {@code configure} is
 * handed an empty instance and fills it in, and a record with withers would silently discard
 * everything a scenario set unless every call chained the result.
 */
public final class MpScenarioOptions {

    /** The default budget for one scenario, in milliseconds. */
    public static final int defaultScenarioTimeoutMs = 300_000;

    private final List<String> clients = new ArrayList<>();

    private int scenarioTimeoutMs = defaultScenarioTimeoutMs;

    /** Declares the client roles this scenario needs, replacing whatever was there. */
    public MpScenarioOptions clients(String... roles) {
        clients.clear();
        for (String role : roles) {
            if (role != null && !role.isBlank()) {
                clients.add(role.trim());
            }
        }
        return this;
    }

    /** The client roles this scenario needs, in declaration order. */
    public List<String> clients() {
        return List.copyOf(clients);
    }

    /**
     * The budget for the whole scenario, in milliseconds.
     *
     * <p>It is the barrier budget too: a process parked at another process's segment waits this
     * long before giving up, so it has to cover a scenario a non-participant waits through.
     */
    public MpScenarioOptions scenarioTimeoutMs(int millis) {
        if (millis > 0) {
            scenarioTimeoutMs = millis;
        }
        return this;
    }

    /** The budget for the whole scenario, in milliseconds. */
    public int scenarioTimeoutMs() {
        return scenarioTimeoutMs;
    }
}
