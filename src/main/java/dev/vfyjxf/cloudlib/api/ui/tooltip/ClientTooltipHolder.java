package dev.vfyjxf.cloudlib.api.ui.tooltip;

import dev.vfyjxf.cloudlib.util.Checks;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.world.inventory.tooltip.TooltipComponent;

/**
 * Bridges a pre-constructed, stateful {@link ClientTooltipComponent} (such as an
 * {@link InteractiveTooltipComponent}) through vanilla's {@link TooltipComponent} pipeline so the
 * exact same instance is shared between rendering and pinned pointer interaction.
 */
public record ClientTooltipHolder(ClientTooltipComponent client) implements TooltipComponent {

    public ClientTooltipHolder {
        Checks.checkNotNull(client, "client");
    }

    public boolean isInteractive() {
        return client instanceof InteractiveTooltipComponent interactive && interactive.isInteractive();
    }
}
