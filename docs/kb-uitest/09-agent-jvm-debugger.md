# Agent JVM debugger: the /debug routes, probes and tick trackers

> When-to-read: stopping or watching the dev client's own JVM from an agent — breakpoints, watchpoints, hit snapshots, per-tick value trackers — or moving the JDWP port.

## Mental model

The debug surface attaches a JDI session to this very JVM through a JDWP listener the launcher had to start (`-agentlib:jdwp`), because this JDK's libjdwp cannot be loaded into a live VM. A probe registers PENDING until its class prepares, then ARMS; a hit suspends only the hitting thread, is captured with its top frames and locals into a 500-event ring, and is released at once unless armed `hold`. Tick trackers are the debugger-free half: reflection over live client objects, sampled once per client tick, one event per value change. The `/debug/*` routes run on the HTTP handler thread rather than the client thread, so `/debug/resume` stays callable while a held breakpoint parks it; `/debug/track` is the one hop, because it reads live client state.

## Packages & imports

- `dev.vfyjxf.cloudlib.uitest.agent` — the seam: `DebugService`, handed out by `AgentServices.debug()` (`AgentServices.java:26,51`).
- `dev.vfyjxf.cloudlib.uitest.agent.debug` — `DebugServiceImpl` (JDI-free at class-init), `DebugSession` (the VM mirror and its daemon event reader), `DebugProbes` (the probe registry), `DebugEventLog` (the ring), `ValueRenderer`, `TickTracker`, `DebugTickWatcher` (the tick pump, `ClientTickEvent.Post`).

## API quick reference

The envelope, error codes and the transport itself are [08](08-agent-debug-tools.md)'s; this table adds the `/debug` namespace, registered in `AgentHttpServer.registerDebug` (`AgentHttpServer.java:274`).

| Signature | Purpose | Contract |
| --- | --- | --- |
| `POST /debug/attach` · `POST /debug/detach` · `GET /debug/status` | session lifecycle | attach is idempotent → `{attached, jdwpPort}`; detach clears probes and events; status pre-attach is `ok` with `attached:false` (`DebugServiceImpl.java:76,115,133`) |
| `POST /debug/breakpoint` `{className, line|method, hold?}` | one breakpoint | exactly one of line/method, else BAD_REQUEST; answers `{id, state}`, state PENDING→ARMED, FAILED carries `error` (`DebugProbes.java:82,54,57,60`) |
| `POST /debug/breakpoint/remove` `{id}` · `GET /debug/breakpoints` | probe admin | unknown id → NOT_FOUND (`DebugProbes.java:106`) |
| `POST /debug/watchpoint` `{className, field, access?, modify?}` | field watch | needs access and/or modify; re-arms after every hit (`DebugProbes.java:143`; `DebugSession.java:277`) |
| `POST /debug/watchpoint/remove` `{id}` · `GET /debug/watchpoints` | probe admin | same terms (`DebugProbes.java:167`) |
| `GET /debug/events?after=SEQ&limit=N` | poll the ring | cursor poll — pass the last seq back; kinds `breakpoint`/`watchpoint`/`track`; default limit 200, clamped to 500 (`DebugEventLog.java:96,40,43`) |
| `GET /debug/frames?event=SEQ` | one hit's snapshot | the stored event: `location{class,method,line}` plus `frames[]` (≤8) with `locals`; an aged-out seq → NOT_FOUND (`DebugSession.java:72,320`; `DebugServiceImpl.java:182`) |
| `POST /debug/resume` | release held threads | `{resumed:n}`; a no-hold hit parks no one (`DebugSession.java:173`) |
| `POST /debug/track` `{name, root, path?, fieldOnly?}` | per-tick tracker | root `player`/`level`/`screen`/`entity:<networkId>`; the path walks fields (which win) then getX/isX/x getters — `fieldOnly` refuses the getters, so no tracked read can run code; evaluated once at registration, a bad root/path → ok:false BAD_REQUEST; needs NO session (`TickTracker.java:73,189,223`) |
| `POST /debug/track/remove` `{name}` · `GET /debug/tracks` | tracker admin | unknown name → NOT_FOUND (`TickTracker.java:96`) |
| `-agentlib:jdwp=…,address=127.0.0.1:PORT` + `-Dcloudlib.debug.jdwpPort=PORT` | launch wiring | both harness runs carry both flags; `-PclDebugPort` (default 8791) moves the port (`cloudlib-uitest.gradle:138,139`; `build.gradle:114,115`) |

## Minimal example

```bash
BASE=http://127.0.0.1:8790
curl -s -X POST "$BASE/debug/attach" -d '{}'
curl -s -X POST "$BASE/debug/breakpoint" -d '{"className":"dev.vfyjxf.cloudlib.uitest.agent.AgentServers","method":"start"}'
curl -s "$BASE/debug/events?after=0&limit=50"    # poll until the hit appears
curl -s "$BASE/debug/frames?event=1"             # location + frames[].locals
curl -s -X POST "$BASE/debug/track" -d '{"name":"hp","root":"player","path":"health"}'
curl -s -X POST "$BASE/debug/detach" -d '{}'
```

Pinned end-to-end by `scenario:cloudlib.agentDebug`.

## Contracts & pitfalls

- JDWP must start WITH the JVM: this JDK's libjdwp exports Agent_OnLoad and no Agent_OnAttach, so the loadAgentLibrary("jdwp", …) recipe fails and a running client cannot be made debuggable after the fact; with no listener configured, attach answers INTERNAL naming the launch flag (`DebugServiceImpl.java:45,48`).
- The run configs add `--add-modules jdk.attach,jdk.jdi`; without them attach answers INTERNAL naming that flag while the rest of the agent surface stays up, because `DebugServiceImpl` resolves no JDI type before attach (`cloudlib-uitest.gradle:136`; `DebugServiceImpl.java:103`).
- Suspension is SUSPEND_EVENT_THREAD on hits and SUSPEND_NONE on class-prepare — never VM-wide — and a non-hold hit is released the moment its snapshot is stored (`DebugProbes.java:271,321`; `DebugSession.java:256`).
- Every `/debug` route except `/debug/track` runs on the handler thread (`routeDirect`): a hop would wait on the very client thread a held breakpoint parked, and resume could never arrive (`AgentHttpServer.java:274,315`).
- Snapshots never invoke debuggee code (no `toString`): values render as primitives, `{class, id}` plus ≤16 fields one level deep, arrays ≤16 elements, strings ≤4096 chars (`ValueRenderer.java:49,52,55`).
- A watchpoint hit carries `field`, `fieldClass` and `currentValue`; the VM disables the request on every hit and the reader re-enables it after the set resumes, so a watchpoint keeps firing (`DebugSession.java:277,401`).
- The ring holds 500 events; an evicted seq leaves a gap a poller notices, detach clears the events but never rewinds the sequence, and a hit recorded off-tick is stamped with the last published tick (`DebugEventLog.java:40,130`).
- A tracker compares `Objects.equals` against the held previous sample, so a value mutated in place (same object) fires nothing — track the value (a position, a health), not a mutable holder of it; roots re-resolve every tick, so a tracker survives a world change. A tracker's second and later change events carry `deltaMs`, the milliseconds since its own previous change (`TickTracker.java:132,152`).
- Locals exist only where the class carries a variable table (platform classes often have none → empty `locals`), and frames past 8 are cut (`DebugSession.java:387,72`).
- With no world loaded, closing a screen substitutes the title screen rather than null, so a `screen`-rooted tracker sees a close as a different object, never an absence — drive changes on a value the test controls (`TickTracker.java:189`).

## See also

- [08-agent-debug-tools.md](08-agent-debug-tools.md) the envelope, error codes, discovery file and picker · [01-engine-sessions.md](01-engine-sessions.md) the runner the scenario rides.
- The MCP `cloudlib_debug_*` group over these routes: `tools/cloudlib-debug-mcp/README.md`.
