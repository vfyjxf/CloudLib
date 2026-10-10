# Verification: _index.md (A-source-truth, M1 / ≤8192-byte budget)

No earlier verification report exists for `docs/kb/_index.md`; this file begins with the post-rewrite
re-validation. (The four-arm format record it points at lives in `_review/format-benchmark.md`.)

---

## Addendum — 2026-09-29 — post-rewrite re-validation (V5)

`docs/kb/_index.md` was rewritten from scratch by a different writer working only from a fact sheet
(no sight of the old prose). This addendum validates the **new** page against the ancestor text
(`/tmp/kb-rewrite/original/_index.md`), the contract (`/tmp/kb-rewrite/facts-index.md`) and the 15 live
topic files.

**Mechanical parity (old 4284 B → new 6486 B).** No `File.java:line` anchors in either version.
The only marker-like tokens are the two-to-three prose mentions of the `<!-- sample:X#m -->` syntax
(`:37`, `:49`, `:61`) — template/rules placeholders, not sample ids; `_index.md` is not a topic file, so
`kb_check.py`'s sample rule does not apply to it. All four documented artifact targets survive
(`_review/format-benchmark.md`, `_manifest.yaml`, `docs/kb/tools/kb_check.py`, `src/samples/java`).

**Coverage of `facts-index.md`.** Every `## facts` and `## extra` bullet is represented:
- Title, audience, primary reader (deepseek subagent), and the identifier "Format v3 — **M1 mono-table**".
- All 7 intro rules (one file per fact / tables over prose / verbatim signatures with types, generics and
  `@Nullable` / every claim anchored / ≤8192 B / `src/samples/java` is compile-verified / markers + one
  ≤12-line inline skeleton).
- All 15 routing rows, in the same order (note `14-flex-layout.md` deliberately sits directly after
  `03-layout.md`), with columns "Task trigger" | "Read".
- The template: one H1 title then seven fixed parts in order — `> When-to-read:`, `## Mental model`
  (≤5 sentences), `## Packages & imports`, `## API quick reference` (Signature | Purpose | Contract),
  `## Minimal example` (≤12 lines + markers), `## Contracts & pitfalls`, `## See also`.
- Gates: both commands verbatim — `python3 docs/kb/tools/kb_check.py` (`:55`) and
  `./gradlew compileSamplesJava` (`:63`) — and the five rules the checker enforces.
- History: **0 of 10** closed-book tasks compiled under v1 (`:71`); **0/6 vs 5/6** clean compiles,
  cookbook-style vs mono-table (`:73`); the four arms named mono-table / cheatsheet / cookbook /
  split+index, English, one identical fact set, cross-validated against source.

**Link and trigger integrity.** All **15/15** topic links are present and resolve; no dead links
(`kb_check.py` index rule). Every routing trigger was compared in substance with its target file's live
`> When-to-read:` line — all 15 match (e.g. row 13 "…with their factories, setters and events" ↔
`13-ready-widgets.md` "a button, panel, slider, text field, toggle, meter or icon row that already ships
— how to build, shape and listen to it"; row 15 "…DevTools, tree inspector, inspection properties,
symptom diagnosis" ↔ "wiring mount/unmount/cleanup discipline, a listener or timer still firing after its
widget is gone"). Wording differs by design; coverage does not.

**Style recomposition.** 8-word-shingle overlap old↔new: **36.8 %** min-normalised (14.8 % Jaccard) —
accounted for entirely by the routing-table rows and template rows, which carry the fixed trigger strings
by contract. Prose-only overlap (table rows, headings and markers removed): **0.0 %** — every prose
sentence is newly written. Notable relocations that keep the semantics: the intro "Rules" paragraph
became a `## Rules the set lives by` section, and the old fenced template block became a
`## Per-file template` table.

**Observations (reported, not fixed).**
1. The old template block printed a literal `# <Topic>` line as part 1. The new page states the rule in
   prose ("Each topic carries one H1 title and then seven parts") instead of reproducing the literal;
   semantics intact, literal not reproduced.
2. `facts-index.md:47` anchors part 1 to the old line `_index.md:37`; the new page re-orders sections so
   old self-anchors point at different lines. Expected for a rewrite and harmless — self-anchors are not
   source anchors.
3. Set-wide: several topic files carry pitfall bullets without an adjacent `File.java:line` anchor
   (08: 17/19, 03: 11/11, 14: 4/9, 15: 2/7) although this page's template row says each such rule is
   anchored. Flagged to the coordinator as a set-wide decision.

**Fixes applied (0).** No defect found in `_index.md`; nothing was changed.

**Verdict: rewrite-faithful.** 15/15 links resolve, both gate commands verbatim, history numbers and
four-arm names match the fact sheet, template semantics intact, all 15 triggers match their files, and
the prose is 0 % overlapping with the ancestor. Gate state: `kb_check.py` PASS — 15 topic files,
0 failures, 0 warnings; `wc -c` 6486 ≤ 8192.

---

## 2026-10-09 addendum — reuse-first joins the set rules

Appended, nothing above rewritten. "Rules the set lives by" gains a bullet: a shared component has
exactly one doc home, a variant is an option row in that entry and never a parallel file, and the
code-side ladder is pointed at the workspace `QWEN.md` reuse-first rule (the rule text itself stays
in the workspace file, which must never be committed into this repo — only the pointer is here).
No routing row, topic file, manifest entry or gate description changed.

---

## 2026-10-11 addendum — reuse-first pointer retargeted

Appended, nothing above rewritten. The set-rule bullet's pointer now names the workspace
`AGENTS.md`: the two per-tool rule files (`QWEN.md`, the old `.kimi-code/AGENTS.md`) were merged
into one root `AGENTS.md`, which now hosts the reuse-first ladder. Rule text unchanged.
