package dev.vfyjxf.cloudlib.uitest.mp;

import java.util.List;

/**
 * One scenario after {@code define} has run: the ordered segments every process walks, the
 * teardown segments, and the roles the scenario declared.
 *
 * <p>It is compiled separately in each process from the same deterministic {@code define}, which is
 * the only reason a barrier identified by {@code (scenario name, segment index, role)} can be
 * trusted: two processes that built different lists would wait for segments nobody ever runs.
 *
 * @param name            the scenario's registered name
 * @param group           the annotation's group label, empty when unset
 * @param tags            the annotation's tags
 * @param options         what the scenario declared about itself
 * @param segments        the ordered segments, excluding teardown
 * @param teardownSegments cleanup that runs after the segments, aborted or not
 */
public record MpScenarioPlan(
    String name,
    String group,
    List<String> tags,
    MpScenarioOptions options,
    List<MPSegment> segments,
    List<MPSegment> teardownSegments
) {

    public MpScenarioPlan {
        tags = List.copyOf(tags);
        segments = List.copyOf(segments);
        teardownSegments = List.copyOf(teardownSegments);
    }

    /** The client roles the scenario declared, in declaration order. */
    public List<String> clients() {
        return options.clients();
    }

    /** The budget for the whole scenario, in milliseconds. */
    public int scenarioTimeoutMs() {
        return options.scenarioTimeoutMs();
    }
}
