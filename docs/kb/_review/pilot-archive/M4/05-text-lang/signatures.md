# Text & localization signatures

## Imports
`dev.vfyjxf.cloudlib.api.text.{RichNode, RichText, RichText.Builder, RichTextStyle, RichTexts, ClickAction, HoverAction, ThemeColorResolver, VerticalAlign, WidgetNode}`; `text.layout.{LaidOutText, LayoutConstraints, RichTextMeasure, TextFragment, TextLine, TextAlignment, GlyphMeasurer, TranslationResolver}`; `text.render.{RenderOptions, RichTextRenderer, CustomRenderer}`; `api.text*` = `@NullMarked`
`dev.vfyjxf.cloudlib.data.lang.{LangEntry, LangFile, DistributedLangProvider, CloudLang}`; generated from `build/generated/sources/langKeys/`, do not edit, no `%s` keys
MC/JDK — `net.minecraft.{network.chat.{Component, Style, TextColor, ClickEvent, HoverEvent}, world.item.{ItemStack, ItemLike}, world.entity.Entity, resources.ResourceLocation}` `org.jspecify.annotations.Nullable` `java.util.List` `java.util.function.{Supplier, Consumer}`

## Signatures

### api.text
`builder()` / `empty()` / `of(String)` / `of(Component)` / `of(RichNode)` / `of(LangEntry, @Nullable Object...)` / `isTextual()` / `isTextualArg(@Nullable Object)` / `toComponent()` — `empty()` singleton; `toComponent()` ISE
`Builder.text(String)` / `component(Component)` / `translatable(String|LangEntry, @Nullable Object...)` — content
`Builder.item(ItemStack[, int size[, boolean showDecorations]])` — 16px, undecorated (`ItemNode.java:19-21`)
`Builder.image(VisualTexture, int, int)` / `(SizedTexture)` / `entity(Supplier<? extends @Nullable Entity>, int, int[, int, boolean])` / `widget(Widget, int, int)` — elements; widget boxes never break
`Builder.color(int|TextColor|ChatFormatting|StyleVar<Integer>)` / `bold()` / `italic()` / `underlined()` / `font(ResourceLocation)` — vanilla `Style`, literal ink fallback
`Builder.highlight(int argb)` / `verticalAlign(VerticalAlign)` / `padding(Insets)` — bg / inline y / box (`RichTextLayouter.java:178-182`)
`Builder.pushStyle()` / `popStyle()` / `clearStyle()` / `onClickLast(ClickAction)` / `onHoverLast(HoverAction)` — pen scope; decorates last
`ClickAction.run(Runnable)` / `of(Consumer<Context>)` / `HoverAction.text(Component)` / `tooltip(Tooltip)` — `Context(double, double[, int])`

### layout
`RichTexts.measure(RichText) : RichTextMeasure` / `layout(RichNode, LayoutConstraints) : LaidOutText` / `renderer() : RichTextRenderer` — client-only, no renderer injection
`RichTextMeasure.layoutAt(int) : LaidOutText` / `invalidate()` / `withWrap(boolean)` / `withAlignment(TextAlignment)` — width cache
`LaidOutText(float, float, List<TextLine>)` + `width()` / `height()` / `fragmentAt(float, float)` / `interactiveFragmentAt(float, float)` — `@Nullable`, null on miss, top-left origin
`TextFragment(Kind, float x/y/width/height, @Nullable String text, RichTextStyle, RichNode source, @Nullable ClickAction/HoverAction)` — `Kind`={text,object,space}; `contains` half-open; `interactive()`=has action
`LayoutConstraints.wrap(int)` / `unconstrained()` / `withAlignment(TextAlignment)` — non-negative width

### render
`RichTextStyle.textColor(@Nullable ThemeColorResolver, int fallback)` — ink
`ThemeColorResolver.of(StyleContext)` / `ofActiveTheme()` / `resolve(StyleVar<Integer>) : @Nullable Integer` — slots
`RenderOptions.defaults` / `withDefaultColor(int)` / `withMouse(float, float)` / `withThemeColors(@Nullable ThemeColorResolver)` — `with*` = new record
`RichTextRenderer.render(SceneCanvas, LaidOutText, float, float, RenderOptions)` — SPI
`CustomRenderer.render(SceneCanvas, float, float, float, float)` — SPI

### data.lang
`LangEntry.of(String)` / `get()` / `get(Object...)` / `component(Object...)` / `colored(int, Object...)` / `string(Object...)` / `supplier(Object...)` / `suffix(String)` — key carrier
`LangFile.add(String|LangEntry|ItemLike, String)` — file/domain; item/block `getDescriptionId()`
`DistributedLangProvider.file(String)` / `add(String, String)` / `addTranslations()` — datagen
`CloudLang.Keys.{debug, generalCategory, openDevtools, rebuildUi}` / `CloudLang.Ui.{empty, noContainer, syncing}` — generated
