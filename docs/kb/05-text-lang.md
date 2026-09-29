# Rich text and translation keys

> When-to-read: building, measuring, laying out, painting or hit-testing `RichText`, or routing player-visible strings through translation keys.

## Mental model

`RichText` is immutable, `GroupNode`-rooted, `StyledNode`-wrapped, styles cascading down. Builder style calls move a scoped pen (`pushStyle()`/`popStyle()`); `onClickLast`/`onHoverLast` touch only the last node added. Translation and theme colors resolve at layout/render time, so a locale switch or theme hot-swap costs one re-layout. Layout flattens, breaks and assembles a `LaidOutText` serving rendering and hit-testing alike. Keys live in `data.lang.LangEntry`.

## Packages & imports

- `dev.vfyjxf.cloudlib.`; model `api.text.{RichNode,RichText,RichTextStyle,RichTexts,ClickAction,HoverAction,ThemeColorResolver,VerticalAlign,WidgetNode}`, `@NullMarked`
- `api.text.layout.{LaidOutText,LayoutConstraints,RichTextMeasure,TextFragment,TextLine,TextAlignment,GlyphMeasurer,TranslationResolver}`
- `api.text.render.{RenderOptions,RichTextRenderer,CustomRenderer}`; widgets `api.ui.base.Widget` (a class), `api.ui.style.StyleVar`
- `data.lang.{LangEntry,LangFile,DistributedLangProvider,CloudLang}` → `build/generated/sources/langKeys/`
- MC: `net.minecraft.{network.chat.{Component,Style,TextColor,ClickEvent,HoverEvent},world.item.{ItemStack,ItemLike},resources.ResourceLocation,world.entity.Entity}`
- `org.jspecify.annotations.Nullable`, `java.util.List`, `java.util.function.{Supplier,Consumer}`; engine SPIs: `GlyphMeasurer`, `TranslationResolver`

## API quick reference

Bracketed params are optional; `.`-led rows are `RichText.Builder` calls.

| Signature | Purpose | Contract |
|---|---|---|
|`RichText.builder()` / `RichText.of(String\|Component\|RichNode)` / `RichText.of(LangEntry, @Nullable Object...)`|||
|`RichText.empty()` / `.isTextual()` / `.isTextualArg(@Nullable Object)` / `.toComponent()`||`empty()` singleton; `isTextualArg` false only for a non-textual `RichNode`|
|`.text(String)` / `.component(Component)` / `.translatable(String\|LangEntry, @Nullable Object...)`|content||
|`.item(ItemStack[, int size[, boolean showDecorations]])` / `.image(VisualTexture, int, int\|SizedTexture)`|objects|box explicit; item 16px undecorated (`ItemNode.java:19-21`)|
|`.entity(Supplier<? extends @Nullable Entity>, int, int[, int, boolean])` / `.widget(Widget, int, int)`||explicit reserved box; never word-wraps|
|`.color(int\|TextColor\|ChatFormatting\|StyleVar<Integer>)` / `.bold()` / `.italic()` / `.underlined()` / `.font(ResourceLocation)`|pen|vanilla Style semantics; an earlier literal backs unset slots|
|`.highlight(int argb)`||fragment background, not the ink|
|`.verticalAlign(VerticalAlign)` / `.padding(Insets)`||in-line y (`RichTextLayouter.java:617-623`); padding grows the box (`RichTextLayouter.java:178-182`)|
|`.pushStyle()` / `.popStyle()` / `.clearStyle()`||unpaired pop throws (`RichText.java:281-287`)|
|`.onClickLast(ClickAction)` / `.onHoverLast(HoverAction)`||nothing added → throws (`RichText.java:406-409`)|
|`ClickAction.run(Runnable)` / `.of(Consumer<Context>)` / `ClickAction.Context(double,double,int)`||button not optional|
|`HoverAction.text(Component)` / `.tooltip(Tooltip)`||via the scene pipeline|
|`RichTexts.measure(RichText): RichTextMeasure` / `RichTexts.renderer()`||client-only; no renderer injection point|
|`RichTexts.layout(RichNode, LayoutConstraints): LaidOutText`||`RichText` is not a `RichNode`; elsewhere pass `text.root()`|
|`RichTextMeasure.layoutAt(int)` / `.invalidate()` / `.withWrap(boolean)` / `.withAlignment(TextAlignment)`||call `invalidate()` after a change; keyed by width (`RichTextWidget.java:229`)|
|`LaidOutText(float, float, List<TextLine>)` / `.fragmentAt(float, float)` / `.interactiveFragmentAt(float, float)`|hits|`width()`/`height()` are float; `@Nullable`, miss = null, local origin|
|`TextFragment(Kind, float, float, float, float, @Nullable String, RichTextStyle, RichNode, @Nullable ClickAction, @Nullable HoverAction)`||`Kind` = {text,object,space}; `contains` half-open; `interactive()` = click/hover|
|`LayoutConstraints.wrap(int)` / `.unconstrained()` / `.withAlignment(TextAlignment)`|bounds|negative width → IllegalArgumentException; unbounded = `Integer.MAX_VALUE`|
|`RichTextStyle.textColor(@Nullable ThemeColorResolver, int fallback)`|ink|slot hit → value, else literal, else `0x00000000` (`RichTextStyle.java:91-101`)|
|`ThemeColorResolver.of(StyleContext)` / `.ofActiveTheme()` / `.resolve(StyleVar<Integer>)`||`StyleContext` in-tree, `:root` out; null = unset|
|`RenderOptions.defaults` / `withDefaultColor(int)` / `withMouse(float,float)` / `withThemeColors(@Nullable ThemeColorResolver)`||each `with*` returns a new record|
|`RichTextRenderer.render(SceneCanvas, LaidOutText, float, float, RenderOptions)` / `CustomRenderer.render(SceneCanvas, float, float, float, float)`|SPI|implementable, not injectable|
|`LangEntry.of(String)` / `.get()` / `.get(Object...)` / `.component(Object...)` / `.colored(int, Object...)` / `.string(Object...)` / `.supplier(Object...)` / `.suffix(String)`|keys|`.string()` is for String slots only|
|`LangFile.add(String\|LangEntry\|ItemLike, String)` / `DistributedLangProvider.file(String)`||one file per domain|
|`DistributedLangProvider.add(String, String)` / `.addTranslations()`||items and blocks key off `getDescriptionId()`|
|`CloudLang.Keys.{debug,generalCategory,openDevtools,rebuildUi}`, `CloudLang.Ui.{empty,noContainer,syncing}`||from `src/main/lang/en_us/*.yaml`, never edited|

## Minimal example

```java
<!-- sample:TextSamples#literalDebugText --><!-- sample:TextSamples#interactiveThemedText -->
RichText doc = RichText.builder().color(0xFFAA00).text("Crafts with ")
        .item(new ItemStack(Items.DIAMOND), 16, true).translatable(CloudLang.Ui.empty)
        .onClickLast(ClickAction.run(() -> count++)).build();
<!-- sample:TextSamples#inlineObjects --><!-- sample:TextSamples#localizedInlineImage -->
RichTextMeasure m = RichTexts.measure(doc);
LaidOutText laid = m.layoutAt(160);
float w = laid.width(), h = laid.height();
TextFragment hit = laid.interactiveFragmentAt(10, 4);
<!-- sample:TextSamples#measureAndHitTest --><!-- sample:TextSamples#vanillaBridgeAndInk -->
```

## Contracts & pitfalls

- `LangEntry.key()` never belongs in a literal slot, or the raw key is painted: `RichText.of(String)`, `.text(String)`, a widget's `of(String)`/`setPlaceholder`.
- Never hand-type a key: nothing checks it at build time, so a typo surfaces only via `RichTextLayouter.java:214` (`orElse(node.key())`), which paints the key.
- A raw key may go only to the sinks in `LangKeyAsLiteralTextRule.java:39-48`: a KeyMapping ctor, a nimbus OptionSpec, `Component.translatable`, `.translatable`, `TranslatableNode`'s ctor, `LangFile.add`, `Map.get`. Argument position keeps it raw.
- Never feed a derived key (`LangEntry.of`, `.suffix`) back as a raw string; translate via `RichText.of(entry.get())` or `.translatable(entry)`.
- Never put `.string()` in a `RichText` or widget text slot; it is eager and freezes the language at the call.
- `.translatable` drops args with no placeholder (`RichTextLayouter.java:246`), and no shipped key has one; splicing follows the kind: `RichNode` inlined, vanilla components flattened, else `String.valueOf` (`RichTextLayouter.java:275-279`).
- `isTextual()` must come before `toComponent()`, which throws IllegalStateException on non-text nodes.
- `RichTexts.*` is client-only: it captures `Minecraft.getInstance().font` and the active language (`RichTextManager.java:49-54`); a reload drops it (`CloudLibClient.java:97`).
- Holders of a `RichTextMeasure` must `invalidate()` after changing content; the cache is keyed by width (`RichTextWidget.java:229`).
- Source stays ASCII: `pmd` CjkText rejects any line with U+4E00–U+9FFF, comments included. Em dashes and arrows are fine.

## See also

- [rich-text API](../text/rich-text-api.md)
- [i18n rule](../../../pmd-evidence/framework-rules/fw-05-lang-i18n.md)
- [10 — units](10-units-math.md)
- [04 — themes](04-styles-themes.md)
- [01 — widgets](01-widget-tree.md)
- [03 — layout](03-layout.md)
