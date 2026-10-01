package dev.vfyjxf.cloudlib.uitest.scenarios;

import dev.vfyjxf.cloudlib.api.text.ClickAction;
import dev.vfyjxf.cloudlib.api.text.RichText;
import dev.vfyjxf.cloudlib.api.text.RichTexts;
import dev.vfyjxf.cloudlib.api.text.layout.LaidOutText;
import dev.vfyjxf.cloudlib.api.text.layout.TextFragment;
import dev.vfyjxf.cloudlib.api.ui.base.BasicScreen;
import dev.vfyjxf.cloudlib.api.ui.style.UIStyle;
import dev.vfyjxf.cloudlib.data.lang.CloudLang;
import dev.vfyjxf.cloudlib.ui.widget.ColumnWidget;
import dev.vfyjxf.cloudlib.ui.widget.RichTextWidget;
import dev.vfyjxf.cloudlib.uitest.api.ClientScenario;
import dev.vfyjxf.cloudlib.uitest.api.ScenarioBuilder;
import dev.vfyjxf.cloudlib.uitest.api.Selectors;
import dev.vfyjxf.taffy.style.TaffyDimension;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

import java.util.List;

import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.alignItemsFlexStart;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.flexShrink;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.padding;
import static dev.vfyjxf.cloudlib.api.ui.style.UIStyles.sizeOf;

/**
 * The rich-text structural smoke: a document with a literal, an inline item, a translated key and a
 * click-decorated tail, laid out on a mounted screen, then inspected fragment by fragment.
 *
 * <p>It asserts the shape of a layout rather than its pixels, which is the only part of rich text
 * that can be asserted without pinning a font: the kinds of fragment the document produces, and
 * whether a point inside the clickable fragment is reported as interactive by
 * {@code LaidOutText.interactiveFragmentAt}. That hit test is the same one
 * {@code RichTextWidget} uses to route a click, so a pass here is the layout half of the widget's
 * interaction guarantee.
 *
 * <p>The width is fixed by the widget's style, so the direct {@code RichTexts.measure} layout and
 * the widget's own layout are laid out at the same width and must describe the same document.
 */
@ClientScenario(
    name = "cloudlib.richText",
    group = "suite",
    tags = {"suite"},
    requiresWorld = false,
    hideGui = true,
    timeoutMs = 30_000,
    scenarioTimeoutMs = 90_000
)
public final class RichTextScenario {

    private static final String textKey = "cloudlib.uitest.richText";

    /** The width the widget and the direct layout both use. */
    private static final int layoutWidth = 220;

    /** The literal at the end, which is the fragment the click decorates. */
    private static final String clickableText = " now";

    public void define(ScenarioBuilder build) {
        RichTextDocument document = new RichTextDocument();
        build.guiScale(2).log("richText: fragment kinds and the interactive hit test of a laid-out document")
                .openScreen(() -> new RichTextScreen(document)).awaitScreen(RichTextScreen.class)
                .checkExists(Selectors.byKey(textKey))
                .check("the mounted widget laid the document out", () -> !document.widget.laidOut().isEmpty())

                .check("the document lays out at the widget's width", () -> {
                    document.laid = RichTexts.measure(document.text).layoutAt(layoutWidth);
                    return !document.laid.isEmpty();
                }).check("the document produced fragments", () -> fragments(document.laid).size() >= 3)
                .check(
                    "the item produced an object fragment",
                    () -> fragments(document.laid).stream()
                            .filter(fragment -> fragment.kind() == TextFragment.Kind.object).count()
                            == 1
                )
                .check(
                    "the translated key produced text",
                    () -> fragments(document.laid).stream().anyMatch(
                        fragment -> fragment.kind() == TextFragment.Kind.text
                                && fragment.text() != null
                                && !fragment.text().isBlank()
                    )
                ).check("at least one fragment carries the click", () -> !clickableFragments(document.laid).isEmpty())
                .check("every click-decorated fragment belongs to the decorated node", () -> {
                    var decorated = fragments(document.laid).getLast().source();
                    return clickableFragments(document.laid).stream()
                            .allMatch(fragment -> fragment.source() == decorated);
                })
                .check(
                    "the item fragment is not interactive",
                    () -> fragments(document.laid).stream()
                            .filter(fragment -> fragment.kind() == TextFragment.Kind.object)
                            .noneMatch(TextFragment::interactive)
                )
                .check(
                    "the last fragment of the document is the decorated one",
                    () -> fragments(document.laid).getLast().interactive()
                )
                .check(
                    "no interactive fragment is reported away from the click",
                    () -> document.laid.interactiveFragmentAt(-5f, -5f) == null
                ).check("the hit test inside the click fragment reports it", () -> clickedFragment(document) != null)
                .check("the hit fragment routes to the scenario's callback", () -> {
                    TextFragment hit = clickedFragment(document);
                    if (hit == null || !(hit.onClick() instanceof ClickAction.Callback callback)) return false;
                    int before = document.clicks[0];
                    callback.handler().accept(new ClickAction.Context(0, 0, 0));
                    return document.clicks[0] == before + 1;
                })
                .action(
                    "summarize the laid-out document",
                    context -> context.log(
                        fragments(document.laid).size() + " fragments, " + clickableFragments(document.laid).size()
                                + " click-decorated, kinds="
                                + fragments(document.laid).stream().map(fragment -> fragment.kind().name()).distinct()
                                        .toList()
                    )
                ).screenshot("richText").checkCaptured("richText")
                .teardown(() -> Minecraft.getInstance().setScreen(null));
    }

    /** The fragment the interactive hit test returns at the centre of the decorated literal. */
    private static @Nullable TextFragment clickedFragment(RichTextDocument document) {
        TextFragment clickable = clickableFragments(document.laid).getLast();
        TextFragment hit = document.laid.interactiveFragmentAt(
            clickable.x() + (clickable.width() / 2f),
            clickable.y() + (clickable.height() / 2f)
        );
        return hit != null && hit.interactive() ? hit : null;
    }

    private static List<TextFragment> fragments(LaidOutText laid) {
        return laid.lines().stream().flatMap(line -> line.fragments().stream()).toList();
    }

    private static List<TextFragment> clickableFragments(LaidOutText laid) {
        return fragments(laid).stream().filter(fragment -> fragment.onClick() != null).toList();
    }

    /** The document, its widget and the layout the scenario computed. */
    static final class RichTextDocument {

        private final int[] clicks = new int[1];

        private final RichText text = RichText.builder().text("crafts ").item(new ItemStack(Items.DIAMOND), 1, false)
                .text(" with ").translatable(CloudLang.Ui.empty).color(0xFF3366CC).text(clickableText)
                .onClickLast(ClickAction.run(() -> clicks[0]++)).build();

        private @Nullable LaidOutText laid;

        private RichTextWidget widget;
    }

    /** One column holding one rich-text widget at the scenario's fixed width. */
    static final class RichTextScreen extends BasicScreen {

        RichTextScreen(RichTextDocument document) {
            ColumnWidget column = ColumnWidget.create(8);
            column.useStyle(UIStyle.of(alignItemsFlexStart(), padding(8), sizeOf(TaffyDimension.percent(1f))));
            RichTextWidget widget = RichTextWidget.of(document.text).setShadow(false);
            widget.setKey(textKey);
            widget.useStyle(UIStyle.of(sizeOf(layoutWidth, 40), flexShrink(0)));
            document.widget = widget;
            column.addWidget(widget);
            mainGroup().addWidget(column);
        }
    }
}
