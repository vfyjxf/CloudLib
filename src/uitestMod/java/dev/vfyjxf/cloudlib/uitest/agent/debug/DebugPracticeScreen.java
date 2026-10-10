package dev.vfyjxf.cloudlib.uitest.agent.debug;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The practice target for the agent debug playbook ([10-agent-debug-playbook.md]): a plain screen
 * whose counter text does not behave as designed. The defect in this class is deliberate — it
 * exists so a debugging session over the agent surface has something realistic to chase, and it
 * must NOT be fixed. A drill boots {@code runAgentClient -PclPractice=true} and asks a subagent
 * for the root cause and the evidence chain, not a patch.
 *
 * <p>The design contract the implementation fails: the rendered line should count up once per
 * second while the screen is open.
 */
public final class DebugPracticeScreen extends Screen {

    /** Counts the ticks this screen has been open. */
    private int count;

    /** The count the label was rendered against. */
    private int shownCount;

    /** The rendered line. */
    private String label = "";

    public DebugPracticeScreen() {
        super(Component.literal("Agent debug practice"));
    }

    @Override
    protected void init() {
        shownCount = count;
        refreshLabel();
    }

    @Override
    public void tick() {
        count++;
        refreshLabel();
    }

    private void refreshLabel() {
        label = "Count: " + shownCount;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, label, width / 2, height / 2 - 6, 0xFFFFFFFF);
        graphics.drawCenteredString(font, "should count up once per second", width / 2, height / 2 + 10, 0xFFAAAAAA);
    }
}
