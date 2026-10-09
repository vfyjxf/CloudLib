package dev.vfyjxf.cloudlib.uitest.agent.debug;

import dev.vfyjxf.cloudlib.uitest.UiTestConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Opens the {@link DebugPracticeScreen} for a debugging drill: when the client was launched with
 * {@code -Dcloudlib.agent.practice=true} (`runAgentClient -PclPractice=true`), the first tick that
 * lands on the title screen swaps in the practice screen and this opener retires itself. With the
 * property absent nothing happens, so ordinary runs never see the fixture.
 */
@EventBusSubscriber(modid = UiTestConstants.modId, value = Dist.CLIENT)
public final class DebugPracticeOpener {

    /** The system property that arms the one-shot open. */
    private static final String practiceProperty = "cloudlib.agent.practice";

    private static boolean opened;

    private DebugPracticeOpener() {}

    @SubscribeEvent
    @SuppressWarnings("PMD.UnusedFormalParameter") // the bus signature requires the event parameter
    public static void onClientTick(ClientTickEvent.Post event) {
        if (opened || !Boolean.getBoolean(practiceProperty)) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            return;
        }
        // A fresh game directory shows the accessibility onboarding before the title screen; both
        // count as "the client reached the menu".
        if (minecraft.screen instanceof TitleScreen || minecraft.screen instanceof AccessibilityOnboardingScreen) {
            opened = true;
            minecraft.setScreen(new DebugPracticeScreen());
        }
    }
}
