# Agent JVM debugger: the /debug routes, probes and tick trackers

> When-to-read: stopping or watching the dev client's own JVM from an agent — breakpoints, watchpoints, hit snapshots, tick trackers, scopes — or moving the JDWP port.

## Mental model

The debug surface attaches a JDI session to this very JVM through a JDWP listener the launcher had to start (`-agentlib:jdwp`), because libjdwp cannot load into a live VM. A probe is PENDING until its class prepares, then ARMS; a hit suspends only its thread, is captured with its top frames and locals into a 500-event ring, and is released unless armed `hold`. Tick trackers are the debugger-free half: reflection over live client objects sampled once per client tick, one event per value change. Every caller works in a named scope that owns its probes, trackers and events; attach is refcounted across scopes. The `/debug/*` routes run on the handler thread, so `/debug/resume` stays callable while a held breakpoint parks the client thread (`routeDirect`, `AgentHttpServer.java:290`); `/debug/track` is the one hop (`AgentHttpServer.java:385`), because it reads live client state.

## Packages & imports

- `dev.vfyjxf.cloudlib.uitest.agent` — the seams: `DebugService` via `AgentServices.debug()` and the shared `AgentScopes` scope registry via `AgentServices.scopes()` (`AgentServices.java:60,68`).
- `dev.vfyjxf.cloudlib.uitest.agent.debug` — `DebugServiceImpl` (JDI-free at class-init), `DebugSession` (the VM mirror + event reader), `DebugProbes` (probe registry), `DebugEventLog` (the ring), `ValueRenderer`, `TickTracker`, `DebugTickWatcher` (tick pump, `ClientTickEvent.Post`).

## API quick reference

The envelope and transport are [08](08-agent-debug-tools.md)'s; this table adds the `/debug` namespace, registered in `AgentHttpServer.registerDebug` (`AgentHttpServer.java:290`). Every route also takes optional `scope`/`token`; omitting both = default scope 0.

| Signature | Purpose | Contract |
| --- | --- | --- |
| `POST /debug/scope` `{name?, ttlSeconds?}` · `POST /debug/scope/close` `{scope, token}` · `GET /debug/scopes` | caller isolation | open answers `{scope, name, token, ttlSeconds}` — the token's only showing; close wipes its probes, trackers and attach hold; scopes lists counts, never tokens (`AgentScopes.java:81,125`; `DebugServiceImpl.java:125,136,155`) |
| `POST /debug/attach` · `POST /debug/detach` · `GET /debug/status` | session lifecycle | refcounted per scope → `{attached, jdwpPort}`; status pre-attach is `ok` with `attached:false` (`DebugServiceImpl.java:178,224,255`) |
| `POST /debug/breakpoint` `{className, line|method, hold?}` · `…/breakpoint/remove` `{id}` · `GET …/breakpoints` | one breakpoint | exactly one of line/method, else BAD_REQUEST; answers `{id, state}`, PENDING→ARMED, FAILED carries `error`; an id another scope owns reads as absent (`DebugProbes.java:89,60,63,66,122`) |
| `POST /debug/watchpoint` `{className, field, access?, modify?}` · `…/watchpoint/remove` `{id}` · `GET …/watchpoints` | field watch | needs access and/or modify; re-arms after each hit; same scoped admin terms (`DebugProbes.java:175,199`; `DebugSession.java:351`) |
| `GET /debug/events?after=SEQ&limit=N` | poll the ring | cursor poll — pass the last seq back; kinds `breakpoint`/`watchpoint`/`track`, stamped and filtered by `scope`; limit 200, ≤500 (`DebugEventLog.java:107,46`) |
| `GET /debug/frames?event=SEQ` | one hit's snapshot | `location{class,method,line}` plus `frames[]` (≤8) with `locals`; aged-out or foreign-scope seq → NOT_FOUND (`DebugSession.java:78,418`; `DebugServiceImpl.java:350`) |
| `POST /debug/resume` | release held threads | `{resumed:n}`; scoped releases only its own parked threads, unscoped all — the safety valve (`DebugSession.java:205,216`) |
| `POST /debug/track` `{name, root, path?, fieldOnly?}` · `…/track/remove` `{name}` · `GET …/tracks` | per-tick tracker | root `player`/`level`/`screen`/`entity:<networkId>`; the path walks fields (which win) then getX/isX/x getters — `fieldOnly` refuses them; bad root/path → BAD_REQUEST; needs NO session; names unique per scope (`TickTracker.java:78,225,259,102`) |
| `-agentlib:jdwp=…,address=127.0.0.1:PORT` + `-Dcloudlib.debug.jdwpPort=PORT` | launch wiring | both harness runs carry both flags; `-PclDebugPort` (default 8791) moves the port (`gradle/cloudlib-uitest.gradle:138,139`; `build.gradle:114,115`) |

## Minimal example

```bash
BASE=http://127.0.0.1:8790
curl -s -X POST "$BASE/debug/scope" -d '{"name":"worker-1"}' # {"scope":1,"token":"…",…}
curl -s -X POST "$BASE/debug/attach" -d '{"scope":1,"token":"…"}'      # carry both on all calls
curl -s -X POST "$BASE/debug/breakpoint" -d '{"className":"…AgentServers","method":"start"}'
curl -s "$BASE/debug/events?after=0"              # poll until the hit
curl -s "$BASE/debug/frames?event=1"              # location + locals
curl -s -X POST "$BASE/debug/track" -d '{"name":"hp","root":"player","path":"health"}'
curl -s -X POST "$BASE/debug/scope/close" -d '{"scope":1,"token":"…"}' # wipes its probes/tracks/hold
```

Pinned end-to-end by `scenario:cloudlib.agentDebug` and `scenario:cloudlib.agentDebugScopes`.

## Contracts & pitfalls

- JDWP must start WITH the JVM — this JDK's libjdwp exports Agent_OnLoad and no Agent_OnAttach — and the run configs add `--add-modules jdk.attach,jdk.jdi`; missing either, attach answers INTERNAL naming the flag while the rest of the surface stays up, because `DebugServiceImpl` resolves no JDI type before attach (`DebugServiceImpl.java:74,80,522`; `gradle/cloudlib-uitest.gradle:136`).
- A scope's token is handed out exactly once, by the open; later calls naming the scope must carry it, and a missing or wrong token answers NOT_FOUND, as if the scope and its resources did not exist. Scope 0 is implicit, tokenless and immortal — the unscoped conversation works byte-for-byte (`AgentScopes.java:55,101`).
- One session, many scopes: one scope's detach cannot dispose the session another is using; the last detach disposes it and clears the ring; a fresh attach re-attaches the same JDWP port — the listener outlives a disposed session (`DebugServiceImpl.java:178,224`; `DebugSession.java:112`).
- Scope TTL defaults to 600s (0 = never, ≤3600), any scoped call refreshes it, and the client tick reaps an expired scope's probes, trackers and attach hold — registry lock before probe/tracker locks; reap listeners fire outside it, so no harvest deadlocks a handler and a throwing one is caught (`AgentScopes.java:58,61,150,189`; `DebugServiceImpl.java:416,419,445`).
- Suspension is SUSPEND_EVENT_THREAD on hits, SUSPEND_NONE on class-prepare — never VM-wide; a non-hold hit is released once its snapshot is stored (`DebugProbes.java:353,403`).
- Snapshots never invoke debuggee code (no `toString`): values render as primitives, `{class, id}` plus ≤16 fields, arrays ≤16 elements, strings ≤4096 chars (`ValueRenderer.java:49,52,55`).
- A watchpoint hit carries `field`, `fieldClass` and `currentValue` (`DebugSession.java:351`).
- The ring holds 500 events; an evicted seq leaves a gap a poller notices; the last detach clears events without rewinding it; an off-tick hit is stamped with the last published tick (`DebugEventLog.java:46,133`).
- A tracker compares `Objects.equals` against the previous sample, so in-place mutation fires nothing — track the value, not a mutable holder; roots re-resolve every tick (a tracker survives a world change); change events carry `deltaMs` (`TickTracker.java:168,189`).
- Locals need the class's variable table (platform classes often have none); frames past 8 are cut (`DebugSession.java:430,78`).
- With no world, closing a screen substitutes the title screen rather than null, so a `screen`-rooted tracker sees a close as a different object, never an absence (`TickTracker.java:225`).

## See also

- [08-agent-debug-tools.md](08-agent-debug-tools.md) envelope, error codes, discovery file, picker · [12-agent-jvm-eval.md](12-agent-jvm-eval.md) condition/log/exception breakpoints, `/debug/eval`.
- MCP `cloudlib_debug_*` over these routes: `tools/cloudlib-debug-mcp/README.md`.
