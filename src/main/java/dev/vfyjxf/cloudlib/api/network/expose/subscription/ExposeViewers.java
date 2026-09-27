package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import dev.vfyjxf.cloudlib.util.Checks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * The candidate viewers a server-initiative send starts from: the players a subject could be pushed
 * to before any of them has asked for it. A candidate set is the coarse half of "who may see this" —
 * the channel's own {@link ExposeGate} narrows it further, and the two are meant to be used
 * together, since a set that is already narrow costs the gate nothing to confirm.
 * <p>
 * Every set reads {@link ServerLevel#players()}, the players the server currently has in that level,
 * so it is never more current than the tick it runs in.
 */
public final class ExposeViewers {

    /**
     * @param level the level the subject lives in
     * @return the players standing in that level
     */
    public static List<ServerPlayer> sameDimension(ServerLevel level) {
        Checks.checkNotNull(level, "level");
        return List.copyOf(level.players());
    }

    /**
     * The players the server already tracks the chunk for, which is the set it would send that chunk
     * to. Best effort by construction: it reads the tracking view the server last installed for each
     * player, so it lags a fresh teleport or view-distance change by a tick, and it holds nobody for
     * a chunk no player is close enough to have loaded.
     *
     * @param level the level the subject lives in
     * @param chunk the chunk a distance is measured into
     * @return the players whose tracking view already covers that chunk
     */
    public static List<ServerPlayer> trackingChunk(ServerLevel level, ChunkPos chunk) {
        Checks.checkNotNull(level, "level");
        Checks.checkNotNull(chunk, "chunk");
        List<ServerPlayer> viewers = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (player.getChunkTrackingView().contains(chunk)) viewers.add(player);
        }
        return List.copyOf(viewers);
    }

    /**
     * @param level  the level the subject lives in
     * @param anchor the point of the subject a distance is measured from
     * @param blocks the reach in blocks
     * @return the players whose eye is at most {@code blocks} from the anchor
     */
    public static List<ServerPlayer> within(ServerLevel level, Vec3 anchor, double blocks) {
        Checks.checkNotNull(level, "level");
        Checks.checkNotNull(anchor, "anchor");
        List<ServerPlayer> viewers = new ArrayList<>();
        for (ServerPlayer player : level.players()) {
            if (anchor.distanceToSqr(player.getEyePosition()) < blocks * blocks) viewers.add(player);
        }
        return List.copyOf(viewers);
    }

    private ExposeViewers() {}
}
