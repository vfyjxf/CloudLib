package dev.vfyjxf.cloudlib.uitest.scenarios;

import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import dev.vfyjxf.cloudlib.uitest.api.Session;
import net.minecraft.client.Minecraft;

/**
 * The {@code reenter} tier's proof: the client left the world and rejoined it, so the save is the same
 * one and the session is not.
 *
 * <p>Both halves are asserted, because either alone is satisfied by the wrong thing:
 *
 * <ul>
 *   <li><b>the world is the same</b> — the marker the shared proof placed is still there. A fresh
 *       world would have none of it, so this is what rules out "restarted with a new world".</li>
 *   <li><b>the session is not</b> — the client level object is a different one than the shared proof
 *       ran in. A run that never left would compare a level to itself, so this is what rules out
 *       "ran in the same session".</li>
 * </ul>
 *
 * <p>The second half is why the tier exists: a scenario that needs the client's per-join state to be
 * new — a fresh {@code ClientLevel}, a fresh client player, everything a join rebuilds — declares
 * {@code reenter} and pays one leave-and-rejoin, and the world it comes back to is the one it left.
 *
 * <p>It places its own marker on the way out, so the {@code fresh} proof has a block from this world
 * to look for.
 */
@ClientScenario(
    name = "cloudlib.sessionReenter",
    group = "session",
    tags = {"suite", "session"},
    session = Session.reenter,
    timeoutMs = 30_000,
    scenarioTimeoutMs = 90_000
)
public final class SessionReenterScenario {

    public void define(ScenarioBuilder build) {
        build.guiScale(2).log(
            "sessionReenter: same save, new session — the shared marker survived the rejoin, the level object did not"
        ).serverTicks(5).awaitClientChunk(0, 0)

                .check(
                    "the marker placed before the rejoin is still in the world",
                    SessionSharedScenario::markerPresent
                )
                .check(
                    "the session is a new one: the client level is not the one the shared run saw",
                    SessionReenterScenario::newSession
                )
                .action(
                    "log both readings",
                    context -> context.log(
                        "rejoined level " + Minecraft.getInstance().level + " against shared "
                                + SessionFixtures.levelSeenByShared
                    )
                )
                .setBlock(
                    SessionFixtures.reenterMarker.getX(),
                    SessionFixtures.reenterMarker.getY(),
                    SessionFixtures.reenterMarker.getZ(),
                    SessionFixtures.markerBlock.defaultBlockState()
                ).waitUntil("the client sees the reenter marker", SessionReenterScenario::markerPresent)
                .check("the reenter marker is in the world too", SessionReenterScenario::markerPresent);
    }

    /** Whether the client level is a different object than the one the shared session ran in. */
    static boolean newSession() {
        var level = Minecraft.getInstance().level;
        return level != null && level != SessionFixtures.levelSeenByShared;
    }

    /** Whether the second marker is in the client's level right now. */
    static boolean markerPresent() {
        var level = Minecraft.getInstance().level;
        return level != null && level.getBlockState(SessionFixtures.reenterMarker).is(SessionFixtures.markerBlock);
    }
}
