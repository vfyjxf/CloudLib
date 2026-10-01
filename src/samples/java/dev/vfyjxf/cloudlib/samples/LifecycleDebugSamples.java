package dev.vfyjxf.cloudlib.samples;

import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.debug.DebugOverlay;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionInfoCollector;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionProperty;

/**
 * Compile-only usage showcase for {@code docs/kb/15-lifecycle-debug.md}: teardown discipline,
 * parked subtrees and the inspection / DevTools surface.
 */
public final class LifecycleDebugSamples {

    private LifecycleDebugSamples() {}

    // region teardown

    /**
     * 15-lifecycle-debug: register every scoped resource against the onMount handle — repeating
     * timers take the disposer overload, and cleanup runs LIFO before {@code onUnmount} fires.
     */
    public static void scopedTeardown(WidgetGroup<Widget> panel) {
        panel.onMount((scene, context, handle) -> {
            scene.interval(20, () -> panel.setVisible(panel.visible()), handle::onCleanup);
            handle.onCleanup(() -> panel.removeStyleClass("live"));
        });
        panel.onUnmount(panel::clear);
    }

    /**
     * 15-lifecycle-debug: a detached widget is parked, not destroyed — the scene destroys it in the
     * render tail, so re-adding it in the same frame remounts it instead.
     */
    public static void parkedWidget(WidgetGroup<Widget> root, Widget panel) {
        root.remove(panel);
        if (panel.lifecycle().unmounted()) {
            root.addWidget(panel);
        }
    }

    /**
     * 15-lifecycle-debug: lifecycle-gate every accessor — {@code scene} and friends throw once the
     * widget is unmounted, so read the state first instead of guarding with a null check.
     */
    public static void guardedAccess(Widget panel) {
        if (panel.lifecycle().mounted()) {
            panel.scene().defer(() -> panel.addStyleClass("live"));
        }
    }

    // endregion

    // region inspection

    /**
     * 15-lifecycle-debug: debug state is authored on the widget, read by the tools — override
     * {@code collectInspectionInfo}, call super, and tag every value with a category.
     */
    public static void meterInspection(Widget meter) {
        InspectionInfoCollector collector = InspectionInfoCollector.from(meter);
        collector.addWithDefault("label", "fps", null, InspectionProperty.categoryData);
        if (collector.getByCategory(InspectionProperty.categoryLayout).isEmpty()) {
            collector.add("missingLayout", true, InspectionProperty.categoryLayout);
        }
    }

    /**
     * 15-lifecycle-debug: a custom widget exposes its own state through the same collector API; the
     * default value is what makes an unchanged property collapse in the details view.
     */
    static final class MeterWidget extends Widget {

        private int fill;

        @Override
        public void collectInspectionInfo(InspectionInfoCollector collector) {
            super.collectInspectionInfo(collector);
            collector.addWithDefault("fill", fill, 0, InspectionProperty.categoryData);
        }

        @Override
        public String inspectionTypeName() {
            return "Meter";
        }
    }

    // endregion

    // region devtools

    /**
     * 15-lifecycle-debug: DevTools is opt-in and development-only — {@code debugOverlay} is null
     * outside a dev client, and picking plus highlighting are separate switches.
     */
    public static void openDevTools(Scene scene) {
        DebugOverlay overlay = scene.debugOverlay();
        if (overlay == null) return;
        overlay.open();
        overlay.setInspectMode(true);
        overlay.setHighlightEnabled(true);
        overlay.select(null);
    }

    // endregion
}
