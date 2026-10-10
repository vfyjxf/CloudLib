# CloudLib client-test harness knowledge base

A dense English quick-reference for AI coding agents driving the CloudLib client-test harness — the `dev.vfyjxf.cloudlib.uitest.*` surface, its `mixin/uitest` seams, and the consumer scenarios that live in NimbusProjection's dev tree; its primary reader is a deepseek subagent. The shape is inherited from the CloudLib KB's benchmark-chosen **M1 mono-table** format — mono-table won a four-arm controlled experiment, whose record sits at `../../docs/kb/_review/format-benchmark.md`. Library API facts belong to the LIBRARY KB at `../../docs/kb/_index.md`; this set documents the harness and links across rather than restating. Every topic file keeps the same section order, so a reader chasing one answer can jump to the heading that holds it and skip the rest. Enter through the routing table, open exactly one file, and follow links rather than repeating facts.

## Routing table

Find the row whose trigger matches what you are about to do; the second column names the one file you need.

| Task trigger | Read |
| --- | --- |
| The engine: run phases, world bootstrap and rule pinning, step/frame clock, session tiers and the minimal-restart schedule, watchdog, report model and exit codes, scenario selection grammar | [01-engine-sessions.md](01-engine-sessions.md) |
| Writing a scenario: the `@ClientScenario` annotation, the `ScenarioBuilder` vocabulary (world/server/screen/input/wait/assert/capture steps), selectors with the hit-test guard, tree snapshots, options and status roll-up | [02-scenario-dsl.md](02-scenario-dsl.md) |
| Screen-level synthetic input: the input driver, hover refresh before dispatch, gesture expansions (click/drag/type), the `CursorState`/`KeyState`/`RawInputGate` seams and the mixins that implement them | [03-ui-input.md](03-ui-input.md) |
| Player embodiment: real key/bind presses, world clicks through the true handlers, tick-paced camera sweeps, held keys across ticks, the position-correction rubber-band detector, aiming while moving | [04-embodiment.md](04-embodiment.md) |
| Captures and export: framebuffer/surface readback, element crops and sequences, the SUSPECT flag, timelines, golden-image and tree-snapshot baselines | [05-capture-export.md](05-capture-export.md) |
| Multi-process tests: `@MpScenario` segments and barriers, probe sync and fetch tolerance, the hub/orchestrator, report merging, the dist-safety rule and the server-side gametests | [06-mp-harness.md](06-mp-harness.md) |
| Integration: mod identity and entry points, gradle wiring in both repos, isolation gates, mavenLocal publish/consume, the in-game command, CI templates, the consumer-side helper pattern | [07-integration.md](07-integration.md) |
| Agent debug tools: the loopback HTTP debug API (health/scenes/tree/inspect/screenshot), the in-game element picker, the uitest bridge, the MCP adapter, and where its artifacts land | [08-agent-debug-tools.md](08-agent-debug-tools.md) |
| Agent JVM debugger: the `/debug/*` routes (attach/breakpoints/watchpoints/events/frames/resume), per-tick value trackers, and the JDWP launch wiring | [09-agent-jvm-debugger.md](09-agent-jvm-debugger.md) |
| Agent debug playbook: which observation layer answers a debugging question cheapest, the escalation order, and how a main agent briefs a debugging subagent | [10-agent-debug-playbook.md](10-agent-debug-playbook.md) |
| Agent dataflow observation: the `/net` payload taps, the `/expose` session introspection and change ring, `/ui/snapshot` + `/ui/diff`, and the `AgentRoutesProvider` route SPI | [11-agent-dataflow.md](11-agent-dataflow.md) |
| Agent JVM evaluation and advanced breakpoints: conditional/logging/exception breakpoints and the two-tier `/debug/eval` expression engine whose compiled tier runs lambdas as real bytecode | [12-agent-jvm-eval.md](12-agent-jvm-eval.md) |

## Rules the set lives by

- A fact has exactly one home. When a second file needs it, link across; never restate — duplication is measured mechanically.
- Tables beat prose; a reader should be able to scan a page, not parse it.
- Every signature is copied from source verbatim, parameter types, generics and `@Nullable` included.
- Every claim carries a `File.java:line` anchor pointing at the code that justifies it.
- One file per topic, and no file above 8192 bytes.
- Runnable scenarios live under the harness roots — `src/uitest/java` in CloudLib, `src/uitest/java` (demo-free) and `src/dev/java` (demo-driven) in Nimbus — and are expected to load in a `runClientTests`/`runMpTest` run.
- Scenarios are cited with `scenario:<name>` tokens, each naming a real `@ClientScenario` or `@MpScenario` under the roots; there are no `<!-- sample: -->` markers in this set.

## Per-file template (M1, fixed section order)

Each topic carries one H1 title and then seven parts in a fixed sequence. The sequence never varies to suit a topic.

| Part | What it holds |
| --- | --- |
| `> When-to-read:` | One line, matching this topic's routing row; the reader's entry ticket. |
| `## Mental model` | At most five sentences: the shape of the subsystem before any API. |
| `## Packages & imports` | FQN groups, ready to paste into imports. |
| `## API quick reference` | A table with the columns Signature, Purpose, Contract. |
| `## Minimal example` | One real skeleton of at most 12 lines, plus the `scenario:<name>` tokens it is drawn from. |
| `## Contracts & pitfalls` | The never/must rules, each anchored to a source line. |
| `## See also` | Deep-dive documents and neighboring topics. |

## Quality gates

`python3 docs/kb-uitest/tools/kb_check.py` enforces five rules:

- Index completeness — every topic file is reachable from this page, and no link points at a file that is gone.
- Manifest coverage — every package holding `.java` under the four harness roots (`src/uitestMod/java`, `src/uitestModEntry/java`, `src/uitest/java`, `../NimbusProjection/src/dev/java`) has a `_manifest.yaml` entry, and every file that entry names exists. CloudLib FQNs must resolve under one of CloudLib's source sets, Nimbus FQNs under `NimbusProjection/src/dev/java`.
- Density budget — no topic file exceeds 8192 bytes.
- Duplication — no pair of files shares more than 15% of its 8-word shingles.
- Scenario validity — every `scenario:<name>` token resolves to a real `@ClientScenario`/`@MpScenario` name found under the roots (an unknown name fails), and every type named in backticks is declared under the roots (an unknown name warns rather than fails).

The Gradle gates that keep the harness itself honest — `runClientTests`, `runMpTest`, `runGameTestServer` and `verifyHarnessIsolation` — are documented in `07-integration.md`; this knowledge base is verified by Python alone.

## Library KB

Everything named `dev.vfyjxf.cloudlib.*` outside the harness packages is documented in the CloudLib knowledge base at `../../docs/kb/_index.md`. Library API facts live there and only there; a harness topic links across to it and never restates one. This set owns the harness surface alone: `dev.vfyjxf.cloudlib.uitest.*`, the `dev.vfyjxf.cloudlib.mixin.uitest` seams, and the consumer scenarios under `dev.vfyjxf.nimbus.dev.uitest` — plus Nimbus's demo-free ones under `dev.vfyjxf.nimbus.uitest` (`../NimbusProjection/src/uitest/java`), which this checker's roots do not cover.
