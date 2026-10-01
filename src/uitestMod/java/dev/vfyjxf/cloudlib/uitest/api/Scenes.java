package dev.vfyjxf.cloudlib.uitest.api;

import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.SceneHost;
import dev.vfyjxf.cloudlib.api.ui.base.host.ScreenSceneHost;
import dev.vfyjxf.cloudlib.ui.overlay.OverlayApiImpl;
import net.minecraft.client.gui.screens.Screen;
import org.jspecify.annotations.Nullable;

/**
 * Finds the CloudLib scene behind a screen.
 *
 * <p>A {@code BasicScreen} owns its scene privately, so the only way in from outside is to ask the
 * live scene registry which scene's host wraps this screen.
 *
 * <p>A vanilla or third-party screen has no {@code BasicScreen} scene, but CloudLib's
 * {@code OverlayEventHandler} keeps a standalone scene for it. That scene is hostable the same way
 * — {@code SceneHost.of} builds a {@link ScreenSceneHost} for it too — so the registry walk would
 * already find it; {@link #overlaySceneOf} is preferred because it asks the overlay handler
 * directly and therefore does not depend on the registry's enumeration order.
 */
public final class Scenes {

    private Scenes() {}

    /** The mounted scene hosted by the given screen, or {@code null} when there is none. */
    public static @Nullable Scene sceneOf(@Nullable Screen screen) {
        if (screen == null) return null;
        Scene overlay = overlaySceneOf(screen);
        if (overlay != null) return overlay;
        for (Scene scene : Scene.liveScenes()) {
            if (!scene.root().lifecycle().mounted()) continue;
            SceneHost host = scene.context().host();
            if (host instanceof ScreenSceneHost screenHost && screenHost.screen() == screen) {
                return scene;
            }
        }
        return null;
    }

    /** The mounted scene hosted by the given screen. */
    public static Scene sceneOrThrow(@Nullable Screen screen) {
        Scene scene = sceneOf(screen);
        if (scene == null) {
            throw new IllegalStateException("no mounted CloudLib scene behind screen " + screen);
        }
        return scene;
    }

    /**
     * The overlay scene {@code OverlayEventHandler} keeps for the given screen, or {@code null}
     * when the screen has none.
     *
     * <p>It exists only for screens that are not a {@code BasicScreen}: those handle their own
     * overlays inside their own scene, and the handler clears its global scene for them.
     */
    public static @Nullable Scene overlaySceneOf(@Nullable Screen screen) {
        if (screen == null) return null;
        OverlayApiImpl api = OverlayApiImpl.instance();
        if (api == null) return null;
        Scene overlay = api.activeOverlayScene();
        if (overlay == null || !overlay.root().lifecycle().mounted()) return null;
        SceneHost host = overlay.context().host();
        if (host instanceof ScreenSceneHost screenHost && screenHost.screen() == screen) {
            return overlay;
        }
        return null;
    }
}
