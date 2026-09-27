package dev.vfyjxf.cloudlib.api.network.expose.subscription;

import com.mojang.authlib.GameProfile;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.testframework.junit.EphemeralTestServerProvider;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The subject, the viewer and the clock a gate or a delivery is exercised against, built on the
 * ephemeral test server.
 * <p>
 * {@link EphemeralTestServerProvider} hands out a server that never loads or ticks its levels, so a
 * test that needs a live {@link ServerLevel}, {@link ServerPlayer} or level clock asks for one here.
 * This class loads the levels the way a normal startup does, by running the server's own
 * level-loading hook on the server thread where chunk loading is legal, and drives the clock by
 * ticking a level on that same thread.
 */
public final class SubscriptionTestSupport {

    private SubscriptionTestSupport() {}

    /**
     * @param server    the ephemeral test server
     * @param dimension the dimension to hand back
     * @return the level of that dimension, loading the server's levels first if none are loaded
     */
    public static ServerLevel level(MinecraftServer server, ResourceKey<Level> dimension) {
        synchronized (SubscriptionTestSupport.class) {
            if (server.overworld() == null) {
                loadLevels(server);
            }
        }
        return server.getLevel(dimension);
    }

    /**
     * @param level the level the player stands in
     * @return a player of that level, with no connection behind it
     */
    public static ServerPlayer player(ServerLevel level) {
        return new ServerPlayer(
            level.getServer(),
            level,
            new GameProfile(UUID.randomUUID(), "expose-test"),
            ClientInformation.createDefault()
        );
    }

    /**
     * @param viewer the player the view belongs to
     * @param level  the level the subject lives in
     * @param anchor the point of the subject a distance is measured from
     * @return the subject as that viewer sees it
     */
    public static ExposeView view(ServerPlayer viewer, ServerLevel level, Vec3 anchor) {
        return new StubView(viewer, level, anchor);
    }

    /**
     * Ticks a level on the server thread until its clock reaches {@code target}, leaving it there for
     * the caller to read.
     *
     * @param level  the level whose clock to advance
     * @param target the clock value to stop at
     */
    public static void advanceClock(ServerLevel level, long target) {
        onServerThread(level.getServer(), () -> {
            while (level.getGameTime() < target) {
                level.tick(() -> true);
            }
        });
    }

    private static void loadLevels(MinecraftServer server) {
        Method loadLevel;
        try {
            loadLevel = MinecraftServer.class.getDeclaredMethod("loadLevel");
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException("MinecraftServer no longer offers a loadLevel hook", e);
        }
        loadLevel.setAccessible(true);
        onServerThread(server, () -> {
            try {
                loadLevel.invoke(server);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("The test server could not load its levels", e);
            }
        });
    }

    /**
     * Runs a task on the server thread and waits for it. The server reads and writes its world only
     * from that thread — a level lookup made anywhere else answers nothing — so a test that places a
     * block or feeds the runtime a request runs it here. Never call this from a task that is already
     * on the server thread: it waits for the thread it would be blocking.
     *
     * @param server the server whose thread to use
     * @param task   the task to run there
     */
    public static void onServerThread(MinecraftServer server, Runnable task) {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        server.execute(() -> {
            try {
                task.run();
            } catch (Throwable throwable) {
                failure.set(throwable);
            } finally {
                done.countDown();
            }
        });
        await(done);
        @Nullable
        Throwable error = failure.get();
        if (error != null) {
            throw new IllegalStateException("The test server failed a task", error);
        }
    }

    private static void await(CountDownLatch done) {
        try {
            if (!done.await(2, TimeUnit.MINUTES)) {
                throw new IllegalStateException("The test server did not run its task in time");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while the test server ran a task", e);
        }
    }

    private record StubView(ServerPlayer viewer, ServerLevel level, Vec3 anchor) implements ExposeView {}
}
