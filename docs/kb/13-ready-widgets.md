# Ready-made controls

> When-to-read: you need a button, panel, slider, text field, toggle, meter or icon row that already ships — how to build, shape and listen to it.

## Mental model

The `dev.vfyjxf.cloudlib.ui.widget` package ships 26 public controls, each an ordinary tree node: build it with a static factory (a few expose a constructor), shape it with fluent setters, hand it to `addWidget`/`addChild`. Mounting, focus, listeners, dragging are doc 01's; here constructors stay private behind `create()`/`of(...)` and every setter returns the concrete type. Compound controls own `::part(name)` sub-nodes — absolute `WidgetPart.java:64`, flowed `PartNode.java:45` — painted by the stylesheet, not code.

## Packages & imports

- `dev.vfyjxf.cloudlib.ui.widget` — the control set below and its package-private helpers.
- `dev.vfyjxf.cloudlib.ui` — `ui.Textures`, the shared pixel-art constants.
- `dev.vfyjxf.cloudlib.api.ui.base` — `Widget`, `CompositeWidget`.
- `dev.vfyjxf.cloudlib.api.ui.texture` — `VisualTexture`, `ColorTexture`, `ImageTexture`, `SizedTexture`, `NineSliceTexture`.
- `dev.vfyjxf.cloudlib.data.lang` — `data.lang.LangEntry`; `dev.vfyjxf.cloudlib.api.text` — `RichText`.

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `BoxWidget.create()` | box | no flex default (`BoxWidget.java:12,26`) |
| `ColumnWidget.create([int spacing])` | column | `flexColumn`; spacing → `rowGap` (`ColumnWidget.java:24,44`) |
| `RowWidget.create([int spacing])` | row | `flexRow`; spacing → `columnGap` (`RowWidget.java:24,44`) |
| `SpacerWidget.create([float])` / `fixed(float)` | gap | `create` grows; `fixed` = grow 0 (`SpacerWidget.java:24,32,48`) |
| `DividerWidget.horizontal()` / `vertical()` | divider | cross-axis only (`DividerWidget.java:17,33,64`) |
| `PanelWidget.create([String title])` | panel | paints own bg/border/title; children offset by padding+border (`PanelWidget.java:50,103,136`) |
| `LabelWidget.of(String\|Component\|LangEntry[, Object...])` | label | rich-text measure; alignment honoured (`LabelWidget.java:42,50,147`) |
| `TextWidget.of(String\|Component\|LangEntry[, Object...])` | text | rich-text measure (`TextWidget.java:40,48`) |
| `RichTextWidget.of(RichText\|Component\|String\|LangEntry, Object...)` | rich text | rich-text measure, aligned; embedded widgets absolute, track their fragment (`RichTextWidget.java:86,178,227,401`) |
| `ButtonWidget.of(String\|Component[, Runnable])` | button | ctor wires mouse handlers + onMount measure `font.width+8 × lineHeight+4`; `setEnabled(boolean)` swaps `:enabled`→`:disabled`; `setTextures(VisualTexture,VisualTexture,VisualTexture)` loses to a theme (`ButtonWidget.java:51,94,144,165,212`) |
| `ChipWidget.of(String, Runnable)` | chip | fires on click and Enter/KP-Enter/Space; never dirties layout (`ChipWidget.java:21,28,43,60`) |
| `ToggleWidget.create([boolean initial])`, `setToggled(boolean)`, `toggle()`, `onToggle(@Nullable Consumer<Boolean>)` | toggle | click runs `toggle()`; `:checked` mirrors the flag; never dirties layout (`ToggleWidget.java:38,73,97,105`) |
| `SliderWidget.create()` / `create(double min,double max)` | slider | clamps to `[min,max]`; `onValueChanged` fires only on real change; drags via `sceneToLocal` (`SliderWidget.java:93,136,167,216`) |
| `TextFieldWidget.create([String text])` | text field | focusable, tickable; tick blinks the caret; non-editable → `:disabled` (`TextFieldWidget.java:62,71,109,284`) |
| `ImageWidget.of(VisualTexture)` | image | sizes from `SizedTexture`; null draws nothing (`ImageWidget.java:29,33,43`) |
| `EntityPreviewWidget(Supplier<@Nullable ? extends Entity>, int width, int height[, int scale, boolean followMouse])` | entity preview | supplier re-read per frame; `scale <= 0` auto-fits (`EntityPreviewWidget.java:50,64,76`) |
| `EntityTagWidget(LivingEntity[, @Nullable String label])` | entity tag | public constructor (`EntityTagWidget.java:23,27`) |
| `ProgressBarWidget.create([DoubleSupplier])` | progress meter | `leftToRight`/`rightToLeft`/`topToBottom`/`bottomToTop`; supplier re-read per render (`ProgressBarWidget.java:29,67,97,113`) |
| `InfoBarWidget.of(double\|DoubleSupplier)` / `segmented(Segment...|List<Segment>)` / `Segment.of(double[, String styleClass])` | info bar | declaration order, clipped; class per segment (`styleOk`/`styleWarn`/`styleDanger`/`styleInfo`); shape is the sheet's — `--pattern` (`none`/`stripes`/`hatch`/`dots`) in `--pattern-ink`, `--fill-bevel` for the edge, `--fill-wash` below, `--fill-rule` (`under`/`through`/`meniscus`) in `--fill-rule-ink`, `--frame-thickness` insets; axes/ticks: [16](16-meter-widgets.md) (`InfoBarWidget.java:134,144,149,170,414,509,512,515,518,521,524,527`) |
| `HealthPlateWidget.of(LivingEntity)`; `HealthPlateWidget(DoubleSupplier,DoubleSupplier,Supplier<@Nullable Component>[, BooleanSupplier, IntSupplier])` | health plate | Neat-style: ≥52px, 4px bar, ≤3 numbers; values pulled per render; custom name italic (`HealthPlateWidget.java:67,85,115`) |
| `IconRowWidget.items(List<ItemStack>, int max)` / `single(ItemStack)`; `SlotGridWidget(int columns)`; `ItemStripWidget()` | item cells | 18px cells at `index * cell` (strip 17px, max 9); `IconRenderMode.flat` batches the atlas sprite, `.model` the vanilla 3D renderer (`IconRowWidget.java:57,112,142`; `SlotGridWidget.java:39,60`; `ItemStripWidget.java:21,30`; `IconRenderMode.java:16`) |
| `SectionHeaderWidget.of(String\|Component\|RichText)` | section header | parts `::part(title)`/`::part(rule)`; sheet `height` beats `setRuleThickness` (`SectionHeaderWidget.java:67,132,142,166`) |
| `KVRowWidget.of(String\|Component, String\|Component\|RichText)` | kv row | parts `::part(label)`/`::part(value)`; tag pinned to `kv-row`; `labelWidth(0)` = auto (`KVRowWidget.java:46,85,166,211`) |
| `WidgetPart.java:37,64,103` / `PartNode.java:32,45` / `SlotCellWidget.java:38,41` / `Textures.java:21,53,183` | helpers | package-private absolute/flowed sub-node, the `.slot` cell class; `WidgetPart.syncAll` re-syncs parts before children render; `NineSliceTexture`/`ImageTexture` constants (`frame`, `flat`, `inset`, `dark`, `slotBase`, `Switch.on`), some ctor defaults |

## Minimal example

```java
PanelWidget demo() {
    ColumnWidget body = ColumnWidget.create(4);
    RowWidget actions = RowWidget.create(6);
    actions.addWidget(ButtonWidget.of("Apply", () -> body.addStyleClass("applied")));
    actions.addWidget(SpacerWidget.create());
    body.addWidget(TextFieldWidget.create().setPlaceholder("filter").onTextChanged(t -> body.addStyleClass("dirty")));
    body.addWidget(actions);
    PanelWidget panel = PanelWidget.create("Demo").setContentPadding(6);
    panel.addChild(body);
    return panel;
}
```

<!-- sample:ReadyWidgetSamples#panelOfChildren -->
<!-- sample:ReadyWidgetSamples#wireInputs -->
<!-- sample:ReadyWidgetSamples#liveReadouts -->
<!-- sample:ReadyWidgetSamples#imageAndTexture -->

## Contracts & pitfalls

- Never assume a public constructor: only `EntityTagWidget.java:23`, `EntityPreviewWidget.java:50`, `HealthPlateWidget.java:77,85`, `ItemStripWidget.java:21`, `SlotGridWidget.java:39` are public.
- Never push a live value through a setter each frame — pass the supplier (`ProgressBarWidget.java:97`; `InfoBarWidget.java:139`; `HealthPlateWidget.java:97`): a supplied value is read per render, no relayout.
- A setter's texture never outranks a theme (`ButtonWidget.java:212`; `ToggleWidget.java:135`): most `renderInternal`s take the resolved background, falling back only when the sheet paints none.
- Never expect taffy to measure the item cells (`IconRowWidget.java:57`, `SlotGridWidget.java:39`, `ItemStripWidget.java:21`): they are absolute, so each widget declares its own size in a default style (`IconRowWidget.java:177`; `SlotGridWidget.java:83`).

## See also

- [01-widget-tree.md](01-widget-tree.md) lifecycle · [03-layout.md](03-layout.md) flex · [04-styles-themes.md](04-styles-themes.md) `::part` · [05-text-lang.md](05-text-lang.md) rich text · [11-canvas-misc.md](11-canvas-misc.md) nine-slice
- consumer wiring: `../NimbusProjection/src/main/java/dev/vfyjxf/nimbus/content/detail/`
