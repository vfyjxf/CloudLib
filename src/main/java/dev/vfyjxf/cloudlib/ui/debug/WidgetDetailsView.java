package dev.vfyjxf.cloudlib.ui.debug;

import dev.vfyjxf.cloudlib.api.math.Pos;
import dev.vfyjxf.cloudlib.api.ui.base.Widget;
import dev.vfyjxf.cloudlib.api.ui.base.WidgetGroup;
import dev.vfyjxf.cloudlib.api.ui.canvas.SceneCanvas;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionInfoCollector;
import dev.vfyjxf.cloudlib.api.ui.debug.InspectionProperty;
import dev.vfyjxf.cloudlib.api.ui.scroll.ScrollDirection;
import dev.vfyjxf.cloudlib.api.ui.scroll.ScrollState;
import dev.vfyjxf.cloudlib.api.ui.style.StyleContext;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyles;
import dev.vfyjxf.cloudlib.api.ui.texture.ColorTexture;
import dev.vfyjxf.cloudlib.api.ui.texture.VisualTexture;
import dev.vfyjxf.cloudlib.ui.Textures;
import dev.vfyjxf.cloudlib.ui.widget.TextFieldWidget;
import dev.vfyjxf.taffy.geometry.FloatRect;
import dev.vfyjxf.taffy.geometry.FloatSize;
import dev.vfyjxf.taffy.style.TaffyDimension;
import dev.vfyjxf.taffy.tree.Layout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.eclipse.collections.api.list.MutableList;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import static dev.vfyjxf.cloudlib.api.ui.effect.UIEffects.scrollable;

/**
 * DevTools-style details panel for the selected widget: a selection summary
 * card, a filter field, and the inspected properties grouped by category —
 * each group a raised card on the {@link DebugTheme} 4px grid, with the
 * box-model diagram heading the layout group. Long values wrap instead of
 * truncating; values refresh once per second while open.
 */
final class WidgetDetailsView extends WidgetGroup<Widget> {

    /** Name column width, shared by every property row so values line up across cards. */
    private static final int propNameWidth = 120;
    /** Distance from the name column to the value column. */
    private static final int valueGap = 8;
    /** Right margin kept clear after a wrapped value. */
    private static final int valuePadRight = 8;
    /** The 4px grid step: card-to-card gap and a property row's vertical breathing room. */
    private static final int grid = 4;
    private static final int propLineHeight = 12;

    /** Height of one line box inside the selection summary card. */
    private static final int summaryLineHeight = 12;
    private static final int summaryHeight = 2 * DebugTheme.padCard + 2 * summaryLineHeight + grid;

    private static final int filterRowHeight = 20;
    private static final int filterFieldHeight = 18;
    /** Left gutter kept clear for the magnifier, ahead of the field's own text padding. */
    private static final int searchIconInset = 20;
    /** Recessed plate behind the filter field, darker than the panel it sits on. */
    private static final int filterFill = 0x66000000;

    private static final String crumbSeparator = " › ";
    private static final Pattern number = Pattern.compile("-?\\d+(\\.\\d+)?");

    private final DebugOverlayImpl overlay;
    private final SummaryCard summary;
    private final FilterRow filterRow;
    private final WidgetGroup<Widget> list;
    private @Nullable Widget target;
    private int tickCounter;
    private boolean rebuildQueued;

    WidgetDetailsView(DebugOverlayImpl overlay) {
        this.overlay = overlay;
        useStyle(
            UIStyle.of(
                UIStyles.flexColumn(),
                UIStyles.padding(0, DebugTheme.padWindow, 0, DebugTheme.padWindow),
                UIStyles.rowGap(grid)
            )
        );

        summary = new SummaryCard();
        summary.useStyle(
            UIStyle.of(
                UIStyles.widthOf(TaffyDimension.percent(1)),
                UIStyles.heightOf(summaryHeight),
                UIStyles.flexShrink(0)
            )
        );
        addWidget(summary);

        filterRow = new FilterRow();
        addWidget(filterRow);

        var listScroll = ScrollState.create(ScrollDirection.vertical).scrollSpeed(14).smooth(true).smoothSpeed(0.4f)
                .scrollbarWidth(DebugTheme.padWindow).viewportInset(0, DebugTheme.padWindow, 0, DebugTheme.padWindow)
                .trackTexture(Textures.scrollTrack).thumbTexture(Textures.scrollbarVertical);
        list = new WidgetGroup<>();
        list.useStyle(
            UIStyle.of(
                UIStyles.flexColumn(),
                UIStyles.widthOf(TaffyDimension.percent(1)),
                UIStyles.flexGrow(1),
                UIStyles.minHeight(0),
                UIStyles.padding(0, DebugTheme.padWindow, 0, DebugTheme.padWindow),
                UIStyles.rowGap(grid)
            )
        );
        list.useEffect(scrollable(listScroll));
        addWidget(list);

        setTickable(true);
    }

    // region public api

    void setTarget(@Nullable Widget widget) {
        this.target = widget;
        scheduleRebuild();
    }

    void refresh() {
        scheduleRebuild();
    }

    // endregion

    // region internals

    /**
     * Structural mutations are deferred to the scene's deferred-task drain point
     * (start of render) so they never happen during tree traversal or event
     * dispatch.
     */
    private void scheduleRebuild() {
        if (rebuildQueued || !lifecycle().mounted()) return;
        rebuildQueued = true;
        scene().defer(() -> {
            rebuildQueued = false;
            rebuild();
        });
    }

    private void rebuild() {
        list.clear();
        if (target == null || !target.lifecycle().mounted()) {
            summary.clear();
            return;
        }

        summary.set(target);

        var collector = InspectionInfoCollector.from(target);
        String filter = filterRow.field().text().toLowerCase(Locale.ROOT).trim();

        // Box-model layout section — replaces the raw "layout" property category
        if (filter.isEmpty()) {
            Card card = new Card();
            card.addWidget(new SectionHeader(InspectionProperty.categoryLayout));
            card.addWidget(new BoxModelView(target));
            Pos abs = target.absolutePos();
            card.addWidget(
                new PropRow(
                    new InspectionProperty(
                        "position",
                        abs.x() + ", " + abs.y(),
                        null,
                        InspectionProperty.categoryLayout
                    )
                )
            );
            card.addWidget(
                new PropRow(
                    new InspectionProperty(
                        "size",
                        target.width() + " × " + target.height(),
                        null,
                        InspectionProperty.categoryLayout
                    )
                )
            );
            list.addWidget(card);
        }

        List<String> categories = new ArrayList<>(collector.getCategories().toList());
        categories.sort(
            Comparator.comparingInt(WidgetDetailsView::categoryRank).thenComparing(Comparator.naturalOrder())
        );

        for (String category : categories) {
            if (InspectionProperty.categoryLayout.equals(category)) continue;
            MutableList<InspectionProperty> props = collector.getByCategory(category);
            if (!filter.isEmpty()) {
                props = props.select(prop -> matches(prop, filter));
            }
            if (props.isEmpty()) continue;

            Card card = new Card();
            card.addWidget(new SectionHeader(category));
            for (var prop : props) {
                card.addWidget(new PropRow(prop));
            }
            list.addWidget(card);
        }
    }

    private static int categoryRank(String category) {
        return switch (category) {
            case InspectionProperty.categoryBasic -> 0;
            case InspectionProperty.categoryData -> 1;
            case InspectionProperty.categoryState -> 2;
            case InspectionProperty.categoryVisual -> 3;
            default -> category.startsWith("style-") ? 4 : 5;
        };
    }

    private static boolean matches(InspectionProperty prop, String filter) {
        return prop.name().toLowerCase(Locale.ROOT).contains(filter)
                || prop.value().toLowerCase(Locale.ROOT).contains(filter);
    }

    /**
     * The value ink: strings, numbers and booleans take their own hue, every
     * other value — including a non-default one — reads as secondary text.
     */
    private static int valueColor(StyleContext style, InspectionProperty prop) {
        if (!prop.isNonDefault()) return DebugTheme.ink(style, DebugTheme.textDimVar);
        String value = prop.value();
        if (value.startsWith("\"")) return DebugTheme.ink(style, DebugTheme.valueStringVar);
        if (value.equals("true") || value.equals("false")) return DebugTheme.ink(style, DebugTheme.valueBoolVar);
        if (value.equals("null")) return DebugTheme.ink(style, DebugTheme.textDimVar);
        if (number.matcher(value).matches()) return DebugTheme.ink(style, DebugTheme.valueNumberVar);
        return DebugTheme.ink(style, DebugTheme.textDimVar);
    }

    /** Clips {@code text} to {@code maxWidth} pixels, marking the cut with a trailing ellipsis. */
    private static String truncate(Font font, String text, int maxWidth) {
        if (maxWidth <= 0) return "";
        if (font.width(text) <= maxWidth) return text;
        int ellipsis = font.width("…");
        int end = text.length();
        while (end > 0 && font.width(text.substring(0, end)) + ellipsis > maxWidth) {
            end--;
        }
        return text.substring(0, end) + "…";
    }

    private static List<FormattedCharSequence> wrap(String text, int width) {
        var font = Minecraft.getInstance().font;
        List<FormattedText> parts = font.getSplitter().splitLines(text, Math.max(20, width), Style.EMPTY);
        if (parts.isEmpty()) return List.of(FormattedCharSequence.EMPTY);
        List<FormattedCharSequence> lines = new ArrayList<>(parts.size());
        for (FormattedText part : parts) {
            lines.add(Language.getInstance().getVisualOrder(part));
        }
        return lines;
    }

    @Override
    public void tick() {
        super.tick();
        if (++tickCounter >= 20) {
            tickCounter = 0;
            if (target != null) {
                scheduleRebuild();
            }
        }
    }

    // endregion

    /**
     * The selection summary: type name, key and size on the first line, the
     * object-identity breadcrumb on the second, over a raised card. With no
     * selection the card gives way to a centred empty-state hint.
     */
    private static final class SummaryCard extends Widget {

        private @Nullable String typeName;
        private @Nullable String key;
        private int targetWidth;
        private int targetHeight;
        private String crumb = "";

        SummaryCard() {
            useStyle(UIStyle.of(UIStyles.widthOf(TaffyDimension.percent(1)), UIStyles.flexShrink(0)));
        }

        void set(Widget widget) {
            typeName = widget.inspectionTypeName();
            key = widget.key() == null ? null : String.valueOf(widget.key());
            targetWidth = widget.width();
            targetHeight = widget.height();
            crumb = breadcrumb(widget);
        }

        void clear() {
            typeName = null;
            key = null;
            crumb = "";
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            var font = Minecraft.getInstance().font;
            int w = width();
            int h = height();
            if (typeName == null) {
                String empty = "No selection";
                canvas.drawString(
                    empty,
                    (w - font.width(empty)) / 2,
                    DebugTheme.textY(h, font.lineHeight),
                    DebugTheme.ink(style(), DebugTheme.textFaintVar),
                    false
                );
                return;
            }

            VisualTexture panel = style().var(DebugTheme.flatTextureVar);
            if (panel != null) {
                canvas.texture(panel, 0, 0, w, h);
            }

            int left = DebugTheme.padCard;
            int right = w - DebugTheme.padCard;
            int titleY = DebugTheme.padCard + DebugTheme.textY(summaryLineHeight, font.lineHeight);
            int crumbY = titleY + summaryLineHeight + grid;

            String size = targetWidth + " × " + targetHeight;
            int sizeX = right - font.width(size);
            canvas.drawString(size, sizeX, titleY, DebugTheme.ink(style(), DebugTheme.textFaintVar), false);

            String keyText = key == null ? "" : " #" + key;
            int available = sizeX - grid - left;
            String name = truncate(font, typeName, Math.max(0, available - font.width(keyText)));
            if (!keyText.isEmpty() && font.width(name) + font.width(keyText) > available) {
                keyText = truncate(font, keyText, available - font.width(name));
            }
            canvas.drawString(name, left, titleY, DebugTheme.ink(style(), DebugTheme.textVar), false);
            if (!keyText.isEmpty()) {
                canvas.drawString(
                    keyText,
                    left + font.width(name),
                    titleY,
                    DebugTheme.ink(style(), DebugTheme.accentVar),
                    false
                );
            }

            canvas.drawString(
                truncate(font, crumb, right - left),
                left,
                crumbY,
                DebugTheme.ink(style(), DebugTheme.textFaintVar),
                false
            );
        }

        /** The root-to-leaf type-name chain of the widget's object-identity path. */
        private static String breadcrumb(Widget target) {
            StringBuilder path = new StringBuilder();
            for (Widget node : target.path()) {
                if (path.length() > 0) path.append(crumbSeparator);
                path.append(node.inspectionTypeName());
            }
            return path.toString();
        }
    }

    /**
     * The property filter: a recessed plate holding the text field, with the
     * magnifier drawn in the left gutter the field's padding is held clear of.
     * The plate is painted here so the field itself draws no background or
     * border.
     */
    private static final class FilterRow extends WidgetGroup<Widget> {

        private final TextFieldWidget field;

        FilterRow() {
            useStyle(
                UIStyle.of(
                    UIStyles.flexRow(),
                    UIStyles.alignItemsCenter(),
                    UIStyles.widthOf(TaffyDimension.percent(1)),
                    UIStyles.heightOf(filterRowHeight),
                    UIStyles.flexShrink(0),
                    UIStyles.padding(0, 6, 0, searchIconInset)
                )
            );
            // the field caches its inks, so both are read once here — before any
            // theme reaches this node, which yields the lenses' code fallback
            field = TextFieldWidget.create().setPlaceholder("Filter properties")
                    .setTextColor(DebugTheme.ink(style(), DebugTheme.textVar))
                    .setPlaceholderColor(DebugTheme.ink(style(), DebugTheme.textFaintVar));
            field.setBackgroundTexture(new ColorTexture(0x00000000));
            field.setBorderTexture(new ColorTexture(0x00000000));
            field.useStyle(
                UIStyle.of(UIStyles.widthOf(TaffyDimension.percent(1)), UIStyles.heightOf(filterFieldHeight))
            );
            addWidget(field);
        }

        TextFieldWidget field() {
            return field;
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            VisualTexture inset = style().var(DebugTheme.insetTextureVar);
            if (inset != null) {
                canvas.texture(inset, 0, 0, width(), height());
            } else {
                canvas.fill(0, 0, width(), height(), filterFill);
            }
            canvas.strokeRect(0, 0, width(), height(), DebugTheme.ink(style(), DebugTheme.panelBorderVar));
            DevIcons.draw(
                DevIcons.Icon.search,
                canvas,
                6,
                (height() - DebugTheme.devIconSize) / 2,
                DebugTheme.devIconSize,
                DebugTheme.ink(style(), DebugTheme.textFaintVar)
            );
        }
    }

    /**
     * One inspector group: a raised card whose own padding indents the section
     * header and every property row inside it.
     */
    private static final class Card extends WidgetGroup<Widget> {

        Card() {
            useStyle(
                UIStyle.of(
                    UIStyles.flexColumn(),
                    UIStyles.widthOf(TaffyDimension.percent(1)),
                    UIStyles.flexShrink(0),
                    UIStyles.padding(DebugTheme.padCard)
                )
            );
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            VisualTexture panel = style().var(DebugTheme.flatTextureVar);
            if (panel != null) {
                canvas.texture(panel, 0, 0, width(), height());
            }
        }
    }

    /**
     * A category section title: small colored label with a hairline running
     * to the right edge.
     */
    private static final class SectionHeader extends Widget {

        private final String title;

        SectionHeader(String title) {
            this.title = title;
            useStyle(
                UIStyle.of(
                    UIStyles.widthOf(TaffyDimension.percent(1)),
                    UIStyles.heightOf(DebugTheme.rowHeight),
                    UIStyles.flexShrink(0)
                )
            );
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            var font = Minecraft.getInstance().font;
            canvas.drawString(
                title,
                0,
                DebugTheme.textY(height(), font.lineHeight),
                DebugTheme.ink(style(), DebugTheme.sectionLabelVar),
                false
            );
            int lineX = font.width(title) + 6;
            if (lineX < width()) {
                canvas.fill(
                    lineX,
                    height() / 2,
                    width() - lineX,
                    1,
                    DebugTheme.ink(style(), DebugTheme.panelBorderVar)
                );
            }
        }
    }

    /**
     * A single property line: name column plus a full, soft-wrapped value.
     * The row height is measured from the wrapped line count, so long values
     * expand instead of being truncated.
     */
    private static final class PropRow extends Widget {

        private final InspectionProperty prop;
        private boolean hovered;

        PropRow(InspectionProperty prop) {
            this.prop = prop;
            useStyle(UIStyle.of(UIStyles.widthOf(TaffyDimension.percent(1)), UIStyles.flexShrink(0)));
            onMount((scene, context, handle) -> scene.layoutTree().setMeasureFunc(nodeId(), (known, available) -> {
                float w = available.width.unwrapOr(240);
                int valueWidth = (int) w - propNameWidth - valueGap - valuePadRight;
                int lines = wrap(prop.value(), valueWidth).size();
                return new FloatSize(w, lines * propLineHeight + grid);
            }));
            onMouseEnter((mouseX, mouseY, context) -> hovered = true);
            onMouseLeave((mouseX, mouseY, context) -> hovered = false);
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            if (hovered) {
                canvas.fill(
                    0,
                    0,
                    width(),
                    height(),
                    DebugTheme.wash(DebugTheme.ink(style(), DebugTheme.hoverVar), 0x14)
                );
            }
            var font = Minecraft.getInstance().font;
            int y = DebugTheme.textY(propLineHeight, font.lineHeight);

            String name = prop.name() + ":";
            if (font.width(name) > propNameWidth) {
                name = truncate(font, name, propNameWidth);
            }
            canvas.drawString(name, 0, y, DebugTheme.ink(style(), DebugTheme.textDimVar), false);

            int valueX = propNameWidth + valueGap;
            int valueWidth = width() - valueX - valuePadRight;
            int color = valueColor(style(), prop);
            for (FormattedCharSequence line : wrap(prop.value(), valueWidth)) {
                canvas.text(line, valueX, y, color, false);
                y += propLineHeight;
            }
        }
    }

    /**
     * Chrome DevTools-like box-model diagram: nested margin, border, padding
     * and content bands with the computed per-side values, re-read from the
     * layout tree every frame.
     */
    private final class BoxModelView extends Widget {

        private static final int height = DebugTheme.bmBand * 6 + DebugTheme.bmContentMin;

        private final Widget target;

        BoxModelView(Widget target) {
            this.target = target;
            useStyle(
                UIStyle.of(
                    UIStyles.widthOf(TaffyDimension.percent(1)),
                    UIStyles.heightOf(height),
                    UIStyles.flexShrink(0),
                    UIStyles.margin(grid, 0, grid, 0)
                )
            );
        }

        @Override
        protected void renderInternal(SceneCanvas canvas, int mouseX, int mouseY, float partialTicks) {
            int w = width();
            int h = height();

            Layout layout = null;
            try {
                if (target.lifecycle().mounted() && target.scene() == overlay.inspected()) {
                    layout = overlay.inspected().layoutTree().getLayout(target.nodeId());
                }
            } catch (RuntimeException ignored) {
                // node gone from the layout tree
            }

            FloatRect margin = layout != null && layout.margin() != null ? layout.margin() : FloatRect.ZERO;
            FloatRect border = layout != null && layout.border() != null ? layout.border() : FloatRect.ZERO;
            FloatRect padding = layout != null && layout.padding() != null ? layout.padding() : FloatRect.ZERO;

            // flat bands: one concentric fill per layer, hairline at every boundary,
            // and the outer edge stroked over the lot
            int b = DebugTheme.bmBand;
            int hairline = DebugTheme.ink(style(), DebugTheme.panelBorderVar);
            canvas.fill(0, 0, w, h, DebugTheme.bmMargin);
            canvas.fill(b, b, w - 2 * b, h - 2 * b, DebugTheme.bmBorder);
            canvas.fill(2 * b, 2 * b, w - 4 * b, h - 4 * b, DebugTheme.bmPadding);
            canvas.fill(3 * b, 3 * b, w - 6 * b, h - 6 * b, DebugTheme.bmContent);
            canvas.strokeRect(b, b, w - 2 * b, h - 2 * b, hairline);
            canvas.strokeRect(2 * b, 2 * b, w - 4 * b, h - 4 * b, hairline);
            canvas.strokeRect(3 * b, 3 * b, w - 6 * b, h - 6 * b, hairline);
            canvas.strokeRect(0, 0, w, h, hairline);

            var font = Minecraft.getInstance().font;
            // per-side band values; top/bottom centered horizontally, left/right centered in the band
            // Always show values (even 0) so the full box model is visible.
            drawBandValue(canvas, font, margin.top, w / 2, bandCenter(0));
            drawBandValue(canvas, font, margin.bottom, w / 2, bandCenter(h - b));
            drawSideValue(canvas, font, margin.left, 0);
            drawSideValue(canvas, font, margin.right, w - b);

            drawBandValue(canvas, font, border.top, w / 2, bandCenter(b));
            drawBandValue(canvas, font, border.bottom, w / 2, bandCenter(h - 2 * b));
            drawSideValue(canvas, font, border.left, b);
            drawSideValue(canvas, font, border.right, w - 2 * b);

            drawBandValue(canvas, font, padding.top, w / 2, bandCenter(2 * b));
            drawBandValue(canvas, font, padding.bottom, w / 2, bandCenter(h - 3 * b));
            drawSideValue(canvas, font, padding.left, 2 * b);
            drawSideValue(canvas, font, padding.right, w - 3 * b);

            // content size in the center
            String size;
            if (layout != null) {
                size = fmt(layout.contentBoxWidth()) + " × " + fmt(layout.contentBoxHeight());
            } else {
                size = target.width() + " × " + target.height();
            }
            int tw = font.width(size);
            canvas.drawString(
                size,
                Math.max(3 * b + 1, (w - tw) / 2),
                DebugTheme.textY(h, font.lineHeight),
                DebugTheme.ink(style(), DebugTheme.textVar),
                false
            );
        }

        private int bandCenter(int bandTop) {
            return bandTop + (DebugTheme.bmBand - 9) / 2 + 1;
        }

        /** Top/bottom band value, centered on the given x. */
        private void drawBandValue(SceneCanvas canvas, Font font, float value, int centerX, int y) {
            String text = fmt(value);
            canvas.drawString(text, centerX - font.width(text) / 2, y, DebugTheme.bmText, false);
        }

        /** Left/right band value, vertically centered, skipped when the band is too narrow. */
        private void drawSideValue(SceneCanvas canvas, Font font, float value, int bandLeft) {
            String text = fmt(value);
            int textW = font.width(text);
            if (textW + 2 > DebugTheme.bmBand) return;
            canvas.drawString(
                text,
                bandLeft + (DebugTheme.bmBand - textW) / 2,
                DebugTheme.textY(height(), font.lineHeight),
                DebugTheme.bmText,
                false
            );
        }

        private static String fmt(float value) {
            if (value == Mth.floor(value)) return Integer.toString((int) value);
            return String.format(Locale.ROOT, "%.1f", value);
        }
    }
}
