# Agent debug playbook: choosing and driving the tools

> When-to-read: a UI or game-state bug to chase through the agent surface — which observation layer answers the question cheapest, in what order to escalate, and how a main agent briefs a debugging subagent.

## Mental model

The surface offers four observation layers at rising cost: static shape (tree/inspect/export — no JVM involvement), sampled values (tick trackers — one reflection read per tick), evented fields (watchpoints — exact per access, at a VM-wide price), and halted flow (breakpoints with frames and locals). A session escalates through them: look, then sample, then watch, then stop. Each layer answers what the cheaper one cannot — a tracker says a value changed, a watchpoint says who wrote it, a breakpoint says with what arguments and locals. Pay for the layer that answers the actual question, and no more.

## Packages & imports

None — the playbook drives HTTP routes, not Java API. The route facts live in [08](08-agent-debug-tools.md) (transport, envelope, picker, `/ui/*`) and [09](09-agent-jvm-debugger.md) (`/debug/*`); this topic chooses between them and never restates them.

## API quick reference

| The question on the table | Reach for | It costs | It pins |
| --- | --- | --- | --- |
| What is on screen, where, in what state | `/ui/export` → `/ui/inspect` | nothing | route, geometry, layout, state |
| Which element the user means | the picker (`/picker/start`) | nothing | route + cropped screenshot |
| When does this value change, and to what | `/debug/track` | one read per tick, no session | `from`/`to`/`deltaMs` events |
| The same, with zero behavior side effects | `/debug/track` with `fieldOnly` | the same | fields only — getters refused |
| Who writes this field | `/debug/watchpoint` `modify:true` | VM-wide slowdown per hit | writer thread, frames, `currentValue` |
| Does this method run, with what arguments | `/debug/breakpoint` by method | near zero once ARMED | hit event, innermost locals |
| Why is the state wrong at this line | breakpoint `hold:true` → `/debug/frames` → `/debug/resume` | parks the hitting thread | full frozen snapshot |
| Every single write to a hot field | watchpoint first, then re-aim at the writer it names | heavy | the escalation answer itself |
| Whether a fix works | a `scenario:` in the harness, not more debugging | free to rerun | a permanent regression check |

## Minimal example

The escalation for "the HUD shows stale health", one curl per step:

```bash
BASE=http://127.0.0.1:8790
curl -s "$BASE/ui/export?scene=0"                          # 1. look: which route renders it
curl -s -X POST "$BASE/debug/track" -d '{"name":"hp","root":"player","path":"health","fieldOnly":true}'
curl -s "$BASE/debug/events?after=0"                       # 2. sample: does it change at all
curl -s -X POST "$BASE/debug/attach" -d '{}'
curl -s -X POST "$BASE/debug/watchpoint" -d '{"className":"...","field":"health","modify":true}'
curl -s "$BASE/debug/events?after=3"                       # 3. watch: the writer's frames
curl -s -X POST "$BASE/debug/watchpoint/remove" -d '{"id":1}'
curl -s -X POST "$BASE/debug/track/remove" -d '{"name":"hp"}'
curl -s -X POST "$BASE/debug/detach" -d '{}'               # 4. always clean up
```

The reference conversation is `scenario:cloudlib.agentDebug`.

## Contracts & pitfalls

- Escalate, don't leap: a watchpoint on a field the render thread touches every frame stalls the game into slideshow; find the writer with one watchpoint hit, remove the watchpoint, and put a method breakpoint on the writer instead ([09](09-agent-jvm-debugger.md) owns the suspension semantics).
- `hold:true` freezes the hitting thread until `/debug/resume`; never hold the client thread while anything still needs it (screenshots, `/uitest/run`, the picker) — the request queue behind it stops too.
- A tracker sees one sample per client tick and compares with `equals`: sub-tick flicker is invisible, and a same-object in-place mutation fires nothing — with `fieldOnly` the tracker is side-effect-free but getter-computed values are out of reach.
- The event ring holds 500 and evicts oldest; poll with `after=<latestSeq>` every time, and treat a gap as lost history, not as nothing happening.
- Cleanup is part of the session: remove every probe and tracker you added, then detach — leftovers keep firing into the ring and skew the next session.
- Main agents: do not drive the debugging client interactively yourself. Read this playbook, pick the row, then brief a subagent with (a) the symptom and expected behavior, (b) the suspected screen/route or class, (c) the row chosen, (d) the gate that proves the fix — usually `-PclTest=group:agenttools` or a scenario the subagent writes.
- Subagents so briefed: read [08](08-agent-debug-tools.md) or [09](09-agent-jvm-debugger.md) before the first call, run the client's own `/health` first (a stale discovery file lies), and report with `scenario:`-grade evidence — event seqs, routes, screenshots — not impressions.
- One JVM, one debugger: breakpoints, watchpoints and trackers are global state on the single dev client. Two concurrent debugging efforts collide; the main agent serializes them.

## See also

- [08-agent-debug-tools.md](08-agent-debug-tools.md) the HTTP/picker/MCP surface · [09-agent-jvm-debugger.md](09-agent-jvm-debugger.md) the debugger and tracker internals · [02-scenario-dsl.md](02-scenario-dsl.md) turning a found bug into a pinned scenario.
- MCP tooling for the same routes (`cloudlib_ui_*`, `cloudlib_world_*`, `cloudlib_debug_*`): `tools/cloudlib-debug-mcp/README.md`.
- A drill fixture for practising this escalation: `runAgentClient -PclPractice=true` swaps the menu for the deliberately-broken `DebugPracticeScreen` (a stale counter) via `DebugPracticeOpener`; the defect is intentional and must not be fixed.
