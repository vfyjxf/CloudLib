# Readout widgets: cell row, ring and spark

> When-to-read: you need a countable cell row (pips/LED ladder), an arc ring gauge, or a rolling history sparkline, and want the exact factories, `::part` names, `--*` knobs and clamps.

## Mental model

Three readouts in `dev.vfyjxf.cloudlib.ui.widget`, each a meter that a sheet colours rather than a picture the code hard-codes. CellRowWidget quantises a fraction into N discrete cells (lit count `Math.round(fill * cells)`); RingWidget sweeps a fraction around a ring drawn from 96 thin radial strokes; SparkWidget keeps a ring buffer of readings and draws a polyline over a washed area. All three keep their code fallbacks achromatic and carry no semantic colour: the row takes `ok|warn|danger|info` from the caller, the ring and spark read `--*` variables. Compound parts mirror the owner's tag and states, exactly as `WidgetPart.java:37` documents.

## Packages & imports

- `dev.vfyjxf.cloudlib.ui.widget` — the three controls and the package-private `WidgetPart.java:37` base.
- `dev.vfyjxf.cloudlib.api.ui.base` — `Widget`, `CompositeWidget`.
- `dev.vfyjxf.cloudlib.api.ui.style` — `StyleVar`, `StyleContext`, `UIStyle`, `UIStyles`.
- `dev.vfyjxf.cloudlib.api.ui.canvas` — `SceneCanvas` for the code-side drawing; `dev.vfyjxf.cloudlib.api.math` — `Rect`.

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `CellRowWidget.of(int cells, double\|DoubleSupplier fill)` | cell row | one `::part(cell)` per cell, in declaration order; lit count is `Math.round(fill * cells)`, clamped, never a half cell (`CellRowWidget.java:112,117,190,203`) |
| `CellRowWidget.setGap(int)` / `gap()` | cell spacing | code fallback 2, clamped `[0,4]`; `--cell-gap` (integer) beats it, an unknown ident falls back (`CellRowWidget.java:218,239`) |
| `CellRowWidget.setZones(List<Zone>)` / `Zone(double upTo, String className)` | LED bands | a cell's trailing fraction `(index+1)/cells` takes the first zone with `fraction <= upTo`; past the last zone it carries none; bands apply lit or dim (`CellRowWidget.java:142,158`) |
| `CellRowWidget.cellBounds(int,int,int index,int gap)` / `chamferBands(int,int,int)` | geometry | `(width - gap*(cells-1))/cells`, remainder to the leading cells; the chamfer is three axis-aligned bands (top/middle/bottom), 0/1/2 px, degenerate → the plain rect (`CellRowWidget.java:255,284`) |
| `RingWidget.of(double\|DoubleSupplier fraction)`; `setThickness(int)`; `setSweep(int startDegrees, int extentDegrees)` | arc gauge | thickness 4, clamped `[2,6]`; default sweep `-90`/`360` (12 o'clock, full turn), extent clamped `[0,360]`; intrinsic size 24×24, sheet owns it (`RingWidget.java:97,102,136,156`) |
| `RingWidget.segmentAngle(int,int,int,int)` / `segmentLit(int,int,double)` | ring geometry | 96 segments, centre angle `start + extent*(i+0.5)/n`, lit by centre fraction; `segments <= 0` lights nothing (`RingWidget.java:58,172,184`) |
| Ring ink vars (`RingWidget.java:196,201`) | arc ink | `--ring-track` (white 12%) / `--ring-fill` (white); `ring-widget.ok { --ring-fill: var(--bar-ok) }` maps them |
| `SparkWidget.create()` / `of(DoubleSupplier latest)` | history | manual `push`, or a supplier sampled per render only when the reading changes; tag pinned `spark-widget` (`SparkWidget.java:53,123,131`) |
| `SparkWidget.push(double)` / `setWindow(int)` / `samples()` / `latest()` | ring buffer | window 16, clamped `[8,64]`; shrinking keeps the newest; pushes clamp to `[0,1]`; a full window drops its oldest (`SparkWidget.java:150,158,175,196`) |
| `SparkWidget.sampleX(int,int,int)` / `sampleY(double,int)` / `dotBounds(int,int,int,double)` | polyline geometry | samples spread left→right, newest on `width-1`; y 0 = bottom row, 1 = top; 2px dot kept inside the box, empty history → no dot (`SparkWidget.java:245,261,278`) |
| Spark parts & ink | `::part(line)` / `::part(dot)` | line carries the area wash, the baseline and the stroke; dot rides the newest sample over it; `--spark-ink` (white), `--spark-area` (white 12%), `--spark-baseline: on\|off` (on) (`SparkWidget.java:62,64,294,299,304`) |

## Minimal example

```java
ColumnWidget body = ColumnWidget.create(4);
CellRowWidget pips = body.addWidget(CellRowWidget.of(10, () -> energyFraction));
pips.addStyleClass("ok");
pips.setZones(List.of(new CellRowWidget.Zone(0.70, "warn"), new CellRowWidget.Zone(0.90, "danger")));
body.addWidget(RingWidget.of(() -> load));
SparkWidget spark = body.addWidget(SparkWidget.of(() -> ratePerTick));
spark.setWindow(32);
```

## Contracts & pitfalls

- The lit count is `Math.round`, not `Math.ceil` (`CellRowWidget.java:203`): `round(fill*cells)` is the one place the reading is quantised, and `litCount()` reports it.
- A cell's semantic colour never lives in the code: the row carries the caller's class, each cell its own `lit`/`dim` plus an optional zone class. Select them as an ancestor plus the part, e.g. `cell-row.ok .lit::part(cell)` (`CellRowWidget.java:158,203`).
- `--cell-chamfer` must not be asked of a texture: the cut is three axis-aligned rects per cell, so any `::part(cell)` background keeps painting; past 2px it clamps (`CellRowWidget.java:239,284`).
- A ring cannot carry a texture. It is colour-driven by contract, and its tag is pinned `ring-widget` so `ring-widget.ok { --ring-fill: … }` is the documented selector (`RingWidget.java:49,196`).
- Never expect a part texture on the spark: `::part(line)` and `::part(dot)` are code-drawn, and both read their `--*` inks from the part (which inherits the widget's vars) so a state class on the widget reaches them (`SparkWidget.java:294,304`).
- Never push a duplicate sample through a supplier (`SparkWidget.java:131`): `of` records a reading only when it changes, so a steady value cannot flush real history out of the window.

## See also

- [13-ready-widgets.md](13-ready-widgets.md) the rest of the control set · [04-styles-themes.md](04-styles-themes.md) `::part`, custom properties · [11-canvas-misc.md](11-canvas-misc.md) `SceneCanvas` line/fill
