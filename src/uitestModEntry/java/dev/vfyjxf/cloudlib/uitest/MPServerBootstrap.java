package dev.vfyjxf.cloudlib.uitest;

import dev.vfyjxf.cloudlib.uitest.api.RunConfig;
import dev.vfyjxf.cloudlib.uitest.mp.MPServerRunner;
import dev.vfyjxf.cloudlib.uitest.mp.MpMessages;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The dedicated server's entry point into the multi-process harness.
 *
 * <p>It is a second {@code @Mod} class of the same dev-only mod, limited to the dedicated dist: the
 * client entry point registers a command surface, which a dedicated server has none of, and this
 * one wires the server runner to the server's own lifecycle. Only the {@code mpServer} run reaches
 * either of them, and only when {@code -Dcloudlib.mptest.role=server} says so — an ordinary
 * {@code runServer} boots, creates nothing, and behaves exactly as it did before.
 *
 * <p>The listener registration happens in the constructor rather than through
 * {@code @EventBusSubscriber} because the runner is per-run state: creating it here is what connects
 * to the control hub early, before the world is up.
 */
@Mod(value = UiTestConstants.modId, dist = Dist.DEDICATED_SERVER)
public final class MPServerBootstrap {

    public MPServerBootstrap() {
        RunConfig.MultiProcess config = RunConfig.multiProcess();
        if (config == null || !MpMessages.serverRole.equals(config.role())) {
            return;
        }
        MPServerRunner runner = MPServerRunner.create(config);
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> runner.onServerStarted(event.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> runner.onTick(event.getServer()));
    }
}
