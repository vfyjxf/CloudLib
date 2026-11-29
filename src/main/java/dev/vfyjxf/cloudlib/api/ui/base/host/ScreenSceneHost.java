package dev.vfyjxf.cloudlib.api.ui.base.host;

import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.base.SceneHost;
import dev.vfyjxf.cloudlib.api.ui.base.UiDensityPolicy;
import dev.vfyjxf.cloudlib.api.ui.base.UiViewportScale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;

/**
 * A scene host for a Minecraft screen.
 * <p>
 * When hosting a {@link BasicScreen}, logical dimensions and density scale automatically track
 * that screen's {@link UiViewportScale}. Non-CloudLib screens continue to report raw Minecraft
 * GUI-scaled dimensions unchanged.
 */
public record ScreenSceneHost(Screen screen) implements SceneHost {

    @Override
    public Font font() {
        return screen.font;
    }

    @Override
    public int width() {
        if (screen instanceof BasicScreen basicScreen) {
            return basicScreen.logicalWidth();
        }
        return screen.width;
    }

    @Override
    public int height() {
        if (screen instanceof BasicScreen basicScreen) {
            return basicScreen.logicalHeight();
        }
        return screen.height;
    }

    @Override
    public UiDensityPolicy densityPolicy() {
        if (screen instanceof BasicScreen basicScreen) {
            return basicScreen.densityPolicy();
        }
        return UiDensityPolicy.followVanilla();
    }

    @Override
    public UiViewportScale viewportScale() {
        if (screen instanceof BasicScreen basicScreen) {
            return basicScreen.viewportScale();
        }
        return UiViewportScale.resolveWindow(UiDensityPolicy.followVanilla(), screen.width, screen.height);
    }
}
