# In-world rendering: projection and panels

> When-to-read: placing UI in world space - projection, space transforms, panels, the world pass, envelopes, trace leaders, HUD avoidance.

## Mental model

Screen space is gui-scaled pixels: top-left origin, y down, continuous. `Projection` is the one gate to world space, freezing one frame's transform; `QuadBasis` is the reverse, a world pixel canvas of origin plus per-pixel u/v. A `WorldUiPanel` pairs a `Placer` and a `Painter` on that canvas inside `WorldUiRenderer`'s single far-to-near pass. Conversion is snapshot, ray, project.

## Packages & imports

Under `dev.vfyjxf.cloudlib.`; `{a,b}` = a package.

- `api.math.FloatPos`
- `api.ui.inworld.{OffscreenProjector,OcclusionProbe,Projection,ScreenEdge}`
- `api.ui.inworld.anim.{ExitAnimation,FocusEnvelope,GuideLineAnimation,PairingPulse}`
- `api.ui.inworld.render.{ContentVersions,DepthOrder,QuadBasis,QuadOrientation,SupersampleController,Supersampling,WorldOverlay,WorldUiPanel,WorldUiRenderer}`
- `api.ui.inworld.space.{ExclusionContext,ExclusionProvider,FreeRectIndex,IntervalSet,InworldExclusions,LayoutSpace,OccupancyBitmap,RayFan,SpaceMask,SpacePolicy}`
- `api.ui.inworld.trace.{TraceContext,TraceScene,TraceSource,Tracer}`
- `api.ui.inworld.trace.cursor.{BlockOriginCursor,EntityOriginCursor,SourceCursor}`

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `Projection.capture(Matrix4f, Matrix4f, Vec3, int, int)` | snap | level pose is rotation only, add `translate(-cam)`; Projection.java:14,79 |
| `@Nullable FloatPos worldToScreen(Vec3)`, `@Nullable ScreenPoint worldToScreenDepth(Vec3)`, `boolean inFront(Vec3)` | px | null behind (`clip.w <= 1e-6`), never clamped, depth via `Projection.ScreenPoint`; Projection.java:202,215,227 |
| `Vec3 rayDirection(double, double)`, `crosshairDirection()` | rays | unit, from `cameraPos()`, scale perspective-only; Projection.java:26,245, Projection.java:243,179 |
| `cameraPos/Right/Up/Forward()`, `screenWidth/Height()`, `viewDepth(Vec3)`, `worldPerPixelAtDepth(double)` | read | - |
| `new OffscreenProjector(double)`, `Result project(Projection, Vec3, @Nullable FloatPos lastDirection)` | edge | negative margin throws; OffscreenProjector.java:82,124 |
| `Result(boolean onScreen, boolean behind, double dirX, double dirY, double angle, @Nullable FloatPos screenPos, @Nullable FloatPos edgePoint, @Nullable ScreenEdge edge)` | result | `edge()` null on screen; lastDirection = last frame's direction, echoed when degenerate, else (0, 1); OffscreenProjector.java:56,60 |
| `OcclusionProbe.ofLevel(BlockGetter)`, `double visibility(Vec3, Vec3, Vec3, Vec3, int wPx, int hPx)` | occlusion | five lines (centre and corners), equal weight, 0.2 steps; OcclusionProbe.java:34 |
| `QuadBasis.face(BlockPos, Direction, double, double, double, int, int)`, `QuadBasis.screen/billboard/yawBillboard/groundParallel[/OnPlane]/axes/of` | quad | u x v faces away, `fallbackRight` on degeneracy; QuadBasis.java:24, QuadBasis.java:20,131 |
| `QuadBasis.slerp/nlerp(QuadBasis, QuadBasis, double)`, `QuadBasis.damp(QuadBasis, QuadBasis, double, double)`, `QuadOrientation.yawBillboard(Vec3, Vec3, double, int, int)` | mix | - |
| `@Nullable QuadHit hit(Vec3, Vec3, Vec3, int, int)` | pick | null if parallel, behind or outside; QuadBasis.java:431 |
| `new WorldUiPanel(int, int)`, chained `size(int,int)`/`supersample(int)`/`opacity(float)`/`visible(boolean)`/`depthTested(boolean)`/`decal(boolean)` | panel | supersample floor, `depthTested(false)` x-ray; WorldUiPanel.java:124, WorldUiPanel.java:81 |
| `contentVersion(long \| Supplier<?> \| @Nullable LongSupplier)`, `ContentVersions.fixed(long)`, `ContentVersions.of(Supplier<?>)` | dirty | none = repaint every frame; WorldUiPanel.java:91, ContentVersions.java:41 |
| `WorldUiRenderer.get()`, `List<WorldUiPanel> panels()`, `addPanel(WorldUiPanel)`, `removePanel(WorldUiPanel)`, `List<WorldOverlay> overlays()`, `List<WorldUiPanel.LinesEmitter> lineEmitters()` | pass | `get()` installs the level hook WorldUiRenderer.java:89,95; overlays re-register per frame WorldUiRenderer.java:142 |
| `List<T> DepthOrder.farToNear(List<T>, ToDoubleFunction<T>, ToIntFunction<T>, ToIntFunction<T>, double tieEps)` | order | far-to-near mandatory, ties cluster by last frame; DepthOrder.java:61 |
| `int Supersampling.desired(double, int, int)`, `int SupersampleController.observe(int)` | ss | cap 8, ten stable frames; Supersampling.java:41, SupersampleController.java:29 |
| `ExitAnimation.fadeRise(int)`/`fade`/`fadeScale`, `float alphaAt(double)`, `PairingPulse.fire()`/`advance(double)`/`reset()`, `FocusEnvelope.advance(boolean, double) -> Sample` | fade | 500 ms clamp, null kind rejected, one-shot pulse; ExitAnimation.java:125, PairingPulse.java:62 |
| `GuideLineAnimation.advance(boolean, double, long geometryId, boolean, double) -> Sample` | arc | a changed `geometryId` opens the settle; GuideLineAnimation.java:299 |
| `TraceScene<E>` (`TraceScene.WorldTraceScene`/`TraceScene.ScreenTraceScene`), `void Tracer.trace(S, TraceSource, TraceContext)`, `TraceContext.create()`/`with(Key<T>, @Nullable T)`/`get(Key<T>)`, `@Nullable Vec3 TraceSource.position(ClientLevel, float)`, `Optional<Vec3> SourceCursor.resolve(TraceSource, TraceContext)` | trace | one batch per pass, identity keys, null source, empty cursor; TraceScene.java:20, TraceContext.java:27, SourceCursor.java:27 |
| `InworldExclusions.register(ExclusionProvider)`, `List<Rect> collect(ExclusionContext)`, `LayoutSpace.of(int, int)`, `SpacePolicy`, `SpaceMask`, `OccupancyBitmap`, `FreeRectIndex`, `IntervalSet`, `RayFan` | space | providers each frame, struts max per edge, MaxRects per epoch; InworldExclusions.java:13,33, LayoutSpace.java:66, FreeRectIndex.java:17 |

## Minimal example

```java
Matrix4f w2v = new Matrix4f(levelPose).translate((float) -cam.x, (float) -cam.y, (float) -cam.z);
Projection proj = Projection.capture(w2v, viewToClip, cam, guiW, guiH);
Vec3 dir = proj.rayDirection(200.0, 150.0);
FloatPos screen = proj.worldToScreen(target);
OffscreenProjector.Result r = new OffscreenProjector(24.0).project(proj, target, null);
ScreenEdge edge = r.onScreen() ? null : r.edge();  // null on-screen, lowercase constants
```

<!-- sample:InworldRenderSamples#captureProjection -->
<!-- sample:InworldRenderSamples#indicatorSide -->
<!-- sample:InworldRenderSamples#mountWorldPanel -->
<!-- sample:InworldRenderSamples#occlusionFade -->
<!-- sample:InworldRenderSamples#presentationOpacity -->
<!-- sample:InworldRenderSamples#resolveTraceOrigin -->

## Contracts & pitfalls

- Never perspective-divide an off-screen direction: behind the camera clip.w < 0, so divided coordinates flip through the origin instead of sliding around the edge (OffscreenProjector.java:14).
- Never pass the level modelView matrix as world-to-view; it is rotation only (Projection.java:14).
- Never give host chrome its own pass, and never draw a world pass at AFTER_WEATHER: nothing writes depth, so later draws composite over earlier ones and Fabulous! loses world occlusion (WorldOverlay.java:12, WorldUiRenderer.java:52).
- Never sort by a bare distance comparator; near-tie stickiness is intransitive and List.sort throws (DepthOrder.java:24).
- Never rebuild ContentVersions.of(...) or a FreeRectIndex each frame: the adapter flattens to a constant, MaxRects jitters (ContentVersions.java:41, FreeRectIndex.java:17).
- Never let an ExclusionProvider throw or work hard; it runs every frame, and a throw fails the frame (InworldExclusions.java:56).
- Must close() a panel taken off panels() by hand; removePanel/clearPanels close it (WorldUiPanel.java:288).
- Must re-capture each frame; a snapshot belongs to one frame (Projection.java:12).
- v2 fixes: dirty WorldUiPanel.java:91 (was ContentVersions.java:25), MaxRects FreeRectIndex.java:17 (was LayoutSpace.java:66), stable SupersampleController.java:29 (was Supersampling.java:41), settle GuideLineAnimation.java:299 (was GuideLineAnimation.java:255).

## See also

[deep read](../inworld-type-catalog-mapping.md), [placement](03-layout.md), [canvas](11-canvas-misc.md), [styles](04-styles-themes.md)
