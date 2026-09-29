# Verification: 14-flex-layout.md (A-source-truth, M1 / ≤8192-byte budget)

Verification target: `docs/kb/14-flex-layout.md` (new this session, 8178 B) + its companion
`src/samples/java/dev/vfyjxf/cloudlib/samples/LayoutSamples.java` (the 4 new flex recipes) + the
`14-flex-layout.md` routing row in `docs/kb/_index.md` + the narrowed `docs/kb/03-layout.md` it moved
facts out of (delta only — see the addendum appended to `_review/03-layout.md`).
Method: every cited source file was opened and the `File.java:line` groups resolved to their landing
lines; `UIStyles.java` was read in full and each of the seven claimed factory regions was spot-checked
factory-by-factory; the invalidation chain (`useStyle`/`set` → `markStyleDirty` → `Scene.tick()` flush →
`reapplyStyles` → `tree.setStyle`+`markDirty` → `rebuildRequired` gate) was traced end to end; the
takeover semantics were checked against `LayoutHandler`/`LayoutScope`; the 03 delta was grepped for
dangling references and the removed `LayoutHandler`/`LayoutScope` facts were diffed against 14's rows;
the 4 new samples were read for semantics against the real APIs; and a shingle check was re-run by hand.

Final state: `8178 bytes` (≤8192, **14 B headroom**); `python3 docs/kb/tools/kb_check.py`
**PASS — 15 topic files, 0 failures, 0 warnings**; `./gradlew compileSamplesJava` **BUILD SUCCESSFUL**.

## Verification counts

| Item | Count | Verdict |
|---|---|---|
| `File.java:line` groups (occurrences / distinct files) | 28 / 9 | all 9 files resolve, 0 out of range, 0 fabricated, 0 pointing at a wrong member |
| `UIStyles.java` factory regions spot-checked | 7 | each named region's factories exist with the claimed semantics at those anchors |
| API quick-reference rows | 13 | signature + contract traced to source, 0 fabricated |
| pitfall bullets | 6 | every one traces to implementation |
| sample markers / methods | 5 / 5 | all resolve; 4 new recipes + the relocated `overrideWidgetLayout` |
| minimal-example skeleton APIs | 10 distinct | all real (`UIStyle.of`,`flexRow`,`sizeFull`,`gap`,`flexNone`,`widthOf`,`flex`,`addWidget`,`onLayout`,`LayoutHandler.offset`) |
| cross-file 8-gram overlap (13 neighbours) | max 0.0011 | the single shared shingle with 13 is the template's section-header line; 0 shared with 01/04 |
| CJK characters | 0 | English-only, verified |
| fabricated types / calls / anchors | 0 | — |

## Anchor-by-anchor evidence (actual landing content)

| Row anchor | Landing | Verdict |
|---|---|---|
| `UIStyles.java:119-359` (box insets) | `padding(LengthPercentage)` at :119 … `marginVertical(LengthPercentageAuto)` closing at :359; `paddingPercent`/`marginAuto*`/`marginPercent` all inside | exact |
| `UIStyles.java:365-485` (borders) | `border(LengthPercentage)` :365 … `borderThickness(float)` :483-485; `borderColor` :478 | exact |
| `UIStyles.java:571-691` (sizing) | `sizeOf(TaffyDimension,TaffyDimension)` :571 … `aspectRatio(float)` :691; `sizeFull` percent(1.0) :611-613, `sizeFitContent`/`sizeStretch` :619-625 | exact |
| `UIStyles.java:699-926` (container) | `flexRow` :699 … `columnGap(LengthPercentage)` close :926; `justify*` :840-866, `alignItems*`/`alignContent*` :768-838, `gap` :896-926 | exact |
| `UIStyles.java:719-808` (child) | `flexGrow` :719 … `alignSelf(AlignItems)` :808; `flex(g)` = grow g + shrink 1f :756-758, `flexNone()` = 0f + 0f :760-762 | exact (both claims verbatim in source) |
| `UIStyles.java:932-1090` (positioning) | `positionRelative` :932 … `insetZero` close :1090; `insetEdge(Edge,…)` :1055-1066 | exact |
| `UIStyles.java:1096-1298` (box & grid) | `display(TaffyDisplay)` :1096 … grid inner `// endregion` :1298; `displayGrid` :1116, `boxSizing*` :1128-1138 | exact |
| `UIStyle.java:75,144` | `public static UIStyle of(StyleEntry...)` / `public UIStyle merge(UIStyle)` | exact |
| `Widget.java:1033-1081,1225` | `useStyle(UIStyle)` :1033 (dirty :1041) / `useStyle(StyleEntry...)` :1046 (:1069) / `set` :1077 (:1081) / `markStyleDirty()` :1225 | exact |
| `Widget.java:380-383` | `this.nodeId = scene.tree.newLeaf(style.layoutStyle())` :380; `insertChildAtIndex(parent.nodeId(), parent.children.indexOf(this), nodeId)` :382 | exact |
| `Widget.java:1381-1394` | `onLayout(@Nullable LayoutHandler)` javadoc + body | exact |
| `Widget.java:1418-1428` | handler block: `scope.isResolved()` :1421, else taffy fallback comment :1425-1427 | exact |
| `Widget.java:1372-1443` | `layout()` :1372, `applyLayout()` :1409 (`taffyTree.needsVisit(nodeId)` gate :1411), `needsLayout()` :1442-1444 | exact |
| `Widget.java:297-300,333-335,1443` | `scene()` IAE "Widget is not mounted!" :298, `nodeId()` NPE check :334, `needsLayout` body :1443 | exact |
| `LayoutHandler.java:40-107` | `layout` :40, `then` :52, `offset` :70, `fixed` :83, `fixedPos` :94, `fixedSize` :105 | exact |
| `LayoutScope.java:68-216` | `create` :68, `taffyLayout` :79, `useTaffy` :93 (ISE :94-96), `isResolved` :129, `setPosition` :145, `setSize` :160, `setBounds` :177, `offset` :196, `pos` :209, `size` :216 | exact (see fix 1) |
| `CompositeWidget.java:46-50` | `applyLayout()` override + `for (T child : children) child.applyLayout()` recursion | exact |
| `IconRowWidget.java:158-161,177` | javadoc "The cells are absolute … never consulted (a measured node is a leaf) … row declares the size" :158-161; `defaultStyle(UIStyle.of(UIStyles.sizeOf(rowWidth(needed), cell)))` :177 | exact |
| `WidgetGroup.java:6` | `public <W extends T> W addWidget(W widget)` | exact |
| `Scene.java:189-205,487-518,541-652,881` | `postLayout` :189/:200, `markStyleDirty` :487, `flushStyleDirty` :496, `tick` flush :518, `layoutTree` :541, `setLayoutArea` :556-567 (root `markDirty` :564), `setDebugInsets` :573, `layout` ISE :635-638, `stabilize` :881 | exact |
| `Scene.java:849-855` | the relayout gate `if (tree.needsVisit(root.nodeId()) || tree.isDirty(root.nodeId())) { layout(); root.applyLayout(); }` | exact |

## Non-anchor claims re-checked

- **Seven `UIStyles` regions** — each read in source. Insets :117-361, borders :363-487, sizing :569-695,
  flex/alignment/gap :697-928, position/inset :930-1092, box :1094-1172, grid :1174-1300. `flex(g)` is
  `flexGrow(g)+flexShrink(1f)` (`:756-758`); `flexNone()` is `0f/0f` (`:760-762`); `*Percent` divide by
  100 (`lpPct`/`lpaPct` :68-78); `marginAuto*` write `LengthPercentageAuto.AUTO` on the axis edges
  (`:291-303`); `sizeFull` is `percent(1.0f)` (`:611-613`); `borderColor`/`borderThickness` are
  `Styles.borderColor`/`Styles.borderThickness` (`:478-485`), distinct from the width keys.
- **Invalidation chain** — `Widget.useStyle`/`set` call `scene().tree.markDirty(nodeId())` only when
  mounted (`:1041,1069,1081`); `Widget.markStyleDirty()` forwards to `Scene.markStyleDirty(this)` which
  queues into `styleDirty` (`:1225-1229` / `Scene.java:487-489`); `Scene.tick()` runs
  `flushStyleDirty()` (`:518`); the flush resolves the theme and calls `applyThemeStyle` →
  `reapplyStyles`, which does `tree.setStyle(nodeId(), style.layoutStyle())` then `tree.markDirty`
  (`Widget.java:1280-1281`); the actual relayout happens in `rebuildRequired` only when
  `needsVisit(root) || isDirty(root)` (`Scene.java:849-855`) — so "a write alone does not relayout" is
  exactly the comment's point. `setLayoutArea` marks the root dirty only inside the
  `!next.equals(exclusionInsets)` branch (`:560-566`). `postLayout` tasks are drained once and swapped
  out (`runPostLayout` :379-384), matching "fires once after the next pass".
- **Takeover semantics** — `useTaffy()` overwrites `x/y/width/height` wholesale (`LayoutScope.java:97-101`);
  `fixed` calls `setBounds` (taffy ignored), while `fixedPos`/`fixedSize`/`offset` call `useTaffy()` first
  (`LayoutHandler.java:70-107`); `useTaffy()` with a null layout throws ISE "No taffy layout available"
  (`LayoutScope.java:94-96`); the unresolved branch falls back to the raw taffy rect (`Widget.java:1424-1427`);
  `layout()`/`needsLayout()` throw before mount via the null-`layout` IAE / `scene()` IAE / `nodeId()` NPE.
- **Mount creates the node** — `Widget.mount` does `newLeaf(style.layoutStyle())` then inserts at the
  parent's child index (`:380-383`), so a child is laid out only once mounted.
- **Absolute vs measured** — the `IconRowWidget` cells are absolute (via `SlotCellWidget`→`WidgetPart`),
  so the row declares its own size (`:177`) and the parent-size claim holds; the "measured node is a
  leaf" parenthetical is the source's own wording (`:158-159`) and matches the fork's leaf path for
  childless nodes (`/tmp/taffysrc … LayoutComputer.java:233`, "if both dimensions are known, return early").
- **03 delta** — grepped `03-layout.md`: the only remaining references to the removed material are the
  two prose links to `[14](14-flex-layout.md)` (`:3`, `:67`). No `LayoutHandler`/`LayoutScope`/`useTaffy`/
  `Widget`/`useStyle` usage survives. Every removed fact has a home in 14: 4 `LayoutHandler` factories +
  `then` → row 33; `LayoutScope` surface + `set*` resolving + `create` unresolved → row 34; the
  "later `useTaffy()` resets earlier writes" trap → pitfall 3; the ISE → pitfalls 3/4; the
  unresolved→taffy fallback → pitfall 4 and the mental model. 03's When-to-read, mental model, 19
  quick-reference rows, example and pitfalls are now pure inworld; the `overrideWidgetLayout` sample
  marker now lives in 14 (`:52`) and is gone from 03.
- **Samples (4/4 new recipes semantically sound)** — `taffyBaseWithGridSnap` calls `useTaffy()` then
  `setPosition(round(x/grid)*grid, round(y/grid)*grid)`, preserving the taffy size while snapping the
  position — the documented "call useTaffy first" order; `sidebarAndContentSplit` pins the sidebar with
  `flexNone()+widthOf(120f)` and grows the content with `flex(1f)` inside a `flexRow+sizeFull+gap`;
  `centeredStack` uses `flexColumn` so `justifyCenter` is the main (vertical) axis and `alignItemsCenter`
  the cross axis, matching its comment; `badgeOverMeasuredChild` makes the badge `positionAbsolute` with
  `insetTop/insetRight(-4f)` and a fixed `sizeOf(10f,10f)`, so it leaves the flow and the frame is sized
  by the in-flow avatar. All compile and use only real APIs.
- **No restatement** — 8-gram overlap is 0 with 01/04 and 1 template-header shingle with 13; the file
  defers style application to [04] (`:38`), container construction/`::part` to [13] (`:32`), and the
  widget tree/mount/focus to [01] (`:65`) instead of restating them.
- **Routing row** — `_index.md:21` trigger ("flex/taffy style properties (UIStyles), containers, absolute
  vs measured, LayoutHandler takeover, layout invalidation") matches the file's `> When-to-read:` line in
  substance.

## Fixes applied (in `docs/kb/14-flex-layout.md`; byte-neutral, 8178 B unchanged)

1. **Anchor shortfall (wrong end digit).** Row 34's signature names `pos` and `size`, but its primary
   anchor `LayoutScope.java:68-200` stops at the close of `offset()` — `pos()` and `size()` live at
   `:209`/`:216`, past the range. Widened to `LayoutScope.java:68-216` so the cited span covers every
   member the row lists. Digit-only change, no budget impact. `kb_check.py` re-run: **PASS 0/0**.

## Residual risks / limitations (report-only, not fixed)

1. **14 B headroom.** Any further fact must be paid for by an equal deletion.
2. **Row 24 re-lists 04's compose/write signatures** (`UIStyle.of`/`merge`, `useStyle`/`set`) and
   repeats the "same key later wins" fact owned by [04]. It is kept because the row's contract adds the
   layout-specific append-only/dirty semantics, and the mechanical 8-gram overlap with 04 is 0 — but it
   is the one place where the mono-table "one fact, one file" rule is stretched; a future trim could
   reduce it to a cross-link.
3. **`border*` glob.** Row 26's contract says "`border*` writes taffy box widths", while the row's first
   group also textually matches `borderColor`/`borderThickness` (the paint-only pair, separated by "vs").
   A careful reader is not misled, but the glob is loose.
4. **"A measured node is a leaf"** (pitfall 2) is the source javadoc's own rationale
   (`IconRowWidget.java:159`). The taffy fork actually dispatches to the leaf path on `childCount == 0`
   (`LayoutComputer.java:233`), and `IconRowWidget` has children, so the parenthetical is the library
   author's justification rather than a fork invariant; the file correctly mirrors source.
5. **Pitfalls 1 and 2 draw on the same `IconRowWidget` javadoc lines** (absolute cells → self-declared
   size). Distinct claims, shared evidence; not incorrect.
6. **`LayoutHandler.java:94-96`** (the `fixedPos` factory) is a *user* of `useTaffy()` used to anchor the
   "later `useTaffy()` overwrites earlier writes" pitfall; the overwrite itself is at
   `LayoutScope.java:93-103`, which the same pitfall also cites.
7. **Row 32's "an absolute child … is never measured"** is shorthand for "not measured into the parent's
   content size"; the anchored javadoc speaks of the *row's* own measure function. Not misleading in
   context.

## Verdict

**Accepted — no false claim, no fabricated anchor; 1 minor anchor shortfall fixed (byte-neutral).**
All 28 anchor groups across 9 files resolve to the member named (0 out of range, 0 drift needed); the 13
quick-reference rows and 6 pitfall bullets trace to implementation; the seven `UIStyles` regions were
spot-checked factory-by-factory; the four new `LayoutSamples` recipes are semantically sound as well as
compiling; the 03 delta leaves no dangling reference and no homeless fact; the file restates no
[01]/[04]/[13] fact (0 shared 8-grams); and the three gates are green (`8178 B ≤ 8192`, `kb_check.py`
0 failures / 0 warnings, `compileSamplesJava` BUILD SUCCESSFUL).

---

## Addendum — 2026-09-29 — post-rewrite re-validation (V5)

The live file was rewritten from scratch by a different writer working only from a fact sheet. This
addendum re-validates the **new** prose against the ancestor text
(`/tmp/kb-rewrite/original/14-flex-layout.md`), the fact contract (`/tmp/kb-rewrite/facts-14.md`) and
`src/main/java/**`. Everything above is history and describes the pre-rewrite file; it is untouched.

**Mechanical parity (old 8178 B → new 8163 B).** All 5 `<!-- sample:LayoutSamples#… -->` markers are
present byte-identical exactly once. All 5 See-also targets survive (`04/01/13/03/10`). All **37**
`File.java:line` anchor atoms of the old file are present in the new one — 0 dropped, 0 re-pointed.

**Fact contract (`## facts` + `## extra`).** Every bullet is represented. The rewrite even promotes three
`## facts` bullets the old file did not carry as pitfalls (`borderColor`/`borderThickness` paint-only,
`justifyItems`/`justifySelf`/`textAlign` are not flex alignment, `setLayoutArea` dirtiness) — a superset,
no loss. The `## extra` non-atomic caveat (row grouping not preserved) is honoured. Spot-checks against
source confirmed the load-bearing claims: `useTaffy()` overwrites earlier writes and ISEs without a taffy
layout (`LayoutHandler.java:94-96`, `LayoutScope.java:93-96`); an unresolved scope falls back to the taffy
result (`Widget.java:1421-1428`); absolute cells are never measured, so the row declares its own size
(`IconRowWidget.java:158-161,177`); a write alone does not relayout, only `needsVisit`/`isDirty` on the
root does (`Scene.java:849-855`).

**Style recomposition.** 8-word-shingle overlap old↔new: **13.1 %** min-normalised (6.8 % Jaccard);
prose-only (fences, tables, headings, markers removed): **4.7 %** — the lowest of the four files.
One near-copy was found and fixed (below); the longest remaining shared prose run is 10 tokens
("the scene re-runs only when … holds on the root"), a technical clause.

**Anchors spot-checked against source (all land exactly).** `UIStyle.java:75,144`;
`UIStyles.java:119-359, 365-485, 491-565, 571-691, 699-926, 719-808, 932-1090, 1096-1298, 1305`
(each region boundary opened: `padding` @119, `border` @365, `background` @491, `sizeOf` @571,
`aspectRatio` @691, `flexRow` @699, `flexGrow` @719, `alignSelf` @808, `positionRelative` @932,
`display` @1096, `var` @1305); `LayoutHandler.java:40-107, 94-96`; `LayoutScope.java:68-216, 93-103, 94-96`;
`Widget.java:380-383, 1033-1081, 1225, 1372-1443, 1381-1394, 1418-1428`; `WidgetGroup.java:6`;
`Scene.java:189-205, 487-518, 541-652, 849-855, 881`; `CompositeWidget.java:46-50`;
`IconRowWidget.java:158-161,177`.

**Fixes applied (1).**
1. Mental-model opener was a light edit of the old sentence ("Screen-space layout is taffy (flexbox) over
   the mounted widget tree, one taffy node per mounted widget" — 11 tokens shared). Recomposed to
   "Everything on screen is laid out by taffy, the flexbox engine, running over the mounted widget tree
   and giving each mounted widget exactly one taffy node." All four facts (taffy/flexbox, over the mounted
   tree, one node per mounted widget, container-vs-child split) preserved.

**Structural note (reported, not fixed).** 4 of the 9 pitfall bullets (`useTaffy()` overwrite+ISE,
`borderColor`/`borderThickness`, `justifyItems`/`justifySelf`/`textAlign`, `setLayoutArea`) carry no
adjacent `File.java:line` anchor, though the underlying anchor groups are present elsewhere in the file
(API table rows). The rewrite set shows this pattern widely (03: 11/11, 08: 17/19), so it is flagged to
the coordinator rather than patched file-locally; 29 B of headroom would not cover four anchors anyway.

**Verdict: rewrite-faithful.** Parity complete, fact contract fully covered, style genuinely recomposed,
1 near-copy recomposed. Gate state: `kb_check.py` PASS — 15 topic files, 0 failures, 0 warnings;
`wc -c` 8163 ≤ 8192.
