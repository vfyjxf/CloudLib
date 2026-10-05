# 验证: docs/kb/11-canvas-misc.md

验证对象：`docs/kb/11-canvas-misc.md`（8185 字节 / 上限 8192）+ `src/samples/java/dev/vfyjxf/cloudlib/samples/CanvasMiscSamples.java`（未改）。
验证方式：逐条打开源码核对行号与语义，不以生成者/旧报告转述为准。核对的源码：`api/ui/canvas/{SceneCanvas,ClipStack,GuideLineStyle}.java`、`api/ui/texture/{VisualTexture,BatchableTexture,NineSliceTexture,BuiltInTextures,ImageTexture,TiledTexture,SpriteTexture,TintedTexture,CompositeTexture,ColorTexture,BorderTexture,RoundedRectTexture,ShadowTexture,Playable,TweenAnimation,AnimationSequence}.java`、`api/ui/tooltip/*`、`api/ui/overlay/*`、`api/ui/scroll/{ScrollState,ScrollEffect}.java`、`api/ui/border/{RectBorder,BorderPoint,ScreenPort}.java`、`api/ui/debug/{DebugOverlay,InspectionInfoCollector,InspectionProperty}.java`、`api/util/{Namespace,Codecs,Maybe,MutableLists,Games}.java`、`util/{Checks,Locations}.java`、`api/ui/base/{Widget,WidgetGroup}.java`、`docs/theme-system.md`、`docs/kb/{01,04,05,06,10}.md`。
说明：本文件是 M1 mono-table 重写版（旧 `_review/11-canvas-misc.md` 针对 6112 字节的 v2 版，已废弃，本报告覆盖）。
纪律：KB 与源码冲突以源码为准；最小 diff。

## 核对统计

### 出处（file:line / 单元格内裸 `:NN`）共 57 处 —— 全部亲手打开

| 位置 | 出处 | 结果 |
|---|---|---|
| L33 | `:48,370` (create/flushBatch) | ✓ 存在且语义一致 |
| L34 | `:725,815` (fill/line) | ✓ |
| L35 | `:590` (texture) | ✓ `width<=0 \|\| height<=0 \|\| isEmpty()` 跳过、非批纹理 directDraw+tint |
| L36 | `:1043,975` | ✓ 975 = `uniform()` 内 `throw IllegalStateException("Shader uniform not found: …")` |
| L37 | `:527,546` | ✓ color/resetColor/multiplyColor；547 行 `tint==0xFFFFFFFF→base` |
| L38 | `:2255,1879` + `ClipStack:36` | ✓ 36 = pop 的 `stack.isEmpty()` 守卫（throw 在 37） |
| L39 | `:119,1822,1625` | ✓ preserveDepth/renderLayered/textBatch |
| L40 | `VisualTexture:27,107` `BatchableTexture:46,54` | ✓ 27=interface、107=multiply、46=emit、54=supportsBatching 默认 true |
| L41 | `NineSliceTexture:175,78,822` `BuiltInTextures:454,468` | ✓ region/默认 Wrap.repeat/withWrap；get/ids |
| L42 | `SpriteTexture:27` | ✓ 该行字面即 `<0 = intrinsic, resolved from the sprite on first access` |
| L43 | `CompositeTexture:13` `RoundedRectTexture:8` | ✓ 13="first added = bottom layer"；8="composes the draw tint with its own colors" |
| L44 | `Playable:15` | ✓ `void update(float deltaTime)` |
| L45 | `Tooltip:306,316` `TooltipLocator:87,94` | ✓ 306=addTransform、316=apply("Called automatically by flatEntries()/toVanilla()")、87=`[0,size]` 钳制、94=未命中回退表尾 |
| L46 | `TooltipStack:83,90` `TooltipContext:21` | ✓ of(ItemStack)/of(FluidStack)；21 行字面 "world carries a null level, a null player" |
| L47 | `OverlayScope:6` `OverlayEntry:31,55` `OverlayProvider:19` | ✓ 枚举仅 global/screen；31=screen(String,…)、55=global(String,…) |
| L48 | `OverlayExclusion:16` `OverlayApi:18` | ✓ 16=`areas(T,OverlayContext)`；18=未初始化 throw ISE |
| L49 | `ScrollState:59,80` `ScrollEffect:105` | ✓ 59="interpolated toward target"；80=`autoContentSize=true` 字段；105=`of(ScrollState)` |
| L50 | `RectBorder:141,183` | ✓ 141–143 描述 always-on-perimeter；183=`stroke` |
| L51 | `DebugOverlay:11` | ✓ "owns a separate scene … never participates in layout/hit testing/event bubbling/ticking" |
| L52 | `Namespace:81,44` `Codecs:19` | ✓ 81=私有构造器校验字符抛 IAE；44=parse（49 行回落 minecraft）；19 在 lowerCaseEnum 体内 |
| L70–78（坑） | `NineSliceTexture.java:78`、`BatchableTexture.java:54`、`SceneCanvas.java:523`、`SceneCanvas.java:1551`、`Playable.java:15`、`SceneCanvas.java:77`、`DebugOverlay.java:17` | ✓ 全部逐行命中：523="Forwarded vanilla rendering … cannot be tinted"；1551=`textAlphaFloor=4`（1564/1575/1586/1661/1695 处 `return` 跳过）；77=preserveDepth javadoc（400 行 `if(!preserveDepth) clear(DEPTH)`）；17="returns null when debug mode is disabled" |

出处修正：0（无一处漂移到无关成员或语义不符）。

### 表格签名逐字核对（23 行全部）

`fill(int×4,int)`✓`line(float×5,int)`✓`strokeRect(int×4,int)`✓`coloredQuad(float×8,int×4)`✓（847）· `texture(VisualTexture,int×4)`✓`sprite(ResourceLocation,int×4)`✓（660）`blit(ResourceLocation,int×10)`✓（687）· `roundedRect(int×4,float,int)`✓（997）`circle(float×3,int)`✓（1151）`shadow(int×4,float×3,int)`✓（1482）`guideLine(List<FloatPos>,@Nullable GuideLineStyle)`✓（1424）· `pushClip(int×4)`✓`scoped(int×4,Runnable)`✓`pushViewport(Viewport)`✓（2219）· `renderLayered(Consumer<GuiGraphics>)`✓`textBatch(Consumer<SceneCanvas.TextBatch>)`✓（嵌套 `SceneCanvas.TextBatch`:1645）· `VisualTexture.render(GuiGraphics,int×4)`✓`empty`✓（字段，lambda 空实现）`isEmpty()`✓`multiply(int,int)`✓· `BatchableTexture.emit(VertexEmitter,float×4,int)`✓`supportsBatching()`✓· `NineSliceTexture.region(ResourceLocation,int×8)`✓（u,v,w,h,left,right,top,bottom 顺序与"borders left,right,top,bottom"一致）`withWrap(Wrap)`✓`BuiltInTextures.get(@Nullable String)`✓`ids()`✓`Ore.btnDefault`✓（BuiltInTextures.java:77）· `ImageTexture(ResourceLocation,…)`✓`TiledTexture(ResourceLocation,…)`✓（record 首组件即 ResourceLocation）`SpriteTexture(TextureAtlasSprite,int×2)`✓（37）`TintedTexture.of(VisualTexture,int)`✓（21）· `CompositeTexture.builder()/Builder.add/addIf/build`✓（37/125/142/147）`ColorTexture(int)`✓`BorderTexture.of(int,int)`✓（21）`ShadowTexture(int×5)`✓（record 规范构造器）· `TweenAnimation.ofFloat(float×3)`✓（35）`ofInt(int,int,float)`✓（43）`AnimationSequence.of(Playable<T>…)`✓（18）· `Tooltip.create()/add(Component,Namespace)`✓（92/149）`addTransform(Consumer<Tooltip>)`✓`insert(Component,TooltipLocator)`✓（184）`TooltipLocator.after(TooltipFinder)`✓（169）`at(int)`✓（149）`TooltipFinder.entry(Predicate<TooltipEntry>)`✓（52）`TooltipEntry.TextEntry`✓（record:37）· `TooltipStack.of`✓`TooltipContext.create(@Nullable Level,@Nullable Player,@Nullable TooltipFlag)`✓（32–36）· `OverlayEntry.screen/global`✓（47/71）`OverlayProvider.create(OverlayContext): @Nullable T`✓（19–20）· `OverlayContext.is(Class<? extends Screen>)`✓（17）`OverlayExclusion.areas/fixed(int×4)`✓（16/21）`OverlayApi.instance()/find(Namespace)`✓（15/24）· `ScrollState.create(ScrollDirection)/create()`✓（154/147）`ScrollEffect.of(ScrollState)`✓· `RectBorder.of(double×4)`✓（43）`nearestPort(FloatPos)`✓（145）`BorderPoint.nearest()`✓（66）`ScreenPort(FloatPos,FloatPos)`✓（13）· `DebugOverlay.open()/toggle()`✓（29/39 default）`InspectionInfoCollector.from(Widget)`✓（24）`add(String,@Nullable Object,String)`✓（38）· `Namespace.of(String,String)/parse(String)/maybe(String): @Nullable`✓（40/44/53）`Maybe.of(T)`✓（31）`Codecs.lowerCaseEnum(Class<E>)`✓（13）`MutableLists`✓`Games`✓。

类型归属（反引号类型名抽查，实际超过 5 个）：`Widget` 确为 `public class`（Widget.java:75，非 interface，与 L21 括注一致）· `WidgetGroup` class ✓ · `Rect2i` = `net.minecraft.client.renderer.Rect2i`（OverlayExclusion.java:4、OverlayApi.java:7 的 import 实证）✓ · `ScreenPort`/`BorderPoint`/`RectBorder` 属 `api.ui.border`→11 ✓ · `InspectionInfoCollector`/`InspectionProperty`/`DebugOverlay` 属 `api.ui.debug`→11 ✓ · `Constants` 有 `namespace="cloudlib"`（Constants.java:6）✓ · `ClipStack`/`GuideLineStyle`/`TextBatch` 属 `api.ui.canvas`→11 ✓ · 全部与 `_manifest.yaml` 归属一致，无张冠李戴、无编造。

### 必修缺口抽查（6 项声称修复）

| 项 | 验真结果 |
|---|---|
| StyleVar FQN=`api.ui.style.StyleVar` | ✓ `api/ui/style/StyleVar.java:41` 存在（11 未提该名，无冲突） |
| Order/Constraint 嵌套于 PluginDependency | ✓ `PluginDependency.java:5` 记录组件 `Order order, Constraint constraint`，两 enum 在 7/11 行 |
| Widget 是 class 非 interface | ✓ 本文件 L21 括注正确，源码 `public class Widget` |
| 插件 public 无参构造器覆盖 private 约定 | ✓ `AnnotationPluginLookup.java:81`、`PluginMarker.java:12` 均写明 public no-arg 约定（11 未涉及） |
| Rect2i 属 `net.minecraft.client.renderer` | ✓ 本文件 L24/L48 两处均正确（import 实证） |
| 仓内 lang 键无 `%s` | ✓ 生成物 `build/generated/langResources/assets/cloudlib/lang/en_us.json` 中 `%s` 出现 0 次 |

### 样例语义（CanvasMiscSamples.java 未改，0 字节 diff）

6 个标记方法真实存在且与描述一致：`canvasPrimitives`（fill/fillGradient 四色序 `(x,y,w,h,cTL,cTR,cBL,cBR)` 与 747 行签名一致、strokeRect/roundedRect 8 参重载=1025 行、text/line 批、`scoped` 内 color→fill→resetColor）· `textureVocabulary`（`Ore.btnDefault.withWrap(Wrap.stretch)`、`TintedTexture.of`、`VisualTexture.multiply`、`CompositeTexture.builder().add/addIf/build`；`ColorTexture`/`NineSliceTexture`/`TintedTexture` 三参均 `implements BatchableTexture`，故 `add` 合法）· `scrollableContent`（create→scrollSpeed/smooth/smoothSpeed/scrollbarWidth/minThumbSize/thumbTexture/trackTexture 链全部存在于 ScrollState，`scrollBy`、`ScrollEffect.of`）· `tooltipWithSections`（`add(Component,Namespace)`×3 + `addTransform` + `insert(Component,Namespace,TooltipLocator)` + `TooltipLocator.after(TooltipFinder.entry(pred)).matchLast().offset(1)` + `TextEntry(var text)` 模式匹配）· `screenOverlayEntry`（`Namespace.of(Constants.namespace,…)`、provider 内 `OverlayContext.is(Screen.class)`、exclusion lambda 返回 `List<Rect2i>`、3 参 `OverlayEntry.screen`）· `debugInspection`（`from(Widget)`、`add(String,Object,String)`、`addWithDefault(4 参)`、`InspectionProperty.categoryBasic/categoryLayout`）。

### 密度与形态

Mental model 4 句（≤5）✓；7 节结构完整（When-to-read / Mental model / Packages & imports / API quick reference / Minimal example / Contracts & pitfalls / See also）✓；契约行全部以 must/never 起句 ✓；单行无废话占位。**L24 是唯一 FQN 错误（见修复清单）**。

## 修复清单（1 处）

1. **L24 `net.minecraft.client.gui.{GuiGraphics,Screen}` → `net.minecraft.client.gui.{GuiGraphics, screens.Screen}`（+9 字节 → 8185/8192）**
   `Screen` 不在 `net.minecraft.client.gui`，实际 FQN 是 `net.minecraft.client.gui.screens.Screen`（`CanvasMiscSamples.java:27`、`OverlayContext.java:4` 的 import 均为 `…gui.screens.Screen`）。原文的括号展开式会把闭卷读者引向 `import net.minecraft.client.gui.Screen;`——编不过。改为 `{GuiGraphics, screens.Screen}` 后用最少字节修正为 `net.minecraft.client.gui.GuiGraphics` + `net.minecraft.client.gui.screens.Screen`。L48 的 `Rect2i = vanilla net.minecraft.client.renderer` 已正确，未动。

其余 57 处出处、23 行表格签名、6 条契约、6 个样例标记经核**无需修改**。

## 遗留风险

1. **"values formatted at collection"缺锚（L51）**：该断言的源码依据是 `InspectionInfoCollector.java:13`（"Values are formatted to strings at collection time to prevent recursive toString calls."），而单元格只挂了 `DebugOverlay.java:11`。断言已核实为真；补第二引用会超 8192 预算（现余 7 字节），故未加。
2. **三个锚点是"成员内部行"而非声明行**：`Codecs:19`（声明在 13）、`ScrollState:80`（字段名与断言同名，说明"autoContentSize from children"的 javadoc 在 293/300–304）、`OverlayExclusion:16`（"GUI-scaled pixels"字面依据在 19 行 `fixed` 的 javadoc）。三者语义均落在所引成员内、断言为真，故按最小 diff 保留；若后续有字节余量可精化。
3. **L48 "areas in GUI-scaled px"的坐标空间**：`OverlayExclusion.areas` 的返回值喂给 `OverlayApi.exclusionAreas`，消费方是 JEI 插件（`integration/jei/CloudLibPlugin.java:44`），按 GUI 坐标使用；`fixed` 的 javadoc 明写 GUI-scaled。断言成立，但"任意自定义 `areas` lambda 都必须返回 GUI 坐标"是约定而非类型/代码强制。
4. **See also 的 "tooltip downgrade [05]" 指针偏弱**：`05-text-lang.md` 全文只有 L31 一处提到 tooltip（`HoverAction.tooltip(Tooltip)`），没有"downgrade"专述。链接不假但不精确。
5. **`GuideLineStyle` 全 KB 无独立行**：它属 11 的包（`api.ui.canvas`，11 的归属），仅通过表格 `scene.guideLine` 行间接覆盖；manifest 是包级归属，不算违规。
6. **`VertexEmitter` 的两个原语无独立签名行**：KB 只在包行与 `emit(VertexEmitter,…)` 出现，`textured(ResourceLocation,float×8,int)` / `colored(float×4,int)` 的具体签名未列（由"（textured/colored only）"概括）。写自定义 BatchableTexture 的读者会缺这一手信息。

以上 6 条均为"未加锚/未展开"的完整性项，**没有一条是已知断言与源码冲突**。

## 结论（可信）

57 处 `file:line` 出处逐行打开核对：57 处命中且语义一致，0 处漂移、0 处语义冲突；23 行表格签名（参数类型/顺序/泛型/@Nullable/返回型）逐字对源码，无编造、无类型张冠李戴；反引号类型抽查全部真实存在且包归属与 `_manifest.yaml` 一致；6 个样例标记语义对题，样例类未改（0 字节 diff）。共修 **1** 处（L24 `Screen` 包名，+9 字节 → 8185 ≤ 8192）。验证命令：`python3 docs/kb/tools/kb_check.py` → `PASS — 11 topic files, 0 failures, 0 warnings`；`./gradlew compileSamplesJava --rerun` → `BUILD SUCCESSFUL`（`1 executed`，非 UP-TO-DATE）。遗留 6 条低风险完整性项。

## Addendum 2026-09-29 — re-verification of the post-review M1 edit (English)

Second-pass validation of the **current** `docs/kb/11-canvas-misc.md` (**8188 B before this pass,
8192 B after**; the writer reported 4 B of slack) and of
`src/samples/java/dev/vfyjxf/cloudlib/samples/CanvasMiscSamples.java` (untracked; I did not modify it).
The file was edited *after* the report above: the Gen row, the Anim row, the "Anim+" row, the Minimal
example and the `generatedTexture` sample marker are new/changed, and three contract bullets plus a
`fixed from v2` provenance comment were removed. Every claim and anchor below was re-opened against
source; the writer's summary was **not** trusted. (The report above still describes the 8185 B version,
so its line numbers L44 = `Playable:15`, "23 table rows", "6 contracts" are stale — it is left as history.)

### Anchor re-verification (whole file)

| Item | Count | Verdict |
|---|---|---|
| `Type:line` anchors (incl. in-cell `:NN` and `File.java:NN`) | 57 refs | all land on the cited member, 0 drift |
| bare `:NN` anchors (legend line: SceneCanvas) | 14 refs | all land on the cited member |
| total line references re-opened | 71 | 0 wrong digit |
| new-row anchors (L44 Gen, L46 Anim+) | 16 | exact (see below) |
| sample markers | 7 | all resolve; class + methods real |
| fabricated type / call / anchor | 0 | — |

Byte-sensitive note: `BatchableTexture`/`CompositeTexture`/`FrameAnimation` were touched this session
(`git status`), but only by `@Override` insertions (BorderTexture:121, CompositeTexture:63) and a
CJK-to-English comment translation (FrameAnimation:112-113) — no cited line drifted.

### New-row claims, checked line by line

Gen row (L44). `CircleTexture.of(int)` :18, `ring(int,int)` :30, and `CircleTexture.java:13`
`segments = Math.max(8, segments)` → "circle ≥8 segs" **true**. `GradientTexture.horizontal(int,int)`
:22, `.diagonal(int,int,int,int)` :38 (`vertical` :30), default `16` hard-coded in every factory, and
:17 `Math.max(1, segments)` → "gradient ≥1 default 16" **true**. `ProgressTexture.horizontal` :32
(`@Nullable VisualTexture bg`, `VisualTexture fg`, javadoc "the foreground, must be non-null"),
ctor :115 with :124 `Objects.requireNonNull(foreground)` → "progress bg optional/fg required" **true**.
`TransformedTexture.scaled(VisualTexture,float)` :23, `translated(...)` :33; the pivot claim is
confirmed by :54-56 (`translate(x+width/2f …) · scale · translate(-(x+width/2f))`) → "transform
pivots centre" **true**, and only :47 (`render`) is anchored for it (the class javadoc at :10 that
spells it out is not). The `BatchableTexture` note was **false as written** for `ProgressTexture`
(see fix 1).

Anim / "Anim+" rows (L45, L46). `TweenAnimation.ofFloat(float×3)` :35, `ofFloat(…,Easing)` :39,
`ofInt(int,int,float)` :43; `AnimationSequence.of(Playable<T>…)` :18; `Playable.update(float)` :15 →
"must `update` per frame" **true**. `Easing.LINEAR` :13, `QUAD_IN` :16, `BACK_OUT` :71, `apply(float)`
:11, `reverse()` :80, `andThen(Easing)` :87. `Interpolator.interpolate(T,T,float)` :19, `floatLerp`
:21, `COLOR` :30 (ARGB shifts 24/16/8 per :31-46), `discrete()` :52. `FrameAnimation()` :26,
`addFrame(VisualTexture,float)` :34 (javadoc "in seconds", "use VisualTexture#empty"), `addFrames(...)`
:45, `setSpeed(float)` :52, `frameProgress()` :80, `value()`→`VisualTexture.empty` :106. All row claims
**true**.

Minimal example (L59-60). `GradientTexture.vertical(int,int,int)` :34 accepts `24` segments; the fifth
arg of `ProgressTexture.horizontal(null, fill, 64, 8, () -> 0.5f)` resolves to the `Supplier<Float>`
overload :32, because `Animation` has three abstract methods (`progress`, `setProgress`, `value`) and is
therefore **not** a functional interface — no ambiguity. `VisualContext.setBackground(VisualTexture)` is
:152. I proved this snippet compiles rather than reasoning alone: a throwaway class holding exactly
these two lines was compiled via `./gradlew compileSamplesJava --rerun` (**BUILD SUCCESSFUL**) and then
deleted. `VisualContext.setIcon(VisualTexture)` :160.

`CanvasMiscSamples#generatedTexture` (L69-78). `TweenAnimation.ofFloat(0f,1f,0.8f,Easing.QUAD_OUT)`
matches :39; `grow.play()` is `Playable.play` (TweenAnimation :105); `grow` is a `TweenAnimation<Float>`,
i.e. `Playable<Float> extends Animation<Float>`, so `ProgressTexture.horizontal(bg,fg,w,h,Animation<?>)`
:65 is the right overload; `CircleTexture.ring(int,int)` :30. Semantically sound. The mount-path claim is
confirmed: `Widget.java:781` is literally `canvas.texture(visualContext.background(), 0, 0, width(),
height());` — the background texture set through `VisualContext` is drawn there.

### TextureFileSize exclusion

`TextureFileSize.java:22` is `final class TextureFileSize` (no `public` modifier) — genuinely
package-private, so its absence from the L15 import group is correct. (The L15 group is a **curated**
list, not a full package dump: it already omits `TooltipEntry`, `Corner`, `CloudShaders`,
`EntityPreviewRenderer`, `ForwardedBufferSource`, `GuideLineUniforms`, `RichTextTooltipComponent`,
`Games`, `MutableLists`/`Sets`, `Textures`. It therefore also omits `ProgressTexture`,
`TransformedTexture`, `Animation`, `SizedTexture` — a completeness gap, not a false statement.)

### Swap audit (3 cut bullets + provenance comment)

| Cut fact | Claimed new home | Verified |
|---|---|---|
| OverlayEntry accepts a `String` id | `09-plugins-registers.md:46` | **present** — "`OverlayEntry.screen(Namespace, OverlayProvider<T>[, @Nullable OverlayExclusion<T>])` (also String id)"; the String overloads are `OverlayEntry.java:39,47,63,71` (2-arg :31,:55) and parse via `Namespace.parse` :44 |
| hard-coded `"cloudlib"` namespace root | rule **B-04** | **present** — `pmd-evidence/framework-rules/_framework-catalog.md:323` `B-04 NamespaceLiteralMustUseConstants` (namespace first arg must be `Constants.namespace`/`Locations.ofMod`/`CloudLib.of`; existing hits `MenuProviderType.java:11`, `Theme.java:92`, `StyleLoader.java:254`) |
| `Playable.update` per frame | Anim row L45 | **present** — "must `update` per frame (Playable:15)" |
| `<!-- fixed from v2: … -->` provenance comment | (meta) | **gone**; `fixed from v2` count in this file = 0. Not a fact-bearing line and not a universal convention (01/02/03/07/08/12/13 also have none). The v2→v3 correction it recorded for this file — the `net.minecraft.client.gui.screens.Screen` package — survives in the body at L24. No fact orphaned. |

### Fix applied

1. **Gen-row type note was false for `ProgressTexture`** (L44, `docs/kb/11-canvas-misc.md`):
   `ProgressTexture implements SizedTexture` (`ProgressTexture.java:21`) and `SizedTexture extends
   VisualTexture` (`SizedTexture.java:8`) — it has no `emit(VertexEmitter,…)` and is not a
   `BatchableTexture`, unlike the other three factory groups in the row. The unqualified note
   "`BatchableTexture`" therefore over-claimed.
   - before: `| Gen | `BatchableTexture`; circle ≥8 segs, …`
   - after: `| Gen | 3/4 `BatchableTexture`; circle ≥8 segs, …` (8188 → 8192 B, +4 B = the reported slack)
2. **Anchor corrections, byte-neutral (follow-up pass).** Gen row `CircleTexture.java:18` → `:13` (the `Math.max(8, segments)` clamp) and Overlay row `OverlayEntry:31,55` → `:47,71` (the three-arg `Namespace` overloads) — both same-length digit swaps, file stays **8192/8192 B**.

### Residual items (1–2 now fixed — Fix 2; 3–4 reported, not edited)

1. **Clamp lines.** Fixed for `CircleTexture` (`:18` → `:13`). "gradient ≥1" is still decided at
   `GradientTexture.java:17` while the row cites the factories (`:22,38`); that swap is not byte-neutral,
   so it stays reported.
2. **`OverlayEntry` overloads.** Fixed: `:31,55` → `:47,71` (the three-arg `Namespace` overloads).
3. **Import group is curated** (see above); adding the four cited-but-unlisted texture types would cost
   ~50 B and is out of the byte budget.
4. **Cross-file, for the 01-widget-tree validator:** L51 tells the reader Scroll mounts "via
   `useEffect`", but `useEffect` (`Widget.java:1358`) is now mentioned **nowhere** in the KB except that
   line — 01's `useEffect` row was cut this session. The pointer is true but its definition is homeless.

### Verdict

**Needs-fixes — 1 small factual defect fixed (Gen-row type note, `ProgressTexture` is not a
`BatchableTexture`); 4 residual items reported, none of them a claim that contradicts source.**
All 71 anchors re-opened against source with 0 wrong digits; the new Gen/Anim/Anim+ rows, the Minimal
example (empirically compiled), the `generatedTexture` sample and the `Widget.java:781` mount path are
semantically sound; the swap audit finds all three cut facts alive at their claimed homes. Gates:
`python3 docs/kb/tools/kb_check.py` → `PASS — 13 topic files, 0 failures, 0 warnings`;
`./gradlew compileSamplesJava --rerun` → `BUILD SUCCESSFUL` (1 executed). File now 8192/8192 B.

## Addendum 2026-09-29 (V4) — post-rewrite audit of `11-canvas-misc.md` (English)

Audited the from-scratch rewrite against `/tmp/kb-rewrite/original/11-canvas-misc.md`,
`/tmp/kb-rewrite/facts-11.md` and `src/main/java/**`. File went 8133 B → **8175 B** (≤8192).

### Mechanical parity (old → new)

- Sample markers: **7/7** byte-identical, exactly once.
- Anchors: old **35 line refs** (the old file used the bare `:n` legend for `SceneCanvas.java`,
  14 of them) → **0 missing** in new, which spells out every `SceneCanvas.java:NN`. New has 69.
- See-also/link targets: `../theme-system.md` and `01-widget-tree.md` present.

### Fact-contract coverage

67 `## facts`/`## extra` bullets checked — **no dropped fact**. Every listed signature, contract
clause and never/must is represented, including the merged rows (Draw = texture/sprite/blit +
SDF; Debug = DebugOverlay + `api.util`). The fact "generators and css modifiers build on
`VisualTexture`" was relocated to Contracts; the `<!-- fixed from v2 … -->` comment is gone but is
not fact-bearing.

### Style recomposition

8-word-shingle overlap old→new = **23.6 %**; tables dropped = **2.7 %**. No prose sentence shares
>12 consecutive words with old: **Mental model max run 8** (and it includes the `[01](…)` link),
**Contracts & pitfalls max run 0** (fully re-worded). All >12-word runs are signature-column
sequences in the API table (e.g. `fill/line/strokeRect/coloredQuad`, `Tooltip…`,
`NineSliceTexture…`, `OverlayEntry…`) — excluded by the rule.

### V4 mandated re-verifications

1. **Circle/Gradient/Transformed batch, ProgressTexture does not** — confirmed:
   `CircleTexture`, `GradientTexture`, `TransformedTexture` all `implements BatchableTexture`;
   `ProgressTexture implements SizedTexture` (`ProgressTexture.java:21`). The rewritten Gen row
   says exactly "Circle/Gradient/Transformed batch" — **true**.
2. **`VisualContext` lives in `api.ui.style`** — confirmed file
   `src/main/java/dev/vfyjxf/cloudlib/api/ui/style/VisualContext.java`; the rewritten Packages
   line places it under `api.ui.style` — **true**.
3. **bezier routed through CloudShaders as never-batch SDF** — confirmed
   `SceneCanvas.java:1374` `ShaderInstance shader = CloudShaders.bezierCurve();`, with
   `bezierQuadratic`/`bezierCubic` javadoc "Not batchable"; the Draw row lists them among the
   never-batch SDF primitives — **true**.

Also opened: `SceneCanvas.java:975` (`IllegalStateException("Shader uniform not found: …")`),
`:1551` (`textAlphaFloor = 4`), `NineSliceTexture.java:78` (`Wrap.repeat` default),
`BatchableTexture.java:54`, `CircleTexture.java:13` (`Math.max(8, segments)`),
`ClipStack.java:36` (empty-stack guard), `DebugOverlay.java:17` ("returns null when debug mode is
disabled"), `TooltipLocator.java:87` (clamped `[0, size]` — semantics intact).

### Fixes applied

1. **Restored the dead link.** Old had `[../theme-system.md](../theme-system.md)`; the rewrite had
   demoted it to a code span, so the target was present but not navigable. Restored as
   ``- [`../theme-system.md`](../theme-system.md) — …`` (+23 B).
2. **When-to-read routed to `util`.** The index trigger ends "…, util (Checks and friends)" and
   facts-11's trigger says "util", but the rewritten When-to-read line omitted `util` entirely.
   Appended "`, `api.util` helpers`" — truthful (the Debug row covers `Namespace`, `Maybe`,
   `Codecs`) (+19 B).

### Reported, not edited

1. **Index over-claim (for the `_index.md` owner / V5).** Row 22 advertises "util (Checks and
   friends)", but `Checks` appears in **no** topic file — `grep -rn Checks docs/kb/*.md` hits only
   `_index.md`. File 11 covers `api.util.{Namespace,Maybe,Codecs}`, not `Checks`; the index should
   drop "Checks and friends" or point at whoever owns it.
2. **Curated import group (pre-existing, per the report above).** `ProgressTexture`,
   `TransformedTexture`, `SizedTexture` etc. are cited in rows but absent from the package line —
   a completeness gap, not a false statement; adding them would exceed the byte budget.
3. **Markers/anchors** all resolve; nothing else changed.

### Verdict

**rewrite-faithful** — markers 7/7, anchors 35/35, links intact, no dropped fact, no prose
near-copy, all three mandated conflict resolutions verified true. Gates:
`python3 docs/kb/tools/kb_check.py` → `PASS — 15 topic files, 0 failures, 0 warnings`;
`wc -c` → 8175 ≤ 8192; `./gradlew compileSamplesJava --rerun` → `BUILD SUCCESSFUL` (1 executed).

---

## 2026-10-04 addendum — themed item count badges (C1)

Appended, nothing above rewritten. The Draw row gained `; themed item badges: [18](18-item-badges.md)`.
The pointer is the whole change to this file: the badge's own facts (the `SceneCanvas`
`renderItemDecorations(..., @Nullable CountStyle)` overload at `SceneCanvas.java:2327`, the six
`CountLook` geometry entries, `CountStyle`'s token fallbacks and alpha re-composition, and the
`ItemCountFormat` label ladder) live in the new `18-item-badges.md`, because this page was at 8175 B
with the cap at 8192 and the facts form a subsystem of their own.

Byte swap to fit the pointer: the Entry row's two `SceneCanvas.java` citations were folded
(`:48,370`, `:725,815` → `:48,370,725,815`), and two phrases in the mental model were shortened
(`VisualTexture values` → `VisualTexture`, `scrolling` → `scroll`). No fact was dropped: the same
anchors and the same scope words remain.

New/changed public API it points at: `SceneCanvas.renderItemDecorations(ItemStack, int, int,
@Nullable String, @Nullable CountStyle)`; `CountLook` / `CountStyle` / `ItemCountFormat`
(`dev.vfyjxf.cloudlib.api.ui.canvas`) and `OverflowChipWidget.of(int)`
(`dev.vfyjxf.cloudlib.ui.widget`). `_manifest.yaml`'s `dev.vfyjxf.cloudlib.api.ui.canvas` entry now
also lists `18-item-badges.md`.

Byte budget: 8175 → **8190** (≤8192, 2 B headroom).
Gate state: `python3 docs/kb/tools/kb_check.py` PASS — 18 topic files, 0 failures, 0 warnings.
