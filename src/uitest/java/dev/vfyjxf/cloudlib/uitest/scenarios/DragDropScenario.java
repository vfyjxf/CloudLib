package dev.vfyjxf.cloudlib.uitest.scenarios;

import dev.vfyjxf.cloudlib.api.math.FloatPos;
import dev.vfyjxf.cloudlib.api.math.Rect;
import dev.vfyjxf.cloudlib.api.ui.InputContext;
import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.base.Scene;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.drag.DragConsumer;
import dev.vfyjxf.cloudlib.api.ui.drag.DragContext;
import dev.vfyjxf.cloudlib.api.ui.drag.DragProvider;
import dev.vfyjxf.cloudlib.api.ui.drag.DraggableElement;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.ui.widget.ColumnWidget;
import dev.vfyjxf.cloudlib.ui.widget.RowWidget;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import dev.vfyjxf.cloudlib.uitest.api.Selectors;
import dev.vfyjxf.taffy.style.TaffyDimension;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.jspecify.annotations.Nullable;

import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.alignItemsFlexStart;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.flexShrink;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.padding;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.sizeOf;

/**
 * The drag path: a source widget, two drop zones, and the consumer that decides whether a drop
 * landed in one.
 *
 * <p>A drag in CloudLib is not an input event. The press only records a {@code DragContext}; the
 * drag really begins in the root's <em>render</em> hook, and only once the pointer is 3 px away
 * from where the context started. That is why the gesture is eight frames and why nothing here can
 * be asserted from a click: this scenario is the only place the threshold, the start, the per-frame
 * {@code onDrag} and the release-time {@code consume} are all observed.
 *
 * <p>Three drags run over the same source: one onto a zone widget, one onto raw coordinates inside
 * the other zone, and one onto empty space. The first two must be consumed and the third must not,
 * which is what makes the consumed flag an assertion rather than a coincidence.
 */
@ClientScenario(
    name = "cloudlib.dragDrop",
    group = "suite",
    tags = {"suite"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 30_000,
    scenarioTimeoutMs = 90_000
)
public final class DragDropScenario {

    private static final String sourceKey = "cloudlib.uitest.dragSource";

    private static final String zoneAKey = "cloudlib.uitest.dropZoneA";

    private static final String zoneBKey = "cloudlib.uitest.dropZoneB";

    /** Where the source sits, so the raw-coordinate drag can be aimed inside a zone deterministically. */
    private static final int rowLeft = 8;

    private static final int sourceTop = 8;

    private static final int sourceHeight = 40;

    private static final int rowGap = 8;

    private static final int zoneTop = sourceTop + sourceHeight + rowGap;

    private static final int zoneWidth = 120;

    private static final int zoneHeight = 40;

    /** The left edge of the second zone: the row's left inset plus one zone plus the gap. */
    private static final int zoneBLeft = rowLeft + zoneWidth + rowGap;

    /** The raw point the second drag drops at: the centre of the second zone. */
    private static final double zoneBPointX = zoneBLeft + (zoneWidth / 2.0);

    private static final double zoneBPointY = zoneTop + (zoneHeight / 2.0);

    public void define(ScenarioBuilder build) {
        DragState state = new DragState();
        build.guiScale(2).log("dragDrop: the render-hook drag threshold, consume and drop")
                .openScreen(() -> new DragScreen(state)).awaitScreen(DragScreen.class)
                .checkExists(Selectors.byKey(sourceKey)).checkExists(Selectors.byKey(zoneAKey))
                .checkExists(Selectors.byKey(zoneBKey))

                .group(
                    "onto a zone widget",
                    () -> build.drag(Selectors.byKey(sourceKey), Selectors.byKey(zoneAKey))
                            .checkEquals("the drag started once", 1, () -> state.element.starts)
                            .check("onDrag ran on a frame", () -> state.element.drags > 0)
                            .checkEquals("the drag ended once", 1, () -> state.element.ends)
                            .check("the drop onto zone A was consumed", () -> state.element.lastConsumed)
                            .check("the consumer saw the drop in zone A", () -> state.lastConsumedZone == zoneA)
                            .check("the source was left not dragging", () -> !state.source.dragging())
                )

                .group(
                    "onto raw coordinates in zone B",
                    () -> build
                            .check(
                                "the raw drop point really is inside zone B",
                                () -> state.zoneBW.absoluteBounds().contains(zoneBPointX, zoneBPointY)
                            ).dragTo(Selectors.byKey(sourceKey), zoneBPointX, zoneBPointY)
                            .checkEquals("the second drag started", 2, () -> state.element.starts)
                            .checkEquals("the second drag ended", 2, () -> state.element.ends)
                            .check("the drop onto zone B was consumed", () -> state.element.lastConsumed)
                            .check("the consumer saw the drop in zone B", () -> state.lastConsumedZone == zoneB)
                            .check("the source was left not dragging again", () -> !state.source.dragging())
                )

                .group(
                    "onto empty space",
                    () -> build.dragTo(Selectors.byKey(sourceKey), 2, 2)
                            .checkEquals("the third drag started", 3, () -> state.element.starts)
                            .checkEquals("the third drag ended", 3, () -> state.element.ends)
                            .check("the drop outside every zone was not consumed", () -> !state.element.lastConsumed)
                            .checkEquals("the consumer refused the drop", 0, () -> state.lastConsumedZone)
                )

                .screenshot("dragDrop").checkCaptured("dragDrop")
                .teardown(() -> Minecraft.getInstance().setScreen(null));
    }

    /** Sentinel for "the consumer refused this drop". */
    private static final int zoneA = 1;

    private static final int zoneB = 2;

    /** Everything the scenario asserts on, filled by the screen it opens. */
    static final class DragState {

        private final RecordingDraggable element = new RecordingDraggable();

        private Widget source;

        private Widget zoneAW;

        private Widget zoneBW;

        private int lastConsumedZone;
    }

    /**
     * One column holding a drag source above two zone widgets.
     *
     * <p>The drag endpoints are performers on the scene root, not widgets: {@code DraggableManager}
     * asks the root for both a {@code DragProvider} and a {@code DragConsumer}, so a provider
     * registered on the source widget would never be consulted.
     */
    static final class DragScreen extends BasicScreen {

        private final DragState state;

        DragScreen(DragState state) {
            this.state = state;
            ColumnWidget column = ColumnWidget.create(8);
            column.useStyle(UIStyle.of(alignItemsFlexStart(), padding(8), sizeOf(TaffyDimension.percent(1f))));

            Widget source = new Widget();
            source.setKey(sourceKey);
            source.useStyle(UIStyle.of(sizeOf(zoneWidth, 40), flexShrink(0)));
            state.source = source;
            column.addWidget(source);

            RowWidget zones = RowWidget.create(8);
            zones.useStyle(UIStyle.of(flexShrink(0)));
            Widget zoneAWidget = new Widget();
            zoneAWidget.setKey(zoneAKey);
            zoneAWidget.useStyle(UIStyle.of(sizeOf(zoneWidth, zoneHeight), flexShrink(0)));
            Widget zoneBWidget = new Widget();
            zoneBWidget.setKey(zoneBKey);
            zoneBWidget.useStyle(UIStyle.of(sizeOf(zoneWidth, zoneHeight), flexShrink(0)));
            zones.addWidget(zoneAWidget);
            zones.addWidget(zoneBWidget);
            column.addWidget(zones);

            state.zoneAW = zoneAWidget;
            state.zoneBW = zoneBWidget;
            state.element.setWidget(source);
            mainGroup().addWidget(column);
        }

        /**
         * Registers the drag endpoints after the tree is mounted.
         *
         * <p>A performer belongs to the scene's container, and a widget reaches it through
         * {@code scene()}, which is only legal while the widget is mounted — so this cannot happen
         * in the constructor. {@code init} is the first point where the root is mounted, and the
         * {@code DraggableManager} looks the performers up lazily, on each press.
         */
        @Override
        protected void init() {
            super.init();
            registerDragPerformers(state);
        }

        private void registerDragPerformers(DragState state) {
            mainGroup().addWeakPerformer(DragProvider.scenario, new DragProvider() {

                @Override
                public boolean draggable(@Nullable Scene scene, InputContext input, DragContext dragContext) {
                    return state.source.isMouseOver(input);
                }

                @Override
                public @Nullable DraggableElement<?> getDraggableElement(
                    @Nullable Scene scene,
                    InputContext input,
                    DragContext dragContext
                ) {
                    return state.source.isMouseOver(input) ? state.element : null;
                }
            }, state.source);

            mainGroup().addWeakPerformer(DragConsumer.scenario, new DragConsumer() {

                @Override
                public boolean consume(DraggableElement<?> element, DragContext context) {
                    int zone = zoneAt(state, context.getCurrent());
                    state.lastConsumedZone = zone;
                    return zone != 0;
                }
            }, state.source);
        }

        /** Which zone holds the point: {@link DragDropScenario#zoneA}, {@code zoneB}, or {@code 0}. */
        private static int zoneAt(DragState state, FloatPos point) {
            if (inZone(state.zoneAW, point)) return zoneA;
            if (inZone(state.zoneBW, point)) return zoneB;
            return 0;
        }

        private static boolean inZone(Widget zone, FloatPos point) {
            Rect bounds = zone.absoluteBounds();
            return bounds.contains(point.x(), point.y());
        }
    }

    /**
     * A draggable element that forwards to the plain one and records what the manager did to it, so
     * the scenario can tell "the drag really started" from "the pointer moved".
     */
    static final class RecordingDraggable implements DraggableElement<Widget> {

        private @Nullable Widget widget;

        private @Nullable DraggableElement<Widget> delegate;

        private int starts;

        private int drags;

        private int ends;

        private boolean lastConsumed;

        void setWidget(Widget widget) {
            this.widget = widget;
        }

        @Override
        public void dragStart(InputContext input, DragContext context) {
            starts++;
            delegate().dragStart(input, context);
        }

        @Override
        public void onDrag(double mouseX, double mouseY, DragContext context) {
            drags++;
            delegate().onDrag(mouseX, mouseY, context);
        }

        @Override
        public void dragEnd(InputContext input, DragContext context, double deltaX, double deltaY, boolean consumed) {
            ends++;
            lastConsumed = consumed;
            delegate().dragEnd(input, context, deltaX, deltaY, consumed);
        }

        @Override
        public Widget value() {
            return requireWidget();
        }

        @Override
        public Rect originalBounds() {
            return delegate().originalBounds();
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks) {
            delegate().render(graphics, mouseX, mouseY, partialTicks);
        }

        private DraggableElement<Widget> delegate() {
            DraggableElement<Widget> current = delegate;
            if (current == null) {
                // built on the first drag, not in the constructor: the plain element captures the
                // widget's bounds, and before the first layout pass a widget has none
                current = DraggableElement.draggable(requireWidget());
                delegate = current;
            }
            return current;
        }

        private Widget requireWidget() {
            Widget current = widget;
            if (current == null) {
                throw new IllegalStateException("the recording draggable has no widget yet");
            }
            return current;
        }
    }
}
