# Verification: 16-meter-widgets.md (A-source-truth, M1 / ≤8192-byte budget)

Verification target: `docs/kb/16-meter-widgets.md` (new this session) + its routing row in
`docs/kb/_index.md` + the one-line pointer added to the info-bar row of `docs/kb/13-ready-widgets.md` +
the source it documents: the axis / lead-gap / tick-ladder extension of
`src/main/java/dev/vfyjxf/cloudlib/ui/widget/InfoBarWidget.java` and the headless geometry in
`src/test/java/dev/vfyjxf/cloudlib/ui/widget/InfoBarWidgetTest.java`.

Method: every `File.java:line` anchor in the page was opened against the live source after the
Spotless pass (the formatter moved lines, so the pre-format anchors were re-derived, not carried
over); every signature in the quick-reference table was copied from the declaration line; the
enum-ident fallbacks and the pure helpers were additionally driven outside the test harness to
confirm the numbers; the three gates were re-run on the final bytes.

## Verification counts

| Item | Count | Verdict |
|---|---|---|
| `InfoBarWidget.java:line` anchors | 21 distinct lines (15 citation sites) | all land on the named member (checked line by line) |
| API quick-reference rows | 11 | signature + contract traced to source |
| pitfall bullets | 5 | each carries an anchor; all exact |
| new public static/pure helpers documented | 5 (`segmentBounds`, `nthSegmentBounds`, `markBounds`, `tickBounds`, `meniscusLines`) | signatures verbatim |
| new theme knobs documented | 8 (`--bar-orient`, `--fill-side`, `--lead-gap`, `--tick-ladder`, `--tick-minor`, `--tick-major`, `--tick-ink`, `--tick-major-ink`) | all resolve to a `StyleVar` declaration line |
| `<!-- sample:X#m -->` markers | 0 | deliberate — see Deviations |
| duplicate 8-gram overlap with any other page | max 1.06% (`17-readout-widgets.md`); `13-ready-widgets.md` 0.46% | far under the 15% gate |

## Anchor-by-anchor evidence (post-format source)

| Anchor | Landing | Verdict |
|---|---|---|
| `132` | `public enum Orientation {` | exact (axis ident) |
| `150` | `public enum FillSide {` | exact (mirror ident) |
| `180` | `public static final int tickLadderHeight = 5;` | exact (the strip) |
| `558` | `public static Rect segmentBounds(` — the 7-arg axis/side form | exact |
| `622` | `public static Rect nthSegmentBounds(` — the 9-arg axis form | exact |
| `667` | `public static Rect markBounds(` — the 5-arg axis form | exact |
| `697` | `public static Rect tickBounds(int width, int height, double position, boolean major, boolean below)` | exact |
| `716` | `public static List<Rect> meniscusLines(int width, int height, Orientation orientation, FillSide side)` | exact |
| `767` | `barOrientVar = StyleVar.ident("--bar-orient")` | exact |
| `770` | `fillSideVar = StyleVar.ident("--fill-side")` | exact |
| `773` | `leadGapVar = StyleVar.integer("--lead-gap")` | exact |
| `776` | `tickLadderVar = StyleVar.ident("--tick-ladder")` | exact |
| `779` | `tickMinorVar = StyleVar.integer("--tick-minor")` | exact |
| `782` | `tickMajorVar = StyleVar.integer("--tick-major")` | exact |
| `785` | `tickInkVar = StyleVar.color("--tick-ink")` | exact |
| `788` | `tickMajorInkVar = StyleVar.color("--tick-major-ink")` | exact |
| `837` | `enum FillRule {` (now `none, under, through, meniscus`) | exact |
| `975` | `private void syncIntrinsicSize()` | exact |
| `992` | `private Rect barBounds()` | exact |
| `1015` | `Orientation effectiveOrientation()` (package-private test read) | exact |
| `1033` | `TickLadder effectiveLadder()` (horizontal-only gate) | exact |

Numbers re-derived outside the harness (a throwaway package-private probe against the compiled
`main` classes), and reproduced by the new tests: a vertical half band is `(0, 50, 10, 50)` on a
`10×100` band; `fill-side: end` mirrors a half band to `(50, 0, 50, 10)`; a 3px lead gap trims a
49px fill to 46px and a 1px fill to 1px; a ladder on a 12px widget hangs a 5px major at y=7 and a
3px minor at y=8 below, mirrored to y=0/y=1 above; meniscus lines land at the advancing edge and
behind it (or one line at 1px).

## Gate state

- `python3 docs/kb/tools/kb_check.py` — **PASS, 17 topic files, 0 failures, 0 warnings**
  (the page contributed 0 of them; the concurrent 17-readout-widgets.md was clean by the time of
  the final run).
- `wc -c docs/kb/16-meter-widgets.md` — **4799 ≤ 8192**.
- `wc -c docs/kb/13-ready-widgets.md` — **8191 ≤ 8192** (1 B headroom; the pointer + `meniscus`
  ident were paid for by compressing the row).
- `./gradlew test --console=plain -q` — **exit 0**, whole suite **1927 tests / 0 failures / 1 skipped**
  (InfoBarWidgetTest 44 tests, 15 of them new).
- `./gradlew spotlessCheck pmdMain --console=plain -q` — **exit 0** (Spotless + the cloudpmd gate).
- `./gradlew compileJava` — exit 0 (NullAway included).

## Deviations (reported, not hidden)

1. **No sample marker.** The KB template pairs the inline skeleton with a
   `<!-- sample:X#m -->` marker into `src/samples/java`. Stage A1's file scope is
   `InfoBarWidget.java`, its test and the widget KB pages, so no sample class was created; the
   page carries the skeleton alone. `kb_check` does not require markers, so the gate stays green.
2. **New topic file instead of a row rewrite.** `13-ready-widgets.md` had 8 bytes of budget left
   (8184/8192) — too little for the axis/ladder facts — so the new page owns them and 13 keeps a
   pointer (`axes/ticks: [16](16-meter-widgets.md)`). Two pages now start with `16-`/`17-`; both
   prefixes are checked as topic files and the index lists both.
3. **`FillRule` / `TickLadder` are package-private enums, and six `effective*` reads are
   package-private.** They were private; the headless tests need the ident→enum degradation
   (`FillRule.of`, `TickLadder.of`, `Orientation.of`, `FillSide.of`) and the resolved knobs. No
   public surface was added beyond the two public enums.

## Residual risks

1. **1 byte of headroom in 13-ready-widgets.md.** Any further fact there must be paid for by an
   equal deletion.
2. **`setVar`-driven orientation does not re-declare the intrinsic fallback.** A theme landing
   through `applyThemeStyle` does (that is the sheet path); a direct `setVar("--bar-orient", …)`
   reorients the live geometry immediately but leaves the declared fallback size as it was, so a
   widget with no explicit size keeps the horizontal fallback box.
3. **Meniscus on a mirrored fill.** The surface line follows the fill's advancing edge, so
   `--fill-side: end` mirrors it (left column / bottom row); the spec text names only the
   start-side form.

---

## Addendum — 2026-10-03 (min-fill legibility floor)

Source change, driven by an in-game review finding: at 8–18% an extent-encoded fill collapses to
0–2px and reads as "no data" rather than "low". One knob answers it — `--min-fill` (integer,
default 0, clamp `[0,3]`, achromatic: geometry only), declared as `minFillVar` at
`InfoBarWidget.java:836` and resolved by `effectiveMinFill()` at `:1093`.

**Semantics as shipped.** The floor is applied inside `segmentBounds` *after* both the origin
hairline and the `--lead-gap` daylight, and only when the declared `fraction > 0`: a fraction of
exactly zero still paints nothing. It is clamped twice — first to the knob's own `[0, 3]`, then by
the band: `to = min(length, from + floor)`, so a floor can only grow a fill into the room the band
actually has and can never overrun the frame. Because every edge still comes from `pixelAt`, the
shared-edge (no-seam) discipline is untouched.

**New overloads** (existing signatures preserved and delegating with `minFill = 0`):
`segmentBounds(Rect, double, double, int, int, int, Orientation, FillSide)` at
`InfoBarWidget.java:590` (the 7-arg form at `:567` delegates), and
`nthSegmentBounds(Rect, List, int, int, int, int, Orientation, FillSide)` at `:680` (the 7-arg form
at `:661` delegates). `boundsOf(SegmentPart)` (`:1129`) passes `effectiveMinFill()` (`:1144`), and the
knob joined the inspection panel as `minFill` (`:1469`).

**Tests: 8 new** (InfoBarWidgetTest 44 → 52; whole suite 1927 → 1935, 0 failures):
`aMinFillOfZeroLeavesTheBaselineAlone`, `aMinFillLiftsATinyFillOffZero`,
`aMinFillRestoresWhatTheLeadGapTrimmed`, `aZeroFractionStaysEmptyUnderAMinFill`,
`aMinFillNeverOverrunsTheBandEdge`, `aMinFillFollowsTheAxisAndSide`,
`theMinFillKnobFloorsATinyReading`, `theMinFillAndLeadGapKnobsComposeOnAMountedBar`.
They cover the required matrix (default 0 unchanged incl. both delegating overloads; floor 2 at
fraction 0.004; the lead-gap-then-floor interplay; fraction exactly 0; the band-edge clamp with a
sweep; vertical + `fill-side: end`) plus the knob's own declared / oversized / negative clamps.

**Anchor sweep.** The `minFillVar` insertion moved every line below `:833`; the page's anchors were
re-derived rather than shifted — the quick-reference table and pitfalls now cite
`136,154,185,567,590,661,680,727,757,776,827,830,833,836,839,842,845,848,851,900,1038,1055,1078,1093,1101`,
each verified against the live source line by line.

**Gate state.** `python3 docs/kb/tools/kb_check.py` **PASS — 17 topic files, 0 failures, 0 warnings**;
`./gradlew test spotlessCheck pmdMain --console=plain -q` **exit 0**; page 5424 B ≤ 8192; the one
`spotlessApply` pass touched `InfoBarWidgetTest.java` only (the main file's md5 was unchanged).

**Residual risk (reported).** The floor is capped by the *band*, not by the next segment — a stack's
early segment floored from a sub-pixel extent can overlap the segment after it, which paints over it
at the same z-index. Documented as a pitfall on the page; sheets should floor single bars or trailing
segments.

---

## Addendum — 2026-10-03 (V5.2 character chrome)

Source change, driven by the round-6 "character chrome" set (plan
`style-evidence/bar-redesign/round6/INGAME-PLAN-V6.md` §Stage E; authoritative geometry
`round6/build_chrome_v5.py` `bar()`). Ten new `--*` knobs, all on the host `info-bar` node, all
`achromatic`/baseline-degrading like the axis family:

| Knob | Type | Default | Clamp |
|---|---|---|---|
| `--fill-edge` | ident `square\|chamfer\|chevron` | `square` | unknown → `square` |
| `--track-edge` | ident `square\|chamfer` | `square` | unknown → `square` |
| `--edge-cut` | integer | `0` (auto) | `[0,6]`; auto = 4px at cross-extent ≥ 12 else 3px |
| `--track-caps` | integer | `0` (off) | `[0,6]`, then reduced to the 4px/3px auto cap |
| `--cap-ink` | color | `0xCCFFFFFF` | — |
| `--corner-brackets` | ident `off\|on` | `off` | unknown → `off` |
| `--bracket-ink` | color | `0x99FFFFFF` | — |
| `--bracket-size` | integer | `6` | `[4,10]` |
| `--rivets` | ident `off\|on` | `off` | unknown → `off` |
| `--rivet-ink` | color | `0xA6FFFFFF` | — |

Declarations at `InfoBarWidget.java:1319–1346`; resolved by the package-private reads
`effectiveFillEdge`…`effectiveRivetInk` at `:1586–1632`; idents `FillEdge`/`TrackEdge`/`OnOff` at
`:1354,1372,1390`. New chrome constants live at the top of the region (`:1288–1317`).

**Public geometry helpers** (all pure/static, driven headlessly): `Quad` (`:808`) with
`Quad.of(Rect)`/`Quad.triangle(...)`; `edgeCut` (`:836`), `chevronCut` (`:847`), `trackCap` (`:860`),
`capInset` (`:870`), `capRects` (`:881`), `capInsetBounds` (`:900`), `bracketRects` (`:919`),
`rivetRects` (`:948`), `chamferLeadQuads` (`:971`), `chevronLeadQuads` (`:983`),
`chamferBothQuads` (`:996`). These are new public surface beyond the axis helpers; `Quad` is a new
public nested record (see Deviations).

**ColorTexture-only degradation.** `resolveFillEdge`/`resolveTrackEdge` (`:1409,1414`) return the
declared ident only while the part's resolved background is a `ColorTexture`, else `square`. Wiring:
`SegmentPart.renderInternal` (`:1831`) and `TrackPart.renderInternal` (`:1704`) suppress the
rectangular `super` paint and emit the shape as quads in that colour via `SceneCanvas.coloredQuad`
(triangles are degenerate quads); the plain-rect paint runs for every other texture. The
`--fill-wash`/bevel/pattern/`--fill-rule` overlays are unchanged and stay clipped to the rect.

**Band geometry.** `channelBounds()` (`:1501`) insets the track 2px on every side while
`--corner-brackets: on`; `contentBounds()` (`:1516`) then applies the frame inset and the caps'
`cap+1`-per-side inset, reducing the cap until ≥1px of band survives. The bracket arms paint on
`barBounds()` at frame z-order even under `--frame-thickness: 0`, and the rivets paint last in the
same part, over the frame; the caps paint in `TrackPart` at track z-order.

**Tests: 17 new** (InfoBarWidgetTest 52 → 69; whole suite 1935 → 1952, 0 failures, 1 skipped). New
coverage: the four knob states (declared/undeclared/unknown-ident/out-of-range) for every
new read; the ident clamps; the auto cut/chevron head/cap sizes; chamfer/chevron decomposition
including a width×height×cut sweep asserting nothing goes negative; axis + `--fill-side: end`
mirroring; `chamferBothQuads` octagon and degenerate cases; cap rects/inset/inset-bounds (caps ≥ half
width); 8-arm brackets on an 8px-tall bar; rivets inset 2px and clipped; the pure ColorTexture gate
per type; the mounted degradation through the resolved part texture; caps/ brackets insetting on a
mounted bar (including a 6px bar where the cap clamps away).

**Anchor sweep.** The chrome insertion moved every line below the geometry region; the page's anchors
were re-derived against the formatted source rather than shifted — the insertion moved every
pre-existing anchor below the geometry region (`--bar-orient` 827→1102, `syncIntrinsicSize`
1038→1468, `effectiveLadder` 1101→1558, the `FillRule` enum 900→1175, and so on). The
quick-reference table and pitfalls now cite
`136,154,185,567,590,661,680,727,757,776,1102,1105,1108,1111,1114,1117,1120,1123,1126,1175,1319,
1322,1325,1328,1331,1334,1337,1340,1343,1346,1409,1414,1468,1485,1501,1516,1535,1550,1558,1586,
1704,1765,1831`, each verified against the live source line by line.

**Gate state.** `python3 docs/kb/tools/kb_check.py` — **PASS, 17 topic files, 0 failures, 0 warnings**;
`docs/kb/16-meter-widgets.md` = **8152 B ≤ 8192** (prose compressions paid for the new rows and the
re-derived anchors; no fact dropped, `13-ready-widgets.md` untouched). `./gradlew check` — **exit 0** (spotless, cloudpmd,
NullAway, `compileSamplesJava`, and 1952 tests / 0 failures / 1 skipped).

**Test-suite flake (reported, not ours).** The first full `check` run failed one unrelated test —
`dev.vfyjxf.cloudlib.uitest.mp.HubTest.relaysToOneChildWithoutEchoingToTheSender`, a socket-relay
test that read a non-JSON line off its channel. It passes in isolation and on the rerun, and it
touches no InfoBarWidget code; recorded here as a pre-existing harness flake.

**Deviations (reported, not hidden).**

1. **`coloredQuad`, not `VertexEmitter`, for the 45° edge.** The brief pointed at
   `SceneCanvas.emitter()` → `BatchableTexture.VertexEmitter`; that interface exposes only
   axis-aligned `colored(x,y,w,h,color)` and UV `textured(...)` quads, neither of which can carry a
   45° corner. The canvas's own `coloredQuad(float×8, int×4)` (`SceneCanvas.java:847`, batchable, the
   documented freeform primitive) is used instead; a triangle is emitted as a degenerate quad whose
   fourth corner repeats the third, exactly the fallback the brief allowed.
2. **`Quad` is a new public nested record.** The shape helpers must return oriented quads; no
   existing public value type carries one, and a `float[][]` return would make the headless
   assertions unreadable. It is declared inside `InfoBarWidget` beside `Segment` and documented in
   the page.
3. **Rivets paint inside `FramePart`, not a new z-index part.** The current z-scheme is
   track 0 < fill 1 < mark 2 < frame 3; adding a fourth ornament part would have changed the
   `partNames` lists the existing tests assert. Painting the rivets last inside `FramePart` puts them
   over the ring, the marks and every fill — the required order — without a new sibling.
4. **`effectiveTrackCaps()` is the raw knob read (`[0,6]`); the auto reduction is
   `trackCap(crossExtent, requested)`.** Keeping the instance read free of the bar's measured size
   lets the unmounted knob test assert the declared/out-of-range values directly, while the geometry
   helper owns the 4px/3px auto rule the HTML applies. The brief's "N = 4 … else 3, clamped by the
   knob" is realised as `min(auto, knob)` in `trackCap`.

---

## Addendum — 2026-10-03 (second entry: tick-rail lengths and baseline)

Source change, driven by the round-6 `tickrail` HTML form
(`style-evidence/bar-redesign/round6/build_chrome_v5.py` `bar()` kind `'tickrail'`), which draws
2px minor / 3px major ticks in a 4px strip plus a 1px full-width rail at `bottom: 0` (0.45 alpha).
Three knobs added on the host `info-bar` node; all achromatic/unknown-degrading as the rest of the
family:

| Knob | Type | Default | Clamp |
|---|---|---|---|
| `--tick-length-minor` | integer | `3` | `[1, tickLadderHeight]` |
| `--tick-length-major` | integer | `5` (`tickLadderHeight`) | `[1, tickLadderHeight]` |
| `--tick-baseline-ink` | color | `0x00000000` (fully transparent = no rail) | — |

Declarations at `InfoBarWidget.java:1160,1163,1166`; resolved by `effectiveTickLengthMinor()`
(`:1626`), `effectiveTickLengthMajor()` (`:1631`), `effectiveTickBaselineInk()` (`:1641`); constants
`defaultTickLengthMinor`/`Major`/`BaselineInk` at `:189,190,193`. The three joined the inspection
panel as `tickLengthMinor` / `tickLengthMajor` (`:2157,2163`).

**Geometry.** `tickBounds` gains a 6-arg overload `tickBounds(int width, int height, double position,
boolean major, boolean below, int length)` at `:774`; the 5-arg form at `:764` now delegates with
`tickLength(major)` (`:751`, still 5/3 by default), so the shipped baseline is byte-for-byte
unchanged. A length is clamped to `[1, tickLadderHeight]` and then reduced to `tickLadderHeight -
offset` (offset 1 for the minor), so a length longer than the strip degrades to what the strip holds
and a non-positive one leaves a 1px tick. New pure helper `tickBaselineBounds(int width, int height,
boolean below)` at `:792`: the rail is one row across the full widget width at the strip's outer
boundary — `height - 1` for `below`, `0` for `above` — and collapses to an empty rect when the widget
is narrower than 1px or shorter than the strip.

**Paint site.** `renderInternal`'s ladder pass (`:2042`; the rail guard at `:2068`) resolves the lengths and passes
`isMajor ? majorLength : minorLength` into the 6-arg `tickBounds`, then — after the tick loop, as the
brief asks — fills `tickBaselineBounds(...)` with `--tick-baseline-ink` **only when its alpha byte is
non-zero** (`(baselineInk >>> 24) != 0`). The guard is alpha-based rather than an equality check
against the default constant: any transparent ink is "no rail", and the shipped default
(`0x00000000`) is exactly that, so the change is a zero behaviour change unless a sheet declares an
opaque or semi-transparent ink. Documented on the page and in the `effectiveTickBaselineInk()`
javadoc.

**Tests: 4 new** (InfoBarWidgetTest 69 → 73; whole suite 1952 → 1956, 0 failures, 1 skipped).
`aTickTakesAnExplicitLengthAndStaysInsideTheStrip` (2px minor / 3px major both orientations; length
> strip reduced; non-positive floored at 1; strip-less widget empty; the 5-arg form equals the
explicit-defaults form across a sweep), `theBaselineRailIsTheStripsOuterRow` (below/above, 1px-wide
widget, too-short/zero-width empty, and the rail row tracks the widget height), and
`theTickLengthsAndBaselineInkAreThemeDeclared` (declared / undeclared / out-of-range / transparent
ink), `theShippedLadderGeometryIsUnchangedByTheNewKnobs` (a mounted below-ladder keeps its 5px
intrinsic growth and 5/3 geometry, and the rail row is `height - 1`).

**Anchor sweep.** The three new constants (+3) shifted every anchor below `:189`, and the tick-helper
block shifted everything below the ladder region again. All page anchors were re-derived against the
formatted source, not shifted: `136,154,185,570,593,664,683,730,764,774,792,807,867,878,891,901,912,
931,950,979,1002,1014,1027,1133,1136,1139,1142,1145,1148,1151,1154,1157,1160,1163,1166,1215,1359,
1362,1365,1368,1371,1374,1377,1380,1383,1386,1449,1454,1508,1525,1541,1556,1575,1590,1598,1646,1764,
1825,1891`, each verified line by line (the segment/mark anchors moved `567,590,661,680,727` →
`570,593,664,683,730`).

**Gate state.** `python3 docs/kb/tools/kb_check.py` — **PASS, 17 topic files, 0 failures, 0 warnings**;
`docs/kb/16-meter-widgets.md` = **8190 B ≤ 8192** (the mental model, the when-to-read line and the
pitfalls were compressed; no fact dropped, no anchor lost). `./gradlew check` — **exit 0** (spotless,
cloudpmd, NullAway, `compileSamplesJava`, 1956 tests / 0 failures / 1 skipped).

**Deviations (reported, not hidden).**

1. **The rail overlaps a full-strip major tick.** With `--tick-length-major: 5` (the default) a major
   tick spans the whole `tickLadderHeight` strip, so the rail paints over that tick's last row — the
   brief's "after the ticks" ordering, and the HTML's own geometry (its strip is 4px with a 3px
   major, so the HTML never overlaps only because it reserves a row). A sheet that wants the HTML's
   clear rail declares `--tick-length-major: 3` (or the tickrail sheet's own 3/2) alongside an opaque
   `--tick-baseline-ink`.
2. **The minor's 1px `offset` is unchanged by the new knobs.** `offset` still keys off
   `major ? 0 : 1`, not off the corner-bracket/caps logic; a declared minor length shorter than 1 is
   still floored to a 1px tick rather than removed, matching the brief's `[1, …]` clamp.
3. **The rail is guarded by alpha, not by identity with the default.** Chosen so a sheet can also
   express "no rail" as `transparent` / `#00000000`; the alternative (compare to
   `defaultTickBaselineInk`) would have painted a 0-alpha fill for a declared transparent ink, which
   the canvas would drop anyway but at the cost of a draw call.

---

## Addendum — 2026-10-03 (third entry: the inside tickrail and the bracket arm)

Source change, driven by the user's approved tickrail redesign and a thinner-bracket request. The
approved render is `style-evidence/bar-redesign/round6/build_chrome_v5.py` `bar()` kind `'tickrail'`:
a recess channel whose fill and graduations live inside it, 1px ticks every 5% rising from the floor,
minor `max(2, h//4)` / major `max(3, h//2)`, and a 1px `border-bottom` that is part of the frame.

### `--tick-ladder: inside`

`TickLadder` gains `inside` (`InfoBarWidget.java:1324`) plus a package-private `outside()` predicate
(`:1337`, `this == below || this == above`). Unknown idents still degrade to `none`; a vertical bar
still ignores the ladder whatever it says (`:1728`).

- **No strip.** `barBounds()` (`:1629`) now returns the whole widget unless `ladder.outside()`, and
  `syncIntrinsicSize()` (`:1609`) grows the intrinsic height only for an outside ladder — so an
  `inside` ruler adds no height. `below`/`above` are byte-identical.
- **Wall.** `wallBounds()` (`:1685`) returns the floor row of the frame-inset channel, and
  `contentBounds()` (`:1662`) insets the band by `wallInset(...)` off the same box, so fills and marks
  stop above the wall. Both are no-ops unless the ladder is `inside` **and** `--tick-baseline-ink`'s
  alpha is non-zero, so a transparent/undeclared rail leaves every other form's band exactly as it
  was. The wall paints in `FramePart` at frame z-order, before the graduations.
- **Graduations.** `FramePart.paintInsideLadder` (`:2003`) resolves the two lengths against the band's
  height and fills `insideTickBounds(...)` per `--tick-minor` percent — over the ring, the brackets,
  the fills and the marks, which only the frame z-order reaches. `effectiveInsideTickLengthMinor` /
  `...Major(int crossExtent)` (`:1825,1834`) pass the raw declared var through, so an undeclared knob
  derives (`extent/4` / `extent/2`) while a declared one clamps to `[1, extent/2]`.
- The widget's own ladder pass (`:2242`) now guards on `!ladder.outside()`, so it paints only the two
  outside forms; the transparent-`--tick-baseline-ink` outer rail stays a `below`/`above` semantic.

### `--bracket-arm`

`--bracket-arm` (integer, default 2, clamp `[1, 2]`) at `:1481`, resolved by `effectiveBracketArm()`
(`:1816`) and consumed by the new `bracketRects(int width, int height, int size, int thickness)`
overload (`:1035`). The 3-arg form (`:1025`) delegates with the default 2, so the shipped 8-rect
geometry is unchanged; the stroke is clamped to `[1, 2]` and then to the bar, exactly as before.

### New pure geometry (all headless-testable)

`insideMinorLength(int, Integer)` (`:808`), `insideMajorLength(int, Integer)` (`:818`),
`insideTickBounds(Rect, double, int)` (`:831`), `tickWallBounds(Rect)` (`:845`),
`wallInset(int, int)` (`:858`), `floorInsetBounds(Rect, int)` (`:867`), and the
`bracketRects(..., int thickness)` overload (`:1035`).

### Tests: 10 new (InfoBarWidgetTest 73 → 83; whole suite 1956 → 1966, 0 failures, 1 skipped)

`anInsideTickRisesFromTheBandsFloorEdge`, `anInsideTickNeverOutgrowsTheBand` (a width × height ×
length sweep asserting the graduation never leaves its band), `theInsideLengthsDeriveFromTheBandUnlessDeclared`
(undeclared / declared / out-of-range / a band shorter than the derived major / a monotonicity sweep),
`theWallIsAFloorRowThatTheBandGivesUpOnePixelFor` (transparent ink, any non-zero alpha, a 1px band,
a collapsed box, `floorInsetBounds` degenerate), `theBracketArmKnobThinsTheLsTwoStrokes` (the
byte-identical 3-arg form, arm 1, out-of-range clamps both ways, a 1px-tall bar, zero-size bars),
`theBracketArmKnobResolvesInsideItsRange`. Plus mounted coverage in
`theInsideLadderReservesNoStripAndInsetsTheBandForItsWall` (no height growth; a transparent rail
leaves the band alone; an opaque one insets it 1px),
`theInsideLadderDerivesItsLengthsFromTheBandAndHonoursDeclarations`, and
`theInsideWallComposesWithAFrameAndATinyBand` (wall + 2px `--frame-thickness`, and a 1px channel
that keeps its pixel), and `aVerticalBarIgnoresTheInsideLadderToo` (a vertical bar declaring
`inside` + an opaque wall ink still reads `none`, and its band keeps the ring inset alone).
`unknownIdentsDegradeToTheBaseline` now asserts `TickLadder.of("inside")` and its case-insensitivity.

### Anchor sweep

The six new geometry helpers (+~92 lines) moved **every** anchor below `:795`; all page anchors were
re-derived against the formatted source rather than shifted, and the automated extraction now reports
no anchor landing off a member. Current set:
`139,157,188,596,667,686,733,767,777,795,808,818,831,845,858,867,882,942,953,966,976,987,1006,1025,1064,
1087,1099,1112,1218,1221,1224,1227,1230,1233,1236,1245,1248,1251,1300,1457,1460,1463,1466,1472,1478,
1481,1484,1550,1555,1609,1629,1662,1705,1720,1728,1834,1917,1979,2003,2087` (the `FillRule` enum
anchor moved `:1215` → `:1300`, and the chrome/tick knob rows moved ~+85).

### Gate state

`python3 docs/kb/tools/kb_check.py` — **PASS, 17 topic files, 0 failures, 0 warnings**;
`docs/kb/16-meter-widgets.md` = **8180 B ≤ 8192**. `./gradlew check` — **exit 0** (spotless, cloudpmd,
NullAway, `compileSamplesJava`; 1966 tests / 0 failures / 1 skipped).

### Deviations (reported, not hidden)

1. **`insideTickBounds` has no `Orientation` parameter** — a deliberate narrowing, not an oversight.
   `tickBounds` and `tickBaselineBounds` are horizontal-only for the same reason (a vertical bar
   ignores the ladder), so adding a vertical branch would have been unreachable code pretending to be
   feature. The helper is documented as horizontal-only.
2. **The wall spans the frame-inset box, not the whole channel.** With `--frame-thickness: 0` those
   are the same row; with a ring, the wall sits inside it so the two never fight over the same
   pixels. This is the only reading under which "the wall is part of the frame" and
   "`--frame-thickness: 2` composes" both hold, and it is what the mounted test pins.
3. **Degenerate `inside` band = the cap/bracket precedent, not the brief's literal 1px inset.** A
   1px channel keeps its pixel and paints no wall (`wallInset` returns 0 below 2px) rather than
   emptying the band; this matches `capInset`'s "reduce until ≥1px survives" rule already in the file.
4. **The `--tick-length-*` knobs keep their outside clamp in the instance read.** `effectiveTickLengthMinor/Major`
   still clamp to `[1, tickLadderHeight]` (the outside strip's ceiling), while the inside path uses the
   new `effectiveInsideTickLength*` reads that clamp against the measured band instead — so neither
   mode's ceiling leaks into the other.
