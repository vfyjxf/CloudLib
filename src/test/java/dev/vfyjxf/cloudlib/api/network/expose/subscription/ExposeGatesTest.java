package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every standard gate and the combinators, each exercised through a subject and a viewer the
 * ephemeral test server stands in for.
 */
@ExtendWith(EphemeralTestServerProvider.class)
class ExposeGatesTest {

    @Test
    void alwaysLetsAnyViewerThrough(MinecraftServer server) {
        ExposeView view = subject(server, Level.OVERWORLD, Vec3.ZERO);
        assertTrue(ExposeGates.always().allows(view, view.viewer()));
    }

    @Test
    void neverRefusesEveryViewer(MinecraftServer server) {
        ExposeView view = subject(server, Level.OVERWORLD, Vec3.ZERO);
        assertFalse(ExposeGates.never().allows(view, view.viewer()));
    }

    @Test
    void withinMeasuresTheViewersReachToTheAnchor(MinecraftServer server) {
        ServerLevel overworld = SubscriptionTestSupport.level(server, Level.OVERWORLD);
        ServerPlayer viewer = SubscriptionTestSupport.player(overworld);
        Vec3 eye = viewer.getEyePosition();
        ExposeView atTheEye = SubscriptionTestSupport.view(viewer, overworld, eye);
        ExposeView tenBlocksAway = SubscriptionTestSupport.view(viewer, overworld, eye.add(10.0, 0.0, 0.0));

        assertTrue(ExposeGates.within(4.0).allows(atTheEye, viewer));
        assertFalse(ExposeGates.within(4.0).allows(tenBlocksAway, viewer));
        assertTrue(ExposeGates.within(16.0).allows(tenBlocksAway, viewer));
    }

    @Test
    void sameDimensionComparesTheSubjectsLevelWithTheViewers(MinecraftServer server) {
        ServerLevel overworld = SubscriptionTestSupport.level(server, Level.OVERWORLD);
        ServerLevel nether = SubscriptionTestSupport.level(server, Level.NETHER);
        ServerPlayer viewer = SubscriptionTestSupport.player(overworld);
        ExposeView here = SubscriptionTestSupport.view(viewer, overworld, Vec3.ZERO);
        ExposeView there = SubscriptionTestSupport.view(viewer, nether, Vec3.ZERO);

        assertTrue(ExposeGates.sameDimension().allows(here, viewer));
        assertFalse(ExposeGates.sameDimension().allows(there, viewer));
    }

    @Test
    void loadedAsksTheSubjectsLevelForTheChunkOfTheAnchor(MinecraftServer server) {
        ServerLevel overworld = SubscriptionTestSupport.level(server, Level.OVERWORLD);
        ServerPlayer viewer = SubscriptionTestSupport.player(overworld);
        ExposeView atTheSpawn = subjectAt(overworld, Vec3.atCenterOf(overworld.getSharedSpawnPos()));
        ExposeView farAway = subjectAt(overworld, Vec3.atCenterOf(new BlockPos(300000, 64, 300000)));

        assertTrue(ExposeGates.loaded().allows(atTheSpawn, viewer));
        assertFalse(ExposeGates.loaded().allows(farAway, viewer));
    }

    @Test
    void permissionAsksTheViewerForItsLevel(MinecraftServer server) {
        ExposeView view = subject(server, Level.OVERWORLD, Vec3.ZERO);

        assertTrue(ExposeGates.permission(0).allows(view, view.viewer()));
        assertFalse(ExposeGates.permission(2).allows(view, view.viewer()));
    }

    @Test
    void andHoldsOnlyWhileBothHold(MinecraftServer server) {
        ExposeView view = subject(server, Level.OVERWORLD, Vec3.ZERO);

        assertTrue(ExposeGates.and(ExposeGates.always(), ExposeGates.always()).allows(view, view.viewer()));
        assertFalse(ExposeGates.and(ExposeGates.always(), ExposeGates.never()).allows(view, view.viewer()));
        assertFalse(ExposeGates.and(ExposeGates.never(), ExposeGates.always()).allows(view, view.viewer()));
    }

    @Test
    void orHoldsWhileEitherHolds(MinecraftServer server) {
        ExposeView view = subject(server, Level.OVERWORLD, Vec3.ZERO);

        assertTrue(ExposeGates.or(ExposeGates.never(), ExposeGates.always()).allows(view, view.viewer()));
        assertTrue(ExposeGates.or(ExposeGates.always(), ExposeGates.never()).allows(view, view.viewer()));
        assertFalse(ExposeGates.or(ExposeGates.never(), ExposeGates.never()).allows(view, view.viewer()));
    }

    @Test
    void negateFlipsTheDecision(MinecraftServer server) {
        ExposeView view = subject(server, Level.OVERWORLD, Vec3.ZERO);

        assertTrue(ExposeGates.negate(ExposeGates.never()).allows(view, view.viewer()));
        assertFalse(ExposeGates.negate(ExposeGates.always()).allows(view, view.viewer()));
    }

    private static ExposeView subject(MinecraftServer server, ResourceKey<Level> dimension, Vec3 anchor) {
        return subjectAt(SubscriptionTestSupport.level(server, dimension), anchor);
    }

    private static ExposeView subjectAt(ServerLevel level, Vec3 anchor) {
        return SubscriptionTestSupport.view(SubscriptionTestSupport.player(level), level, anchor);
    }
}
