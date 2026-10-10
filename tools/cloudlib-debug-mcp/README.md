# cloudlib-debug-mcp

A Model Context Protocol (MCP) adapter for the CloudLib in-game UI debugger.

It is a single, dependency-free Python 3 script (`server.py`, stdlib only) that speaks MCP over
stdio and proxies every call to the dev-only agent HTTP server running inside a Minecraft client.
That gives an MCP host — kimi-code, Cursor, Claude Desktop, anything else — first-class tools for
reading the live CloudLib UI tree, inspecting single widgets, taking screenshots, letting a human
click the element they mean, and driving the UI test harness.

```
MCP host ──stdio JSON-RPC──► server.py ──HTTP JSON──► cloudlibuitest mod (in-game)
                                                      127.0.0.1:8790, dev-only
```

The HTTP side is the frozen contract from the agent-tools plan, section 4. This adapter adds no
behaviour of its own: each tool maps its arguments onto one request and returns the JSON envelope.

## Requirements

- Python 3.8+ (tested with the system `python3`); standard library only, nothing to install.
- A running client with the harness mod loaded — i.e. the `agentClient` run:

```bash
cd CloudLib-Agent
./gradlew runAgentClient                 # boots a dev client and starts the server on 8790
./gradlew runAgentClient -PclAgentPort=8791   # if 8790 is taken
```

The in-game equivalent, for a client you already have open, is `/cloudlib agent server start`.
The server binds 127.0.0.1 only.

## Registering it with an MCP host

Use an absolute path to `server.py`; hosts do not expand `~` or relative paths reliably. The
`env` block is optional (the URL below is also the default) but it is what you change when the
server picked a non-default port.

### Generic JSON (the `mcpServers` shape most hosts accept)

```json
{
  "mcpServers": {
    "cloudlib-debug": {
      "command": "python3",
      "args": ["/absolute/path/to/CloudLib-Agent/tools/cloudlib-debug-mcp/server.py"],
      "env": { "CLOUDLIB_DEBUG_URL": "http://127.0.0.1:8790" }
    }
  }
}
```

### kimi-code

Edit `~/.kimi-code/mcp.json` (same `mcpServers` object as above):

```json
{
  "mcpServers": {
    "cloudlib-debug": {
      "command": "/usr/bin/python3",
      "args": ["/Users/you/ProjectDir/CloudMods-Inworld/CloudLib-Agent/tools/cloudlib-debug-mcp/server.py"],
      "env": { "CLOUDLIB_DEBUG_URL": "http://127.0.0.1:8790" }
    }
  }
}
```

Restart the host (or reload its MCP servers) and the fifty-one `cloudlib_*` tools appear.

### Cursor

Project config `.cursor/mcp.json` (or the user-level `~/.cursor/mcp.json`):

```json
{
  "mcpServers": {
    "cloudlib-debug": {
      "command": "python3",
      "args": ["/absolute/path/to/CloudLib-Agent/tools/cloudlib-debug-mcp/server.py"]
    }
  }
}
```

Note: keep `.cursor/` out of the CloudLib-Agent repo — it is not tracked there.

### Claude Desktop

`~/Library/Application Support/Claude/claude_desktop_config.json` (macOS) — same `mcpServers`
shape as the generic snippet. Restart Claude Desktop after editing.

### VS Code (Copilot / MCP)

VS Code uses a `servers` key instead of `mcpServers`; put this in your user profile rather than
the repo (`.vscode/` is gitignored here):

```json
{
  "servers": {
    "cloudlib-debug": {
      "type": "stdio",
      "command": "python3",
      "args": ["/absolute/path/to/CloudLib-Agent/tools/cloudlib-debug-mcp/server.py"]
    }
  }
}
```

## Tools

Each tool takes a JSON object of arguments (some are required — see the table) that is mapped
straight onto query parameters (GET) or a JSON body (POST). Every result is the raw HTTP envelope
(`{schema, ok, tick, data}`) pretty-printed as text.

| MCP tool | HTTP call | Arguments |
| --- | --- | --- |
| `cloudlib_health` | `GET /health` | — |
| `cloudlib_scenes` | `GET /scenes` | — |
| `cloudlib_ui_tree` | `GET /ui/tree` | `scene` (required), `maxDepth`, `routePrefix`, `slim` (default **true** here) |
| `cloudlib_ui_inspect` | `GET /ui/inspect` | `scene` (required), `route` (required) |
| `cloudlib_ui_screenshot` | `GET /ui/screenshot` | `scene`, `route`, `pad`, `format` (`path`\|`base64`) |
| `cloudlib_ui_export` | `GET /ui/export` | `scene` (required), `all`, `maxMarks` |
| `cloudlib_ui_snapshot` | `POST /ui/snapshot` | `scene` (required), `name`, `scope`, `token` |
| `cloudlib_ui_snapshots` | `GET /ui/snapshots` | `scope`, `token` |
| `cloudlib_ui_diff` | `GET /ui/diff` | `a` (required), `b` (required), `scope`, `token` |
| `cloudlib_ui_snapshot_remove` | `POST /ui/snapshot/remove` | `name` (required), `scope`, `token` |
| `cloudlib_pick_start` | `POST /picker/start` | — |
| `cloudlib_pick_status` | `GET /picker/status` | — |
| `cloudlib_pick_cancel` | `POST /picker/cancel` | — |
| `cloudlib_uitest_run` | `POST /uitest/run` | `selection` (required) |
| `cloudlib_uitest_report` | `GET /uitest/report` | — |
| `cloudlib_jvm_threads` | `GET /jvm/threads` | `stacks` (default `false`) |
| `cloudlib_jvm_memory` | `GET /jvm/memory` | — |
| `cloudlib_jvm_perf` | `GET /jvm/perf` | — |
| `cloudlib_world_block` | `GET /world/block` | `x` (required), `y` (required), `z` (required) |
| `cloudlib_world_entities` | `GET /world/entities` | `radius` (number; default 32, max 256) |
| `cloudlib_world_entity` | `GET /world/entity` | `id` (required) |
| `cloudlib_world_player` | `GET /world/player` | — |
| `cloudlib_debug_scope_open` | `POST /debug/scope` | `name`, `ttlSeconds` (default 600, 0 = never, max 3600) |
| `cloudlib_debug_scope_close` | `POST /debug/scope/close` | `scope` (required), `token` (required) |
| `cloudlib_debug_scopes` | `GET /debug/scopes` | — |
| `cloudlib_debug_attach` | `POST /debug/attach` | `scope`, `token` |
| `cloudlib_debug_detach` | `POST /debug/detach` | `scope`, `token` |
| `cloudlib_debug_status` | `GET /debug/status` | `scope`, `token` |
| `cloudlib_debug_breakpoint_add` | `POST /debug/breakpoint` | `className` (required), `line`, `method`, `hold` (default `false`), `condition`, `log`, `logHit`, `scope`, `token` |
| `cloudlib_debug_breakpoint_remove` | `POST /debug/breakpoint/remove` | `id` (required), `scope`, `token` |
| `cloudlib_debug_breakpoints` | `GET /debug/breakpoints` | `scope`, `token` |
| `cloudlib_debug_exception` | `POST /debug/exception` | `className` (required; name, `com.foo.*` glob or substring), `caught` (default `false`), `uncaught` (default `true`), `hold` (default `false`), `scope`, `token` |
| `cloudlib_debug_exception_remove` | `POST /debug/exception/remove` | `id` (required), `scope`, `token` |
| `cloudlib_debug_exceptions` | `GET /debug/exceptions` | `scope`, `token` |
| `cloudlib_debug_watchpoint_add` | `POST /debug/watchpoint` | `className` (required), `field` (required), `access`, `modify`, `scope`, `token` |
| `cloudlib_debug_watchpoint_remove` | `POST /debug/watchpoint/remove` | `id` (required), `scope`, `token` |
| `cloudlib_debug_watchpoints` | `GET /debug/watchpoints` | `scope`, `token` |
| `cloudlib_debug_events` | `GET /debug/events` | `after` (cursor seq), `limit` (default 200, max 500), `scope`, `token` |
| `cloudlib_debug_frames` | `GET /debug/frames` | `event` (required; seq), `scope`, `token` |
| `cloudlib_debug_resume` | `POST /debug/resume` | `scope`, `token` |
| `cloudlib_debug_eval` | `POST /debug/eval` | `expression` (required), `threadId`, `frame`, `allowInvoke` (default `false`), `compile` (default `false`), `scope`, `token` |
| `cloudlib_debug_track_add` | `POST /debug/track` | `name` (required), `root` (required), `path`, `fieldOnly`, `scope`, `token` |
| `cloudlib_debug_track_remove` | `POST /debug/track/remove` | `name` (required), `scope`, `token` |
| `cloudlib_debug_tracks` | `GET /debug/tracks` | `scope`, `token` |
| `cloudlib_net_tap` | `POST /net/tap` | `types` (required; id or `prefix:*`), `decode` (default `false`), `scope`, `token` |
| `cloudlib_net_tap_remove` | `POST /net/tap/remove` | `id` (required), `scope`, `token` |
| `cloudlib_net_taps` | `GET /net/taps` | `scope`, `token` |
| `cloudlib_net_packets` | `GET /net/packets` | `after` (cursor seq), `type` (prefix), `direction` (`clientbound`\|`serverbound`), `limit` (default 200, max 500), `scope`, `token` |
| `cloudlib_net_stats` | `GET /net/stats` | `scope`, `token` |
| `cloudlib_expose_sessions` | `GET /expose/sessions` | `scope`, `token` |
| `cloudlib_expose_values` | `GET /expose/values` | `kindId`, `after` (cursor seq), `limit` (default 200), `scope`, `token` |

`cloudlib_jvm_threads` lists the live threads (counts, deadlocked ids, and per-thread
`id`/`name`/`state`/`daemon`/`priority`/`clientThread`); `stacks=true` adds each thread's full
`stackTrace` and can return a very large payload, so use it only when you need the frames.
`cloudlib_jvm_memory` returns heap/non-heap usage, every memory pool, the GC counters, class-loading
totals and `jvmUptimeMs`. `cloudlib_jvm_perf` returns frame-level health (`fps`, `paused`,
`gameState`, `currentScreen`, `gameTime`) — reach for the `cloudlib_jvm_*` trio when the UI looks
frozen and you need to tell a stalled client thread from GC pressure.

The `cloudlib_world_*` quartet reads the loaded world: `cloudlib_world_block(x, y, z)` returns the
block id, its state `properties` and the `blockEntity` (or `null`); `cloudlib_world_entities(radius)`
lists the entities around the player (`playerPos`, the radius used, `count` and per-entity
`id`/`uuid`/`type`/`name`/`pos`/`distance`, plus `health`/`maxHealth` for living entities) sorted by
distance — its `entities[].id` is what `cloudlib_world_entity(id)` takes, which adds
`yaw`/`pitch`/`onGround`/`customName`/`passengers`/`vehicle`; `cloudlib_world_player()` returns the
local player (`pos`, angles, `onGround`, health, `foodLevel`/`saturation`/`xpLevel`, `gameMode` and
the `mainHand`/`offHand` stacks). All four need a loaded world and answer `NOT_RUNNING` without one;
an unknown entity id answers `NOT_FOUND`.

The `cloudlib_debug_*` group drives the in-process JVM debugger and is split in two halves with
different requirements. The session half needs `cloudlib_debug_attach` first (idempotent; it connects
to the JDWP listener this JVM was launched with — port from the `cloudlib.debug.jdwpPort` system
property, default 8791) and answers `NOT_RUNNING` for every session-bound call until then:
`cloudlib_debug_status`, `cloudlib_debug_breakpoint_add` / `_remove` / `cloudlib_debug_breakpoints`,
`cloudlib_debug_exception` / `_remove` / `cloudlib_debug_exceptions`,
`cloudlib_debug_watchpoint_add` / `_remove` / `cloudlib_debug_watchpoints`,
`cloudlib_debug_events`, `cloudlib_debug_frames`, `cloudlib_debug_resume` and `cloudlib_debug_eval`.
A breakpoint or watchpoint returns `{id, state}` with `state` `PENDING` until the target class loads,
`ARMED` once bound and `FAILED` with an `error` when it loaded but could not be resolved; a line
breakpoint needs the class to carry line-number information, and a watchpoint needs at least one of
`access`/`modify`.
A breakpoint can also carry `condition` (a boolean expression evaluated per hit — the hit is recorded
only when it is true), `log` (a message template whose `{expression}` placeholders are rendered once
per hit; a logging breakpoint never suspends) and `logHit` (record a `hit at class.method:line` per
hit). `cloudlib_debug_exception` breaks on *throws* rather than on a line, so it arms at once and is
never `PENDING`: `className` names the **thrown** exception's type — a class name, a `com.foo.*` glob
or a bare substring — and `caught`/`uncaught` choose which throws are reported (`uncaught` defaults
true, `caught` false). The name is matched against the thrown type in two layers, because a JDI
exception-request class filter would restrict the throw *location*'s class instead: an exception
class that is already loaded goes to the VM as the request's own thrown-type filter (subclasses
included), while a glob or a not-yet-loaded name is matched on the event against the thrown type's
name. `hold=true` keeps the hitting (or throwing)
thread suspended (so a hold on the client thread stalls the game) until `cloudlib_debug_resume` —
read its snapshot with `cloudlib_debug_frames` first, or evaluate expressions in its frame with
`cloudlib_debug_eval`. `cloudlib_debug_events`
is a cursor poll: pass the previous `latestSeq` as `after` (the log is a bounded ring buffer), with
`limit` defaulting to 200 and capped at 500. The reflection half — `cloudlib_debug_track_add` /
`_remove` / `cloudlib_debug_tracks` — polls a value path once per client tick and appends a `track`
event on change; `fieldOnly=true` walks declared fields only and refuses getters, so sampling has
zero behavioural side effects, and every change after the first carries `deltaMs` (milliseconds
since that tracker's previous change). It needs **no** session and survives a detach.
`cloudlib_debug_detach` releases this scope's hold and, once no scope holds it, disconnects and
forgets the probes and event log.

`cloudlib_debug_eval(expression, threadId?, frame?, allowInvoke?, compile?)` evaluates an expression
against a **held (parked) thread's frame**, so a hold breakpoint — `hold=true` on a breakpoint or on
an exception breakpoint — must have hit first; with nothing parked it answers `NOT_RUNNING`, and
`cloudlib_debug_resume` releases the thread afterwards. Locals and `this` come from the frame and
field reads ignore Java access control, so private members are in reach. `allowInvoke` permits real
method calls in the game JVM (they run live code, so leave it false unless the call is what you are
studying); `compile` forces the javac snippet tier, which is what supports lambdas and method
references (an expression containing either switches tiers on its own). `threadId` and `frame` pick
which parked thread and how deep in its stack to evaluate.

**Scopes — the concurrency discipline.** The debugger is one JVM-wide resource (one probe registry,
one tracker map, one event ring, one session), but several callers — a main agent and its
subagents — may share the one dev client. Without isolation a `detach` by one caller disposes the
session everyone is using and a `remove` can delete another's probe. So each caller that works
concurrently opens its own scope with
`cloudlib_debug_scope_open` and then **passes that `scope` and `token` on every later debug call**:

- `cloudlib_debug_scope_open` returns `{scope, name, token, ttlSeconds}`. **The token is returned
  exactly once** — `cloudlib_debug_scopes` never lists it — so a caller that loses it can no longer
  act in that scope. `ttlSeconds` defaults to 600, `0` means never, and anything above 3600 is
  clamped down to it; a scope that stops being touched is reclaimed automatically along with its
  probes and trackers.
- With scope+token, list and event calls (`status`, `breakpoints`, `exceptions`, `watchpoints`,
  `events`, `frames`, `tracks`) return **only that scope's** resources and events; removing or
  inspecting another scope's resource answers `NOT_FOUND`, never a distinct "forbidden".
- `attach`/`detach` are reference-counted per scope: one scope's detach releases only its own hold,
  and the session is really disconnected only once every holder has detached or closed.
  `resume` with a scope releases only threads its own probes held; without one it releases every
  held thread.
- `cloudlib_debug_scope_close` (both arguments required; a wrong token is `NOT_FOUND`, and the
  implicit default scope 0 cannot be closed) removes that scope's probes and trackers and releases
  its attach hold — the tidy way to end a subagent's debugging.
- Omitting `scope` and `token` acts on the shared **default scope 0**, which never expires. That is
  the pre-scope behaviour and the right choice for a single caller; the adapter omits both from the
  query/body when unset, so an unscoped call is byte-for-byte the old request.

Two more namespaces take that same optional `scope`/`token` pair, and the snapshot tools join `ui`:

- **`cloudlib_net_*` — CloudLib payload traffic.** `cloudlib_net_tap(types, decode?)` starts
  capturing; `types` is a list of `ResourceLocation` patterns, each an exact id or a prefix ending
  in `*` (e.g. `cloudlib:*`), and `decode=true` also renders each payload's body into its events.
  `cloudlib_net_packets(after, type?, direction?, limit?)` polls the capture with a cursor —
  pass the previous `latestSeq` as `after`, filter by type prefix and/or
  `clientbound`/`serverbound`, `limit` defaults to 200 and is capped at 500 — and
  `cloudlib_net_stats` answers per-type counters. `cloudlib_net_taps` lists and
  `cloudlib_net_tap_remove(id)` drops this scope's taps; another scope's tap is `NOT_FOUND`.
- **`cloudlib_expose_*` — the client's expose sessions, read-only.** `cloudlib_expose_sessions`
  returns the live sessions (`kindId`, `locator`, `state`, `generation`, `wanted`, `granted`, and the
  current rendered value per granted channel), an empty array when nothing is subscribed, and
  `cloudlib_expose_values(after, kindId?, limit?)` returns the value-change history with the same
  cursor convention. This surface is deliberately **global**: the scope pair is validated but does
  not filter the answer, because an expose session belongs to the subject it mirrors and not to a
  caller.
- **`cloudlib_ui_snapshot*` / `cloudlib_ui_diff` — widget-tree captures.** `cloudlib_ui_snapshot`
  stores the unfiltered tree of a scene under a name (`snap-<n>` by default; same name overwrites),
  `cloudlib_ui_snapshots` lists them, `cloudlib_ui_diff(a, b)` returns `added`/`removed` routes and
  per-route `changed` fields between two captures, and `cloudlib_ui_snapshot_remove` frees one.
  Snapshots are owned by the calling scope, so another scope can see neither the capture nor the
  diff; a missing or foreign name is `NOT_FOUND`.

`cloudlib_ui_screenshot` with `format=base64` also emits the pixels as a native MCP **image**
content block (the giant base64 string is elided from the JSON text block) so a vision-capable
host can look at the UI directly. The PNG file is still written either way, under
`build/cloudlib-agent/shots/` relative to the client's working directory
(`runs/agent/build/cloudlib-agent/shots/` for `runAgentClient`).

`cloudlib_ui_export` is the "find a widget visually" tool: it always requests `format=base64`, so
it returns the frame PNG with a numbered badge drawn on each marked widget as an MCP **image**
block, plus the manifest as JSON text (`data.image.base64` is stripped from that text — the pixels
are already the image block). Each `data.marks[]` entry's `n` is the badge number on the picture and
its `route` is what `cloudlib_ui_inspect` takes, which is the intended loop: one vision call to
locate the widget, then reference it by route. By default only interactive widgets are marked; pass
`all=true` to annotate every visible widget. `maxMarks` caps the manifest (the leftover is counted
in `data.omitted`). The manifest also carries `data.frame`
(`pixelWidth`/`pixelHeight`/`guiWidth`/`guiHeight`/`scaleX`/`scaleY`) and `data.image`
(`path`/`width`/`height`) for mapping between GUI and pixel coordinates.

`cloudlib_ui_tree` nodes are `{type, key, route, categories, children}`; geometry, layout and state
flags come from `cloudlib_ui_inspect`, not the tree dump. `slim` defaults to **true** in the adapter
(the server's own default is `false`): it drops every `style-*` category from every node, which is
the bulk of a tree's size. Pass `slim=false` when you need the style categories.

Recommended flow: `cloudlib_health` → `cloudlib_scenes` → `cloudlib_ui_tree` →
`cloudlib_ui_inspect` → `cloudlib_ui_screenshot`, `cloudlib_ui_export` when you need to find a
widget in the picture, and `cloudlib_pick_start` → poll `cloudlib_pick_status` →
`cloudlib_pick_cancel` when you need a human to point at an element.

### Error behaviour

Never a crash: a transport failure, a non-200 status, a non-JSON body, or a game-side `ok=false`
envelope all come back as an MCP tool error (`isError: true`) whose text explains the reason and
what to do next (usually "start `runAgentClient` first").

## curl recipes

Every endpoint the adapter uses, directly. `BASE` is the agent server root.

```bash
BASE=http://127.0.0.1:8790
```

**Health — is the client up?**

```bash
curl -s "$BASE/health" | python3 -m json.tool
# {"schema":1,"ok":true,"tick":1234,"data":{"gameState":"IN_GAME","currentScreen":"...","fps":120,
#  "uptimeMs":45000,"server":{"port":8790}}}
```

`gameState` is `MENU` (no world loaded), `IN_GAME` (in a world) or `OFFLINE` (no client at all).

**Scenes — the `sceneRef` index used everywhere else**

```bash
curl -s "$BASE/scenes" | python3 -m json.tool
# {"schema":1,"ok":true,"tick":1234,"data":{"liveScenesVersion":7,
#  "scenes":[{"index":0,"kind":"screen","screenClass":"...","rootType":"...","widgetCount":42}, ...]}}
```

`/scenes` returns an object, not a bare array: read `data.scenes`, and keep `data.liveScenesVersion`
beside the index you take — an index from an older snapshot is the `STALE_SCENE` case below.

**Widget tree** (use `maxDepth`/`routePrefix` for large screens)

```bash
curl -sG "$BASE/ui/tree" -d scene=0 -d maxDepth=3 | python3 -m json.tool
curl -sG "$BASE/ui/tree" -d scene=0 --data-urlencode "routePrefix=Inventory#0/Panel#1" | python3 -m json.tool
curl -sG "$BASE/ui/tree" -d scene=0 -d slim=true | python3 -m json.tool   # drop style-* (adapter default)
```

**Inspect one widget** — always percent-encode the route. A raw `#` starts a URL fragment and would
hide the rest of the route from the server, and the server decodes `%XX` only: a `+` in a route is a
literal plus, never a space. The adapter quotes every value for you; by hand use `--data-urlencode`
(or write `%23` for `#`, `%2F` for `/`, `%2B` for `+`).

```bash
curl -sG "$BASE/ui/inspect" \
     -d scene=0 \
     --data-urlencode "route=Inventory#0/Panel#1/Button#0~1" | python3 -m json.tool
```

**Screenshot** — whole frame, or cropped to an element

```bash
curl -sG "$BASE/ui/screenshot" -d scene=0 | python3 -m json.tool
curl -sG "$BASE/ui/screenshot" -d scene=0 --data-urlencode "route=Inventory#0" -d pad=12 | python3 -m json.tool
curl -sG "$BASE/ui/screenshot" -d format=base64 -o shot.json        # inline pixels; the PNG file is still written
python3 -c "import json,base64;open('shot.png','wb').write(base64.b64decode(json.load(open('shot.json'))['data']['base64']))"
```

**Export** — badge-annotated frame plus a manifest mapping each badge to a route

```bash
curl -sG "$BASE/ui/export" -d scene=0 -d format=base64 -o export.json
curl -sG "$BASE/ui/export" -d scene=0 -d all=true -d maxMarks=40 -o export.json   # every visible widget
python3 -c "import json,base64;d=json.load(open('export.json'))['data'];open('export.png','wb').write(base64.b64decode(d['image']['base64']));print([m['n'] for m in d['marks']][:10], d['markCount'], d['omitted'])"
```

**Picker** — let a human click the element they mean

```bash
curl -s -X POST "$BASE/picker/start" -H 'Content-Type: application/json' -d '{}' | python3 -m json.tool
# an empty body works too:  curl -s -X POST "$BASE/picker/start"
# user hovers (highlight) and clicks; the click does not reach the UI
curl -s "$BASE/picker/status" | python3 -m json.tool
# {"...","data":{"active":true,
#   "watchedScenes":[{"kind":"screen","rootType":"...","identityHash":123456}],
#   "skippedScenes":[{"kind":"screen","rootType":"...","identityHash":0,"reason":"..."}],
#   "lastPick":{"route":"...","type":"...","bounds":{...},"screenshotPath":"...","atMs":0},
#   "history":[...]}}
curl -s -X POST "$BASE/picker/cancel" -H 'Content-Type: application/json' -d '{}' | python3 -m json.tool
```

Arming also raises the scene's floating DevTools panel if it was closed; it covers a strip on the
right of the screen (roughly 260 px wide, 80 % tall) and swallows clicks there until the pick, so
aim left of it.

**UI test harness**

```bash
curl -s -X POST "$BASE/uitest/run" -H 'Content-Type: application/json' \
     -d '{"selection":"group:smoke"}' | python3 -m json.tool
curl -s "$BASE/uitest/report" | python3 -m json.tool     # totals + per-scenario status + file path
```

**JVM health** — threads, memory and frame timing

```bash
curl -sG "$BASE/jvm/threads" | python3 -m json.tool
curl -sG "$BASE/jvm/threads" -d stacks=true -o threads.json   # full stack traces; very large
curl -sG "$BASE/jvm/memory" | python3 -m json.tool
curl -sG "$BASE/jvm/perf" | python3 -m json.tool
```

**World** — one block, nearby entities and the local player (needs a loaded world)

```bash
curl -sG "$BASE/world/block" -d x=0 -d y=64 -d z=0 | python3 -m json.tool
curl -sG "$BASE/world/entities" | python3 -m json.tool                    # default radius 32
curl -sG "$BASE/world/entities" -d radius=12.5 | python3 -m json.tool     # capped at 256
curl -sG "$BASE/world/entity" -d id=42 | python3 -m json.tool             # unknown id → NOT_FOUND
curl -sG "$BASE/world/player" | python3 -m json.tool
```

**Debugger** — attach first, then set probes and poll their events

```bash
curl -s -X POST "$BASE/debug/attach" -H 'Content-Type: application/json' -d '{}' | python3 -m json.tool
curl -s "$BASE/debug/status" | python3 -m json.tool
curl -s -X POST "$BASE/debug/breakpoint" -H 'Content-Type: application/json' \
     -d '{"className":"dev.vfyjxf.cloudlib.api.ui.Scene","line":120,"hold":true}' | python3 -m json.tool
curl -s -X POST "$BASE/debug/watchpoint" -H 'Content-Type: application/json' \
     -d '{"className":"...","field":"count","modify":true}' | python3 -m json.tool
curl -sG "$BASE/debug/events" -d after=0 -d limit=200 | python3 -m json.tool   # cursor: after=last latestSeq
curl -sG "$BASE/debug/frames" -d event=3 | python3 -m json.tool                # snapshot of one hit
curl -s -X POST "$BASE/debug/resume" -H 'Content-Type: application/json' -d '{}' | python3 -m json.tool
curl -s -X POST "$BASE/debug/track" -H 'Content-Type: application/json' \
     -d '{"name":"px","root":"player","path":"position.x"}' | python3 -m json.tool   # no attach needed
curl -s -X POST "$BASE/debug/breakpoint/remove" -H 'Content-Type: application/json' -d '{"id":1}'
curl -s -X POST "$BASE/debug/track/remove" -H 'Content-Type: application/json' -d '{"name":"px"}'
curl -s -X POST "$BASE/debug/detach" -H 'Content-Type: application/json' -d '{}' | python3 -m json.tool
```

**Debugger scopes** — isolate one caller's probes/events from another's

```bash
# 1. open a scope; the token comes back exactly once, keep it
curl -s -X POST "$BASE/debug/scope" -H 'Content-Type: application/json' \
     -d '{"name":"subagent","ttlSeconds":600}' | python3 -m json.tool
# 2. pass scope+token on every later call; these see only this scope's resources
curl -sG "$BASE/debug/breakpoints" -d scope=7 --data-urlencode "token=$TOKEN" | python3 -m json.tool
curl -s -X POST "$BASE/debug/breakpoint" -H 'Content-Type: application/json' \
     -d '{"scope":7,"token":"'"$TOKEN"'","className":"...","line":120}' | python3 -m json.tool
curl -sG "$BASE/debug/events" -d scope=7 --data-urlencode "token=$TOKEN" -d after=0 | python3 -m json.tool
# see every open scope (tokens are never listed)
curl -s "$BASE/debug/scopes" | python3 -m json.tool
# 3. close: removes this scope's probes/trackers and releases its attach hold
curl -s -X POST "$BASE/debug/scope/close" -H 'Content-Type: application/json' \
     -d '{"scope":7,"token":"'"$TOKEN"'"}' | python3 -m json.tool
```

**Exception breakpoints and frame evaluation** — catch a throw on a glob, then park and evaluate

```bash
# break on any com.foo.* exception; caught=false/uncaught=true are the defaults, hold parks the thrower
curl -s -X POST "$BASE/debug/exception" -H 'Content-Type: application/json' \
     -d '{"className":"com.foo.*","hold":true}' | python3 -m json.tool
curl -s "$BASE/debug/exceptions" | python3 -m json.tool          # list them, with state
curl -sG "$BASE/debug/events" -d after=0 -d limit=200 | python3 -m json.tool   # poll: after=last latestSeq
curl -sG "$BASE/debug/frames" -d event=3 | python3 -m json.tool  # the throw site + locals
curl -s -X POST "$BASE/debug/exception/remove" -H 'Content-Type: application/json' -d '{"id":2}'

# eval needs a parked thread: a hold breakpoint must have hit first, then eval, then resume
curl -s -X POST "$BASE/debug/breakpoint" -H 'Content-Type: application/json' \
     -d '{"className":"dev.vfyjxf.cloudlib.api.ui.Scene","line":120,"hold":true}' | python3 -m json.tool
curl -s -X POST "$BASE/debug/eval" -H 'Content-Type: application/json' \
     -d '{"expression":"this.count + 1","allowInvoke":false,"compile":false}' | python3 -m json.tool
curl -s -X POST "$BASE/debug/resume" -H 'Content-Type: application/json' -d '{}' | python3 -m json.tool
```

**Network taps** — start a tap, then poll what it captured

```bash
# tap every cloudlib payload, decoding bodies; no scope means the default scope 0
curl -s -X POST "$BASE/net/tap" -H 'Content-Type: application/json' \
     -d '{"types":["cloudlib:*"],"decode":true}' | python3 -m json.tool
# {"...","data":{"id":1,"types":["cloudlib:*"],"decode":true}}
# poll with the cursor: after=0 first, then after=<the previous latestSeq>
curl -sG "$BASE/net/packets" -d after=0 -d limit=200 | python3 -m json.tool
curl -sG "$BASE/net/packets" -d after=0 -d type=cloudlib:container -d direction=clientbound | python3 -m json.tool
curl -sG "$BASE/net/stats" | python3 -m json.tool                       # per-type counters
curl -sG "$BASE/net/taps" | python3 -m json.tool                        # this scope's taps
curl -s -X POST "$BASE/net/tap/remove" -H 'Content-Type: application/json' -d '{"id":1}' | python3 -m json.tool
```

**Expose sessions and UI snapshots**

```bash
curl -sG "$BASE/expose/sessions" | python3 -m json.tool                 # live sessions (empty when none)
curl -sG "$BASE/expose/values" -d after=0 -d limit=200 | python3 -m json.tool
curl -s -X POST "$BASE/ui/snapshot" -H 'Content-Type: application/json' \
     -d '{"scene":0,"name":"before"}' | python3 -m json.tool            # capture a widget tree
curl -s "$BASE/ui/snapshots" | python3 -m json.tool                     # list this scope's captures
curl -sG "$BASE/ui/diff" -d a=before -d b=after | python3 -m json.tool  # added / removed / changed
curl -s -X POST "$BASE/ui/snapshot/remove" -H 'Content-Type: application/json' -d '{"name":"before"}'
```

**Diagnose the adapter itself without an MCP host** (one JSON-RPC message per line on stdin):

```bash
printf '%s\n' \
  '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05","capabilities":{},"clientInfo":{"name":"smoke","version":"0"}}}' \
  '{"jsonrpc":"2.0","method":"notifications/initialized"}' \
  '{"jsonrpc":"2.0","id":2,"method":"tools/list"}' \
  '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"cloudlib_health","arguments":{}}}' \
  | python3 CloudLib-Agent/tools/cloudlib-debug-mcp/server.py
```

A clean run prints the tool list and the `cloudlib_health` reply on stdout and nothing at all on
stderr (run it from the repo root or from `CloudLib-Agent`; with no client up, `cloudlib_health`
comes back as an `isError` reply naming the discovery file — that is expected, not a crash).

## Port discovery

The server prints its URL on the client's stdout at startup:

```
cloudlib-agent http://127.0.0.1:8790
```

and atomically writes the same information to `build/cloudlib-agent/agent-server.json`, relative to
the client process's **working directory** — which is that run's game directory, `runs/agent` for
`runAgentClient`. The real path is therefore:

```
CloudLib-Agent/runs/agent/build/cloudlib-agent/agent-server.json
```

The file is a small JSON object:

```json
{ "port": 8790, "pid": 12345 }
```

When `CLOUDLIB_DEBUG_URL` is **unset**, the adapter looks for that file itself before giving up: it
checks `build/cloudlib-agent/agent-server.json` and `runs/agent/build/cloudlib-agent/agent-server.json`
under the current directory (or the path in `CLOUDLIB_DEBUG_INFO`), skips it when the recorded `pid`
is no longer alive, and adopts `http://127.0.0.1:<port>` only after a short `GET /health` answers.
That means launching the host from the repo root or from `CloudLib-Agent` finds a client that used a
non-default port without any configuration. A failed probe falls through to the usual
"cannot reach ... " error, and discovery is retried on the next call, so starting the client later
still works. Discovery decisions are logged to stderr only when `CLOUDLIB_DEBUG_MCP_DEBUG=1`.

To pin the port yourself, read the file and export it before launching the MCP host:

```bash
PORT=$(python3 -c "import json;print(json.load(open('runs/agent/build/cloudlib-agent/agent-server.json'))['port'])")
export CLOUDLIB_DEBUG_URL="http://127.0.0.1:$PORT"
```

Only the in-game `/cloudlib agent server stop` deletes the file. A client that exited any other way
— a crash, a kill, or a plain quit — leaves it behind, still naming a port nothing is listening on.
That is exactly the case the `pid` check plus health probe exist to reject. Probe before trusting it
by hand — `curl -s http://127.0.0.1:$PORT/health` — and start a fresh client if that refuses.

The adapter only ever talks to 127.0.0.1, matching the server's bind address.

## Environment variables

| Variable | Default | Meaning |
| --- | --- | --- |
| `CLOUDLIB_DEBUG_URL` | unset | Agent server base URL. A missing scheme is assumed to be `http://`. When unset, the discovery file search above is used, then `http://127.0.0.1:8790`. |
| `CLOUDLIB_DEBUG_INFO` | unset | Path to the discovery file, overriding the current-directory search. |
| `CLOUDLIB_DEBUG_TIMEOUT` | `15` | Per-request timeout in seconds. |
| `CLOUDLIB_DEBUG_MAX_CHARS` | `500000` | Soft cap on one tool's text block; longer payloads are truncated with a marker. |
| `CLOUDLIB_DEBUG_MCP_DEBUG` | unset | Set to `1` to log every request/response to stderr. |

## Troubleshooting

**The tool returns `cannot reach the CloudLib agent server at http://127.0.0.1:8790
(Connection refused)`.** Nothing is listening. Start `./gradlew runAgentClient` (or run
`/cloudlib agent server start` in a dev client) and retry. If the client is running, it is on a
different port — check `runs/agent/build/cloudlib-agent/agent-server.json` and set `CLOUDLIB_DEBUG_URL`.

**`timed out after 15s`.** The client is reachable but did not answer on the client thread: a
modal screen, a world that is still loading, or a debugger pause. Unpause and retry; raise
`CLOUDLIB_DEBUG_TIMEOUT` if the first frame is genuinely slow.

**`HTTP 404`.** The server version is older than the adapter: that path does not exist yet.
Check the endpoint list above against the running build.

**`HTTP 502` / odd bodies from a port you expected to be the game.** The adapter deliberately
bypasses proxies (`ProxyHandler({})`), because urllib otherwise honours `HTTP_PROXY` and, on
macOS, the system proxy settings — a local Clash/VPN proxy then answers for `127.0.0.1` and you
see the proxy's error page instead of the game. If you still see this, the port is stale and
some other local service is answering; re-read `runs/agent/build/cloudlib-agent/agent-server.json` and probe `GET /health` on the port it names.

**`[STALE_SCENE]`.** The scene index came from an older `/scenes` snapshot and the scene list has
since changed. Re-run `cloudlib_scenes` and use a fresh index right away.

**`[ROUTE_NOT_FOUND]`.** The route no longer matches. Re-read the tree with `cloudlib_ui_tree`
and copy the route verbatim (including `#index` and `~n` collision suffixes).

**`[NOT_RUNNING]` / `[TIMEOUT]` from the game side.** The HTTP layer answered but the client
thread did not; same advice as the timeout case above.

**The tool is missing from `tools/list`.** The host did not load the server: check the absolute
path in the config, that `python3` is on the host's `PATH` (use an absolute interpreter path if
not), and that the config JSON is valid. The stdio recipe above isolates the adapter from the host.

**Truncated tree output.** Set `maxDepth` or `routePrefix` on `cloudlib_ui_tree`, or raise
`CLOUDLIB_DEBUG_MAX_CHARS`.

**Nothing on stdout looks like a reply.** By design: the adapter writes only protocol messages to
stdout and all diagnostics to stderr. Set `CLOUDLIB_DEBUG_MCP_DEBUG=1` to watch the HTTP traffic.

## Known limitations

- **No retries.** A transport failure, timeout or `ok=false` envelope is reported to the host as a
  tool error on the first attempt; the caller decides whether to retry. There is no backoff, and no
  reconnect to a client that restarts on a new port once a URL has been adopted.
- **Single-threaded, one request at a time.** The read loop handles stdin messages sequentially, so a
  long request (a slow screenshot, a UI test run) blocks every other call. Requests cancelled by the
  host still run to completion server-side.
- **No JSON-RPC batching.** One object per line: a batch array is answered as an invalid-request
  error, not fanned out. `tools/list`, `tools/call`, `ping` and `initialize` are the only implemented
  methods — no resources, prompts, subscriptions or `listChanged` notifications.
- **Text-cap truncation is silent apart from its marker.** A payload over `CLOUDLIB_DEBUG_MAX_CHARS`
  is cut and annotated, so a very large tree or export manifest may be incomplete; narrow the query
  rather than trusting a truncated result.

## Extending with a new subtool group

`server.py` keeps its tools in `TOOL_GROUPS`, grouped by the HTTP namespace they proxy (`core`,
`ui`, `picker`, `uitest`, `jvm`, `world`, `debug`, `net`, `expose`). A new namespace is added by appending a group and its
handlers there — `tools/list` and `tools/call` pick it up automatically, and the HTTP side stays
under the same served namespace. The module docstring has the three-step recipe.

## Files

- `server.py` — the whole adapter (stdlib only).
- `test_server.py` — stdlib `unittest` smoke tests (tools/list over a real subprocess incl. an
  ASCII stdio encoding; export/tree/jvm/world/debug/net/expose/snapshot handlers with the HTTP
  request stubbed; port discovery with the urllib opener stubbed; HTTP-error envelope parsing). Run
  `python3 -m unittest discover -s tools/cloudlib-debug-mcp`.
- `README.md` — this file.
