package dev.vfyjxf.cloudlib.api.ui.base.host;

import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.base.SceneHost;
import dev.vfyjxf.cloudlib.api.ui.base.UiDensityPolicy;
import dev.vfyjxf.cloudlib.api.ui.base.UiViewportScale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;

import java.util.Objects;

public class GlobalSceneHost implements SceneHost {

    private final UiDensityPolicy densityPolicy;

    public GlobalSceneHost() {
        this(UiDensityPolicy.followVanilla());
    }

    public GlobalSceneHost(UiDensityPolicy densityPolicy) {
        this.densityPolicy = Objects.requireNonNull(densityPolicy, "densityPolicy");
    }

    @Override
    public Font font() {
        var mc = Minecraft.getInstance();
        Screen screen = mc.screen;
        if (screen == null) return mc.font;
        else return screen.font;
    }

    @Override
    public int width() {
        if (!densityPolicy.followsVanilla()) {
            return viewportScale().logicalWidth();
        }
        var mc = Minecraft.getInstance();
        Screen screen = mc.screen;
        if (screen == null) return mc.getWindow().getGuiScaledWidth();
        if (screen instanceof BasicScreen basicScreen) return basicScreen.logicalWidth();
        return screen.width;
    }

    @Override
    public int height() {
        if (!densityPolicy.followsVanilla()) {
            return viewportScale().logicalHeight();
        }
        var mc = Minecraft.getInstance();
        Screen screen = mc.screen;
        if (screen == null) return mc.getWindow().getGuiScaledHeight();
        if (screen instanceof BasicScreen basicScreen) return basicScreen.logicalHeight();
        return screen.height;
    }

    @Override
    public UiDensityPolicy densityPolicy() {
        return densityPolicy;
    }

    @Override
    public UiViewportScale viewportScale() {
        if (!densityPolicy.followsVanilla()) {
            return UiViewportScale.resolveWindow(densityPolicy);
        }
        var mc = Minecraft.getInstance();
        Screen screen = mc != null ? mc.screen : null;
        if (screen instanceof BasicScreen basicScreen) {
            return basicScreen.viewportScale();
        }
        int fallbackW = screen != null ? screen.width : 1;
        int fallbackH = screen != null ? screen.height : 1;
        return UiViewportScale.resolveWindow(UiDensityPolicy.followVanilla(), fallbackW, fallbackH);
    }
}
