# Agent debug tools: HTTP, picker and the MCP adapter

> When-to-read: driving a running dev client from outside the game — the loopback HTTP server, the picker and the MCP adapter — or adding an endpoint.

## Mental model

The agent surface is a dev-only HTTP service (`AgentHttpServer`, a JDK HttpServer on 127.0.0.1) plus an out-of-game MCP adapter, both only in the `cloudlibuitest` mod. A handler thread never reads the game: every request hops onto the client thread and waits at most ten seconds. A scene index names a slot in a published snapshot of the live scenes, guarded by a version — an aged index is an error, not a guess. The picker arms each screen-hosted scene's debug overlay and turns the first hover-and-click into a route/type/bounds/screenshot artifact.

## Packages & imports

- `dev.vfyjxf.cloudlib.uitest.agent` — the service, its seams and its transport: `AgentToolService`/`AgentToolServiceImpl`, `AgentResult`/`AgentErrors`, `AgentRoutes` (the route grammar), `AgentHttpServer`, `AgentServers`/`AgentServerState`/`AgentToolsBootstrap`, `AgentPaths`, `AgentServices`, plus the picker, screenshot, export (`UiExport`/`MarkAnnotator`) and uitest implementations.
- `dev.vfyjxf.cloudlib.uitest` — `CloudLibAgentCommands`, the in-game `/cloudlib agent ...` switchboard (07-integration.md owns the rest of that root).

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `GET /health` | liveness and identity | `data{gameState, currentScreen, fps, uptimeMs, server{port}}`; `gameState` is MENU, IN_GAME or OFFLINE (`AgentToolServiceImpl.java:106,798`) |
| `GET /scenes` | the scene snapshot | `data{liveScenesVersion, scenes:[{index, kind, screenClass, rootType, widgetCount}]}` — an object, not a bare array (`AgentToolServiceImpl.java:121,128,611`) |
| `GET /ui/tree?scene=N[&maxDepth=M][&routePrefix=R][&slim=true]` | widget tree | nodes `{type, key, route, categories, children}`, the baseline serializer's shape; a depth-cut composite omits `children`; `slim` drops every `style-*` category (`AgentToolServiceImpl.java:134,659,665`) |
| `GET /ui/inspect?scene=N&route=R` | one element | `data{route, type, liveScenesVersion, key, categories, geometry, layout{margin, border, padding}, state, parentRoute, childRoutes}` (`AgentToolServiceImpl.java:191,720,740,770`) |
| `GET /ui/screenshot[?scene&route&pad&format]` | PNG of the frame or an element | a crop needs `scene`; `pad` defaults to 8; `format` `path` (default) or `base64` (still writes the file); `data{path, width, height}` (`ScreenshotServiceImpl.java:41,47,94`) |
| `GET /ui/export?scene=N[&all=true][&maxMarks=M][&format=F]` | numbered-box shot + manifest | `marks[]` maps `n` to `{route, type, key, text, boundsGui/Pixel, flags, parentRoute, clipped}`; default effectively interactive, `all` effectively visible; off-frame counted `omitted` (`AgentToolServiceImpl.java:228`) |
| `GET /jvm/threads[?stacks=true]` · `/jvm/memory` · `/jvm/perf` | JVM diagnostics | thread counts, deadlocks, `[{id, name, state, daemon, priority, clientThread}]` (+`stackTrace` with `stacks`); heap/non-heap, pools, GC, classes; fps, paused, screen, tick (`AgentToolServiceImpl.java:462,498,534`) |
| `POST /picker/start` · `POST /picker/cancel` · `GET /picker/status` | the element picker | status is `{active, stoppedReason, watchedScenes, skippedScenes, lastPick, history}`, history capped at 50 (`PickerServiceImpl.java:102,168,78`) |
| `POST /uitest/run` `{"selection": S}` | harness trigger | returns `{started, message, reportHint}` once the selection was accepted, needing a loaded world; verdict via the report (`UitestServiceImpl.java:53,73`) |
| `GET /uitest/report` | the last report | `{path, runId, selection, status, startedAt, finishedAt, durationMs, totals, scenarios[]}` (`UitestServiceImpl.java:111`) |
| `/cloudlib agent server start [port]` · `stop` · `status` · `pick` · `pick cancel` | switchboard | `start` with no port uses the property port; dev-only guard (`CloudLibAgentCommands.java:42,46,60,63`) |
| `-Dcloudlib.agent.server=true` · `-Dcloudlib.agent.port` · `-Dcloudlib.agent.out` | startup | auto-start at the client setup event, loopback only; port default 8790, `0` ephemeral, unreadable→8790 (`AgentToolsBootstrap.java:44,36,68`; `AgentPaths.java:20`) |
| `AgentRoutes.routeOf` / `resolve` | route grammar | key else `Type#index`, `/` joins root-to-leaf, a repeated sibling base gains `~n`, the root is `""` (`AgentRoutes.java:24,33,62,122`) |

## Minimal example

```bash
BASE=http://127.0.0.1:8790
curl -s "$BASE/scenes"                                     # scene indices live in data.scenes
curl -sG "$BASE/ui/tree" -d scene=0 -d maxDepth=2 -d slim=true
curl -s "$BASE/ui/export?scene=0"                          # annotated PNG + marks manifest
curl -s -X POST "$BASE/picker/start" -d '{}'                # the user hovers and clicks
curl -s "$BASE/picker/status"                               # data.lastPick.route and history
```

Six `agenttools` scenarios cover it: `agentService`, `agentHttp`, `agentHttpErrors`, `agentPicker`, `agentExport` and `devtoolsSnapshot`.

## Contracts & pitfalls

- One envelope: `{schema:1, ok, tick, data|error{code, message}}`; 404+NOT_FOUND an unknown path, 400 a malformed request, 500 an unexpected throw, while a domain failure stays 200 with `ok:false` (`AgentHttpServer.java:230,236,137`).
- The error codes are wire values: BAD_REQUEST, NOT_FOUND, STALE_SCENE, ROUTE_NOT_FOUND, NOT_RUNNING, TIMEOUT, INTERNAL (`AgentErrors.java:12,15,18,21,24,27,30`).
- The client thread must never call back into this server over HTTP — the handler is waiting on it (`AgentHttpServer.java:248,57,40`).
- Query decoding resolves `%XX` only — `+` stays literal, because a widget key may contain it — so percent-encode `#` and `+` yourself; the adapter uses `urllib.parse.urlencode` (`AgentHttpServer.java:358,380`).
- `/scenes` is the only call that refreshes the snapshot, so a scene-indexed route fired before it answers STALE_SCENE even on a live client; re-read `/scenes` after the set changes (`AgentToolServiceImpl.java:121`).
- Arming the picker opens a closed overlay and forces highlight on, then restores both on disarm; only screen-hosted scenes are watched, and the first fresh selection disarms it (`PickerServiceImpl.java:132,349,212,376`).
- `stoppedReason` says why an inactive picker stopped: `picked`, `cancelled`, `scenes-gone`, `arm-failed`, or `disarmed` — ESC and a click on empty space drop inspect mode without selecting, and the tick watcher ends the arming itself (`PickerServiceImpl.java:88,228`).
- Arming also raises the floating DevTools panel; its right-edge strip (~260 px by 80 %) swallows clicks until the pick (`PickerServiceImpl.java:132`).
- A pick's widget that left the tree yields `route:null` + `detached:true`; its crop lands under `shots/` and the history file is rewritten atomically (`PickerServiceImpl.java:243,317`).
- Artifacts resolve against the client's working directory: `build/cloudlib-agent/{agent-server.json, shots/, exports/, picks.json}`, overridden by `-Dcloudlib.agent.out`; under `runAgentClient` that root is `runs/agent` (`AgentPaths.java:20,25,30,35`; `build.gradle:105`).
- The discovery file holds `{port, pid}`; a clean stop — in-game or the game-shutting-down hook — deletes it, but a crash leaves it stale: probe `GET /health` first (`AgentServers.java:97,64`; `AgentToolsBootstrap.java:61`).
- An in-game uitest run writes `build/cloudlib-uitest` beside the same working directory (`runs/agent/build/cloudlib-uitest/report.json` under `runAgentClient`); a batch run pinning `-Dcloudlib.uitest.out` keeps that path (`UitestServiceImpl.java:95,100`; `RunConfig.java:155`).

## See also

- [05-capture-export.md](05-capture-export.md) the capture + serializer reused · [01-engine-sessions.md](01-engine-sessions.md) the runner behind the uitest bridge · [07-integration.md](07-integration.md) the dev-only mod and its isolation gate.
- MCP adapter and curl recipes: `tools/cloudlib-debug-mcp/README.md`.
- Library KB `../../docs/kb/_index.md` for the scene, widget and debug-overlay semantics the routes traverse.
