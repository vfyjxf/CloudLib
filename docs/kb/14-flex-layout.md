# Flexbox layout for the screen
> When-to-read: you are assigning widget geometry — flex/taffy properties through `UIStyles`, the parent/child container split, absolute versus measured children, `LayoutHandler` takeover, or how a style write reaches the screen.

## Mental model
Everything on screen is laid out by taffy, the flexbox engine, running over the mounted widget tree and giving each mounted widget exactly one taffy node. `UIStyles` factories produce a node's style values, `UIStyle.of` packs them into a bag. Container shape — main axis, wrap, distribution, cross axis, gaps — goes on the parent; child shape — grow, shrink, basis, self-alignment — goes on the child. The flow is pull-driven: a write marks the node dirty, then the next pass runs `Scene.layout()` and walks `applyLayout()` from the root, applying taffy wherever nobody overrode it. `Widget.onLayout` is the only per-widget override; it receives a `LayoutScope` and wins only if it leaves that scope resolved.

## Packages & imports
- dev.vfyjxf.cloudlib.api.ui.style — `UIStyle`, `UIStyles`, `Styles`
- dev.vfyjxf.cloudlib.api.ui.style.key — `StyleEntry`, `StyleValue`, `StyleValues`
- dev.vfyjxf.cloudlib.api.ui.layout — `LayoutHandler`, `LayoutScope`
- dev.vfyjxf.cloudlib.api.ui.base — `Widget`, `WidgetGroup`, `CompositeWidget`, `Scene`, `BasicScreen`
- dev.vfyjxf.cloudlib.ui.widget — RowWidget, ColumnWidget, PanelWidget, BoxWidget, SpacerWidget (non-api)
- dev.vfyjxf.taffy.style — FlexDirection, AlignItems, JustifyContent, FlexWrap, TaffyPosition, TaffyDisplay (upstream)

## API quick reference
| Signature | Purpose | Contract |
|---|---|---|
| `UIStyle.of(StyleEntry...)` / `merge(UIStyle)` (UIStyle.java:75,144) | compose a bag | immutable; a repeated key keeps the later entry; shorthands flatten to longhands |
| `Widget.useStyle(UIStyle)` / `useStyle(StyleEntry...)` / `<T> set(StyleKey<T>, T)` / `markStyleDirty()` (Widget.java:1033-1081,1225) | write style | append-only; a mounted write dirties the node at once |
| `UIStyles.padding(...)` / `paddingTop\|Right\|Bottom\|Left` / `paddingHorizontal\|Vertical` / `paddingPercent`; `margin(...)` / `marginTop\|Right\|Bottom\|Left` / `marginAuto*` / `marginPercent` (UIStyles.java:119-359) | box insets | 1/2/4 values follow css top,right,bottom,left; `*Percent` is 0-100; `marginAuto*` writes taffy auto on both edges, the centering path |
| `UIStyles.border(...)` / `borderPercent` / `borderTop\|Right\|Bottom\|Left`; `borderColor(int)` / `borderThickness(float)` (UIStyles.java:365-485) | border | `border*` writes taffy box widths and takes space; color/thickness paint only, never moving the rect |
| `UIStyles.sizeOf(float\|float,float)` / `widthOf` / `heightOf` / `sizeFull` / `sizeAuto` / `sizeStretch` / `sizeFitContent` / `minWidth` / `maxWidth` / `minSize` / `maxSize` / `aspectRatio` (UIStyles.java:571-691) | sizing | `sizeOf(float)` fills both axes; full=100%, stretch, fitContent=content; clamps are engine-side |
| `UIStyles.flexRow\|flexColumn\|flexRowReverse\|flexColumnReverse` / `flexWrap\|flexNoWrap\|flexWrapReverse` / `justify*` / `alignItems*` / `alignContent*` / `gap(...)` (UIStyles.java:699-926) | container props | parent-side: main axis, wrap, distribution, cross axis, gaps |
| `UIStyles.flexGrow(float)` / `flexShrink(float)` / `flex(float)` / `flexNone()` / `flexBasis*` / `alignSelf*` (UIStyles.java:719-808) | child props | `flex(g)` = grow g + shrink 1; `flexNone()` = 0/0; `alignSelf*` is the per-child cross-axis override |
| `UIStyles.positionRelative()` / `positionAbsolute()` / `positionType(TaffyPosition)` / `inset(...)` / `insetTop\|Right\|Bottom\|Left` / `insetEdge(Edge, ...)` / `insetZero` (UIStyles.java:932-1090) | positioning | offsets resolve only on a positioned node; an absolute child is placed by its own insets |
| `UIStyles.display{Default,None,Block,Flex,Grid}` / `boxSizing*` / `gridTemplateRows\|Columns` / `gridAutoFlow*` / `gridRow\|gridColumn` / `gridTemplateAreas` (UIStyles.java:1096-1298) | display, box, grid | `displayNone` drops node and subtree; grid tracks need `displayGrid()` |
| `WidgetGroup.<W extends T> W addWidget(W)` / `dev.vfyjxf.cloudlib.ui.widget.BoxWidget.<T extends Widget> T addChild(T)` (Widget.java:380-383; WidgetGroup.java:6) | container participation | laid out only once mounted; mounting inserts the node at the parent's index |
| `Widget.onLayout(@Nullable LayoutHandler): Widget`; `LayoutHandler.fixed` / `fixedPos` / `fixedSize` / `offset` / `then(LayoutHandler)` (Widget.java:1381-1394; LayoutHandler.java:40-107) | takeover | runs every pass; `null` clears it; `fixed` ignores taffy, the other three call `useTaffy()` first (`LayoutHandler.java:94-96`) |
| `LayoutScope.create` / `taffyLayout` / `useTaffy` / `isResolved` / `setBounds` / `setPosition` / `setSize` / `offset` / `x` / `y` / `width` / `height` / `pos` / `size` (LayoutScope.java:68-216; Widget.java:1418-1428) | handler write surface | starts unresolved; every `set*` resolves it; `useTaffy()` throws without a taffy layout (`LayoutScope.java:93-103`, `LayoutScope.java:94-96`) |
| `Widget.applyLayout()` / `needsLayout()` / `layout()` (Widget.java:1372-1443; CompositeWidget.java:46-50) | resolve, read back | visits only a node whose visit is due; `CompositeWidget` recurses |
| `Scene.layoutTree()` / `layout()` / `setLayoutArea(float,float)` / `setRespectExclusions(boolean)` / `setDebugInsets(Insets)` / `postLayout(Runnable[, Consumer<Runnable>])` / `stabilize()` / `markStyleDirty(Widget)` / `flushStyleDirty()` (Scene.java:189-205,487-518,541-668,897) | drive the pass | `layout()` throws while unmounted; `BasicScreen`/`BasicMenuScreen` default `respectExclusions=false`; `postLayout` fires once; the dirty queue drains on `tick()`, rewriting the taffy style first |
| `UIStyles.background` / `icon` / `textColor` / `opacity` / `zIndex` / `sceneLayer` / `shadow*` / `var` (UIStyles.java:491-565,1305) | non-layout factories | theme territory — 04-styles-themes.md |

## Minimal example
```java
WidgetGroup<Widget> split = new WidgetGroup<>();
split.useStyle(UIStyle.of(UIStyles.flexRow(), UIStyles.sizeFull(), UIStyles.gap(6f)));
sidebar.useStyle(UIStyle.of(UIStyles.flexNone(), UIStyles.widthOf(120f)));
content.useStyle(UIStyle.of(UIStyles.flex(1f)));
split.addWidget(sidebar);
split.addWidget(content);
split.onLayout(LayoutHandler.offset(0f, 2f));
```
Styles go on before `addWidget`, so the first mount carries the final bag.
<!-- sample:LayoutSamples#sidebarAndContentSplit -->
<!-- sample:LayoutSamples#centeredStack -->
<!-- sample:LayoutSamples#badgeOverMeasuredChild -->
<!-- sample:LayoutSamples#taffyBaseWithGridSnap -->
<!-- sample:LayoutSamples#overrideWidgetLayout -->

## Contracts & pitfalls
- An unresolved scope is no error: the framework applies the raw taffy result, and anything left unwritten falls back the same way (`Widget.java:1421-1428`).
- `useTaffy()` overwrites every earlier write in that scope — call it first; without a taffy layout it raises IllegalStateException.
- `borderColor`/`borderThickness` paint only, never moving the rect.
- Absolute children leave the flow, are never measured and add nothing to the parent's measured size; a container of only absolute cells must declare its own size (`IconRowWidget.java:158-161,177`).
- A measured node is a leaf: once its own size is set, its measure function is never consulted (`IconRowWidget.java:158-159`).
- `justifyItems`, `justifySelf`, `textAlign` are not flex alignment and do not distribute flex children.
- A write alone does not relayout — the scene re-runs only when `needsVisit` or `isDirty` holds on the root, and a just-dirtied node carries an empty measure cache, not a pending pass (`Scene.java:849-855`).
- `setLayoutArea` dirties the root only when the exclusion insets move.
- Before mount `layout()` throws (no applied layout) and `needsLayout()` fails (no node) — `Widget.java:297-300,333-335,1372-1377,1443`.

## See also
- [Styles and themes](04-styles-themes.md) — `UIStyles` visual factories
- [Widget tree, mounting, focus](01-widget-tree.md)
- [Ready-made containers](13-ready-widgets.md) — construction and `::part` sub-nodes
- [World-space placement](03-layout.md)
- [Units and math](10-units-math.md)
