# Canvas, textures, UI misc

> When-to-read: `SceneCanvas` drawing, texture choice, tooltips, overlays, scrolling, border ports, debug inspection, `api.util` helpers.

## Mental model

`SceneCanvas` is the only draw surface: batched primitives wait on `flushBatch()`, SDF shapes never batch. Textures are `VisualTexture`; `BatchableTexture` emits via `VertexEmitter`. `color(int)` tints the subtree per channel until `resetColor()`. Tooltips, overlays, scroll and debug hang off the widget tree ([01](01-widget-tree.md)).

## Packages & imports

Prefix `dev.vfyjxf.cloudlib.`:

- api.ui.canvas: SceneCanvas, ClipStack, GuideLineStyle
- api.ui.texture: VisualTexture, BatchableTexture, NineSliceTexture, ImageTexture, TiledTexture, SpriteTexture, TintedTexture, CompositeTexture, ColorTexture, BorderTexture, RoundedRectTexture, ShadowTexture, CircleTexture, GradientTexture, BuiltInTextures, TweenAnimation, AnimationSequence, FrameAnimation, Playable, Easing, Interpolator
- api.ui.style: VisualContext; api.ui.base: Widget (class), WidgetGroup; api.ui.tooltip: Tooltip, TooltipLocator, TooltipFinder, TooltipStack, TooltipContext
- api.ui.overlay: OverlayEntry, OverlayProvider, OverlayContext, OverlayExclusion, OverlayScope, OverlayApi
- api.ui.scroll: ScrollState, ScrollEffect, ScrollDirection; api.ui.border: RectBorder, BorderPoint, ScreenPort
- api.ui.debug: DebugOverlay, InspectionInfoCollector; api.util: Namespace, Maybe, Codecs

`dev.vfyjxf.cloudlib.Constants` holds `namespace`; vanilla net.minecraft.client.gui.{GuiGraphics, screens.Screen}, net.minecraft.client.renderer.Rect2i.

## API quick reference

`int×4` = 4 ints, `…` = overloads, `:n` = `SceneCanvas.java`

|Signature|Purpose|Contract|
|---|---|---|
|`SceneCanvas.create(GuiGraphics)`, `flushBatch()`, `fill(int×4,int)`, `line(float×5,int)`, `strokeRect(int×4,int)`, `coloredQuad(float×8,int×4)`|Entry|flush drains, order kept (`SceneCanvas.java:48,370,725,815`)|
|`texture(VisualTexture,int×4)`, `sprite(ResourceLocation,int×4)`, `blit(ResourceLocation,int×10)`; `roundedRect(int×4,float,int)`, `circle(float×3,int)`, `shadow(int×4,float×3,int)`, `guideLine(List<FloatPos>,@Nullable GuideLineStyle)`, `bezierQuadratic`/`bezierCubic`|Draw|w/h ≤ 0 skipped, else direct+tinted (`SceneCanvas.java:590`); never batch, no uniform → ISE (`SceneCanvas.java:1043,975`); themed item badges: [18](18-item-badges.md)|
|`color(int)`, `multiplyColor(int,int)`, `resetColor()`; `pushClip(int×4)`, `scoped(int×4,Runnable)`, `pushViewport(Viewport)`, `ClipStack`|State|per-channel multiply, `0xFFFFFFFF` identity (`SceneCanvas.java:527,546`); local coords, empty-stack pop → ISE (`SceneCanvas.java:2255,1879`; `ClipStack.java:36`)|
|`preserveDepth()`, `renderLayered(Consumer<GuiGraphics>)`, `textBatch(Consumer<SceneCanvas.TextBatch>)`; `VisualTexture.render(GuiGraphics,int×4)`, `empty`, `isEmpty()`, `multiply(int,int)`; `BatchableTexture.emit(VertexEmitter,float×4,int)`, `supportsBatching()`|Mode|forwarded channel (`SceneCanvas.java:119,1822,1625`); `empty` = nothing, emitter textured/coloured (`VisualTexture.java:27,107`, `BatchableTexture.java:46,54`)|
|`NineSliceTexture.region(ResourceLocation,int×8)`, `withWrap(NineSliceTexture.Wrap)`; `BuiltInTextures.get(@Nullable String)`, `ids()`, `Ore.btnDefault`|9-slice|L,R,T,B borders, size from file, unknown id → null (`NineSliceTexture.java:175`, `NineSliceTexture.java:822`, `BuiltInTextures.java:454,468`)|
|`ImageTexture(ResourceLocation,…)`, `TiledTexture(ResourceLocation,…)`, `SpriteTexture(TextureAtlasSprite,int×2)`, `TintedTexture.of(VisualTexture,int)`; `CompositeTexture.builder()`, `Builder.add`/`addIf`/`build()`, `ColorTexture(int)`, `BorderTexture.of(int,int)`, `ShadowTexture(int×5)`|Layer|negative w/h = intrinsic, resolved on first access (`SpriteTexture.java:27`); first add = bottom, tint multiplies layer colour (`CompositeTexture.java:13`, `RoundedRectTexture.java:8`)|
|`CircleTexture.of`/`ring`, `GradientTexture.horizontal`/`vertical`/`diagonal`, `ProgressTexture.horizontal`/`vertical`, `TransformedTexture.scaled`/`translated`|Gen|Circle/Gradient/Transformed batch; circle ≥8 segs, gradient ≥1 (16 default) (`CircleTexture.java:13,30`, `GradientTexture.java:22,38`); bg optional, fg required (`ProgressTexture.java:32,115`); pivot centre (`TransformedTexture.java:23,47`)|
|`TweenAnimation.ofFloat(float×3)`, `ofInt(int,int,float)`, `AnimationSequence.of(Playable<T>…)`; `Easing.LINEAR/QUAD_IN/…/BACK_OUT apply(float)`, `reverse()`, `andThen(Easing)`; `Interpolator<T>.interpolate(T,T,float)`, `floatLerp`/`Interpolator.COLOR`/`discrete()`; `FrameAnimation()` `addFrame`/`addFrames`/`setSpeed`/`frameProgress`|Time|`Playable<T>` needs per-frame `update` (`Playable.java:15`); t ∈ [0,1], ARGB lerp, frames in seconds, discrete, blank = `VisualTexture.empty` (`Easing.java:13,80`, `Interpolator.java:19,30`, `FrameAnimation.java:26,34,45`)|
|`Tooltip.create()`, `add(Component,Namespace)`, `insert(Component,TooltipLocator)`; `TooltipLocator.after(TooltipFinder)`, `at(int)`; `TooltipFinder.entry(Predicate<TooltipEntry>)`; `TooltipStack.of(ItemStack)`, `of(FluidStack)`, `TooltipContext.create(@Nullable Level,@Nullable Player,@Nullable TooltipFlag)`|Tip|title/body/footer/extra, transforms before `toVanilla()`, miss → tail, `at` clamps [0,size] (`Tooltip.java:306,316`, `TooltipLocator.java:87,94`); no world → null level + player (`TooltipStack.java:83,90`, `TooltipContext.java:21`)|
|`OverlayEntry.screen(Namespace,OverlayProvider<T>,@Nullable OverlayExclusion<T>)`, `global(…)`, `OverlayProvider.create(OverlayContext): @Nullable T`, `OverlayContext.is(Class<? extends Screen>)`, `OverlayExclusion.areas(T,OverlayContext): List<Rect2i>`, `fixed(int×4)`, `OverlayApi.instance()`, `find(Namespace)`|Overlay|global/screen only, null = inactive (`OverlayEntry.java:47,71`, `OverlayProvider.java:19`, `OverlayScope.java:6`); GUI-scaled px, ISE pre-init (`OverlayExclusion.java:16`, `OverlayApi.java:18`)|
|`ScrollState.create(ScrollDirection)`, `create()`, `ScrollEffect.of(ScrollState)`; `RectBorder.of(double×4)`, `nearestPort(FloatPos)`, `BorderPoint.nearest()`, `ScreenPort(FloatPos,FloatPos)`|Scroll|eases to target, size from children, `useEffect` (`ScrollState.java:59,80`, `ScrollEffect.java:105`); `nearestPort` perimetric, measuring paints nothing, `stroke` paints (`RectBorder.java:141,183`)|
|`DebugOverlay.open()`, `toggle()`, `InspectionInfoCollector.from(Widget)`, `add(String,@Nullable Object,String)`; `Namespace.of(String,String)`, `parse(String)`, `maybe(String): @Nullable`, `Maybe.of(T)`, `Codecs.lowerCaseEnum(Class<E>)`|Debug|own scene, outside inspected layout/events, values format at collection (`DebugOverlay.java:11`); bad chars → IAE, `of` rejects null, colon-less `parse` = minecraft (`Namespace.java:81,44`, `Codecs.java:19`)|

## Minimal example

```java
var fill = GradientTexture.vertical(0xFF4CAF50, 0xFF1B5E20, 24);
var bar = ProgressTexture.horizontal(null, fill, 64, 8, () -> 0.5f);
new VisualContext().setBackground(bar);
```

<!-- sample:CanvasMiscSamples#canvasPrimitives -->
<!-- sample:CanvasMiscSamples#textureVocabulary -->
<!-- sample:CanvasMiscSamples#generatedTexture -->
<!-- sample:CanvasMiscSamples#scrollableContent -->
<!-- sample:CanvasMiscSamples#tooltipWithSections -->
<!-- sample:CanvasMiscSamples#screenOverlayEntry -->
<!-- sample:CanvasMiscSamples#debugInspection -->

## Contracts & pitfalls

- Forwarded vanilla draws (`renderItem`, `graphics()`) ignore `color(int)` (`SceneCanvas.java:523`); tint alpha ≤ 3 drops the draw (`SceneCanvas.java:1551`).
- `preserveDepth()` must precede world-space drawing (`SceneCanvas.java:77`); per-frame state forbids `supportsBatching() == true` (`BatchableTexture.java:54`).
- Nine-slice ctors never stretch: `Wrap.repeat` unless `withWrap(Wrap.stretch)` (`NineSliceTexture.java:78`); generators and css modifiers build on `VisualTexture`.
- `DebugOverlay` comes from `Scene#debugOverlay()` and may be null (`DebugOverlay.java:17`).

## See also

- [`../theme-system.md`](../theme-system.md) — style choice, `built-in(...)`, wrap.
- [01](01-widget-tree.md) — the tree these mount on.
