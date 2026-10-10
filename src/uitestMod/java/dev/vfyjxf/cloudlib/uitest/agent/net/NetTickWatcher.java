package dev.vfyjxf.cloudlib.uitest.agent.net;

import dev.vfyjxf.cloudlib.uitest.UiTestConstants;
import dev.vfyjxf.cloudlib.uitest.agent.AgentServices;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * The {@code /net} namespace's tick pump: once per client tick it publishes the tick every recorded
 * event is stamped with, and harvests the scopes whose TTL has lapsed.
 *
 * <p>The subscriber belongs to {@code cloudlibuitest}, so it only exists while the harness mod is
 * loaded, and {@link ClientTickEvent.Post} runs on the client thread — the thread every read of the
 * client's own objects is allowed on. The pump is the reason the payload seam can be stamped without
 * touching the client: the seam runs on whichever network thread delivered the payload and only
 * reads the value published here.
 *
 * <p>It also asks the shared scope registry to expire what has gone stale, so this namespace keeps
 * its own TTL contract even in a client where no other agent namespace is loaded. Reaping twice in a
 * tick — the debug namespace's pump does the same — costs one pass over a usually empty map and
 * cannot double-fire a reap, because the registry removes the entry under its lock before calling
 * any listener.
 */
@EventBusSubscriber(modid = UiTestConstants.modId, value = Dist.CLIENT)
public final class NetTickWatcher {

    private NetTickWatcher() {}

    @SubscribeEvent
    @SuppressWarnings("PMD.UnusedFormalParameter") // the bus signature requires the event parameter
    public static void onClientTick(ClientTickEvent.Post event) {
        NetProbe.shared().onClientTick();
        AgentServices.scopes().expireAll();
    }
}
