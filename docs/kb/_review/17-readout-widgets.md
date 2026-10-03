# Verification: 17-readout-widgets.md (A-source-truth, M1 / ≤8192-byte budget)

Verification target: `docs/kb/17-readout-widgets.md` (new this session) + the routing row in
`docs/kb/_index.md` + the three widgets it documents, all under `dev.vfyjxf.cloudlib.ui.widget`
(sources `CellRowWidget.java`, `RingWidget.java`, `SparkWidget.java`; tests `CellRowWidgetTest`,
`RingWidgetTest`, `SparkWidgetTest`).

Method: every signature, part name, `--*` variable, default and clamp in the page was read back
against the three source files; every `File.java:line` anchor was harvested from the final sources
with `grep -n` and lands on the member the cell names; the widget tags (`ring-widget`,
`spark-widget`) were checked against the pinned `styleTag()` overrides; the selector claim
(`cell-row.ok .lit::part(cell)`) was proven by `CellRowWidgetTest.theSemanticClassPaintsTheCells…`
(a real `Theme.resolve` match against an ancestor-class + part selector); the ring token map
(`ring-widget.ok { --ring-fill: var(--bar-ok) }`) was proven by
`RingWidgetTest.aSemanticClassMapsTheFillThroughTheBarToken`; the spark inheritance claim was
proven by `SparkWidgetTest.aSemanticClassMapsTheInks` (the vars sit on the widget and reach the
part through custom-property inheritance).

Final state: `6046 bytes` (≤8192); `python3 docs/kb/tools/kb_check.py`
**PASS — 17 topic files, 0 failures, 0 warnings** (the bare backticked class names that first
tripped three `coverage` warnings were de-backticked / anchored).

## Verification counts

| Item | Count | Verdict |
|---|---|---|
| `File.java:line` anchors | 34 | all harvested from the final sources, none fabricated |
| API quick-reference rows | 10 | signature + contract traced to source |
| knobs with fallback + declared + degenerate coverage | 11 | each has a test (gap, chamfer, zone, lit rounding, thickness, sweep, fraction, window, push clamp, sample ink/area/baseline) |
| new tests (3 classes) | 47 | all green (`./gradlew test --tests '*CellRowWidgetTest' …`) |
| cross-file 8-gram overlap | 0 warnings | kb_check's duplication gate is clean |
| FQN / bare-type-name traps | 0 | packages written apart from the types; class names carry `.java:line` |

## Anchor-by-anchor evidence (actual landing content)

| Anchor | Landing |
|---|---|
| `CellRowWidget.java:112,117` | `of(int cells, double fill)` / `of(int cells, DoubleSupplier fill)` |
| `CellRowWidget.java:142,158` | `record Zone(double upTo, String className)` / `setZones(List<Zone>)` |
| `CellRowWidget.java:190,203` | `litCount()` / `static litCount(int cells, double fill)` → `Math.round` |
| `CellRowWidget.java:218,239` | `setGap(int)` (clamp 0..4) / `static chamferOf(StyleContext)` |
| `CellRowWidget.java:255,284` | `cellBounds(...)` / `chamferBands(...)` |
| `RingWidget.java:49` | pinned `styleTag()` → `"ring-widget"` |
| `RingWidget.java:58,172,184` | `segmentCount = 96` / `segmentAngle` / `segmentLit` |
| `RingWidget.java:97,102,136,156` | `of` factories / `setThickness` (2..6) / `setSweep` (0..360) |
| `RingWidget.java:196,201` | `trackInk` / `fillInk` |
| `SparkWidget.java:53` | pinned `styleTag()` → `"spark-widget"` |
| `SparkWidget.java:62,64` | `partLine = "line"` / `partDot = "dot"` |
| `SparkWidget.java:123,131,150,158,175` | `create` / `of` / `window` / `setWindow` (8..64) / `push` |
| `SparkWidget.java:245,261,278` | `sampleX` / `sampleY` / `dotBounds` |
| `SparkWidget.java:294,299,304` | `ink` / `areaInk` / `baseline` |

Gate state: `python3 docs/kb/tools/kb_check.py` PASS — 17 topic files, 0 failures, 0 warnings;
`wc -c` 6046 ≤ 8192.
