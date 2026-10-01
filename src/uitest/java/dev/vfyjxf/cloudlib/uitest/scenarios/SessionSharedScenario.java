package dev.vfyjxf.cloudlib.uitest.scenarios;

import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import net.minecraft.client.Minecraft;

/**
 * The {@code shared} tier's producer: it builds the fixture the two restart proofs read, in the world
 * every {@code shared} scenario of the run also runs in.
 *
 * <p>What it proves on its own is small — the block it places is visible to the client — but that is
 * the point of the tier: a {@code shared} scenario is one that needs nothing the run does not already
 * have, and the proof that it did <em>not</em> get a session of its own is the pair of assertions the
 * other two proofs make on this block afterwards (still there across a rejoin, gone in a fresh world).
 * A run that restarted its client per scenario would fail both, because the block would never have
 * been in the world the later proofs ran in.
 *
 * <p>It also records the client level it ran in. A rejoin replaces the level object while keeping the
 * save, so a reference to it is the one reading that tells the two apart — a block says "same world",
 * a level identity says "a different session".
 */
@ClientScenario(
    name = "cloudlib.sessionShared",
    group = "session",
    tags = {"suite", "session"},
    timeoutMs = 30_000,
    scenarioTimeoutMs = 90_000
)
public final class SessionSharedScenario {

    public void define(ScenarioBuilder build) {
        build.guiScale(2).log(
            "sessionShared: place the marker two restart proofs read, and record the level this shared session ran in"
        ).serverTicks(5).awaitClientChunk(0, 0)

                .setBlock(
                    SessionFixtures.sharedMarker.getX(),
                    SessionFixtures.sharedMarker.getY(),
                    SessionFixtures.sharedMarker.getZ(),
                    SessionFixtures.markerBlock.defaultBlockState()
                ).waitUntil("the client sees the shared marker", SessionSharedScenario::markerPresent)
                .check(
                    "the shared marker is in the world the shared tier runs in",
                    SessionSharedScenario::markerPresent
                ).action("record the client level this shared session ran in", context -> {
                    SessionFixtures.levelSeenByShared = Minecraft.getInstance().level;
                    context.log("shared session level " + SessionFixtures.levelSeenByShared);
                });
    }

    /** Whether the marker block is the client's level right now. */
    static boolean markerPresent() {
        var level = Minecraft.getInstance().level;
        return level != null && level.getBlockState(SessionFixtures.sharedMarker).is(SessionFixtures.markerBlock);
    }
}
