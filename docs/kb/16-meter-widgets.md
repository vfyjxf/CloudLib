# Bar axes, lead gap and tick ladder

> When-to-read: you extend the info bar beyond fill colour — turning it vertical, mirroring the fill side, trimming the lead gap, flooring a low reading, hanging the tick ladder — or need its pure geometry helpers.

## Mental model

`pixelAt` turns a fraction into px; neighbours share their edge. Theme idents extend it: `--bar-orient` turns the channel (vertical fills bottom to top, marks sideways), `--fill-side` mirrors the stack, `--lead-gap` trims the advancing edge, `--min-fill` floors it so a low reading stays readable, and `--tick-*` hangs a ruler outside the bar or graduates the channel itself. An unknown ident falls back to the baseline (horizontal, start, no ladder, no floor), so a wrong sheet degrades to a plain bar. The code stays achromatic; the rest is the sheet's colour. Chrome rows below add shape, not hue.

## Packages & imports

- `dev.vfyjxf.cloudlib.ui.widget` — the bar and its `Orientation.horizontal` / `FillSide.start` vocabulary.
- `dev.vfyjxf.cloudlib.api.math.Rect` — the rect the helpers return.
- `dev.vfyjxf.cloudlib.api.ui.style.StyleVar` / `UIStyle` / `UIStyles` — if you read or write the knobs.

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `Orientation.horizontal` / `.vertical`, `FillSide.start` / `.end` | the axis idents | unknown → `horizontal` / `start` (`InfoBarWidget.java:139,157`) |
| `segmentBounds(Rect content, double start, double fraction, int gapAtStart, int gapAtEnd[, int minFill], Orientation, FillSide)` | one stack segment, axis and side | through `pixelAt`; `gapAtEnd` keeps a non-empty fill ≥1px, `minFill` floors it after (`InfoBarWidget.java:596`) |
| `nthSegmentBounds(Rect, List<Double>, int index, int gap, int leadGap[, int minFill], Orientation, FillSide)` | the stacked form | running offsets; `gap` skips the first segment (`InfoBarWidget.java:667,686`) |
| `markBounds(Rect, double position, int thickness, Orientation, FillSide)` | a threshold slot | a vertical band turns the mark sideways (`InfoBarWidget.java:733`) |
| `tickBounds(int width, int height, double position, boolean major, boolean below[, int length])` / `tickBaselineBounds(int width, int height, boolean below)` | an outside tick / its rail | the far `tickLadderHeight` px; major flush, minor inset 1px; a length reduces to the strip; the rail is the strip's outer row (`InfoBarWidget.java:767,777,795`) |
| `insideTickBounds(Rect band, double position, int length)` | an `inside` graduation | a 1px column off the band's floor, reduced to the band (`InfoBarWidget.java:831`) |
| `insideMinorLength` / `insideMajorLength(int crossExtent, Integer declared)` | its derived lengths | undeclared `extent/4` and `extent/2`, declared clamped to `[1, extent/2]` (`InfoBarWidget.java:808,818`) |
| `tickWallBounds(Rect)` / `wallInset(int, int)` / `floorInsetBounds(Rect, int)` | the `inside` wall | the box's floor row; 1px while the ink alpha is non-zero and the box ≥2px; the band loses it from below (`InfoBarWidget.java:845,858,867`) |
| `meniscusLines(int width, int height, Orientation, FillSide)` | the meniscus hairlines | surface line first, shadow behind; a 1px fill keeps one line (`InfoBarWidget.java:882`) |
| `tickLadderHeight` | the outside ladder's strip | `5`; grows the intrinsic height (`InfoBarWidget.java:188`) |
| `--bar-orient` / `--fill-side` / `--lead-gap` | axis, mirror, daylight | ident / ident / integer `[0,4]` (`InfoBarWidget.java:1218,1221,1224`) |
| `--min-fill` | the legibility floor | integer `[0,3]`; after the gaps, only for a non-zero fraction, never past the band (`InfoBarWidget.java:1227,596`) |
| `--tick-ladder` / `--tick-minor` / `--tick-major` | the ruler | ident `none\|below\|above\|inside` / percents `[0,100]` (`InfoBarWidget.java:1230,1233,1236`) |
| `--tick-ink` / `--tick-major-ink` / `--tick-length-minor` / `--tick-length-major` / `--tick-baseline-ink` | ruler inks/lengths/wall | colors white 16%/38%; lengths `[1, tickLadderHeight]` outside (`3`/`5`), `[1, extent/2]` inside; a transparent ink is no wall/rail (`InfoBarWidget.java:1245,1248,1251`) |
| `--fill-edge` / `--track-edge` | shaped edge / trough ends | idents `square\|chamfer\|chevron` / `square\|chamfer`; unknown → square; paints only while the resolved background is a `ColorTexture` (`InfoBarWidget.java:1457,1460`) |
| `--edge-cut` / `edgeCut` / `chevronCut` | the shared 45° cut | integer `[0,6]`, `0` = auto 4px at cross-extent ≥ 12 else 3px; chevron head `min(cross, max(3, 35% of extent))` (`InfoBarWidget.java:1463,942,953`) |
| `--track-caps` / `--cap-ink` / `trackCap` | the cartridge caps | integer `[0,6]`, 0 = off; reduced to the 4px/3px auto cap by the cross-extent; white 80% (`InfoBarWidget.java:1466,966`) |
| `chamferLeadQuads(int,int,int,Orientation,FillSide)` / `chevronLeadQuads(int,int,Orientation,FillSide)` / `chamferBothQuads(int,int,int,Orientation)` | the edge shapes | shaft + 45° tip (`InfoBarWidget.Quad`), or the `chamfer_both` octagon (2 rects + 4 triangles); cut ≤ half the extent (`InfoBarWidget.java:1087,1099,1112`) |
| `capRects` / `capInset` / `capInsetBounds` | the caps' geometry | 2 rects at the axis ends; reduced so ≥1px of band + daylight survives; band loses `cap+1` a side (`InfoBarWidget.java:987,976,1006`) |
| `--corner-brackets` / `--bracket-size` / `--bracket-arm` / `--bracket-ink` | four corner L pieces | ident `off\|on` / `[4,10]` / `[1,2]` / white 60%; `bracketRects(int,int,int[,int thickness])` gives 8 rects, 2px strokes by default; the channel insets 2px (`InfoBarWidget.java:1472,1478,1481,1025`) |
| `--rivets` / `--rivet-ink` / `rivetRects(Rect)` | four 2×2 rivets | ident `off\|on` / white 65%; inset 2px, over the frame (`InfoBarWidget.java:1484,1064`) |
| `resolveFillEdge` / `resolveTrackEdge` | the ColorTexture-only gate | the declared ident while the background is a `ColorTexture`, else square (`InfoBarWidget.java:1550,1555`) |
| `effectiveOrientation()` … `effectiveInsideTickLengthMajor(int)` | the resolved knobs | package-private reads for the tests (`InfoBarWidget.java:1705,1834`) |

## Minimal example

```java
InfoBarWidget bar = InfoBarWidget.of(() -> level[0]);
bar.useStyle(UIStyles.sizeOf(20, 56));
bar.setVar("--bar-orient", "vertical");
bar.setVar("--fill-rule", "meniscus");
```

## Contracts & pitfalls

- A vertical bar stacks bottom to top on `start`, top to bottom on `end`; its fallback is a width, so declare a length (`InfoBarWidget.java:1609`).
- The ladder is horizontal only: `effectiveLadder()` is `none` on a vertical bar — `inside` included — and an outside one grows the intrinsic height by `tickLadderHeight` (`InfoBarWidget.java:1728,1629`).
- `below`/`above` hang a strip; `inside` reserves none, insets the band 1px for its wall and paints its ticks over the fills from the frame part (`InfoBarWidget.java:1629,1662,2003`).
- The lead gap trims the advancing edge only; a fill it would empty keeps 1px (`InfoBarWidget.java:596`).
- `--min-fill` runs after the gaps, only for `fraction > 0`; its floor is capped by the band, not the next segment — a floored segment can overlap it (`InfoBarWidget.java:596,1720`).
- `--fill-rule` takes `meniscus` beside `under|through|none`; an unknown ident is no hairline (`InfoBarWidget.java:1300`).
- Ladder ticks, the wall/rail and the meniscus are painted, so drive `tickBounds`/`tickBaselineBounds`/`insideTickBounds`/`meniscusLines` headlessly (`InfoBarWidget.java:767,795,831,882`).
- A shaped `--fill-edge`/`--track-edge` **suppresses the part's background**, painting its quads in that colour; only a plain `ColorTexture` qualifies — a nine-slice, sdf or image falls back to square (`InfoBarWidget.java:1550,2087,1917`).
- `--track-caps` insets the band `cap+1` each side; `--corner-brackets: on` insets the channel 2px, painting at frame z-order even under `--frame-thickness: 0`; rivets paint last (`InfoBarWidget.java:1662,1979`).

## See also

- [13-ready-widgets.md](13-ready-widgets.md) the bar's parts and sheet knobs · [11-canvas-misc.md](11-canvas-misc.md) textures and `::part` painting · [04-styles-themes.md](04-styles-themes.md) `--*` properties
