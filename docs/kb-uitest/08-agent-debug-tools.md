# Agent debug tools: HTTP, picker and the MCP adapter

> When-to-read: driving a running dev client from outside the game — the loopback HTTP server, the picker and the MCP adapter — or adding an endpoint.

## Mental model

The agent surface is a dev-only HTTP service (`AgentHttpServer`, a JDK HttpServer on 127.0.0.1) plus an out-of-game MCP adapter, both only in the `cloudlibuitest` mod. A handler thread never reads the game: every request hops onto the client thread and waits at most ten seconds. A scene index names a slot in a published snapshot of the live scenes, guarded by a version — an aged index is an error, not a guess. The picker arms each screen-hosted scene's debug overlay and turns the first hover-and-click into a route/type/bounds/screenshot artifact.

## Packages & imports

- `dev.vfyjxf.cloudlib.uitest.agent` — the service, its seams and its transport: `AgentToolService`/`AgentToolServiceImpl`, `AgentResult`/`AgentErrors`, `AgentRoutes` (the route grammar), `AgentHttpServer`, `AgentServers`/`AgentServerState`/`AgentToolsBootstrap`, `AgentPaths`, + picker/screenshot/export(`UiExport`/`MarkAnnotator`)/uitest impls.
- `dev.vfyjxf.cloudlib.uitest` — `CloudLibAgentCommands`, the in-game `/cloudlib agent ...` switchboard (07-integration.md owns the rest).

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `GET /health` | liveness | `data{gameState, currentScreen, fps, uptimeMs, server{port}}`; gameState MENU/IN_GAME/OFFLINE (`AgentToolServiceImpl.java:118,972`) |
| `GET /scenes` | the scene snapshot | `data{liveScenesVersion, scenes:[{index, kind, screenClass, rootType, widgetCount}]}` — an object, not a bare array (`AgentToolServiceImpl.java:133,140,785`) |
| `GET /ui/tree?scene=N[&maxDepth=M][&routePrefix=R][&slim=true]` | widget tree | nodes `{type, key, route, categories, children}`, the baseline serializer's shape; a depth-cut composite omits `children`; `slim` drops every `style-*` category (`AgentToolServiceImpl.java:146,833,839`) |
| `GET /ui/inspect?scene=N&route=R` | one element | `data{route, type, liveScenesVersion, key, categories, geometry, layout, state, parentRoute, childRoutes}` (`AgentToolServiceImpl.java:203,894,914,944`) |
| `GET /ui/screenshot[?scene&route&pad&format]` | PNG of the frame or an element | a crop needs `scene`; `pad` defaults to 8; `format` `path` (default) or `base64`; `data{path, width, height}` (`ScreenshotServiceImpl.java:41,47,94`) |
| `GET /ui/export?scene=N[&all=true][&maxMarks=M][&format=F]` | numbered-box shot + manifest | `marks[]` maps `n` to `{route, type, key, text, boundsGui/Pixel, flags, parentRoute, clipped}`; default effectively interactive, `all` effectively visible; off-frame counted `omitted` (`AgentToolServiceImpl.java:240`) |
| `GET /jvm/threads[?stacks=true]` · `/jvm/memory` · `/jvm/perf` | JVM diagnostics | thread counts, deadlocks, per-thread `{id,name,state,daemon,priority,clientThread}` (+`stackTrace`); heap/pools/GC/classes; fps/paused/screen/tick (`AgentToolServiceImpl.java:474,510,546`) |
| `GET /world/block?x&y&z` · `/world/entities[?radius=R]` · `/world/entity?id=N` · `/world/player` | world data | block id+`properties`+`blockEntity`; roster nearest-first (default 32, max 256); living adds health; entity adds rotation/customName/passengers/vehicle; player adds food/mode/hands; no level→NOT_RUNNING, unknown id→NOT_FOUND (`AgentToolServiceImpl.java:592,618,645,674`) |
| `POST /picker/start` · `POST /picker/cancel` · `GET /picker/status` | the element picker | status is `{active, stoppedReason, watchedScenes, skippedScenes, lastPick, history}`, history capped at 50 (`PickerServiceImpl.java:102,168,78`) |
| `POST /uitest/run` `{"selection": S}` | harness trigger | returns `{started, message, reportHint}`; needs a loaded world; verdict via the report (`UitestServiceImpl.java:53,73`) |
| `GET /uitest/report` | the last report | `{path, runId, selection, status, startedAt, finishedAt, totals, scenarios[]}` (`UitestServiceImpl.java:111`) |
| `/cloudlib agent server start [port]` · `stop` · `status` · `pick` · `pick cancel` | switchboard | `start` with no port uses the property port; dev-only guard (`CloudLibAgentCommands.java:42,46,60,63`) |
| `-Dcloudlib.agent.server=true` · `-Dcloudlib.agent.port` · `-Dcloudlib.agent.out` | startup | auto-start at the client setup event, loopback only; port default 8790, `0` ephemeral, unreadable→8790 (`AgentToolsBootstrap.java:44,36,68`; `AgentPaths.java:20`) |
| `AgentRoutes.routeOf` / `resolve` | route grammar | key else `Type#index`, `/` joins root-to-leaf, a repeated sibling base gains `~n`, the root is `""` (`AgentRoutes.java:24,33,62,122`) |

## Minimal example

```bash
BASE=http://127.0.0.1:8790
curl -s "$BASE/scenes"                       # scene indices live in data.scenes
curl -sG "$BASE/ui/tree" -d scene=0 -d slim=true
curl -s "$BASE/ui/export?scene=0"            # annotated PNG + marks
curl -s -X POST "$BASE/picker/start" -d '{}'  # the user hovers and clicks
curl -s "$BASE/picker/status"                # data.lastPick.route and history
```

Seven `agenttools` scenarios: `agentService`, `agentHttp`, `agentHttpErrors`, `agentPicker`, `agentExport`, `agentWorld`, `devtoolsSnapshot`.

## Contracts & pitfalls

- One envelope: `{schema:1, ok, tick, data|error{code, message}}`; 404+NOT_FOUND an unknown path, 400 a malformed request, 500 an unexpected throw, while a domain failure stays 200 with `ok:false`. Explicit nulls are serialized, never dropped. The client thread must never call back into this server — the handler is waiting on it (`AgentHttpServer.java:251,257,140,56,269`).
- The error codes are wire values: BAD_REQUEST, NOT_FOUND, STALE_SCENE, ROUTE_NOT_FOUND, NOT_RUNNING, TIMEOUT, INTERNAL (`AgentErrors.java:12,15,18,21,24,27,30`).
- Query decoding resolves `%XX` only — `+` stays literal, because a widget key may contain it — so percent-encode `#`/`+` yourself; the adapter uses `urlencode` (`AgentHttpServer.java:379,401`).
- A parameter that parses but is out of range (`radius`, `maxDepth`, `maxMarks`) is a service-level 200 BAD_REQUEST, not the route's 400 (`AgentToolServiceImpl.java:148,246,618`).
- `/scenes` is the only call that refreshes the snapshot, so a scene-indexed route fired first answers STALE_SCENE even live; re-read `/scenes` after the set changes (`AgentToolServiceImpl.java:133`).
- Arming the picker opens a closed overlay, forces highlight on and raises the floating DevTools panel (its right-edge strip swallows clicks); disarm restores all three; only screen-hosted scenes are watched and the first fresh selection disarms (`PickerServiceImpl.java:132,349,212,376`).
- `stoppedReason` says why an inactive picker stopped: `picked`, `cancelled`, `scenes-gone`, `arm-failed`, or `disarmed` — ESC or a click on empty space drops inspect mode without selecting; the watcher ends the arming (`PickerServiceImpl.java:88,228`).
- A pick on a widget that left the tree yields `route:null`+`detached:true`; the crop lands under `shots/`, the history rewritten atomically (`PickerServiceImpl.java:243,317`).
- Artifacts resolve against the client's working directory: `build/cloudlib-agent/{agent-server.json, shots/, exports/, picks.json}`, overridden by `-Dcloudlib.agent.out`; under `runAgentClient` that root is `runs/agent` (`AgentPaths.java:20,25,30,35`; `build.gradle:105`).
- The discovery file holds `{port, pid}`; a clean stop — in-game or the game-shutting-down hook — deletes it — a crash leaves it stale: probe /health first (`AgentServers.java:97,64`; `AgentToolsBootstrap.java:61`).
- An in-game uitest run writes `build/cloudlib-uitest` beside the working directory; `-Dcloudlib.uitest.out` pins it (`UitestServiceImpl.java:95,100`; `RunConfig.java:155`).

## See also

- [05-capture-export.md](05-capture-export.md) the capture + serializer reused · [01-engine-sessions.md](01-engine-sessions.md) the runner · [07-integration.md](07-integration.md) the dev-only mod.
- MCP adapter and curl recipes: `tools/cloudlib-debug-mcp/README.md`.
- Library KB `../../docs/kb/_index.md` for the scene, widget and debug-overlay semantics the routes traverse.
