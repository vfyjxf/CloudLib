# Text and localization

> When to read: `RichText`, translation keys (`LangEntry`/`CloudLang`), i18n discipline.

## Mental model

`RichText` is immutable — content nodes, `StyledNode` wrappers, `GroupNode` roots — styles inherit down it; the builder pen is a scoped stack (`pushStyle`/`popStyle`), and `onClickLast`/`onHoverLast` decorate only the last-added node. Translation and theme colors resolve at layout/render time, so a locale switch or theme hot-swap needs only a re-layout. Layout (flatten, break, assemble) yields `LaidOutText`, for rendering and hit-testing alike. Keys live in `dev.vfyjxf.cloudlib.data.lang.LangEntry`: `.key()` feeds key sinks only; text slots take `entry.get()`/`RichText`/`Component`.

## Packages & imports

Prefix `dev.vfyjxf.cloudlib.`

- Project: `api.text.{RichNode,RichText,RichTextStyle,RichTexts,ClickAction,HoverAction,ThemeColorResolver,VerticalAlign,WidgetNode}`, `api.text.layout.{LaidOutText,LayoutConstraints,RichTextMeasure,TextFragment,TextLine,TextAlignment,GlyphMeasurer,TranslationResolver}`, `api.text.render.{RenderOptions,RichTextRenderer,CustomRenderer}`, `data.lang.{LangEntry,LangFile,DistributedLangProvider,CloudLang}`
- MC: `net.minecraft.{network.chat.{Component,Style,TextColor,ClickEvent,HoverEvent}, world.item.{ItemStack,ItemLike}, resources.ResourceLocation, world.entity.Entity}`
- Annotations/JDK: `org.jspecify.annotations.Nullable`, `java.util.List`, `java.util.function.{Supplier,Consumer}`

`CloudLang` generates into `build/generated/sources/langKeys/`; `api.text*` is `@NullMarked`; `GlyphMeasurer`/`TranslationResolver` are engine SPIs.

## API quick reference

`[...]` = optional args; bare rows are `RichText.Builder` methods.

| Signature | Purpose | Contract |
|---|---|---|
| `RichText.builder()`/`of(String)`/`of(Component)`/`of(RichNode)`/`of(LangEntry, @Nullable Object...)`/`empty()`/`isTextual()`/`isTextualArg(@Nullable Object)`/`toComponent()` | Factory | `empty()` singleton; `toComponent()` ISE with non-text nodes |
| `text(String)`/`component(Component)`/`translatable(String\|LangEntry, @Nullable Object...)` | Content | `RichNode` inlined, `Component` flattened, else `String.valueOf` (`RichTextLayouter.java:275-279`); no `%s` → inert (`:246`) |
| `item(ItemStack stack[, int size[, boolean showDecorations]])` | Item | omitted = 16px, no decorations (`ItemNode.java:19-21`) |
| `image(VisualTexture, int, int)`/`image(SizedTexture)`/`entity(Supplier<? extends @Nullable Entity>, int, int[, int, boolean])`/`widget(Widget, int, int)` | Objects | box size explicit; `widget` box never word-wraps |
| `color(int \| TextColor \| ChatFormatting \| StyleVar<Integer>)`/`bold()`/`italic()`/`underlined()`/`font(ResourceLocation)`/`highlight(int argb)`/`verticalAlign(VerticalAlign)`/`padding(Insets)` | Pen | vanilla `Style` semantics; literal color falls back to theme slot; highlight = fragment bg, padding grows box, verticalAlign = in-line y (`RichTextLayouter.java:178-182`) |
| `pushStyle()`/`popStyle()`/`clearStyle()`/`onClickLast(ClickAction)`/`onHoverLast(HoverAction)` | Decor | unpaired pop or no node → ISE (`RichText.java:281-287,406-409`) |
| `ClickAction.run(Runnable)`/`of(Consumer<Context>)`; `HoverAction.text(Component)`/`tooltip(Tooltip)` | Action | `ClickAction.Context(double mouseX, double mouseY, int button)`; text/tooltip via scene pipeline |
| `RichTexts.measure(RichText): RichTextMeasure`/`layout(RichNode, LayoutConstraints): LaidOutText`/`renderer()` | Entry | `RichText` is not `RichNode`; outside the pipeline pass `text.root()`; client-only |
| `RichTextMeasure.layoutAt(int): LaidOutText`/`invalidate()`/`withWrap(boolean)`/`withAlignment(TextAlignment)` | Cache | keyed by width, read at render time (`RichTextWidget.java:229`); `invalidate` after change |
| `LaidOutText(float width, float height, List<TextLine> lines)` + `width()`/`height()`/`fragmentAt(float, float)`/`interactiveFragmentAt(float, float)` | Hits | float sizes; hits `@Nullable TextFragment`, miss null; local top-left origin |
| `TextFragment(Kind kind, float x, float y, float width, float height, @Nullable String text, RichTextStyle style, RichNode source, @Nullable ClickAction onClick, @Nullable HoverAction onHover)` | Fragment | `Kind`={text,object,space}; `contains` half-open; `interactive()` = click/hover present |
| `LayoutConstraints.wrap(int)`/`unconstrained()`/`withAlignment(TextAlignment)` | Bounds | `unbounded`=`Integer.MAX_VALUE`; `maxWidth<0` → IAE |
| `RichTextStyle.textColor(@Nullable ThemeColorResolver, int fallback)`; `ThemeColorResolver.of(StyleContext)`/`ofActiveTheme()`/`resolve(StyleVar<Integer>): @Nullable Integer` | Ink | slot hit → value, miss → literal ink else `0x00000000` (`RichTextStyle.java:91-101`); `of` in-tree, `ofActiveTheme` out |
| `RenderOptions.defaults`/`withDefaultColor(int)`/`withMouse(float, float)`/`withThemeColors(@Nullable ThemeColorResolver)` | Render | `with*` returns a new record |
| `RichTextRenderer.render(SceneCanvas, LaidOutText, float, float, RenderOptions)`; `CustomRenderer.render(SceneCanvas, float, float, float, float)` | SPI | implementable, but `RichTexts.renderer()` has no injection point |
| `LangEntry.of(String)`/`get()`/`get(Object...)`/`component(Object...)`/`colored(int, Object...)`/`string(Object...)`/`supplier(Object...)`/`suffix(String)` | Keys | `.string()` eager, String slots only; `suffix` derives key |
| `LangFile.add(String \| LangEntry \| ItemLike, String)`; `DistributedLangProvider.file(String)`/`add(String, String)`/`addTranslations()`; `CloudLang.Keys.{debug, generalCategory, openDevtools, rebuildUi}`/`CloudLang.Ui.{empty, noContainer, syncing}` | Datagen | one file per locale; item/block via `getDescriptionId()`; generated from `src/main/lang/en_us/*.yaml`, never edited; no repo key has `%s` |

## Minimal example

```java
RichText doc = RichText.builder().color(0xFFAA00).text("Crafts with ")
        .item(new ItemStack(Items.DIAMOND), 16, true)
        .translatable(CloudLang.Ui.syncing)
        .build();
RichTextMeasure m = RichTexts.measure(doc).withWrap(true);
LaidOutText laid = m.layoutAt(160);  // int maxWidth
float w = laid.width(), h = laid.height();  // float
TextFragment hit = laid.interactiveFragmentAt(10, 4);  // null on miss
```

<!-- sample:TextSamples#literalDebugText --> <!-- sample:TextSamples#interactiveThemedText --> <!-- sample:TextSamples#localizedInlineImage --> <!-- sample:TextSamples#inlineObjects --> <!-- sample:TextSamples#measureAndHitTest --> <!-- sample:TextSamples#vanillaBridgeAndInk -->

## Contracts & pitfalls

- never give `LangEntry.key()` to a literal text slot (`RichText.of(String)`, `Builder.text`, widget `of(String)`/`setPlaceholder`): it paints the bare key. Whitelist: `KeyMapping`, `OptionSpec`, `Component`/`Builder.translatable`, `TranslatableNode`, `LangFile.add`, `Map.get` (`LangKeyAsLiteralTextRule.java:39-48`).
- never hand-type a bare key: typos surface only at `RichTextLayouter.java:214` (`orElse(node.key())`), painting the key; no build-time check; a key with no placeholder drops its args (`:246`).
- never feed a derived key as a raw string; wrap it with `LangEntry.of`/`suffix`.
- must translate via `RichText.of(entry.get())` or `Builder.translatable(entry)`; a bare key in an arg position is still bare.
- never put `.string()` in a `RichText`/widget text slot: it freezes the current language.
- must call `isTextual()` before `toComponent()`; embedded widget size is an explicit reserved box (`01-widget-tree.md`).
- `RichTexts.*` is client-only (`Minecraft.getInstance().font`, active language — `RichTextManager.java:49-54`); `CloudLibClient.java:97` drops the cache on reload, so `RichTextMeasure` holders must `invalidate()`.
- Source is zero-CJK, comments included; `pmd CjkText` scans lines for U+4E00–U+9FFF; em dash/arrows are fine.

## See also

Deep read [../text/rich-text-api.md](../text/rich-text-api.md); rule `pmd-evidence/framework-rules/fw-05-lang-i18n.md`; related [10](10-units-math.md) [04](04-styles-themes.md) [01](01-widget-tree.md) [03](03-layout.md).

<!-- fixed from v2: ClickAction.Context(double,double,int) - v2 marked int optional. -->
