# Agent debug tools: HTTP, picker and the MCP adapter

> When-to-read: driving a running dev client from outside the game — the loopback HTTP server, the picker and the MCP adapter — or adding an endpoint.

## Mental model

The agent surface is a dev-only HTTP service (`AgentHttpServer`, a JDK HttpServer on 127.0.0.1) plus an out-of-game MCP adapter, both only in the `cloudlibuitest` mod. A handler thread never reads the game: every request hops onto the client thread and waits at most ten seconds. A scene index names a slot in a published snapshot of the live scenes, guarded by a version, so an aged index is an error rather than a guess. The picker arms each screen-hosted scene's debug overlay and turns the first hover-and-click into a route/type/bounds/screenshot artifact.

## Packages & imports

- `dev.vfyjxf.cloudlib.uitest.agent` — the service, its seams and its transport: `AgentToolService`/`AgentToolServiceImpl`, `AgentResult`/`AgentErrors`, `AgentRoutes` (the route grammar), `AgentHttpServer`, `AgentServers`/`AgentServerState`/`AgentToolsBootstrap`, `AgentPaths`, `AgentServices`, plus the picker, screenshot, export (`UiExport`/`MarkAnnotator`) and uitest implementations.
- `dev.vfyjxf.cloudlib.uitest` — `CloudLibAgentCommands`, the in-game `/cloudlib agent ...` switchboard (07-integration.md owns the rest of that root).

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `GET /health` | liveness and identity | `data{gameState, currentScreen, fps, uptimeMs, server{port}}`; `gameState` is MENU, IN_GAME or OFFLINE (`AgentToolServiceImpl.java:92,472`) |
| `GET /scenes` | the scene snapshot | `data{liveScenesVersion, scenes:[{index, kind, screenClass, rootType, widgetCount}]}` — an object, not a bare array (`AgentToolServiceImpl.java:107,114,283`) |
| `GET /ui/tree?scene=N[&maxDepth=M][&routePrefix=R][&slim=true]` | widget tree | nodes `{type, key, route, categories, children}`, the baseline serializer's shape; a depth-cut composite omits `children`; `slim` drops every `style-*` category (`AgentToolServiceImpl.java:125,532,538`) |
| `GET /ui/inspect?scene=N&route=R` | one element | `data{route, type, liveScenesVersion, key, categories, geometry{absoluteBounds, visible, interactive}, layout{margin, border, padding} floats, state{focused, hovered, focusable, dragging}, parentRoute, childRoutes}` (`AgentToolServiceImpl.java:182,595,615,645`) |
| `GET /ui/screenshot[?scene&route&pad&format]` | PNG of the frame or an element | a crop needs `scene`; `pad` defaults to 8; `format` is `path` (default) or `base64`, which still writes the file and adds `base64`; `data{path, width, height}` (`ScreenshotServiceImpl.java:41,47,94`) |
| `GET /ui/export?scene=N[&all=true][&maxMarks=M][&format=F]` | numbered-box shot + manifest | the frame PNG with a numbered badge per eligible widget; `marks[]` maps `n` to `{route, type, key, text, boundsGui, boundsPixel, visible/interactive/focused/zIndex, parentRoute, clipped}`; default effectively interactive, `all` effectively visible; off-frame counted `omitted`; coincident boxes shift badges apart (`AgentToolServiceImpl.java:219`) |
| `POST /picker/start` · `POST /picker/cancel` · `GET /picker/status` | the element picker | any body is ignored; status is `{active, watchedScenes, skippedScenes, lastPick, history}` with `history` capped at 50 (`PickerServiceImpl.java:93,153,70`) |
| `POST /uitest/run` `{"selection": S}` | harness trigger | returns `{started, message, reportHint}` once the selection was accepted, needing a loaded world; the verdict comes from the report (`UitestServiceImpl.java:53,73`) |
| `GET /uitest/report` | the last report | `{exists, path, runId, selection, status, startedAt, finishedAt, durationMs, totals, scenarios:[{name, status, durationMs}]}` (`UitestServiceImpl.java:111`) |
| `/cloudlib agent server start [port]` · `stop` · `status` · `pick` · `pick cancel` | in-game switchboard | `start` with no port uses the property port; dev-only guard (`CloudLibAgentCommands.java:42,46,60,63`) |
| `-Dcloudlib.agent.server=true` · `-Dcloudlib.agent.port` · `-Dcloudlib.agent.out` | startup | auto-start at the client setup event, loopback only; port default 8790, `0` ephemeral, unreadable→8790 (`AgentToolsBootstrap.java:43,35,61`; `AgentPaths.java:20`) |
| `AgentRoutes.routeOf` / `resolve` | route grammar | key else `Type#index`, `/` joins root-to-leaf, a repeated sibling base gains `~n`, the root is `""` (`AgentRoutes.java:16,33,62,116`) |

## Minimal example

```bash
BASE=http://127.0.0.1:8790
curl -s "$BASE/health"
curl -s "$BASE/scenes"                                     # scene indices live in data.scenes
curl -sG "$BASE/ui/tree" -d scene=0 -d maxDepth=2 -d slim=true
curl -s "$BASE/ui/export?scene=0"                          # annotated PNG + marks manifest
curl -s -X POST "$BASE/picker/start" -d '{}'                # the user hovers and clicks
curl -s "$BASE/picker/status"                               # data.lastPick.route and history
```

Five `agenttools` scenarios cover it: `agentService`, `agentHttp`, `agentPicker`, `agentExport` and `devtoolsSnapshot`.

## Contracts & pitfalls

- One envelope: `{schema:1, ok, tick, data|error{code, message}}`; 404 is an unknown path, 400 a malformed request, 500 an unexpected throw, while a domain failure stays 200 with `ok:false` (`AgentHttpServer.java:146,218,137`).
- The error codes are wire values: BAD_REQUEST, STALE_SCENE, ROUTE_NOT_FOUND, NOT_RUNNING, TIMEOUT, INTERNAL (`AgentErrors.java:12,15,18,21,24,27`).
- Never let a handler touch the game: it schedules on the client thread and waits 10 s, and the client thread must never call back into this server over HTTP (`AgentHttpServer.java:221,56,40`).
- Query decoding resolves `%XX` only — `+` stays literal, because a widget key may contain it — so percent-encode `#` and `+` in hand-written curl; the adapter uses `urllib.parse.urlencode` (`AgentHttpServer.java:348,331`).
- A scene index is valid only against the snapshot `/scenes` published; the tree and a routed `/ui/screenshot` answer STALE_SCENE after the list changes, so re-read `/scenes` first (`AgentToolServiceImpl.java:254`; `ScreenshotServiceImpl.java:119`).
- Arming the picker opens a closed overlay and forces highlight on, then restores both on disarm; only screen-hosted scenes are watched, and the first fresh selection disarms it (`PickerServiceImpl.java:121,319,196,346`).
- Arming also raises the floating DevTools panel when closed: it covers a right-edge strip (~260 px by 80 %) whose clicks are swallowed until the pick, without changing scene layout (`PickerServiceImpl.java:122`).
- A pick names a stable route plus a cropped shot under `shots/`; a widget that left the tree yields `route:null` with `detached:true`; the history file is rewritten atomically (`PickerServiceImpl.java:213,287`).
- Artifacts resolve against the client's working directory: `build/cloudlib-agent/{agent-server.json, shots/, exports/, picks.json}`, overridden by `-Dcloudlib.agent.out`; under `runAgentClient` that root is `runs/agent` (`AgentPaths.java:20,25,30,35`; `build.gradle:105`).
- The discovery file holds `{port, pid}` and only the in-game `stop` deletes it, so any other exit leaves it stale: probe `GET /health` before trusting it (`AgentServers.java:91,58,65`).
- An in-game uitest run writes `build/cloudlib-uitest` beside the same working directory (`runs/agent/build/cloudlib-uitest/report.json` under `runAgentClient`); a batch run pinning `-Dcloudlib.uitest.out` keeps that path (`UitestServiceImpl.java:95,100`; `RunConfig.java:155`).

## See also

- [05-capture-export.md](05-capture-export.md) the frame capture and tree serializer this surface reuses · [01-engine-sessions.md](01-engine-sessions.md) the runner and config behind the uitest bridge · [07-integration.md](07-integration.md) the dev-only mod and its isolation gate.
- MCP adapter and curl recipes: `tools/cloudlib-debug-mcp/README.md` — its subtool registry is where a future jvm/world namespace attaches.
- Library KB `../../docs/kb/_index.md` for the scene, widget and debug-overlay semantics the routes traverse.
