# Verification: 13-ready-widgets.md (A-source-truth, M1 / ≤8192-byte budget)

Verification target: `docs/kb/13-ready-widgets.md` (new this session) + companion sample
`src/samples/java/dev/vfyjxf/cloudlib/samples/ReadyWidgetSamples.java` + the routing row in
`docs/kb/_index.md` + the widget package it documents (`dev.vfyjxf.cloudlib.ui.widget`).
Method (this round, independently re-done — the writer's summary is not trusted): every one of the
**30 cited source files** was opened in full (`ui.widget` = 26 public + 4 package-private, plus
`dev.vfyjxf.cloudlib.ui.Textures`); every `File.java:line` anchor resolved to its landing line; every
factory/ctor signature, parameter meaning and contract clause traced to implementation; the
`::part(name)` absolute-vs-flowed split (`WidgetPart`/`PartNode`/`SlotCellWidget`/`TextPartNode`), the
private-ctor idiom, the supplier-re-read idiom and the theme-over-code-texture rule re-derived from
source; the 4 sample methods checked for semantics (not compilation) against the real APIs; the
`_index.md` row checked against the file's `> When-to-read:` line; and the FQN trap re-run by hand.

Final state: `8185 bytes` (≤8192, **7 B headroom**); `python3 docs/kb/tools/kb_check.py`
**PASS — 13 topic files, 0 failures, 0 warnings**; `./gradlew compileSamplesJava` **BUILD SUCCESSFUL**.

## Verification counts

| Item | Count | Verdict |
|---|---|---|
| `File.java:line` anchors (occurrences / distinct pairs) | 110 / 95 | 95 of 95 in range, 0 out of range, 0 fabricated |
| anchor groups (mental model + table cells + pitfalls) | 49 | all land on the member the cell names, or a neighbour of it (5 loose, listed below) |
| API quick-reference rows | 11 | signature + contract traced to source, 0 fabricated |
| pitfall bullets | 4 | 1 **false** (fixed), 2 universal-but-false (fixed), 1 exact |
| sample markers / methods | 4 / 4 | all resolve; semantics sound against the real widget APIs |
| public / package-private inventory | 26 / 4 | matches the file's "26 public controls" claim |
| cross-file 8-gram overlap (all 12 neighbours) | 0.0000% | mechanically confirms zero restatement of 01/04 facts |
| FQN trap (`dev.vfyjxf.cloudlib.ui.Textures` shape) | 0 present | avoided — package and type are written apart, so kb_check's FQN rule never fires |
| fabricated types / calls / anchors | 0 | — |

## Anchor-by-anchor evidence (actual landing content)

| Anchor | Landing | Verdict |
|---|---|---|
| `BoxWidget.java:12,26` | `public class BoxWidget extends CompositeWidget<Widget>` — empty `private BoxWidget() {}` at :20 | exact (no flex default) |
| `ColumnWidget.java:24,44` | `create()` / `setSpacing(int)` → `UIStyles.rowGap(spacing)` at :46; `flexColumn` at :33 | exact (flexColumn itself not anchored) |
| `RowWidget.java:24,44` | `create()` / `setSpacing(int)` → `UIStyles.columnGap(spacing)` at :46; `flexRow` at :33 | exact |
| `SpacerWidget.java:24,32,48` | `create()` / `fixed(float)` → `setFlexGrow(0)` at :33 / `setMinLength` → `minWidth`+`minHeight`; ctor `flexGrow(1)` at :37 | exact |
| `DividerWidget.java:17,33,64` | `enum Orientation{horizontal,vertical}` / `horizontal()` / `setThickness(int)`; cross-axis geometry at :86-92 | exact (line at :86-92 not anchored) |
| `PanelWidget.java:50,103,136` | `create()` / `setContentPadding(int)` / `renderInternal` painting bg :144, border :147-151, title bar :157, child translate `borderWidth + contentPadding` :169 | exact |
| `ButtonWidget.java:51,94,144,165,212` | `of(String)` / `onMount` → measure `font.width+8 × lineHeight+4` :97 / `styleStates()` removes `enabled`, adds `disabled` :147-148 / `setTextures(normal,hover,pressed)` / `style().visualContext().background()` | exact |
| `ChipWidget.java:21,28,43,60` | `of(String,Runnable)` / `setFocusable(true)` / `onKeyPressed` → ENTER, KP_ENTER, SPACE :44-46 / `setLabel` | exact |
| `ToggleWidget.java:38,73,97,110,135` | `create()` / `setToggled` → `checked` state :77-79 / `toggle()` calls `onToggle` / `setTextures` / themed-background read | exact; `onToggle(Consumer<Boolean>)` is at **:105**, not anchored |
| `SliderWidget.java:93,101,167,216` | `create()` / `create(min,max,initial)` / `setValue` clamps :168, fires only on change :169 / `onValueChanged` | exact; the 2-arg `create` is **:97** and `sceneToLocal` **:136** |
| `TextFieldWidget.java:62,71,109,207` | `create()` / `setFocusable(true)` / `onKeyPressed` / `@Override` immediately above `styleStates()` :208 | exact; tick/caret blink at :254 and :284 |
| `LabelWidget.java:42,50,147` | `enum TextAlign{left,center,right}` / `of(String)` / `setAlign` re-aligns the measure :149-155 | exact |
| `TextWidget.java:40,48` | `of(Component)` / `of(LangEntry)` — no align API anywhere in the class | exact |
| `RichTextWidget.java:86,178,227,401` | `of(RichText)` / `setAlignment` / `laidOut()` / `hoverTooltip`; embedded widgets become `positionAbsolute` children :319 positioned per fragment :339 | exact |
| `ImageWidget.java:29,33,43` | `of(VisualTexture)` / `of(ResourceLocation,int,int)` / `instanceof SizedTexture` → `sizeOf`; null texture → `return` :77-79 | exact |
| `EntityPreviewWidget.java:50,64,76` | 3-arg ctor / 5-arg ctor / `onMount` measure `FloatSize(previewWidth,previewHeight)`; auto-fit clamp `scale > 0 ? scale : 0` :74; supplier read in `renderInternal` :115 | exact |
| `EntityTagWidget.java:23,27` | `EntityTagWidget(LivingEntity)` / `EntityTagWidget(LivingEntity,@Nullable String)` | exact |
| `ProgressBarWidget.java:29,67,97,113` | `enum Direction{leftToRight,rightToLeft,topToBottom,bottomToTop}` / `create()` / `setProgressSupplier` / `setDirection` | exact |
| `InfoBarWidget.java:121,131,157,241` | `of(double)` / `segmented(Segment...)` / `record Segment` (with `styleOk/warn/danger/info` at :78-84, `Segment.of` at :160/:165) / `mark(double)` | exact; `mark` sits outside the cell's claims |
| `HealthPlateWidget.java:67,85,115` | `of(LivingEntity)` binds 5 live suppliers :68-74 / 5-arg ctor / `setShowCurrentHealth`; board 52px :34, bar 4px :35, italic custom name :247 | exact (3-arg ctor at :77) |
| `IconRowWidget.java:57,112,142` | `items(List,int)` / `slotBacked(boolean)` / `cellX(int) = index*cell` with `cell = SlotCellWidget.cell = 18` :46 | exact |
| `SlotGridWidget.java:39,60` | `SlotGridWidget(int columns)` / `setItems` — both **public** | exact |
| `ItemStripWidget.java:21,30` | `public ItemStripWidget()` / `public void setItems(List<ItemStack>)`; `cell = 17`, `max = 9` :16-17 | exact |
| `IconRenderMode.java:16` | `public enum IconRenderMode { flat, model }`, javadoc: flat = batched atlas sprite, model = vanilla 3D path | exact |
| `SectionHeaderWidget.java:67,132,142,166` | `of(String)` / `setRuleThickness` / `setRuleTexture` / `syncDefaults` (row `flexRow`+`alignItemsCenter`+`columnGap`) | exact |
| `KVRowWidget.java:46,85,166,211` | `public static final String tag = "kv-row"` / `of(String,Component)` / `labelWidth(int)` → AUTO when 0 :168 / row defaultStyle | exact |
| `Textures.java:21,53,183` | `frame` 32×37 / `slotBase` 18×18 / `Switch.on` 20×13 | exact |
| `WidgetPart.java:37,103` | `class WidgetPart extends Widget` (package-private) / `static void syncAll(CompositeWidget<?>)`; `positionAbsolute()` at :64 | exact |
| `PartNode.java:32,45` | `class PartNode extends Widget` (package-private) / `flexShrink(0f)` — the flowed half | exact |
| `SlotCellWidget.java:38,41` | `class SlotCellWidget extends WidgetPart` (package-private) / `slotClass = "slot"` | exact |

Pitfall-only anchors re-checked: `HealthPlateWidget.java:97` (the supplier-taking ctor's `onMount`
measure — the supplier is passed at :77/:85 and re-read per render via `fraction()` :153),
`InfoBarWidget.java:126` (`of(DoubleSupplier)`), `ProgressBarWidget.java:97`, `ButtonWidget.java:212`,
`ToggleWidget.java:135`, `IconRowWidget.java:57`/`:177` (`defaultStyle(sizeOf(rowWidth, cell))`),
`SlotGridWidget.java:39`/`:83` (`defaultStyle(sizeOf(gridWidth, gridHeight))`).

## Non-anchor claims re-checked

- **26 public controls** — counted in the tree: Box/Button/Chip/Column/Divider/EntityPreview/EntityTag/
  HealthPlate/**IconRenderMode**/IconRow/Image/InfoBar/ItemStrip/KVRow/Label/Panel/ProgressBar/RichText/
  Row/SectionHeader/Slider/SlotGrid/Spacer/TextField/Text/Toggle = 26. Package-private = PartNode,
  SlotCellWidget, TextPartNode, WidgetPart = 4. `dev.vfyjxf.cloudlib.ui.Textures` is a separate package
  and correctly not folded into the 26.
- **`::part(name)` split** — `WidgetPart` calls `positionAbsolute()` (`:64`) and is not flowed by taffy;
  `PartNode` declares `flexShrink(0f)` (`:45`) and leaves layout to the owner's flex row. Both report the
  owner's `styleTag()`/`styleStates()`, so `slider::part(handle)` / `section-header::part(title)` match.
  The absolute-vs-flowed claim is true; its anchors are the class declarations (the trait itself lives at
  `WidgetPart.java:64` / `PartNode.java:45` — see loose anchors below).
- **private-ctor idiom** — verified class by class (see the fix below); only `create()`/`of(...)` on 21 of
  the 26, plus the 5 classes with public ctors.
- **supplier re-read** — ProgressBar (`progress()` :93-95 read again by `fillBounds` through
  `WidgetPart.syncAll` in `render` :184), InfoBar (`Segment.value()` :175-177 via `boundsOf` :515-525),
  HealthPlate (`fraction()` :152-155 in `renderInternal` :258), EntityPreview (`entity.get()` :115). All
  re-read per pass with no style write and no relayout — the claim holds.
- **theme-over-code texture** — Button :212-223, Toggle :135-142, Panel `paintedBackground()` :130-133,
  Divider :97-98, WidgetPart `texture()` :145-151, PartNode `themedBackground()` :73-79, SlotCellWidget
  :110-115, TextPartNode `inkColor()` :258-270. The rule holds for every widget that paints a *themed*
  background — see the false universal fixed below.
- **See-also links** — [01] lifecycle/composition/focus/dragging, [03] layout, [05] rich text, [11]
  nine-slice all resolve to files that carry those topics. The consumer pointer
  `../NimbusProjection/src/main/java/dev/vfyjxf/nimbus/content/detail/` exists and does exercise the
  library (6 files there import `dev.vfyjxf.cloudlib.ui.widget`, incl. `ItemIcons`, `PanelAssembly`,
  `presenter/EntityHealthPresenter`).
- **`_index.md` routing row** — present (line 30) and its trigger ("Ready-made widgets (button/label/
  panel/slider/text-field/toggle/progress/info bar/icon row …), their factories, setters and events")
  matches the file's `> When-to-read:` line in substance; the wording variance is the same as every other
  row (12-lang-keygen does the same).
- **no 01 restatement** — 13 defers lifecycle/composition/focus/dragging to [01] instead of restating
  them, and the shingle check finds **0 shared 8-grams** with 01 or any other topic file.
- **FQN trap** — the file writes `dev.vfyjxf.cloudlib.ui Textures` (package + name apart) inside a fence,
  never the dotted form; the dotted form would resolve against `src/main/java/dev/vfyjxf/cloudlib/`
  → `…/cloudlib/dev/vfyjxf/cloudlib/ui/Textures.java`, which does not exist, so kb_check would FAIL.
- **Samples (4/4 semantic, not just compiling)** — `panelOfChildren` builds a real tree through public
  factories/`addWidget`; `wireInputs` uses only registration-time callback setters, which is what the
  sample's own comment claims (`onTextChanged`/`onValueChanged`/`onToggle` each assign a field);
  `liveReadouts` passes a `DoubleSupplier` into `InfoBarWidget.segmented(List.of(Segment.of(supplier,
  class)))` and `ProgressBarWidget.create(DoubleSupplier)`, i.e. the live path, and uses the public
  `styleWarn`/`styleInfo` class constants; `imageAndTexture` uses `ImageWidget.of(VisualTexture)`,
  `ImageWidget.empty().setTexture(…)` and `Textures.Switch.on` (`ImageTexture`). All 5 marker classes/
  methods resolve in `kb_check`.

## Fixes applied (all in `docs/kb/13-ready-widgets.md` only; 8172 → 8185 bytes)

1. **BLOCKER — false exclusivity.** `Contracts & pitfalls` bullet 1 said *"only
   `EntityTagWidget.java:23`, `EntityPreviewWidget.java:50`, `HealthPlateWidget.java:77,85` and
   `SlotGridWidget.java:39` are public"*. `ItemStripWidget` has a **public** no-arg ctor
   (`ItemStripWidget.java:21`) — the file even prints `ItemStripWidget()` in the table's Signature
   column, so the pitfall contradicted the table. Added `` `ItemStripWidget.java:21`, `` to the list and
   shortened `constructor` → `ctor` (the file already uses `ctor` three times) to pay for it.
2. **Wrong ctor-default attribution.** Table row 11 said the named constants *"(frame, flat, inset, dark,
   slotBase, Switch.on) that widget ctors default to"*. Only `flat` (`PanelWidget.java:42`,
   `ButtonWidget.java:41`), `inset` (`:43`, `TextFieldWidget.java:48`), `dark` (`:44`) and `Switch.on`
   (`ToggleWidget.java:31`) are ctor defaults; `frame` is used by the debug window
   (`DevToolsWindow.java:881`) and the test screens, and `slotBase` has **no Java consumer at all** — the
   base sheet names the same PNG by path (`standard/base.css:35`,
   `nine-slice("cloudlib:gui/background/slot/base", 4, 18, 18)`). Now reads `…; some are ctor defaults;`.
3. **False universal (mental model).** "every render prefers the resolved `style().visualContext()` slot"
   → "most renders prefer …". Counterexample: `TextFieldWidget.renderInternal` paints `backgroundTexture`
   unconditionally (`:263`) and never consults the themed background, even though `mc.css:133`/
   `ore.css:133` declare `text-field { background: var(--input) }`; `ChipWidget` paints fills/stroke only.
4. **False universal (pitfall 3).** "each `renderInternal` prefers the resolved background" →
   "most `renderInternal`s prefer the resolved background" (same reason; the two anchor lines given are
   examples, not the whole population).

## Residual risks / limitations (report-only, not fixed)

1. **7 B headroom.** Any further fact must be paid for by an equal deletion.
2. **Loose anchors (5).** `ToggleWidget.java:110` lands on `setTextures`, not the `onToggle` the Signature
   column names (`:105`); `SliderWidget.java:101` lands on the 3-arg `create`, not the 2-arg one the cell
   names (`:97`) and not the `sceneToLocal` drag path (`:136`); `TextFieldWidget.java:207` is the
   `@Override` above `styleStates()` (`:208`) and the caret-blink claim lives at `:254`/`:284`;
   `InfoBarWidget.java:241` (`mark(double)`) supports nothing the cell claims; `DividerWidget.java:17,33,64`
   and `WidgetPart.java:37`/`PartNode.java:32` anchor class/API declarations rather than the trait lines
   (`DividerWidget.java:86-92`, `WidgetPart.java:64`, `PartNode.java:45`). Every one is a real line of the
   named file and none of them misleads a reader to a wrong member — left alone rather than spending
   budget on cosmetic retargeting.
2a. **Loose anchors fixed (follow-up pass, same session).** Byte-neutral digit swaps on a file now at
   `8189 B`: `ToggleWidget.java:110→105` (`onToggle`), `SliderWidget.java:101→136` (`sceneToLocal`, the
   contract's otherwise-unanchored drag read — the named factories keep `:93`), `TextFieldWidget.java:207→284`
   (the caret-blink gate; `:254` only advances the counter), `InfoBarWidget.java:241→401` (`segmentBounds`,
   the line that actually carries "left→right in declaration order … clipped at the right edge"), and the
   absolute/flowed trait anchors `WidgetPart.java:37→64` (`positionAbsolute()`) / `PartNode.java:32→45`
   (`flexShrink(0f)`) in the mental model, plus `WidgetPart.java:37→64` in row 11's contract list (there
   `PartNode.java:45` was already the flowed line). Deliberately left: the row-11 Signature-column
   `WidgetPart.java:37`/`PartNode.java:32`, which name the types the way `SlotCellWidget.java:38` does, not the
   trait; after the swaps the text field's `:disabled` (`styleStates` at `:208`) and the 2-arg factory
   `SliderWidget.create(double min,double max)` (`:97`) carry no anchor of their own. `kb_check.py` **PASS 0/0**,
   `wc -c` `8189`.
3. **"Constructors are private behind `create()`/`of(...)`"** (mental model, report-only). Five of the 26
   expose public ctors; the pitfall now enumerates all five, so the mental model reads as the general rule
   and the pitfall as its exception list. Not restated as an absolute anywhere else.
4. **"setters return the concrete type"** (mental model, report-only). True for every fluent setter except
   `SlotGridWidget.setItems` (`:60`) and `ItemStripWidget.setItems` (`:30`), which return `void`.
5. **Item-cell lumping.** Table row 10 groups `IconRowWidget`/`SlotGridWidget`/`ItemStripWidget` under
   "cells are 18px at `index * cell` (strip 17px, max 9), absolute, so taffy never measures them". Only the
   first two have absolute 18px cells; `ItemStripWidget` is a measured leaf that draws its own 17px icons
   (`:22-27`, `:38-43`). Pitfall 4 correctly names only the two — the row is a pointer to it, not a
   contradiction, so it is reported rather than re-cut for bytes.
6. **See-also target for `::part`.** The line sends "`::part(...)`/style states" to
   [04](04-styles-themes.md). 04 documents style classes/tags and states but has no `::part` content, and
   **no other topic file mentions `::part` at all** — the part mechanism is currently documented only
   here. Not wrong for "style states", incomplete for `::part`; a future [04] addition or a new row would
   fix it.
7. **`HealthPlateWidget.java:97`** anchors the measure inside the supplier-taking ctor rather than the
   `fraction()` read (`:153`); defensible as "inside the ctor that takes the suppliers" but the least apt
   of the three supplier anchors.

## Verdict

**Needs fixes — 1 false exclusivity (blocker) plus 1 wrong ctor-default attribution and 2 false universals
fixed; no fabricated anchor, type or call.**
All 95 distinct anchors were opened against source (0 out of range, 0 drift needed); the 11 quick-reference
rows and 4 pitfall bullets trace to implementation; the 4 sample methods are semantically sound as well as
compiling; the file restates no [01]/[04] fact (0 shared 8-grams); and the three gates are green
(`8185 B ≤ 8192`, `kb_check.py` 0 failures / 0 warnings, `compileSamplesJava` BUILD SUCCESSFUL).

---

## Addendum — 2026-09-29 — post-rewrite re-validation (V5)

The live file was rewritten from scratch by a different writer working only from a fact sheet, so this
addendum re-validates the **new** prose against the ancestor text (`/tmp/kb-rewrite/original/13-ready-widgets.md`),
the fact contract (`/tmp/kb-rewrite/facts-13.md`) and `src/main/java/**`. Everything above is history and
describes the pre-rewrite file; it is untouched.

**Mechanical parity (old 8189 B → new 8167 B).** All 4 `<!-- sample:ReadyWidgetSamples#… -->` markers
are present byte-identical exactly once. All 6 old See-also/consumer targets survive (`01/03/04/05/11` +
`../NimbusProjection/src/main/java/dev/vfyjxf/nimbus/content/detail/`). All **96** `File.java:line` anchor
atoms of the old file are present in the new one — 0 dropped, 0 re-pointed.

**Fact contract (`## facts` + `## extra`).** Every bullet is represented. Re-verified against source:
26 public controls (26 public top-level types in `ui/widget`, the 4 package-private helpers excluded);
the private-ctor idiom with its public allow-list; the supplier-re-read idiom; the `::part` split
(`WidgetPart` absolute, `PartNode` flowed, `SlotCellWidget` carries `.slot`); the theme-beats-setter
texture rule. No never/must was weakened. Two signature-fidelity gaps were found and fixed (below).
Two non-defects recorded: the example's `addChild` comment ("returns the CHILD; see 01 to mount") was
folded out of the skeleton, and `HealthPlateWidget.java:97` still anchors the measure hook inside the
supplier-taking ctor (indexer-driven, as in the old file).

**Style recomposition.** 8-word-shingle overlap old↔new: **12.5 %** min-normalised (6.6 % Jaccard);
prose-only (fences, tables, headings, markers removed): **10.6 %**. Longest shared prose run = 9 tokens
("widget declares its own size in a default style"), a technical clause, not a copied sentence. Mental
model, Packages and Contracts are freshly worded; the Contracts bullets are recomposed rather than edited.

**Anchors spot-checked against source (all land exactly).** `BoxWidget.java:12,26`;
`ColumnWidget.java:24,44`; `SpacerWidget.java:24,32,48`; `ButtonWidget.java:51,94,144,165,212`
(measure `font.width+8 × lineHeight+4` at `:95-97`, `style().visualContext().background()` at `:212`);
`ChipWidget.java:21,28,43,60`; `ToggleWidget.java:38,73,97,105`; `SliderWidget.java:93,136,167,216`;
`TextFieldWidget.java:62,71,109,284` (caret blink at `:284`); `HealthPlateWidget.java:67,77,85,97,115`
(`boardWidth = 52`, `barHeight = 4` at `:34-35`); `IconRowWidget.java:57,112,142,158-159,177`
(`cell = SlotCellWidget.cell`, the 18×18 strided cell); `ItemStripWidget.java:21,30` (`cell = 17`,
`max = 9`); `IconRenderMode.java:16` (flat = batched atlas sprite, model = vanilla renderer);
`WidgetPart.java:37,64,103`; `PartNode.java:32,45`; `SlotCellWidget.java:38,41`;
`ui/Textures.java:21,53,183` (`frame`, `slotBase`, `Switch.on`).

**Fixes applied (2).**
1. Button row: `setTextures(normal,hover,pressed)` → `setTextures(VisualTexture,VisualTexture,VisualTexture)`
   — the rewrite had dropped the parameter types required by the verbatim-signature rule and by
   `facts-13.md:46` (source `ButtonWidget.java:165`).
2. Toggle row: `onToggle(Consumer<Boolean>)` → `onToggle(@Nullable Consumer<Boolean>)` — the `@Nullable`
   was dropped (`facts-13.md:54`; source `ToggleWidget.java:105`).

**Structural note (reported, not fixed).** 4/4 pitfall bullets here carry an anchor, but the rewrite as a
set leaves several files with unanchored pitfall bullets (08: 17/19, 03: 11/11, 14: 4/9, 15: 2/7). That is
a set-wide decision for the coordinator, not a per-file defect.

**Verdict: rewrite-faithful.** Parity complete, fact contract fully covered, style genuinely recomposed,
2 signature-fidelity defects fixed. Gate state: `kb_check.py` PASS — 15 topic files, 0 failures,
0 warnings; `wc -c` 8167 ≤ 8192.

## Addendum — 2026-10-02 (InfoBarWidget fill shape)

Source change: `InfoBarWidget.java` gained the theme-declared fill shape — `--pattern`
(`none`/`stripes`/`hatch`/`dots`, `StyleVar.ident` at `:505`), `--pattern-ink` (`StyleVar.color` at `:508`)
and `--fill-bevel` (`StyleVar.bool` at `:511`), read by `SegmentPart.renderInternal` (`:741`) through the
shared `knob()` fallback helper (`:604`) and painted by `paintFillShape`/`stripe`/`dot` (`:555,582,595`)
inside a `canvas.withClip` of the segment rect. No `api/**` type moved; the widget's public surface is
unchanged (no new public method), so the topic file's signature rows only needed anchor repair.

Anchor sweep after the edit (the new region shifted every line below `:500`):
`InfoBarWidget.java` factory/record anchors `121,131,136,157,401` → `130,140,145,166,410`; the pitfall
bullet's supplier anchor `126` → `135`. The InfoBar row now also states the fill-shape knobs, cited at
`130,140,145,166,410,505,508,511` (verified against source; `Segment.value()` is at `:184`).

Byte budget: adding that clause needed room, so two sentences were removed from the Mental-model paragraph —
the `Supplier`-re-read sentence and the "rendering prefers the resolved `visualContext()`" sentence. Neither
fact leaves the file: the first is pitfall bullet 2 (`InfoBarWidget.java:135`) and the second pitfall bullet 3
(`ButtonWidget.java:212`; `ToggleWidget.java:135`), both with anchors. Net: 8185 → 8106 bytes.

Gate state: `python3 docs/kb/tools/kb_check.py` PASS — 15 topic files, 0 failures, 0 warnings; `wc -c`
8106 ≤ 8192. Nimbus side (13 theme sheets + their `--pattern` rules) is not part of this KB's fact contract.

## Addendum — 2026-10-02 (InfoBarWidget fill weight + edge knobs)

Source change: three more theme-declared fill-shape knobs on the same widget, read off the segment's
own resolved style exactly like the first three — `--fill-weight` (`StyleVar.number` at
`InfoBarWidget.java:516`), `--fill-edge-w` (`StyleVar.integer` at `:519`) and `--fill-edge-ink`
(`StyleVar.color` at `:522`). `SegmentPart.resolveBounds()` (`:759`) shrinks the band the owner hands
over to `max(1, round(height × weight))`, weight clamped to `[0,1]`, and re-centres it while x and
width stay put; `SegmentPart.renderInternal` (`:782`) paints the `--fill-edge-w` px block (clamped to
`[0,64]` and to the segment's own width) flush to the segment's leading edge, after the pattern/bevel
overlay and inside the same `withClip`. A weight of `1` / an edge width of `0` returns the owner's
band and skips the block, so a bare widget is byte-identical to before. No `api/**` type moved and the
public surface gained no method.

Gate-side repair in the same edit (needed to make `./gradlew check` exit 0): the four `FillPattern`
constants were SHOUTY_SNAKE_CASE, which the project's own `ConstantNaming` PMD rule (A-01 in
`cloudpmd`) rejects; they are now `none`/`stripes`/`hatch`/`dots`, matching the house style
(`IconRenderMode.flat`, `TextAlign.left`, `Direction.leftToRight`). `FillPattern.of` still compares
`equalsIgnoreCase`, so the css idents and every theme sheet are unaffected.

Anchor sweep after this edit (every line below `:500` moved again, and the `FillPattern` javadoc lost
a line): the InfoBar row's factory/record anchors `130,140,145,166,410` → `132,142,147,168,412`; the
fill-shape anchors `505,508,511` → `507,510,513`, and the row also cites the three new vars at
`516,519,522`; pitfall bullet 2's supplier anchor `135` → `137`.

Byte budget: 8106 → 8180 (≤8192, 12 B headroom). The added knob clause was paid for by dropping the
row's `supplier re-read per render` clause and `laid` from `laid over the fill in`; the supplier fact
does not leave the file — pitfall bullet 2 still carries it with its own anchor.

Gate state: `python3 docs/kb/tools/kb_check.py` PASS — 15 topic files, 0 failures, 0 warnings;
`wc -c` 8180 ≤ 8192; `./gradlew check` BUILD SUCCESSFUL (Spotless, pmdMain, NullAway, samples).

## Addendum — 2026-10-02 (InfoBarWidget frame/wash/rule knobs; weight + edge removed)

Source change: the three candidate fill-shape knobs added earlier today were dropped —
`--fill-weight` (its `SegmentPart.resolveBounds()` shrink/re-centre path), `--fill-edge-w` and
`--fill-edge-ink` (their leading-edge block, `maxFillEdgeWidth`, and the `defaultFillWeight` /
`defaultFillEdgeWidth` / `defaultFillEdgeInk` constants) are gone; `SegmentPart.resolveBounds()`
is back to `owner.boundsOf(this)` (`InfoBarWidget.java:787`). Three review knobs replace them,
all read off the resolved style through the same `knob()` helper: `--frame-thickness`
(`StyleVar.integer` at `:527`, clamped `[0,3]`, feeding `effectiveFrameThickness()` at `:685` and
therefore the instance `contentBounds()` and the `FramePart` texture supplier), `--fill-wash`
(`StyleVar.texture` at `:518`, painted after the themed background and before the bevel/pattern
overlay, across `contentBounds.x + width − segment.x`), and `--fill-rule` / `--fill-rule-ink`
(`StyleVar.ident` at `:521` / `StyleVar.color` at `:524`; `under|through`, unknown → `none`; one
row under or through the segment rect, after the overlay). A zero-width segment still paints its
wash (`SegmentPart.renderInternal`, `:800`; `paintWash` at `:831`). No `api/**` type moved and the
public surface gained no method; a bare widget is byte-identical, since all three knobs fall back
when undeclared.

Anchor sweep: the class-javadoc paragraph grew by 2 lines and the knob region is 28 lines where
the old one was 29, so `record Segment`/`segmentBounds` and the StyleVar block all moved. The
InfoBar row now cites `134,144,149,170,414,509,512,515,518,521,524,527`; the former
`132,142,147,168,412,507,510,513,516,519,522` are superseded. Pitfall bullet 2's supplier anchor
was already stale at the old `137` (a blank line) and is re-pointed to `of(DoubleSupplier)` at
`:139`.

Byte budget: 8180 → **8184** (≤8192, 8 B headroom); the row's knob clause was recomposed rather
than grown (weight/edge facts out, wash/rule/frame facts in).

Gate state: `python3 docs/kb/tools/kb_check.py` PASS — 15 topic files, 0 failures, 0 warnings;
`wc -c` 8184 ≤ 8192.

---

## 2026-10-04 addendum — themed item count badges (C1)

Appended, nothing above rewritten. The item-cells row gained the badge contract: `--count-style`
(`d1`..`d6`; absent/unknown = vanilla) plus `--count-ink` / `--count-plate` / `--count-shadow`,
`d3` growing the cell to 23px with the row/grid stride following, and `OverflowChipWidget.of(int)`
(the 18×18 rounded-2px `+n` chip, plate @60%, 0.75 text). The row now cites
`IconRowWidget.java:58,65,113,143,183`; `SlotGridWidget.java:40,61,140,153`;
`ItemStripWidget.java:21,30`; `IconRenderMode.java:16`; `SlotCellWidget.java:59,99,195`;
`OverflowChipWidget.java:24,41,55`. The helpers row's `SlotCellWidget.java` anchor moved
`:38,41` → `:42,45`; the item-cells pitfall's anchors moved to `IconRowWidget.java:58,193` and
`SlotGridWidget.java:40,102`; the public-constructor pitfall now points at the table's two
representative anchors (`EntityTagWidget.java:23`, `SlotGridWidget.java:40`) since every name it
used to list is already in a table row.

Where the badge detail lives: the badge's canvas-side facts (the `SceneCanvas` overload, the
`CountLook` / `CountStyle` / `ItemCountFormat` values behind the look) are owned by the new
`18-item-badges.md`, linked from this row; only the widget-facing knob, tokens, looks and the chip
are stated here, so no fact is duplicated across the two pages.

Byte swap to fit: the mental model, the `--fill-rule` clause, two pitfall bullets, the health-plate
row and the example's spacer line were tightened; the `SpacerWidget` fact they dropped is still the
`SpacerWidget` table row. Net 8191 → **8148** (≤8192, 44 B headroom).

Gate state: `python3 docs/kb/tools/kb_check.py` PASS — 18 topic files, 0 failures, 0 warnings.

---

## 2026-10-04 addendum — a declared-empty slot background suppresses the bevel (v2.6)

Appended, nothing above rewritten. Ruling v2.6 makes the eight built-in theme families ship no slot
bed at all: their sheets declare `background: empty` on `world-content .wc-items .slot` and
`nimbus-target-panel .wc-items .slot`. For that declaration to mean "draw nothing" rather than "fall
back", `SlotCellWidget` now draws its vanilla bevel only when the sheet declares **no** slot
background at all — a genuinely undeclared sheet keeps the stock fallback, while a declared
`background: empty` (or `none`) draws neither bed nor border, so slot chrome stays theme-ownable.
The decision lives in `SlotCellWidget.paintsVanillaBed()` (`SlotCellWidget.java:216`): it returns
false for a non-empty themed background and for any declared key (`style().has(Styles.background)`),
true only while the key was never applied. `renderInternal` consults it before `bed()`.

The pitfall "A setter's texture never outranks a theme" now carries the slot carve-out and cites
`SlotCellWidget.java:216`. Anchors on the changed class moved `:42,45` → `:46,49` and
`:59,99,195` → `:63,103,203` (class declaration and javadoc grew, `paintsVanillaBed()` inserted
before `hoverOverlay()`); the same shifts are applied in `18-item-badges.md` (`:99` → `:103`,
`:104` → `:108`, `:99,195` → `:103,203`).

New proof: `IconRowWidgetTest.aSheetThatDeclaresAnEmptyBackgroundSuppressesTheBed` — with no theme
`paintsVanillaBed()` is true, after `.slot { background: empty }` the key is declared and its value
is `VisualTexture.empty`, and `paintsVanillaBed()` is false;
`cellsFallBackToTheVanillaBedWhenTheSheetPaintsNone` keeps pinning the undeclared fallback.

Byte swap to fit: `13-ready-widgets.md` mental model dropped the redundant "(a few expose a
constructor)" clause (the public-constructor pitfall below already states it), net 8148 → **8191**
(≤8192, 1 B headroom). `18-item-badges.md` is 4416 B, unchanged in size.

Gate state: `python3 docs/kb/tools/kb_check.py` PASS — 18 topic files, 0 failures, 0 warnings.

---

## 2026-10-05 addendum — v2.8 scale ladder + the overflow chip deleted

Appended, nothing above rewritten. The item-cells row drops `OverflowChipWidget.of(int)`, the
`18×18 rounded-2px, plate @60%, 0.75 text` chip clause and the `OverflowChipWidget.java:24,41,55`
anchors: the class and `OverflowChipWidgetTest` are gone (ruling v2.8 — nothing follows the visible
slots; zero Nimbus references). The row's badge clause still states the widget-facing knob
(`--count-style` `d1`..`d6`, three `--count-*` tokens, `d3`'s 23px cell) with its
`IconRowWidget.java:58,65,113,143,183` / `SlotGridWidget.java:40,61,140,153` /
`SlotCellWidget.java:63,103,203` anchors unchanged. The mental model's control count falls
27 → 26, and the `18-item-badges.md` See-also no longer advertises a `+n` chip.

Badge-side facts changed by the same ruling (scale ladder 0.75/0.5, `CountLook.smallPlateHeight`)
are owned by `18-item-badges.md` and recorded in its same-date addendum.

Byte swap: dropping the chip clause took the file 8191 → **8063** B (≤8192, 129 B headroom).

Gate state: `python3 docs/kb/tools/kb_check.py` PASS — 18 topic files, 0 failures, 0 warnings.

---

## 2026-10-09 addendum — reuse-first contract

Appended, nothing above rewritten. Contracts & pitfalls gains one bullet: never fork a control for a
cosmetic delta — restyle in the sheet or add the option upstream, anchored to `ButtonWidget.java:212`
(the setter-loses-to-theme line already cited two bullets up). This lands the workspace `QWEN.md`
reuse-first rule at the exact topic a reader opens before writing a new widget.
