package dev.vfyjxf.cloudlib.samples;

import dev.vfyjxf.cloudlib.api.text.RichText;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.ui.Textures;
import dev.vfyjxf.cloudlib.ui.widget.ButtonWidget;
import dev.vfyjxf.cloudlib.ui.widget.ColumnWidget;
import dev.vfyjxf.cloudlib.ui.widget.DividerWidget;
import dev.vfyjxf.cloudlib.ui.widget.HealthPlateWidget;
import dev.vfyjxf.cloudlib.ui.widget.IconRenderMode;
import dev.vfyjxf.cloudlib.ui.widget.IconRowWidget;
import dev.vfyjxf.cloudlib.ui.widget.ImageWidget;
import dev.vfyjxf.cloudlib.ui.widget.InfoBarWidget;
import dev.vfyjxf.cloudlib.ui.widget.KVRowWidget;
import dev.vfyjxf.cloudlib.ui.widget.LabelWidget;
import dev.vfyjxf.cloudlib.ui.widget.PanelWidget;
import dev.vfyjxf.cloudlib.ui.widget.ProgressBarWidget;
import dev.vfyjxf.cloudlib.ui.widget.RowWidget;
import dev.vfyjxf.cloudlib.ui.widget.SectionHeaderWidget;
import dev.vfyjxf.cloudlib.ui.widget.SliderWidget;
import dev.vfyjxf.cloudlib.ui.widget.SpacerWidget;
import dev.vfyjxf.cloudlib.ui.widget.TextFieldWidget;
import dev.vfyjxf.cloudlib.ui.widget.ToggleWidget;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.function.DoubleSupplier;

/**
 * Compile-only usage showcase for {@code docs/kb/13-ready-widgets.md}: the ready-made
 * control library — containers, text and input widgets, indicators and media boxes.
 */
public final class ReadyWidgetSamples {

    private ReadyWidgetSamples() {}

    // region composition

    /**
     * 13-ready-widgets: every control is a plain tree node — build it with the static factory,
     * configure it with fluent setters and hand it to {@code addWidget}/{@code addChild}.
     */
    public static PanelWidget panelOfChildren() {
        ColumnWidget body = ColumnWidget.create(4);
        body.addWidget(SectionHeaderWidget.of(RichText.of("Settings")));
        body.addWidget(DividerWidget.horizontal());
        RowWidget actions = RowWidget.create(6);
        actions.addWidget(ButtonWidget.of("Apply", () -> body.addStyleClass("applied")).setEnabled(true));
        actions.addWidget(SpacerWidget.create());
        body.addWidget(actions);
        body.addWidget(KVRowWidget.of("Volume", "40"));
        body.addWidget(LabelWidget.of("Hint").setAlign(LabelWidget.TextAlign.center));
        PanelWidget panel = PanelWidget.create("Demo").setContentPadding(6);
        panel.addChild(body);
        return panel;
    }

    // endregion

    // region input

    /**
     * 13-ready-widgets: event callbacks are registration-time setters, not listeners you add —
     * {@code onValueChanged}/{@code onTextChanged}/{@code onToggle} each replace the previous one.
     */
    public static Widget wireInputs(TextFieldWidget search, SliderWidget volume, ToggleWidget mute) {
        search.setPlaceholder("filter").setMaxLength(32).onTextChanged(text -> search.addStyleClass("dirty"));
        search.onEnterPressed(text -> search.addStyleClass("submitted"));
        volume.setRange(0, 100).setStep(5).onValueChanged(value -> mute.setToggled(value <= 0));
        mute.onToggle(muted -> volume.setStep(muted ? 100 : 5));
        return volume;
    }

    // endregion

    // region live values

    /**
     * 13-ready-widgets: anything that changes on its own takes a supplier, re-read every render —
     * no setter call and no relayout moves the bar.
     */
    public static ColumnWidget liveReadouts(DoubleSupplier fraction, List<ItemStack> drops, LivingEntity target) {
        ColumnWidget column = ColumnWidget.create(2);
        column.addWidget(
            InfoBarWidget.segmented(
                List.of(
                    InfoBarWidget.Segment.of(fraction, InfoBarWidget.styleWarn),
                    InfoBarWidget.Segment.of(0.1, InfoBarWidget.styleInfo)
                )
            )
        );
        column.addWidget(ProgressBarWidget.create(fraction).setDirection(ProgressBarWidget.Direction.rightToLeft));
        column.addWidget(IconRowWidget.items(drops, 6).iconMode(IconRenderMode.flat).slotBacked(true));
        column.addWidget(HealthPlateWidget.of(target).setShowArmor(true).setShowPercentage(false));
        return column;
    }

    // endregion

    // region media

    /**
     * 13-ready-widgets: an image takes any {@code VisualTexture} — the shared pixel-art set lives in
     * {@code dev.vfyjxf.cloudlib.ui.Textures}, and a sized texture seeds the widget's own size.
     */
    public static PanelWidget imageAndTexture() {
        RowWidget row = RowWidget.create(4);
        row.addWidget(ImageWidget.of(Textures.frame).setPreserveAspectRatio(true));
        row.addWidget(DividerWidget.vertical().setThickness(1));
        row.addWidget(ImageWidget.empty().setTexture(Textures.Switch.on));
        PanelWidget panel = PanelWidget.create();
        panel.addChild(row);
        return panel;
    }

    // endregion
}
