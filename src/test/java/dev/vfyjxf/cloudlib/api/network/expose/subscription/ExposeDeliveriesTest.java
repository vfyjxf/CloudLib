package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every standard delivery and the combinator: what the server sends on its own initiative, and what
 * it holds back until it is asked.
 */
@ExtendWith(EphemeralTestServerProvider.class)
class ExposeDeliveriesTest {

    @Test
    void onRequestSendsNothingUntilTheViewerAsks(MinecraftServer server) {
        ExposeView view = subject(server);

        assertFalse(ExposeDeliveries.onRequest().due(view, false));
        assertTrue(ExposeDeliveries.onRequest().due(view, true));
    }

    @Test
    void eagerDoesNotWaitForARequest(MinecraftServer server) {
        ExposeView view = subject(server);

        assertTrue(ExposeDeliveries.eager().due(view, false));
        assertTrue(ExposeDeliveries.eager().due(view, true));
    }

    @Test
    void constantNeverSendsAfterTheGrantFrame(MinecraftServer server) {
        ExposeView view = subject(server);

        assertFalse(ExposeDeliveries.constant().due(view, false));
        assertFalse(ExposeDeliveries.constant().due(view, true));
    }

    @Test
    void onceIsDueOncePerViewer(MinecraftServer server) {
        ServerLevel overworld = SubscriptionTestSupport.level(server, Level.OVERWORLD);
        ServerPlayer first = SubscriptionTestSupport.player(overworld);
        ServerPlayer second = SubscriptionTestSupport.player(overworld);
        ExposeView firstView = SubscriptionTestSupport.view(first, overworld, Vec3.ZERO);
        ExposeView secondView = SubscriptionTestSupport.view(second, overworld, Vec3.ZERO);
        ExposeDelivery once = ExposeDeliveries.once();

        assertTrue(once.due(firstView, false));
        assertFalse(once.due(firstView, true));
        assertTrue(once.due(secondView, false));
        assertFalse(once.due(secondView, false));
    }

    @Test
    void everyFollowsTheLevelsClock(MinecraftServer server) {
        ServerLevel overworld = SubscriptionTestSupport.level(server, Level.OVERWORLD);
        ExposeView view = subject(server);
        assertThrows(IllegalArgumentException.class, () -> ExposeDeliveries.every(0));

        long boundary = (overworld.getGameTime() / 20 + 1) * 20;
        SubscriptionTestSupport.advanceClock(overworld, boundary);
        assertTrue(ExposeDeliveries.every(20).due(view, false));
        SubscriptionTestSupport.advanceClock(overworld, boundary + 1);
        assertFalse(ExposeDeliveries.every(20).due(view, false));
    }

    @Test
    void eitherIsDueWhileEitherIs(MinecraftServer server) {
        ExposeView view = subject(server);

        assertFalse(
            ExposeDeliveries.either(ExposeDeliveries.constant(), ExposeDeliveries.onRequest()).due(view, false)
        );
        assertTrue(ExposeDeliveries.either(ExposeDeliveries.constant(), ExposeDeliveries.onRequest()).due(view, true));
        assertTrue(ExposeDeliveries.either(ExposeDeliveries.eager(), ExposeDeliveries.constant()).due(view, false));
    }

    private static ExposeView subject(MinecraftServer server) {
        ServerLevel overworld = SubscriptionTestSupport.level(server, Level.OVERWORLD);
        return SubscriptionTestSupport.view(SubscriptionTestSupport.player(overworld), overworld, Vec3.ZERO);
    }
}
