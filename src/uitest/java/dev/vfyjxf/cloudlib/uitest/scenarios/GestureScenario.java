package dev.vfyjxf.cloudlib.uitest.scenarios;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vfyjxf.cloudlib.api.event.EventDispatch;
import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.scroll.ScrollDirection;
import dev.vfyjxf.cloudlib.api.ui.scroll.ScrollState;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.ui.widget.ColumnWidget;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import dev.vfyjxf.cloudlib.uitest.api.Selectors;
import dev.vfyjxf.taffy.style.TaffyDimension;
import net.minecraft.client.Minecraft;

import static dev.vfyjxf.cloudlib.api.ui.effect.UIEffects.scrollable;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.alignItemsFlexStart;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.flexColumn;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.flexShrink;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.padding;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.sizeOf;

/**
 * The gestures the harness could dispatch but that no run had ever exercised: a double click, a
 * click with shift really held, a wheel scroll over a scrolling list, and a text replacement
 * through Ctrl+A.
 *
 * <p>Each gesture needs a different seam, which is why they share one screen. A double click is
 * only a double click because {@code Scene.mouseReleased} counts consecutive releases on the same
 * widget inside the wall-clock threshold; shift is not in the event payload at all, so it can only
 * be observed through vanilla's static modifier read, which {@code ScreenModifierMixin} routes
 * through {@code KeyState}; a wheel event has to bubble from the hit-tested child to the group that
 * carries the {@code ScrollEffect}; and Ctrl+A is the modifier seam again, this time driving a
 * widget's own key handler.
 *
 * <p>The text field is purpose-made rather than {@code TextFieldWidget}: the ready-made field has
 * no selection model at all, so Ctrl+A cannot mean anything to it. The screen is otherwise built
 * from ready-made widgets, and the pointer, the wheel and the characters all travel the real
 * driver and the real dispatch path.
 */
@ClientScenario(
    name = "cloudlib.gestures",
    group = "suite",
    tags = {"suite"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 30_000,
    scenarioTimeoutMs = 90_000
)
public final class GestureScenario {

    private static final String doubleClickKey = "cloudlib.uitest.doubleClickTarget";

    private static final String shiftKey = "cloudlib.uitest.shiftTarget";

    private static final String scrollKey = "cloudlib.uitest.scrollList";

    private static final String fieldKey = "cloudlib.uitest.typingField";

    /** The text the field starts with, so a replacement has something to replace. */
    private static final String seededText = "original";

    private static final String typedText = "replaced";

    public void define(ScenarioBuilder build) {
        GestureState state = new GestureState();
        build.guiScale(2).log("gestures: double click, shift click, wheel scroll and Ctrl+A replacement")
                .openScreen(() -> new GestureScreen(state)).awaitScreen(GestureScreen.class)
                .checkExists(Selectors.byKey(doubleClickKey)).checkExists(Selectors.byKey(shiftKey))
                .checkExists(Selectors.byKey(scrollKey)).checkExists(Selectors.byKey(fieldKey))
                .checkEquals("the field starts seeded", seededText, () -> state.field.value())

                .group(
                    "double click",
                    () -> build.click(Selectors.byKey(doubleClickKey))
                            .checkEquals("one click counts as one", 1, () -> state.clickCount[0]).waitMs(600)
                            .doubleClick(Selectors.byKey(doubleClickKey))
                            .checkEquals("the second click counts as two", 2, () -> state.clickCount[0])
                )

                .group(
                    "shift click",
                    () -> build.click(Selectors.byKey(shiftKey))
                            .checkEquals("a plain click is not a shift click", 0, () -> state.shiftClicks[0])
                            .checkEquals("a plain click is counted as plain", 1, () -> state.plainClicks[0])
                            .shiftClick(Selectors.byKey(shiftKey))
                            .checkEquals("the shift click was seen with shift held", 1, () -> state.shiftClicks[0])
                            .checkEquals("the shift click did not count as plain", 1, () -> state.plainClicks[0])
                )

                .group(
                    "wheel scroll",
                    () -> build.scroll(Selectors.byKey(scrollKey), -3)
                            .check("the list scrolled down", () -> state.scroll.scrollY() > 0)
                            .checkEquals("the wheel delta became the scroll offset", 30f, () -> state.scroll.scrollY())
                            .scroll(Selectors.byKey(scrollKey), 3)
                            .check("scrolling back up returns to the origin", () -> state.scroll.scrollY() == 0f)
                )

                .group(
                    "type into",
                    () -> build.focus(Selectors.byKey(fieldKey)).checkFocused(Selectors.byKey(fieldKey))
                            .typeInto(Selectors.byKey(fieldKey), typedText).checkEquals(
                                "Ctrl+A plus typing replaced the whole value",
                                typedText,
                                () -> state.field.value()
                            )
                )

                .screenshot("gestures").checkCaptured("gestures")
                .teardown(() -> Minecraft.getInstance().setScreen(null));
    }

    /** Everything the scenario asserts on, filled by the screen it opens. */
    static final class GestureState {

        private final int[] clickCount = new int[1];

        private final int[] shiftClicks = new int[1];

        private final int[] plainClicks = new int[1];

        private ScrollState scroll;

        private TypingFieldWidget field;
    }

    /** One column of probe widgets, each with a fixed size so the tree and the hits are stable. */
    static final class GestureScreen extends BasicScreen {

        GestureScreen(GestureState state) {
            ColumnWidget column = ColumnWidget.create(8);
            column.useStyle(UIStyle.of(alignItemsFlexStart(), padding(8), sizeOf(TaffyDimension.percent(1f))));
            column.addWidget(clickProbe(state));
            column.addWidget(shiftProbe(state));
            column.addWidget(scrollList(state));
            TypingFieldWidget field = new TypingFieldWidget(seededText);
            field.setKey(fieldKey);
            field.useStyle(UIStyle.of(sizeOf(200, 20), flexShrink(0)));
            state.field = field;
            column.addWidget(field);
            mainGroup().addWidget(column);
        }

        private static Widget clickProbe(GestureState state) {
            Widget probe = new Widget();
            probe.setKey(doubleClickKey);
            probe.useStyle(UIStyle.of(sizeOf(160, 20), flexShrink(0)));
            probe.onMouseClick((input, clickCount, context) -> {
                state.clickCount[0] = clickCount;
                return EventDispatch.consumed;
            });
            return probe;
        }

        private static Widget shiftProbe(GestureState state) {
            Widget probe = new Widget();
            probe.setKey(shiftKey);
            probe.useStyle(UIStyle.of(sizeOf(160, 20), flexShrink(0)));
            probe.onMouseClick((input, clickCount, context) -> {
                if (input.isShiftDown()) {
                    state.shiftClicks[0]++;
                } else {
                    state.plainClicks[0]++;
                }
                return EventDispatch.consumed;
            });
            return probe;
        }

        /**
         * A group taller than its viewport, with the effect that turns a wheel event into scroll
         * offset. Smooth scrolling is off so the offset is the one the event asked for, which makes
         * the assertion about the event and not about the animation.
         */
        private static WidgetGroup<Widget> scrollList(GestureState state) {
            ScrollState scroll = ScrollState.create(ScrollDirection.vertical).scrollSpeed(10).smooth(false);
            state.scroll = scroll;
            WidgetGroup<Widget> list = new WidgetGroup<>();
            list.setKey(scrollKey);
            list.useStyle(UIStyle.of(flexColumn(), sizeOf(200, 60), flexShrink(0)));
            list.useEffect(scrollable(scroll));
            for (int i = 0; i < 6; i++) {
                Widget row = new Widget();
                row.useStyle(UIStyle.of(sizeOf(200, 40), flexShrink(0)));
                list.addWidget(row);
            }
            return list;
        }
    }

    /**
     * A text field with the one feature {@code typeInto} needs and the ready-made field lacks: a
     * selection, and the Ctrl+A that selects everything.
     */
    static final class TypingFieldWidget extends Widget {

        private final StringBuilder value;

        private int caret;

        private int selectionStart = -1;

        TypingFieldWidget(String initial) {
            this.value = new StringBuilder(initial);
            this.caret = initial.length();
            setFocusable(true);
            onKeyPressed((input, context) -> {
                if (!focused()) return EventDispatch.pass;
                int keyCode = input.key().getValue();
                if (input.isCtrlDown() && keyCode == InputConstants.KEY_A) {
                    selectAll();
                    return EventDispatch.consumed;
                }
                if (keyCode == InputConstants.KEY_BACKSPACE) {
                    deleteBackwards();
                    return EventDispatch.consumed;
                }
                return EventDispatch.consumed;
            });
            onCharTyped((codePoint, modifiers, context) -> {
                if (!focused()) return EventDispatch.pass;
                insert(codePoint);
                return EventDispatch.consumed;
            });
        }

        String value() {
            return value.toString();
        }

        private void selectAll() {
            selectionStart = 0;
            caret = value.length();
        }

        private void deleteBackwards() {
            if (hasSelection()) {
                value.delete(selectionStart, caret);
                caret = selectionStart;
                selectionStart = -1;
                return;
            }
            if (caret > 0) {
                value.deleteCharAt(caret - 1);
                caret--;
            }
        }

        private void insert(char codePoint) {
            if (Character.isISOControl(codePoint)) return;
            if (hasSelection()) {
                value.delete(selectionStart, caret);
                caret = selectionStart;
                selectionStart = -1;
            }
            value.insert(caret, codePoint);
            caret++;
        }

        private boolean hasSelection() {
            return selectionStart >= 0 && selectionStart != caret;
        }
    }
}
