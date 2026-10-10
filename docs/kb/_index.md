# CloudLib API Knowledge Base

A dense English reference written for AI coding agents to read before touching CloudLib; its primary reader is a deepseek subagent. The governing version line is Format v3 — **M1 mono-table**, the format that won a four-arm controlled experiment. Every topic file keeps the same section order, so a reader hunting one answer can jump straight to the heading that holds it and ignore the rest. Start from the routing table below, open exactly one file, and follow links rather than duplicating facts.

## Routing table

Find the row whose trigger matches what you are about to do; the second column is the only file you need.

| Task trigger | Read |
| --- | --- |
| Custom widgets: composing children, mount/unmount lifecycle, listeners, focus, dragging | [01-widget-tree.md](01-widget-tree.md) |
| Screens (BasicScreen), menus and sync UI (sync/menu) | [02-screens-menus.md](02-screens-menus.md) |
| Placing, coordinating and grouping Inworld panels; keeping the panel set stable | [03-layout.md](03-layout.md) |
| Authoring widget layout: flex/taffy-style properties (UIStyles), containers, absolute vs measured sizing, LayoutHandler takeover, layout invalidation | [14-flex-layout.md](14-flex-layout.md) |
| Styles (Styles/useStyle/StyleKey), themes and CSS, custom `--*` properties, effects | [04-styles-themes.md](04-styles-themes.md) |
| Text (RichText), translation keys (LangEntry/CloudLang), i18n discipline | [05-text-lang.md](05-text-lang.md) |
| Inworld rendering, space transforms, animation, trace leaders | [06-inworld-render.md](06-inworld-render.md) |
| Network: payloads, codecs, registration | [07-network-payloads.md](07-network-payloads.md) |
| Data sync (expose/handle/snapshot/serialize), event system, performer | [08-data-sync-events.md](08-data-sync-events.md) |
| Plugins (@PluginMarker), register windows, lifecycle, @Mod entries, block and item registration | [09-plugins-registers.md](09-plugins-registers.md) |
| Units system, math types | [10-units-math.md](10-units-math.md) |
| Canvas, textures, borders, tooltips, overlays, scroll, util helpers | [11-canvas-misc.md](11-canvas-misc.md) |
| Translation-key pipeline: lang yaml to generated constants (CloudLang/NimbusLang), the cloudLang Gradle plugin, datagen lang, locale json packing | [12-lang-keygen.md](12-lang-keygen.md) |
| Ready-made widgets (button, label, panel, slider, text field, toggle, progress, info bar, icon row, ...) with their factories, setters and events | [13-ready-widgets.md](13-ready-widgets.md) |
| Countable cell rows (pips/LED ladder), arc ring gauges and rolling history sparklines | [17-readout-widgets.md](17-readout-widgets.md) |
| The item count badge a slot cell draws: the `SceneCanvas` badge overload, the count label ladder, and the `CountLook`/`CountStyle` values behind `--count-style` | [18-item-badges.md](18-item-badges.md) |
| Bar axes, lead gap and tick ladder: turning an info bar vertical or mirrored, and the pure ladder geometry helpers | [16-meter-widgets.md](16-meter-widgets.md) |
| Widget lifecycle discipline (mount/destroy/listener/cleanup) and debugging widget state: DevTools, tree inspector, inspection properties, symptom diagnosis | [15-lifecycle-debug.md](15-lifecycle-debug.md) |

## Per-file template (M1, fixed section order)

Each topic carries one H1 title and then seven parts in a fixed sequence. The sequence never varies to suit a topic.

| Part | What it holds |
| --- | --- |
| `> When-to-read:` | One line, matching this topic's routing row; the reader's entry ticket. |
| `## Mental model` | At most five sentences: the shape of the subsystem before any API. |
| `## Packages & imports` | FQN groups, ready to paste into imports. |
| `## API quick reference` | A table with the columns Signature, Purpose, Contract. |
| `## Minimal example` | One real skeleton of at most 12 lines, plus the `<!-- sample:X#m -->` markers. |
| `## Contracts & pitfalls` | The never/must rules, each anchored to a source line. |
| `## See also` | Deep-dive documents and neighboring topics. |

## Rules the set lives by

- A fact belongs to exactly one file. When a second file needs it, link across; never restate — duplication is measured mechanically.
- Tables beat prose; a reader should be able to scan a page, not parse it.
- Every signature is copied from source verbatim, parameter types, generics and `@Nullable` included.
- Every claim carries a `File.java:line` anchor pointing at the code that justifies it.
- One file per topic, and no file above 8192 bytes.
- Runnable sample sources live in `src/samples/java` and are expected to compile.
- Samples are cited with `<!-- sample:X#m -->` markers, each paired with one inline skeleton of at most 12 lines.
- Reuse-first governs code as it does this set: a shared component has exactly one doc home, and a
  variant is an option row in that entry, never a parallel file — the code-side ladder lives in the
  workspace `AGENTS.md` (reuse-first rule).

## Gates

Two commands decide whether the knowledge base is sound, and the rules behind them are mechanically enforced rather than trusted to review. Run both before declaring the set consistent.

`python3 docs/kb/tools/kb_check.py` enforces five rules:

- Index completeness — every topic file is reachable from this page, and no link points at a file that is gone.
- Manifest coverage — each api package has a `_manifest.yaml` entry, and every file that entry names exists.
- Density budget — no topic file exceeds 8192 bytes.
- Duplication — no pair of files shares more than 15% of its 8-word shingles.
- Name and marker validity — every `dev.vfyjxf.cloudlib.*` name used in the KB resolves to a real type, and every `<!-- sample:X#m -->` marker resolves to a class and method under the samples tree.

`./gradlew compileSamplesJava` is wired into the Gradle `check` task, so the samples cannot silently drift out of compilation.

Alongside the automated checks, each topic file gets a hand validation report at `_review/<file>.md`, and its facts anchor to source lines.

## History

The set has three generations behind it, each one answering a measurement, and the current format came out of a controlled experiment whose record is `_review/format-benchmark.md`.

- v1 — sectioned Chinese files with no signatures. In a closed-book benchmark, an agent working from them compiled 0 of 10 tasks.
- v2 — signatures, FQNs and an inline skeleton added; still Chinese.
- v3 — four English arms built from one identical fact set: mono-table, cheatsheet, cookbook, and split+index. Cookbook-style failed hard, 0/6 clean compiles against 5/6 for mono-table. Mono-table tied cheatsheet and split on scores while holding the fullest fact set in one file, so it won. All topics were then rebuilt in English M1 and cross-validated against source.

## Artifacts and further reading

- `_review/format-benchmark.md` — the four-arm experiment record and the v3 data behind the chosen format.
- `_manifest.yaml` — the package-to-file map the coverage gate reads.
- `docs/kb/tools/kb_check.py` — the checker implementing the five rules above.
- `src/samples/java` — the compile-verified sample sources that markers point into.
