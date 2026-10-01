package dev.vfyjxf.cloudlib.uitest.support;

import dev.vfyjxf.cloudlib.api.plugin.CloudLibClientPlugin;
import dev.vfyjxf.cloudlib.api.plugin.PluginMarker;
import dev.vfyjxf.cloudlib.api.register.ui.OverlayRegister;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.overlay.OverlayEntry;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.util.Namespace;
import dev.vfyjxf.cloudlib.uitest.UiTestConstants;
import net.minecraft.client.gui.screens.ChatScreen;

import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.flexShrink;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.sizeOf;

/**
 * The harness's own overlay entry, and the only reason a vanilla screen in a harness run carries a
 * CloudLib widget at all.
 *
 * <p>CloudLib keeps a standalone {@code Scene} for every screen that is not a {@code BasicScreen},
 * driven by {@code OverlayEventHandler}: created on a client tick, refreshed, and given hover from
 * {@code ScreenEvent.Render.Post} on every frame. That scene contains only what was registered
 * through this plugin seam, so with nothing registered it is an empty tree and nothing about the
 * per-frame path can be asserted. Registering one probe widget for {@code ChatScreen} is what makes
 * the path observable — a {@code Scene} that reports {@code hovered()} for a widget under the
 * scripted pointer proves the frame hook really ran.
 *
 * <p>It is a harness-mod plugin, discovered by the same annotation scan as any other client plugin,
 * and the provider refuses every screen but {@code ChatScreen}, so no other harness or dev screen
 * sees it.
 *
 * <p>It lives in the scenario source set rather than the engine, and that placement is load-bearing:
 * the unit-test executor puts the engine on its classpath, and {@code PluginLoaderTest} counts the
 * {@code @PluginMarker} plugins it finds — an engine-resident plugin turns that test red. The
 * scenario source set is a mod folder of the harness run and nothing else, so the plugin is only
 * ever discovered there.
 */
@PluginMarker
public final class UiTestOverlayPlugin implements CloudLibClientPlugin {

    /** The overlay entry's id, unique across the plugin set. */
    public static final String overlayId = "cloudlibuitest:probe";

    /** The key the probe widget carries, for the scenario's selector. */
    public static final String widgetKey = "cloudlib.uitest.overlayProbe";

    /** The probe widget's fixed size, so its bounds do not depend on the layout engine's defaults. */
    public static final int widgetWidth = 40;

    /** The probe widget's fixed height. */
    public static final int widgetHeight = 20;

    @Override
    public Namespace pluginId() {
        return Namespace.of(UiTestConstants.modId, "overlay_plugin");
    }

    @Override
    public void registerOverlay(OverlayRegister register) {
        register.register(OverlayEntry.screen(overlayId, context -> {
            if (!context.is(ChatScreen.class)) {
                return null;
            }
            Widget widget = new Widget();
            widget.setKey(widgetKey);
            widget.useStyle(UIStyle.of(sizeOf(widgetWidth, widgetHeight), flexShrink(0)));
            return widget;
        }));
    }
}
