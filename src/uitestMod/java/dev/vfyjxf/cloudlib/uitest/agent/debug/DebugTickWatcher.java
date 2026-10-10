package dev.vfyjxf.cloudlib.uitest.agent.debug;

import dev.vfyjxf.cloudlib.uitest.UiTestConstants;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * The value trackers' tick pump: once per client tick the debug service publishes the current tick
 * and samples every registered tracker, appending an event for each one that moved.
 *
 * <p>The subscriber belongs to {@code cloudlibuitest}, so it only exists while the harness mod is
 * loaded, and {@link ClientTickEvent.Post} runs on the client thread — the thread every read of the
 * client's own objects is allowed on. The pump deliberately does not care whether a debug session
 * is attached: trackers are reflection, not debugger requests, and they are useful on their own.
 */
@EventBusSubscriber(modid = UiTestConstants.modId, value = Dist.CLIENT)
public final class DebugTickWatcher {

    private DebugTickWatcher() {}

    @SubscribeEvent
    @SuppressWarnings("PMD.UnusedFormalParameter") // the bus signature requires the event parameter
    public static void onClientTick(ClientTickEvent.Post event) {
        DebugServiceImpl debug = DebugServiceImpl.instance();
        if (debug != null) {
            debug.onClientTick();
        }
    }
}
