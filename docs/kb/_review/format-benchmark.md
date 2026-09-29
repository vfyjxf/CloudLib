# KB format benchmark — final report

Date: 2026-09-29. Question: which knowledge-base organization and distribution lets deepseek
subagents write correct CloudLib code from the KB alone. All artifacts referenced below live
under `docs/kb/` and `_review/pilot-archive/`; raw answers/judges in `/tmp/kb-eval3/` and
`/tmp/kb-final/` (session-local).

## 1. Experiment

Four arms, facts held equal (same signatures/contracts/anchors), two pilot topics
(05-text-lang, 09-plugins-registers), six closed-book questions answered by fresh deepseek
agents reading **only** their arm's directory:

| Arm | Distribution | Inner organization |
|---|---|---|
| M1 | one file per topic (≈8KB) | sections + signature table + inline skeleton |
| M2 | one file | signature-first cheatsheet, minimal prose |
| M3 | one file | task→code cookbook, no signature table |
| M4 | 4 files per topic (`_topic` index + signatures/recipes/contracts) | split + index routing |

Answers were assembled and compiled with the real toolchain; six judges scored API selection
(0-2) and contract compliance (0-2) per arm per question against source. Model disclosure:
answer agents and reading traces are deepseek throughout; judge reports — T1 deepseek,
T2/T3/P1/P2/X1 glm (deepseek endpoint was down; user later accepted the English rebuild
authored by glm on the same grounds).

## 2. Pilot results (per arm, 6 questions)

| Arm | Judge score /24 | Compile errors | Clean papers | Avg KB bytes/question | Reading behavior (from wire.jsonl) |
|---|---|---|---|---|---|
| M1 mono-table | **23** | 5 (single shared root cause) | 5/6 | 16.4KB (both files, always) | reads whole arm regardless of question |
| M2 mono-cheatsheet | **23** | 4 (single shared root cause) | 5/6 | 16.3KB | same |
| M3 mono-cookbook | 17 | **34** | 1/6 | 16.2KB | same |
| M4 split+index | 22 | **3** | 5/6 | 18.5KB avg (11KB narrow / 21KB broad) | **6/6 read `_topic` first, then drilled per need** |

Findings:

1. **Organization effect** — cookbook fails hard: 6–11× the errors of every other arm, every
   error attributed by judges to the arm lacking a signature/import layer ("imports can only
   be guessed"). Signature tables (M1) and signature lists (M2/M4) are equivalent in outcome
   when facts are present.
2. **Distribution effect** — split+index works (perfect index usage, −33% context on narrow
   questions) but wins nothing overall: +30% on broad questions, and per-file byte budgets
   squeezed out a load-bearing FQN (`StyleVar`) that directly cost a question. Mono arms read
   everything when the arm is small — not a real cost at 11 topics (see final run).
3. **Index routing is the transferable win**: deepseek reliably consumes a routing table when
   offered. The global `_index.md` gives mono files that benefit for free.
4. Shared fact gaps (format-independent, all fixed in v3): `StyleVar` FQN,
   `Order`/`Constraint` nested in `PluginDependency`, `Widget` is a class not an interface,
   plugin classes need a public no-arg ctor (overrides the private-ctor convention), `Rect2i`
   is vanilla, repo lang keys have no `%s` placeholders.

Decision rule was compile rate → judge score → reading efficiency. M1/M2/M4 tied on clean
papers; M1 and M2 tied on score; M1 selected (fullest per-file fact carriage, predictable
single-file cost; user confirmed).

## 3. Final v3 benchmark (11 English M1 topics, 10 questions = the v1 question set)

| Round | KB | Clean compiles | Errors |
|---|---|---|---|
| v1 | sectioned files, no signatures, marker-only samples | **0/10** | ~80 |
| v3 | English M1 mono-table (signatures + FQN + inline skeleton + never-lists) | **10/10** | **0** |

Reading behavior (wire.jsonl, 9/10 logs recoverable): **9/9 read `_index.md` first**; topic
routing correct on every question; average 6.4 files / ~48KB per question — agents read the
primary topic file plus 3-6 neighbors, which is the mono-distribution cost profile at scale
and it still produced zero compile errors.

Judge-level caveats carried into the record: two questions had premises the fact set cannot
satisfy literally (repo has no `%s` key; "FE ingot" is not a unit) — answer agents adapted
correctly, which the clean compile reflects.

## 4. Language note

The original "Chinese is better for deepseek" assumption was never tested: the user cut the
language arm and mandated English. No claim about language effect is made by this report.

## 5. Reproducibility

- Question sets: pilot 6 (`/tmp/kb-eval3/M*-*.md` prompts in agent items), final 10
  (`/tmp/kb-final/F*.md`, includes the full prompt + reading log + gaps per answer)
- Judge rubric: per-question reports `/tmp/kb-eval3/judge-*.md`
- Reading traces: `~/.kimi-code/sessions/<session>/agents/agent-*/wire.jsonl`, Read calls on
  `docs/kb/**` paths, deduplicated consecutive
- Pilot arm files preserved verbatim: `_review/pilot-archive/`
- Gates: `python3 docs/kb/tools/kb_check.py` PASS; `./gradlew compileSamplesJava` green
  (samples are the compile-verified code the KB markers point at)
