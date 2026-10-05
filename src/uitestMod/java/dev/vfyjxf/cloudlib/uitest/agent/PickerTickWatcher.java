package dev.vfyjxf.cloudlib.uitest.agent;

import dev.vfyjxf.cloudlib.uitest.UiTestConstants;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * The picker's tick pump: every client tick the armed picker looks at what the debug overlays have
 * selected, and turns the first new selection into a pick.
 *
 * <p>The subscriber belongs to {@code cloudlibuitest}, so it only exists while the harness mod is
 * loaded, and {@link ClientTickEvent.Post} runs on the client thread — the thread every
 * {@code Scene} and {@code Widget} read of the picker has to happen on.
 */
@EventBusSubscriber(modid = UiTestConstants.modId, value = Dist.CLIENT)
public final class PickerTickWatcher {

    private PickerTickWatcher() {}

    @SubscribeEvent
    @SuppressWarnings("PMD.UnusedFormalParameter") // the bus signature requires the event parameter
    public static void onClientTick(ClientTickEvent.Post event) {
        PickerServiceImpl picker = PickerServiceImpl.instance();
        if (picker != null) {
            picker.onTick();
        }
    }
}
