package dev.vfyjxf.cloudlib.uitest.scenarios;

import dev.vfyjxf.cloudlib.uitest.mp.MpScenario;
import dev.vfyjxf.cloudlib.uitest.mp.MpScenarioBuilder;
import dev.vfyjxf.cloudlib.uitest.mp.MpScenarioOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

/**
 * The skip semantics of a real multi-process run: a scenario that declares one client, run by a hub
 * that launches two.
 *
 * <p>The harness launches every client a scenario needs and one join for all of them; a scenario whose
 * segment list names a single role therefore leaves the other client with nothing to do, and that is a
 * case worth pinning, because "nothing to do" must not read as failure on either side:
 *
 * <ul>
 *   <li>the client that owns no segment of the scenario records it as <b>skipped</b> in its own report,
 *       which is what the merged report counts — the run's verdict carries the skip instead of silently
 *       dropping the scenario;</li>
 *   <li>the client that owns it runs it normally, and the merged report keeps its steps;</li>
 *   <li>the run stays green: a scenario one client skipped and another passed is not a failure, and the
 *       smoke gate that reads the merged report is what proves it — its totals carry {@code skipped=1}
 *       while its status stays PASS.</li>
 * </ul>
 *
 * <p>It also exercises {@code teardownAllClients}, the one block that runs on <em>every</em> client
 * however the segments were assigned: each client marks its own process during the teardown and then
 * asserts that its mark is set, so a broadcast that skipped a client is a failure rather than a silence.
 * The observable is a process-local mark rather than a closed screen, and that is the dist gate's doing
 * rather than a preference: this class is loaded by the dedicated server to build the segment list, and
 * a {@code Screen}-typed call anywhere in it — even in a lambda body that would only ever run on a
 * client — is resolved when the scenario declares its segments and takes that server down.
 * {@code MpScenarioDistLoadingTest} on the game-test server reports exactly that, which is how this
 * scenario's teardown came to assert on a mark.
 *
 * <p>{@code Minecraft} itself is fine to read here: {@code MpSyncSmokeScenario} reads it the same way.
 */
@MpScenario(name = "cloudlib.mpSkipProof", group = "mp", tags = {"mp", "smoke"})
public final class MpSkipProofScenario {

    /** Where the scenario puts a block, so the server segment is a real one. */
    static final BlockPos marker = new BlockPos(5, 4, 0);

    public void configure(MpScenarioOptions options) {
        // one role: client B is launched for the rest of the run's scenarios, and takes no part in this
        options.clients("A").scenarioTimeoutMs(60_000);
    }

    public void define(MpScenarioBuilder build) {
        build.server("the server places this scenario's own marker", context -> {
            context.setBlock(marker, Blocks.DIAMOND_BLOCK.defaultBlockState());
            context.check(
                "the skip proof's marker is in the server's level",
                context.overworld().getBlockState(marker).is(Blocks.DIAMOND_BLOCK)
            );
            context.log("skip proof marker placed at " + marker.toShortString());
        }).client("A", "only the declared client runs this scenario's client work", client -> {
            client.check("the declared client is in a level", () -> {
                Minecraft minecraft = Minecraft.getInstance();
                return minecraft.level != null;
            });
            client.check(
                "the declared client sees the scenario's marker",
                () -> Minecraft.getInstance().level.getBlockState(marker).is(Blocks.DIAMOND_BLOCK)
            );
        }).teardownAllClients(client -> {
            client.action("mark this client's teardown", context -> MpTeardownMark.mark());
            client.check("the broadcast teardown reached this client", () -> MpTeardownMark.marked());
        }).teardownServer(
            "remove the skip proof's marker",
            context -> context.setBlock(marker, Blocks.AIR.defaultBlockState())
        );
    }
}
