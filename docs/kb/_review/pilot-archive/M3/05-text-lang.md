# Text and localization cookbook
> Read when building rich text or placing translation keys.

## Write a translated line, plain or with rich args
Content is a key, not a literal; args splice only where the localized pattern has a placeholder.
```java
LangEntry title = CloudLang.Ui.syncing;  // generated constant, never hand-typed
RichText plain = RichText.of(title.get());  // resolved on read
RichText args = RichText.builder()
        .translatable(CloudLang.Ui.syncing, new ImageNode(texture, 9, 9), count).build();
LangEntry derived = title.suffix(".tooltip");  // derived keys stay LangEntry
String frozen = title.string(count);  // already resolved: String slots only
LangEntry a = CloudLang.Keys.debug;  // + generalCategory / openDevtools / rebuildUi
LangEntry b = CloudLang.Ui.empty;  // + noContainer / syncing
```
<!-- sample:TextSamples#localizedInlineImage -->
Signature: `RichText.of(String|Component|RichNode)/of(LangEntry,@Nullable Object...)/empty()/isTextualArg(@Nullable Object)`, `Builder.text(String)/component(Component)/translatable(String|LangEntry,@Nullable Object...)`, `LangEntry.of(String)/get()/get(Object...)/component(Object...)/colored(int,Object...)/supplier(Object...)/string(Object...)`.
Contract: never put `LangEntry.key()` or `.string()` in a literal text slot (`RichText.of(String)`, `Builder.text`, widget `of(String)`, `setPlaceholder`): the key paints `cloudlib.ui.empty`, the string freezes the language; a bare key string in an argument position is a raw key too. Whitelisted key sinks: `KeyMapping` ctor, `OptionSpec`, `Component`/`Builder.translatable`, `TranslatableNode`, `LangFile.add`, `Map.get` (`LangKeyAsLiteralTextRule.java:39-48`).
Contract: never hand-type a key: `orElse(node.key())` paints the typo as itself (`RichTextLayouter.java:214`), unchecked; use generated constants (`build/generated/sources/langKeys/`), sources stay CJK-free (`pmd CjkText`). Args are `Object...`: `RichNode` inlines, `Component` flattens, the remainder goes through `String.valueOf` (`RichTextLayouter.java:275-279`), and a pattern without `%s` drops them (`:246`).

## Style a range with a scoped pen, then decorate the last node
The pen applies to everything added after it; click/hover bind to the node just added.
```java
StyleVar<Integer> warning = StyleVar.color("--warning");
RichText doc = RichText.builder()
        .color(0xFFAA00)
        .color(warning)  // theme slot; literal .color(int) above is the fallback
        .pushStyle().bold().underlined().text(" and one more").popStyle()
        .highlight(0x40FFAA00).verticalAlign(VerticalAlign.baseline)
        .padding(Insets.symmetric(1, 2))
        .text("[+1]")
        .clearStyle()  // pen resets: later content is unstyled
        .onClickLast(ClickAction.run(increment))  // or ClickAction.of(ctx -> ...)
        .onHoverLast(HoverAction.text(Component.literal("Increments")))
        .build();
int ink = style.textColor(ThemeColorResolver.ofActiveTheme(), 0xFFFFFFFF);
if (!text.isTextual()) return null;  // non-textual docs cannot degrade
MutableComponent vanilla = text.toComponent().withStyle(Style.EMPTY.withColor(ink));
```
Signature: `Builder.color(int|TextColor|ChatFormatting|StyleVar<Integer>)/italic()/font(ResourceLocation)`, `ThemeColorResolver.of(StyleContext)/resolve(StyleVar<Integer>):@Nullable Integer`, `ClickAction.of(Consumer<Context>)/vanilla(ClickEvent)`, `HoverAction.tooltip(Tooltip)/vanilla(HoverEvent)`, context `(double,double[,int button])`.
Contract: must pair `pushStyle()`/`popStyle()` and add content before `onClickLast`/`onHoverLast`: unmatched `popStyle()` (`RichText.java:281-287`) or a missing node (`:406-409`) throws ISE; ink order is slot, literal, `0x00000000` (`RichTextStyle.java:91-101`).
Contract: must check `isTextual()` before `toComponent()`: a document with non-textual nodes throws ISE there.

## Mix replaced objects into the flow
Objects reserve an explicit box, so give the size and align them on the line.
```java
RichText doc = RichText.builder()
        .verticalAlign(VerticalAlign.baseline)
        .padding(Insets.symmetric(1, 2))
        .text("Crafts with ").item(stack, 16, true)  // size 16 + decorations
        .item(stack)  // defaults: 16px, no decorations
        .spacer(4).image(texture, 9, 9)
        .newline().text("no decorations")
        .build();
```
Signature: `item(ItemStack[,int size[,boolean showDecorations]])`, `image(VisualTexture,int,int)/image(SizedTexture)`, `entity(Supplier<? extends @Nullable Entity>,int width,int height[,int scale,boolean followMouse])`, `widget(Widget,int width,int height)`.
Contract: omitting the `item` size means 16px, no decorations (`ItemNode.java:19-21`); `padding` grows the box, `verticalAlign` sets the in-line y (`RichTextLayouter.java:178-182`).
Contract: never size an embedded `widget` by content: its width/height is a reserved box, no word-wrap (see `01-widget-tree.md`); it mounts a `WidgetNode`.

## Measure, lay out, and hit-test outside a widget
One measured document yields the size, the width-based layout, and the hit-test source.
```java
RichTextMeasure measure = RichTexts.measure(text).withWrap(true).withAlignment(TextAlignment.center);
LaidOutText laid = measure.layoutAt(160);  // int maxWidth; float sizes out
TextFragment hit = laid.interactiveFragmentAt(px, py);  // null when none
TextFragment any = laid.fragmentAt(px, py);
measure.invalidate();  // drop after a font/locale change
LaidOutText full = RichTexts.layout(doc.root(), LayoutConstraints.wrap(200).withAlignment(TextAlignment.center));
RenderOptions opts = RenderOptions.defaults.withDefaultColor(0xFFFFFFFF).withMouse(mx, my);
RichTexts.renderer().render(canvas, full, 4.0f, 4.0f, opts.withThemeColors(ThemeColorResolver.ofActiveTheme()));
```
<!-- sample:TextSamples#measureAndHitTest -->
Signature: `RichTexts.measure(RichText):RichTextMeasure/layout(RichNode,LayoutConstraints):LaidOutText/renderer():RichTextRenderer` (`RichText` is not a `RichNode`, so pass `root()`), `RichTextMeasure.layoutAt(int):LaidOutText`, `LaidOutText(float width,float height,List<TextLine> lines)/width()/height()`, `LayoutConstraints.unconstrained()`, `TextFragment(Kind,float x,y,width,height,@Nullable String text,RichTextStyle,RichNode source,@Nullable ClickAction/HoverAction)/contains(float,float)/interactive()`, `RichTextRenderer.render(SceneCanvas,LaidOutText,float x,float y,RenderOptions)`, `CustomRenderer.render(SceneCanvas,float,float,float,float)`, `RichText.root():GroupNode`.
Contract: fragment lookups return `@Nullable` over a half-open rect; `Kind`={text,object,space}; `interactive()` needs a click or hover; the measure is width-keyed and is also the render-time access path (`RichTextWidget.java:229`); `LayoutConstraints.unbounded` is `Integer.MAX_VALUE` and a negative `maxWidth` throws IAE; `RenderOptions` is a record, so every `with*` returns a new instance.
Contract: `RichTexts.*` is client-only, reading the font and active language (`RichTextManager.java:49-54`); a reload clears the global cache (`CloudLibClient.java:97`) but you must `invalidate()` held `RichTextMeasure`s; `RichTexts.renderer()` has no injection point (implement `CustomRenderer`); `GlyphMeasurer`/`TranslationResolver` are the engine SPI, and all three `api.text*` packages are `@NullMarked`.

## Emit the language files at datagen time
One domain per yaml file, registered once from a `DistributedLangProvider`.
```java
public final class EnUsLang extends DistributedLangProvider {
    public EnUsLang(PackOutput output) { super(output, "cloudlib", "en_us"); }

    @Override
    protected void addTranslations() {
        file("items").add(Items.DIAMOND, "Diamond");  // ItemLike -> getDescriptionId()
        file("main").add(CloudLang.Ui.empty, "Empty");  // LangEntry -> its key
    }
}
```
Signature: `LangFile.add(String key|EntityType<?>|MobEffect,String value)`, `DistributedLangProvider.file(String)/add(String,String)/addTranslations()`.
Contract: never split one domain across files: `file(name)` maps to `<name>.yaml`, created on first use; the shorthand `add(key,value)` writes `main.yaml`.
