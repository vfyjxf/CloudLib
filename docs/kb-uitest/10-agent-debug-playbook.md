# Agent debug playbook: choosing and driving the tools

> When-to-read: a UI or game-state bug to chase through the agent surface — which observation layer answers the question cheapest, in what order to escalate, and how a main agent briefs a debugging subagent.

## Mental model

The surface offers five observation layers at rising cost: static shape (tree/inspect/export — no JVM involvement), dataflow (net taps, the expose session view and change ring, UI snapshot diff — did the value cross the wire, did the session value move, did the tree change), sampled values (tick trackers — one reflection read per tick), evented fields (watchpoints — exact per access, at a VM-wide price), and halted flow (breakpoints with frames and locals). A session escalates through them: look, trace the flow, then sample, then watch, then stop. Each layer answers what the cheaper one cannot — a snapshot diff says the UI changed, a tracker says a value changed, a watchpoint says who wrote it, a breakpoint says with what arguments and locals. Pay for the layer that answers the actual question, and no more.

## Packages & imports

None — the playbook drives HTTP routes, not Java API. The route facts live in [08](08-agent-debug-tools.md) (transport, envelope, picker, `/ui/*`) and [09](09-agent-jvm-debugger.md) (`/debug/*`); this topic chooses between them and never restates them.

## API quick reference

| The question on the table | Reach for | It costs | It pins |
| --- | --- | --- | --- |
| What is on screen, where, in what state | `/ui/export` → `/ui/inspect` | nothing | route, geometry, layout, state |
| Which element the user means | the picker (`/picker/start`) | nothing | route + cropped screenshot |
| Did the payload carrying this value reach the client | `POST /net/tap` then `/net/packets` | nothing until a payload matches | tick, direction, rendered body |
| Is the subscription live, and what did it receive | `/expose/sessions` then `/expose/values` | nothing | state/generation/granted, the change history |
| Did the UI change between two moments | `/ui/snapshot` twice, then `/ui/diff` | nothing | added/removed/changed by route |
| When does this value change, and to what | `/debug/track` | one read per tick, no session | `from`/`to`/`deltaMs` events |
| The same, with zero behavior side effects | `/debug/track` with `fieldOnly` | the same | fields only — getters refused |
| Who writes this field | `/debug/watchpoint` `modify:true` | VM-wide slowdown per hit | writer thread, frames, `currentValue` |
| Does this method run, with what arguments | `/debug/breakpoint` by method | near zero once ARMED | hit event, innermost locals |
| The same, but only when a predicate holds | the breakpoint's `condition` | one evaluation per hit | filtered events, zero noise |
| Trace a value without stopping the game | the breakpoint's `log` template | one evaluation per hit, never parks | rendered `message` events |
| Where does this exception type come from | `POST /debug/exception` with a glob | per matching throw | thrower location, `caught` flag |
| Compute ad hoc against a parked frame | `/debug/eval` (lambdas work via `compile`) | one evaluation | the value and its tier |
| Why is the state wrong at this line | breakpoint `hold:true` → `/debug/frames` → `/debug/resume` | parks the hitting thread | full frozen snapshot |
| Every single write to a hot field | watchpoint first, then re-aim at the writer it names | heavy | the escalation answer itself |
| Whether a fix works | a `scenario:` in the harness, not more debugging | free to rerun | a permanent regression check |

## Minimal example

The escalation for "the HUD shows stale health", one curl per step:

```bash
BASE=http://127.0.0.1:8790
curl -s -X POST "$BASE/debug/scope" -d '{"name":"hud-stale-health"}'  # → {scope, token}; every later call carries them
curl -s "$BASE/ui/export?scene=0"                        # 1. look: which route renders it
curl -s -X POST "$BASE/debug/track" -d '{"scope":1,"token":"...","name":"hp","root":"player","path":"health","fieldOnly":true}'
curl -s "$BASE/debug/events?scope=1&token=...&after=0"   # 2. sample: does it change at all
curl -s -X POST "$BASE/debug/attach" -d '{"scope":1,"token":"..."}'
curl -s -X POST "$BASE/debug/watchpoint" -d '{"scope":1,"token":"...","className":"...","field":"health","modify":true}'
curl -s "$BASE/debug/events?scope=1&token=...&after=3"   # 3. watch: the writer's frames
curl -s -X POST "$BASE/debug/scope/close" -d '{"scope":1,"token":"..."}'  # 4. removes my probes+trackers, releases my hold
```

The reference conversation is `scenario:cloudlib.agentDebug`.

## Contracts & pitfalls

- Escalate, don't leap: a watchpoint on a field the render thread touches every frame stalls the game into slideshow; find the writer with one watchpoint hit, remove the watchpoint, and put a method breakpoint on the writer instead ([09](09-agent-jvm-debugger.md) owns the suspension semantics).
- A "stale UI" question is a dataflow question first: `/net/packets` answers "did the packet land", `/expose/values` "did the session value move", `/ui/diff` "did the tree change" — a JVM layer earns its cost only when one of them says the value arrived but nothing rendered ([11-agent-dataflow.md](11-agent-dataflow.md) owns the routes).
- `hold:true` freezes the hitting thread until `/debug/resume`; never hold the client thread while anything still needs it (screenshots, `/uitest/run`, the picker) — the request queue behind it stops too.
- A tracker sees one sample per client tick and compares with `equals`: sub-tick flicker is invisible, and a same-object in-place mutation fires nothing — with `fieldOnly` the tracker is side-effect-free but getter-computed values are out of reach.
- The event ring holds 500 and evicts oldest; poll with `after=<latestSeq>` every time, and treat a gap as lost history, not as nothing happening.
- Cleanup is part of the session: close your scope (`/debug/scope/close`) — it removes every probe and tracker you own and releases your hold on the debug session. Die before closing and the TTL reaper collects the scope for you; a scope stays alive only while you keep calling through it.
- Main agents: do not drive the debugging client interactively yourself. Read this playbook, pick the row, then brief a subagent with (a) the symptom and expected behavior, (b) the suspected screen/route or class, (c) the row chosen, (d) the gate that proves the fix — usually `-PclTest=group:agenttools` or a scenario the subagent writes — and (e) the instruction to open a named scope first and close it last.
- Subagents so briefed: read [08](08-agent-debug-tools.md) or [09](09-agent-jvm-debugger.md) before the first call, run the client's own `/health` first (a stale discovery file lies), and report with `scenario:`-grade evidence — event seqs, routes, screenshots — not impressions.
- One JVM, many debuggers: open a scope before your first probe and pass its `{scope, token}` on every call. Foreign resources answer NOT_FOUND, listings and events show only your own, attach/detach is reference-counted across scopes, and a crashed peer's state is collected when its TTL lapses. `hold:true` still parks a thread for everyone — prefer no-hold, and a scope-less `resume` is the emergency release for all held threads.

## See also

- [08-agent-debug-tools.md](08-agent-debug-tools.md) the HTTP/picker/MCP surface · [09-agent-jvm-debugger.md](09-agent-jvm-debugger.md) the debugger and tracker internals · [02-scenario-dsl.md](02-scenario-dsl.md) turning a found bug into a pinned scenario.
- MCP tooling for the same routes (`cloudlib_ui_*`, `cloudlib_world_*`, `cloudlib_debug_*`): `tools/cloudlib-debug-mcp/README.md`.
- A drill fixture for practising this escalation: `runAgentClient -PclPractice=true` swaps the menu for the deliberately-broken `DebugPracticeScreen` (a stale counter) via `DebugPracticeOpener`; the defect is intentional and must not be fixed.
