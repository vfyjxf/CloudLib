# Verification: 18-item-badges.md (A-source-truth, M1 / ≤8192-byte budget)

Verification target: `docs/kb/18-item-badges.md` (new this session) + the routing row in
`docs/kb/_index.md` + `_manifest.yaml` + the `dev.vfyjxf.cloudlib.api.ui.canvas` types it documents
(`SceneCanvas` badge overload, `CountLook.java`, `CountStyle.java`, `ItemCountFormat.java`) and the
callers in `dev.vfyjxf.cloudlib.ui.widget` (`SlotCellWidget`, `SlotGridWidget`, `IconRowWidget`,
`OverflowChipWidget`).

## Why a new topic rather than a row

Every owning topic file was already at the 8192-byte cap (11 = 8175, 13 = 8191 B), and the seven
topics that document adjacent surfaces (01/03/06/15/16/17) all sit within 12–43 B of it too. The
badge facts are a coherent subsystem — six looks, three tokens, a label ladder, four value types —
so they were given their own M1 topic, and 11/13 carry a one-line link. This keeps every fact
without duplicating one across files and keeps each page under budget.

## Anchor-by-anchor evidence (final sources)

| Anchor | Landing |
|---|---|
| `SceneCanvas.java:2327` | `renderItemDecorations(ItemStack, int, int, @Nullable String, @Nullable CountStyle)` |
| `SceneCanvas.java:1784,1810` | the untouched vanilla 4-arg overload and its 3-arg delegate |
| `SceneCanvas.java:2365,2378,2395,2432,2458` | `paintCountBadge` / `paintVanillaPlus` / `paintPlate` / `paintTab` / `paintBanner` |
| `SceneCanvas.java:997,1004` | `roundedRect(...)` uniform + per-corner radii — the badge's only corner primitive |
| `SceneCanvas.java:2419,2439` | the plate's and the tab's `roundedRect` call sites |
| `CountStyle.java:19,22,25,28` | record + `defaultInk` / `defaultPlate` / `defaultShadow` |
| `CountStyle.java:31,34,41,56,65` | `chipAlpha` 0.60 / `bannerAlpha` 0.92 / `of(...)` / `plateAt(float)` / `recompose(int,float)` |
| `CountLook.java:16,32,35,38,41,44,47` | enum + 18 / 18 / 16 / 1 / 7 / 23 px constants |
| `CountLook.java:50,63,68,73` | `byIdent` / `cellHeight` / `growsCell` / `iconInsetY` |
| `ItemCountFormat.java:18,21,24` | `baseGlyphHeight` 8 / `fullScale` 1.0 / `smallScale` 0.75 |
| `ItemCountFormat.java:35,62,67,76,84` | `abbreviate` / `nominalScale` / `glyphs` / `fitScale` / `glyphHeight` |
| `SlotCellWidget.java:59,62,65,68` | `--count-style` / `--count-ink` / `--count-plate` / `--count-shadow` lenses |
| `SlotCellWidget.java:99,104,195,197` | `countLook()` / `preferredHeight()` / the two `renderItemDecorations` call sites |
| `SlotGridWidget.java:92,140,153` | `strideHeight()` / `gridHeight(int,int)` / `slotY(int,int)` |
| `IconRowWidget.java:183` | `strideHeight()` |

## Test evidence

| Test class | Tests | What it pins |
|---|---|---|
| `ItemCountFormatTest` | 7 | raw/<k/<M ladder, trailing-zero drop, 999 999 → 1M crossing, no locale drift, 4-glyph scale drop, fit clamp, glyph height |
| `CountLookTest` | 4 | ident resolution (case-insensitive, unknown → null), only `d3` grows, `d3` icon inset 0 |
| `CountStyleTest` | 5 | token fallbacks, declared-wins, alpha re-composition at 60/92%, RGB kept |
| `OverflowChipWidgetTest` | 4 | `+n` label ladder, class/tag, size, `setHidden` |
| `SlotGridWidgetTest` | +2 | `d3` grows the grid stride 18 → 23; explicit-stride grid math |
| `IconRowWidgetTest` | +3 | stock fallback (`countLook()` null, 18px), look resolution, `d3` row stride 18 → 23 |

The stock-fallback proof is
`IconRowWidgetTest.anUndeclaredCountStyleLeavesTheCellOnTheVanillaPath`: with no `--count-style`,
and with an unknown ident, `SlotCellWidget.countLook()` returns null and `preferredHeight()` stays
18, so `renderInternal` takes the untouched `canvas.renderItemDecorations(stack, x, y)` path — the
byte-identical vanilla decoration.

## Gate state

`python3 docs/kb/tools/kb_check.py` → `PASS — 18 topic files, 0 failures, 0 warnings`;
`wc -c` → 18 = 4416, 11 = 8190, 13 = 8148 (all ≤ 8192).

---

## 2026-10-04 addendum — anchor shift only (v2.6 slot-bed suppression)

Appended, nothing above rewritten. `SlotCellWidget` grew a class-javadoc clause and a
`paintsVanillaBed()` helper, shifting the anchors this topic cites: `SlotCellWidget.java:99` →
`:103` (the `--count-style` read), `:104` → `:108` (`preferredHeight()`), and `:99,195` →
`:103,203` (resolution on the widget). No fact changed; `13-ready-widgets.md` owns the slot-chrome
rule, see its same-date addendum. Size unchanged at 4416 B.

---

## 2026-10-05 addendum — v2.8 scale ladder + the overflow chip deleted

Appended, nothing above rewritten.

**Scale ladder drops one step.** `ItemCountFormat.fullScale` 1.0 → **0.75**,
`smallScale` 0.75 → **0.5** (`ItemCountFormat.java:21,24`), so every badge label now draws one rung
lower: ≤3 glyphs at 0.75 (6px cap), 4+ at 0.5 (4px). `nominalScale`'s branch is unchanged, its
constants are not. D1 and the d3/d5/d6 tab/banner text consume the ladder, so the tab/banner
`bannerScale` helper became `bannerScale(String, int)` and now reads `nominalScale` instead of a
hard-coded `smallScale` (`SceneCanvas.java:2486`). d2/d4 plates pad to their rung: `CountLook`
gained `smallPlateHeight = 6` (`CountLook.java:47`), and `paintPlate` picks 7px/2px-padding on the
0.75 rung, 6px/1px on the 0.5 rung, still dropping padding before leaving the 16px inset box
(`SceneCanvas.java:2399,2403,2411,2421`). KB rows updated: the `CountLook` pixels row now lists
`smallPlateHeight` with anchors `:32,35,38,41,44,47,50`; the `ItemCountFormat` scale row reads
"0.75 up to 3 glyphs else 0.5"; the `roundedRect` pitfall re-anchored `:2419,2439` → `:2421,2441`
and a new plate-padding pitfall cites `:2399,2403,2411,2421`.

**Overflow chip removed.** `OverflowChipWidget` and `OverflowChipWidgetTest` are deleted
(ruling v2.8: nothing follows the visible slots; zero Nimbus references). The caller list on the
packages line drops it, and `13-ready-widgets.md`'s item-cells row drops `OverflowChipWidget.of(int)`
plus its `18×18 chip @60%` clause and anchors — its control count falls 27 → 26.

**Residual public surface.** `CountStyle.recompose(int, float)` and `CountStyle.chipAlpha` (0.60)
were only ever read by the deleted chip; they stay for now as public API (a separate removal
decision), so the `plateAt`/`recompose` row above is unchanged. `_review/11-canvas-misc.md`'s
historical mention of `OverflowChipWidget.of(int)` is left as written history.

**Tests.** `ItemCountFormatTest` now pins `nominalScale` 0.75/0.5 (was 1.0/0.75), the fit clamp
against the new rungs (`fitScale(40, 0.5f, 16) = 16/40`), and `glyphHeight(0.5f) = 4`.

Gate state: `python3 docs/kb/tools/kb_check.py` PASS — 18 topic files, 0 failures, 0 warnings.
