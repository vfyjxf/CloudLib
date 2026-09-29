# Text & localization recipes

> Read when you want compile-checked code for one task instead of a signature list.

## Style a line with a scoped pen and per-fragment actions
Scenario: one line where only part is bold, and the last fragment reacts to click and hover.

```java
StyleVar<Integer> warning = StyleVar.color("--warning");
RichText doc = RichText.builder()
        .color(0xFFAA00)   // literal fallback ink
        .color(warning)    // theme slot wins when the active theme binds it
        .text("[+1]").onClickLast(ClickAction.run(increment))
        .onHoverLast(HoverAction.text(Component.literal("Increments the counter")))
        .pushStyle().bold().text(" and one more").popStyle()
        .newline().italic().text("second line")
        .build();
```

<!-- sample:TextSamples#interactiveThemedText -->
Contract: never call `popStyle()` without a matching `pushStyle()` (ISE). must add content before `onClickLast`/`onHoverLast`.

## Splice a generated key with rich inline args
Scenario: a localized pattern that may carry `%s` placeholders, with an image and a number as args.

```java
static List<RichText> syncLines(VisualTexture texture, int count) {
    // Args splice only where the pattern carries %s.
    RichText richArgs = RichText.builder()
            .translatable(CloudLang.Ui.syncing, new ImageNode(texture, 9, 9), count)
            .build();
    RichText stringKey = RichText.builder().translatable("cloudlib.ui.syncing", count).build();
    RichText factory = RichText.of(CloudLang.Ui.syncing, count);
    return List.of(richArgs, stringKey, factory);
}
```

<!-- sample:TextSamples#localizedInlineImage -->
Contract: args are dropped when the pattern has no placeholder (`RichTextLayouter.java:246`). never pass a hand-typed key string.

## Reserve boxes for inline replaced elements
Scenario: text, an item, a spacer and an image on one wrapped line; padding and verticalAlign shape the boxes.

```java
static RichText inlineObjects(ItemStack stack, VisualTexture texture) {
    return RichText.builder()
            .verticalAlign(VerticalAlign.baseline)
            .padding(Insets.symmetric(1, 2))
            .text("Crafts with ")
            .item(stack, 16, true)   // 16px box, decorations shown
            .spacer(4)
            .image(texture, 9, 9)
            .newline()
            .text("no decorations")
            .build();
}
```

<!-- sample:TextSamples#inlineObjects -->
Contract: must give every replaced element an explicit box; never expect a `widget` box to break words.

## Measure once, hit-test many times
Scenario: intrinsic size and hit testing read from the same laid-out document.

```java
static @Nullable TextFragment measureAndHitTest(RichText text, float x, float y) {
    // GlyphMeasurer/TranslationResolver are engine SPI.
    RichTextMeasure measure = RichTexts.measure(text)
            .withWrap(true)
            .withAlignment(TextAlignment.center);
    LaidOutText laidOut = measure.layoutAt(160);   // width-keyed cache
    float w = laidOut.width();                     // float, not int
    float h = laidOut.height();
    return laidOut.interactiveFragmentAt(x, y);    // null when nothing interactive is hit
}
```

<!-- sample:TextSamples#measureAndHitTest -->
Contract: must `invalidate()` a self-held `RichTextMeasure` after style/language change. never call `RichTexts.*` server-side.

## Bridge a textual document to vanilla, resolving themed ink
Scenario: degrade to a `Component` for vanilla APIs, with the theme slot resolved by hand.

```java
static @Nullable MutableComponent vanillaBridgeAndInk(RichText text, RichTextStyle style) {
    int ink = style.textColor(ThemeColorResolver.ofActiveTheme(), 0xFFFFFFFF);
    if (!text.isTextual()) {
        return null;   // images/items/entities/widgets cannot degrade
    }
    return text.toComponent().withStyle(Style.EMPTY.withColor(ink));
}
```

<!-- sample:TextSamples#vanillaBridgeAndInk -->
Contract: must check `isTextual()` first; `toComponent()` throws ISE on non-textual nodes.
