package dev.vfyjxf.cloudlib.uitest.mp;

import dev.vfyjxf.cloudlib.uitest.api.CheckResult;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What a server-side segment body is handed.
 *
 * <p>This is the multi-process counterpart of {@link dev.vfyjxf.cloudlib.uitest.api.ServerContext}:
 * that one exists to hand work to an <em>integrated</em> server from the client thread, while here
 * the body already runs on the dedicated server's own thread, so there is no handshake and no step
 * clock to hold — a segment is simply run.
 *
 * <p>It is also the only way a scenario can reach the players, which is why it is threaded through
 * both the segment bodies and the probe getters. A probe gets a throwaway instance: the getters'
 * assertions are not recorded, because a probe may run several times while the client converges.
 */
public final class MpServerContext {

    private final MinecraftServer server;

    private final Map<String, Object> scratch;

    private final List<CheckResult> checks = new ArrayList<>();

    private final List<String> log = new ArrayList<>();

    public MpServerContext(MinecraftServer server) {
        this(server, new HashMap<>());
    }

    public MpServerContext(MinecraftServer server, Map<String, Object> scratch) {
        this.server = server;
        this.scratch = scratch;
    }

    /** The dedicated server. */
    public MinecraftServer server() {
        return server;
    }

    /** The overworld, where every scenario's world work happens. */
    public ServerLevel overworld() {
        return server.overworld();
    }

    /** Every player the server has. */
    public List<ServerPlayer> players() {
        return server.getPlayerList().getPlayers();
    }

    /**
     * The player a client role joined as.
     *
     * @throws IllegalStateException when no player with that role's username is in the world
     */
    public ServerPlayer player(String role) {
        String username = MpRoles.usernameFor(role);
        for (ServerPlayer player : players()) {
            if (username.equals(player.getGameProfile().getName())) {
                return player;
            }
        }
        throw new IllegalStateException("no player named " + username + " is in the world");
    }

    /** Mutable state a segment can hand to a later one, scoped to the scenario. */
    public Map<String, Object> scratch() {
        return scratch;
    }

    /** Places one block, updating the clients that track it. */
    public void setBlock(BlockPos pos, BlockState state) {
        overworld().setBlock(pos, state, 3);
    }

    /** Records an assertion outcome. */
    public void check(String label, boolean passed) {
        checks.add(CheckResult.of(label, passed));
    }

    /** Records an assertion outcome with the observed value. */
    public void check(String label, boolean passed, @Nullable String detail) {
        checks.add(new CheckResult(label, passed, detail));
    }

    /** Records an equality assertion. */
    public void checkEquals(String label, @Nullable Object expected, @Nullable Object actual) {
        check(
            label,
            expected == null ? actual == null : expected.equals(actual),
            "expected " + expected + " but was " + actual
        );
    }

    /** Appends a line to the segment's log. */
    public void log(String line) {
        log.add(line);
    }

    /** The assertions this context recorded, for the step that ran it. */
    List<CheckResult> checks() {
        return checks;
    }

    /** The log lines this context recorded, for the step that ran it. */
    List<String> log() {
        return log;
    }
}
