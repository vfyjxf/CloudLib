package dev.vfyjxf.cloudlib.network.subscription;

import dev.vfyjxf.cloudlib.api.network.expose.subscription.ExposeViewers;
import dev.vfyjxf.cloudlib.api.network.expose.subscription.SubscriptionTestSupport;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The candidate-viewer sets a server-initiative send starts from, each read against the level and the
 * players of the ephemeral test server.
 */
@ExtendWith(EphemeralTestServerProvider.class)
class ExposeViewersTest {

    @Test
    void sameDimensionIsThePlayersOfThatLevel(MinecraftServer server) {
        ServerLevel overworld = SubscriptionTestSupport.level(server, Level.OVERWORLD);
        ServerLevel nether = SubscriptionTestSupport.level(server, Level.NETHER);
        ServerPlayer player = SubscriptionTestSupport.player(overworld);
        overworld.players().add(player);
        try {
            assertTrue(ExposeViewers.sameDimension(overworld).contains(player));
            assertFalse(ExposeViewers.sameDimension(nether).contains(player));
        } finally {
            overworld.players().remove(player);
        }
    }

    @Test
    void withinMeasuresThePlayersEyeToTheAnchor(MinecraftServer server) {
        ServerLevel overworld = SubscriptionTestSupport.level(server, Level.OVERWORLD);
        ServerPlayer player = SubscriptionTestSupport.player(overworld);
        Vec3 eye = player.getEyePosition();
        overworld.players().add(player);
        try {
            assertTrue(ExposeViewers.within(overworld, eye, 4.0).contains(player));
            assertFalse(ExposeViewers.within(overworld, eye.add(10.0, 0.0, 0.0), 4.0).contains(player));
            assertTrue(ExposeViewers.within(overworld, eye.add(10.0, 0.0, 0.0), 16.0).contains(player));
        } finally {
            overworld.players().remove(player);
        }
    }

    @Test
    void trackingChunkFollowsTheViewTheServerInstalled(MinecraftServer server) {
        ServerLevel overworld = SubscriptionTestSupport.level(server, Level.OVERWORLD);
        ServerPlayer player = SubscriptionTestSupport.player(overworld);
        ChunkPos chunk = new ChunkPos(12, 34);
        overworld.players().add(player);
        try {
            assertFalse(ExposeViewers.trackingChunk(overworld, chunk).contains(player));

            player.setChunkTrackingView(ChunkTrackingView.of(chunk, 8));
            assertTrue(ExposeViewers.trackingChunk(overworld, chunk).contains(player));
            assertFalse(ExposeViewers.trackingChunk(overworld, new ChunkPos(500, 500)).contains(player));
        } finally {
            overworld.players().remove(player);
        }
    }
}
