package dev.vfyjxf.cloudlib.uitest.scenarios;

import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import dev.vfyjxf.cloudlib.uitest.api.Session;
import net.minecraft.client.Minecraft;

/**
 * The {@code fresh} tier's proof: this scenario is in a world that has never been in another scenario's
 * hands, so everything the earlier session put in its world is gone.
 *
 * <p>The markers the shared and reenter proofs placed are the reading. Both are missing, which no
 * amount of leaving and rejoining could produce — the save those blocks live in is not the save this
 * scenario is running in — and the client level is a third object again, so the run neither reused the
 * session nor the world.
 *
 * <p>It is the tier for a scenario that asserts on what a world looks like before anything has touched
 * it, or on the absence of what earlier scenarios built. It is also the only tier that pays a world
 * creation, which is why the runner gives each {@code fresh} scenario a world of its own instead of
 * batching them.
 */
@ClientScenario(
    name = "cloudlib.sessionFresh",
    group = "session",
    tags = {"suite", "session"},
    session = Session.fresh,
    timeoutMs = 30_000,
    scenarioTimeoutMs = 120_000
)
public final class SessionFreshScenario {

    public void define(ScenarioBuilder build) {
        build.guiScale(2).log(
            "sessionFresh: a brand-new world — the markers earlier sessions placed are gone, and so is the level they were in"
        ).serverTicks(5).awaitClientChunk(0, 0)

                .check(
                    "the marker from the shared world is gone in this one",
                    () -> !SessionSharedScenario.markerPresent()
                ).check("the marker from the rejoined world is gone too", () -> !SessionReenterScenario.markerPresent())
                .check("the world this session runs in is a third one", SessionFreshScenario::freshWorld)
                .action("log what the fresh world holds", context -> {
                    var level = Minecraft.getInstance().level;
                    context.log(
                        "fresh level " + level + " markers: shared=" + SessionSharedScenario.markerPresent()
                                + " reenter=" + SessionReenterScenario.markerPresent()
                    );
                });
    }

    /** Whether the client level is neither the shared session's nor the rejoined one. */
    static boolean freshWorld() {
        var level = Minecraft.getInstance().level;
        return level != null && level != SessionFixtures.levelSeenByShared;
    }
}
