# Rich text & localization cheatsheet
> When to read: building a `RichText`, styling a run, laying it out / hit-testing it, or wiring translation keys.

## Imports
- `dev.vfyjxf.cloudlib.api.text.{RichNode, RichText, RichTextStyle, RichTexts, ClickAction, HoverAction, ThemeColorResolver, VerticalAlign, WidgetNode, ImageNode}`
- `dev.vfyjxf.cloudlib.api.text.layout.{LaidOutText, LayoutConstraints, RichTextMeasure, TextFragment, TextLine, TextAlignment, GlyphMeasurer, TranslationResolver}`
- `dev.vfyjxf.cloudlib.api.text.render.{RenderOptions, RichTextRenderer, CustomRenderer}`
- `dev.vfyjxf.cloudlib.data.lang.{LangEntry, LangFile, DistributedLangProvider, CloudLang}`
- `net.minecraft.network.chat.{Component, Style, TextColor, ClickEvent, HoverEvent}`
- `net.minecraft.world.item.{ItemStack, ItemLike}` / `net.minecraft.resources.ResourceLocation` / `net.minecraft.world.entity.Entity`
- `org.jspecify.annotations.Nullable` / `java.util.List` / `java.util.function.{Supplier, Consumer}`

## Signatures
`RichText` — immutable document:
- `builder(): RichText.Builder`
- `of(String)`
- `of(Component)` / `of(RichNode)`
- `of(LangEntry, @Nullable Object...)` — translated
- `empty()` — shared singleton
- `isTextual()` — false with embedded objects; `isTextualArg(@Nullable Object)`
- `toComponent(): MutableComponent`
- `root(): GroupNode` — input to `RichTexts.layout`

`RichText.Builder` (pen styles later content; decorators hit the last node):
- `text(String)`
- `component(Component)`
- `translatable(String, @Nullable Object...)` / `translatable(LangEntry, @Nullable Object...)`
- `item(ItemStack[, int[, boolean]])` — 16px, no decor (`ItemNode.java:19-21`)
- `image(VisualTexture, int, int)` / `image(SizedTexture)`
- `entity(Supplier<? extends @Nullable Entity>, int, int[, int, boolean])`
- `widget(Widget, int, int)` — reserved box, no wrap
- `color(int)` / `color(TextColor)` / `color(ChatFormatting)` / `color(StyleVar<Integer>)` — slot: literal stays fallback
- `bold()` / `italic()` / `underlined()` / `font(ResourceLocation)`
- `highlight(int)` — fragment background
- `verticalAlign(VerticalAlign)` — inline object y; `padding(Insets)` grows the box (`RichTextLayouter.java:178-182`)
- `pushStyle()` / `popStyle()` / `clearStyle()` — unpaired pop ISE (`RichText.java:281-287`)
- `onClickLast(ClickAction)` / `onHoverLast(HoverAction)` — last node only, else ISE (`RichText.java:406-409`)
- `build(): RichText`

`ClickAction` / `HoverAction`:
- `ClickAction.Context(double, double, int)` — widget-local
- `ClickAction.run(Runnable)` / `ClickAction.of(Consumer<ClickAction.Context>)`
- `HoverAction.Context(double, double)`
- `HoverAction.text(Component)` / `HoverAction.tooltip(Tooltip)` — scene tooltip

`RichTexts` — client-only entry points:
- `measure(RichText): RichTextMeasure`
- `layout(RichNode, LayoutConstraints): LaidOutText`
- `renderer(): RichTextRenderer` — no injection point

`RichTextMeasure`:
- `layoutAt(int): LaidOutText` — per-width cache, render access (`RichTextWidget.java:229`)
- `invalidate()` — after text/locale change
- `withWrap(boolean)` / `withAlignment(TextAlignment)`

`LaidOutText`:
- `LaidOutText(float, float, List<TextLine>)` — sizes are float
- `width(): float` / `height(): float`
- `fragmentAt(float, float): @Nullable TextFragment` / `interactiveFragmentAt(float, float): @Nullable TextFragment` — null when no hit

`TextFragment`:
- `TextFragment(Kind, float, float, float, float, @Nullable String, RichTextStyle, RichNode, @Nullable ClickAction, @Nullable HoverAction)`
- `Kind` = `{text, object, space}`; `contains(float, float)` half-open; `interactive()` = click or hover

`LayoutConstraints`:
- `wrap(int)` / `unconstrained()` / `withAlignment(TextAlignment)`; `unbounded` = `Integer.MAX_VALUE`
- `maxWidth < 0 -> IllegalArgumentException`; `TextAlignment` = `{left, center, right}`
- `GlyphMeasurer`, `TranslationResolver` — engine SPIs

Ink and rendering:
- `RichTextStyle.textColor(@Nullable ThemeColorResolver, int): int` — slot wins, else literal (`RichTextStyle.java:91-101`)
- `ThemeColorResolver.resolve(StyleVar<Integer>): @Nullable Integer` — SAM
- `ThemeColorResolver.of(StyleContext)` — in tree; `ofActiveTheme()` — outside tree
- `RenderOptions.defaults`; `withDefaultColor(int)` / `withMouse(float, float)` / `withThemeColors(@Nullable ThemeColorResolver)` — new record
- `RichTextRenderer.render(SceneCanvas, LaidOutText, float, float, RenderOptions)`
- `CustomRenderer.render(SceneCanvas, float, float, float, float)`

`dev.vfyjxf.cloudlib.data.lang`:
- `LangEntry.of(String)`
- `LangEntry.get()` / `get(Object...)` / `component(Object...)` / `supplier(Object...): Supplier<Component>`
- `LangEntry.colored(int, Object...)`
- `LangEntry.string(Object...)` — resolves early, String slots only
- `LangEntry.suffix(String)` — derived key, blank = this
- `LangFile.add(String, String)` / `add(LangEntry, String)` / `add(ItemLike, String)` — `getDescriptionId()`
- `DistributedLangProvider.file(String)` — one domain per file; `add(String, String)` goes to `main.yaml`; `addTranslations()` abstract
- `CloudLang.Keys.{debug, generalCategory, openDevtools, rebuildUi}`; `CloudLang.Ui.{empty, noContainer, syncing}`

## Recipes
```java
// <!-- sample:TextSamples#interactiveThemedText -->
RichText doc = RichText.builder()
        .color(0xFFAA00).color(warning)  // literal ink; theme slot wins when bound
        .text("[+1]").onClickLast(ClickAction.run(increment))
        .onHoverLast(HoverAction.text(Component.literal("Increments the counter")))
        .pushStyle().bold().text(" and one more").popStyle()
        .build();
```
```java
// <!-- sample:TextSamples#measureAndHitTest -->
var measure = RichTexts.measure(text).withWrap(true).withAlignment(TextAlignment.center);
var laid = measure.layoutAt(160);            // cached per width
var hit = laid.interactiveFragmentAt(x, y);  // @Nullable; null when no hit
measure.invalidate();                        // after text or locale changes
```
```java
// <!-- sample:TextSamples#localizedInlineImage -->
// Args splice only where the pattern has a placeholder; none here.
RichText doc = RichText.builder()
        .translatable(CloudLang.Ui.syncing, new ImageNode(texture, 9, 9), count)
        .item(stack, 16, true).spacer(4).image(texture, 9, 9)
        .build();
// <!-- sample:TextSamples#vanillaBridgeAndInk -->
int ink = style.textColor(ThemeColorResolver.ofActiveTheme(), 0xFFFFFFFF);
MutableComponent plain = text.isTextual() ? text.toComponent().withStyle(Style.EMPTY.withColor(ink)) : null;
```

## Never
- never feed `LangEntry.key()` to a literal slot (`RichText.of(String)`, `Builder.text`, `setPlaceholder`); it paints the key.
- never hand-type raw keys or hand-edit `CloudLang` (generated from `src/main/lang/en_us/*.yaml` to `build/generated/sources/langKeys/`); a typo paints the key at `RichTextLayouter.java:214`.
- never pass a bare or derived key as literal text; use `RichText.of(entry.get())` or `Builder.translatable(entry)`.
- never put `LangEntry.string()` into a text slot; it freezes the language.
- never call `toComponent()` before `isTextual()`; embedded objects throw ISE.
- never unbalance `pushStyle`/`popStyle`, or decorate before adding a node (both ISE).
- never keep a self-held `RichTextMeasure` without `invalidate()` after text/locale change.
- never call `RichTexts.*` server-side; `RichTextManager.java:49-54` is client-only; `CloudLibClient.java:97` drops the cache on reload.
- never rebuild for a language or theme switch; text and theme ink resolve at layout/render.
- never lay out twice; one `LaidOutText` serves render and hit-test.
- never pass a raw key outside the whitelist (`KeyMapping`, `OptionSpec`, `Component`/`Builder.translatable`, `TranslatableNode`, `LangFile.add`, `Map.get`; `LangKeyAsLiteralTextRule.java:39-48`).
- never expect args where the pattern has no `%s`; they are dropped lazily (`RichTextLayouter.java:246`), while a `RichNode` arg splices as a node and `Component` flattens (`RichTextLayouter.java:275-279`).
- never write CJK in source or comments; `pmd CjkText` scans U+4E00–U+9FFF per line.
