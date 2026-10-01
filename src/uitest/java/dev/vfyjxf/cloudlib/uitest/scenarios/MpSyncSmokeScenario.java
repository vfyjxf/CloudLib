package dev.vfyjxf.cloudlib.uitest.scenarios;

import dev.vfyjxf.cloudlib.uitest.mp.MpScenario;
import dev.vfyjxf.cloudlib.uitest.mp.MpScenarioBuilder;
import dev.vfyjxf.cloudlib.uitest.mp.MpScenarioOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The multi-process smoke test: one block placed on the dedicated server, seen by both clients.
 *
 * <p>It is deliberately the smallest scenario that proves the harness's whole chain, because a
 * failure here should say "the multi-process path is broken" and nothing else:
 *
 * <ol>
 *   <li>a server segment places a block;</li>
 *   <li>a {@code syncAll} asks the server for its view of that block and waits until each client's
 *       own view agrees — a real network round trip, since the client's level only knows the block
 *       because the server told it;</li>
 *   <li>a second {@code syncAll} does the same for the world's spawn position;</li>
 *   <li>a {@code fetch} stores the server's spawn position in each client's scratch state;</li>
 *   <li>an {@code allClients} segment asserts on the client's own view plus the fetched value —
 *       the tolerance-free compare of a value that came from the other process;</li>
 *   <li>a server teardown puts the world back.</li>
 * </ol>
 *
 * <p>Everything a lambda of this class touches at run time stays inside a lambda body: the erased
 * signature of the client block is {@code Consumer<ScenarioBuilder>} and of a getter
 * {@code Supplier<Object>}, so the dedicated server, which loads this class to build the segment
 * list but never expands a client block, can link it. {@code MpScenarioDistLoadingTest} is what
 * keeps that true.
 *
 * <p>The block is plain vanilla. The point of this scenario is the harness, not CloudLib's own
 * synchronisation; a suite that exercises CloudLib's synced block entities belongs in a scenario
 * written for it.
 */
@MpScenario(name = "cloudlib.mpSmoke", group = "mp", tags = {"mp", "smoke"})
public final class MpSyncSmokeScenario {

    /** Where the marker block goes: on the flat world's surface, inside the spawn chunk. */
    private static final BlockPos marker = new BlockPos(3, 4, 0);

    /** The key a client reads the fetched spawn position under. */
    public static final String spawnStateKey = "serverSpawn";

    public void configure(MpScenarioOptions options) {
        options.clients("A", "B").scenarioTimeoutMs(120_000);
    }

    public void define(MpScenarioBuilder build) {
        build.server("place the marker block on the dedicated server", context -> {
            context.setBlock(marker, Blocks.GOLD_BLOCK.defaultBlockState());
            context.check(
                "the marker block is in the server's level",
                context.overworld().getBlockState(marker).is(Blocks.GOLD_BLOCK)
            );
            context.log("placed the marker block at " + marker.toShortString());
        })
                .syncAll(
                    "the client level sees the marker block the server placed",
                    context -> blockName(context.overworld().getBlockState(marker)),
                    () -> blockName(Minecraft.getInstance().level.getBlockState(marker))
                )
                .syncAll(
                    "the client's world spawn matches the server's",
                    context -> context.overworld().getSharedSpawnPos().toShortString(),
                    () -> Minecraft.getInstance().level.getSharedSpawnPos().toShortString()
                )
                .fetch(
                    spawnStateKey,
                    "the server's spawn position",
                    String.class,
                    context -> context.overworld().getSharedSpawnPos().toShortString()
                ).allClients("every client is in the overworld with the marker block", client -> {
                    client.check("a player is in a level", () -> {
                        Minecraft minecraft = Minecraft.getInstance();
                        return minecraft.player != null && minecraft.level != null;
                    });
                    client.check(
                        "the level is the overworld",
                        () -> Minecraft.getInstance().level.dimension().equals(Level.OVERWORLD)
                    );
                    client.check(
                        "the client sees the marker block",
                        () -> Minecraft.getInstance().level.getBlockState(marker).is(Blocks.GOLD_BLOCK)
                    );
                    client.checkStatePresent("the fetch stored the server's spawn position", spawnStateKey);
                    client.checkEqualsState(
                        "the spawn position the server reported",
                        spawnStateKey,
                        () -> Minecraft.getInstance().level.getSharedSpawnPos().toShortString()
                    );
                }).teardownServer(
                    "remove the marker block",
                    context -> context.setBlock(marker, Blocks.AIR.defaultBlockState())
                );
    }

    private static String blockName(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }
}
