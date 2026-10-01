package dev.vfyjxf.cloudlib.samples;

import dev.vfyjxf.cloudlib.api.math.Insets;
import dev.vfyjxf.cloudlib.api.text.ClickAction;
import dev.vfyjxf.cloudlib.api.text.HoverAction;
import dev.vfyjxf.cloudlib.api.text.ImageNode;
import dev.vfyjxf.cloudlib.api.text.RichText;
import dev.vfyjxf.cloudlib.api.text.RichTextStyle;
import dev.vfyjxf.cloudlib.api.text.RichTexts;
import dev.vfyjxf.cloudlib.api.text.ThemeColorResolver;
import dev.vfyjxf.cloudlib.api.text.VerticalAlign;
import dev.vfyjxf.cloudlib.api.text.layout.LaidOutText;
import dev.vfyjxf.cloudlib.api.text.layout.RichTextMeasure;
import dev.vfyjxf.cloudlib.api.text.layout.TextAlignment;
import dev.vfyjxf.cloudlib.api.text.layout.TextFragment;
import dev.vfyjxf.cloudlib.api.ui.style.StyleVar;
import dev.vfyjxf.cloudlib.api.ui.texture.VisualTexture;
import dev.vfyjxf.cloudlib.data.lang.CloudLang;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * Samples for {@code docs/kb/05-text-lang.md}: the rich text document model, its layout entry points
 * and the translation-key discipline. One small method per kb sample marker.
 */
public final class TextSamples {

    /** A theme color slot: the pen ink follows {@code --warning} whenever the active theme binds it. */
    private static final StyleVar<Integer> warning = StyleVar.color("--warning");

    private TextSamples() {}

    /** 05-text-lang: literal text — user-facing strings go through LangEntry, literals are for debug output. */
    public static RichText literalDebugText() {
        return RichText.of("literal");
    }

    /** 05-text-lang: pen styling with a theme slot, scoped by push/pop, plus per-fragment click and hover actions. */
    public static RichText interactiveThemedText(Runnable increment) {
        return RichText.builder().color(0xFFAA00).color(warning).text("[+1]").onClickLast(ClickAction.run(increment))
                .onHoverLast(HoverAction.text(Component.literal("Increments the counter"))).pushStyle().bold()
                .text(" and one more").popStyle().newline().italic().text("second line").build();
    }

    /**
     * 05-text-lang: a generated key plus rich args. Args splice only where the localized pattern
     * has a placeholder, so this key — which has none — keeps the image and the count inert;
     * a key whose yaml carries {@code %s} would render them at that position.
     */
    public static RichText localizedInlineImage(VisualTexture texture, int count) {
        return RichText.builder().translatable(CloudLang.Ui.syncing, new ImageNode(texture, 9, 9), count).build();
    }

    /** 05-text-lang: replaced elements reserve their box; padding grows it, verticalAlign places it in the line. */
    public static RichText inlineObjects(ItemStack stack, VisualTexture texture) {
        return RichText.builder().verticalAlign(VerticalAlign.baseline).padding(Insets.symmetric(1, 2))
                .text("Crafts with ").item(stack, 16, true).spacer(4).image(texture, 9, 9).newline()
                .text("no decorations").build();
    }

    /** 05-text-lang: intrinsic size through the taffy measure, whose layout is also the hit-testing source. */
    public static @Nullable TextFragment measureAndHitTest(RichText text, float x, float y) {
        RichTextMeasure measure = RichTexts.measure(text).withWrap(true).withAlignment(TextAlignment.center);
        LaidOutText laidOut = measure.layoutAt(160);
        return laidOut.interactiveFragmentAt(x, y);
    }

    /** 05-text-lang: degrade a purely textual document to vanilla, resolving a themed ink color by hand. */
    public static @Nullable MutableComponent vanillaBridgeAndInk(RichText text, RichTextStyle style) {
        int ink = style.textColor(ThemeColorResolver.ofActiveTheme(), 0xFFFFFFFF);
        if (!text.isTextual()) {
            return null;
        }
        return text.toComponent().withStyle(Style.EMPTY.withColor(ink));
    }
}
