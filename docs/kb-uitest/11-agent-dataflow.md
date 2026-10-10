# Agent dataflow observation: /net, /expose and /ui/snapshot

> When-to-read: answering "did the value reach the client, and did the UI change" — the payload-traffic taps, the expose-session introspection and change ring, and the UI snapshot diff — or adding a route namespace through the SPI.

## Mental model

Three namespaces watch the same dataflow at different joints: `/net` taps custom payloads as they cross the network seam, `/expose` reports the live subscription sessions and records every value change the tick watcher sees, `/ui/snapshot` freezes a scene's widget tree so two moments can be diffed. All three self-register through the `AgentRoutesProvider` SPI (ServiceLoader) — the server's own route file never changes for a new namespace. `/net` and `/ui/snapshot` state belongs to an `AgentScopes` scope: a reap drops the owner's taps, events and snapshots, so concurrent agents neither see nor delete each other's. The `/expose` change ring is global read-only — one shared record of what the sessions did — though a caller naming a scope still gets it validated.

## Packages & imports

- `dev.vfyjxf.cloudlib.uitest.agent.net` — `NetRoutes` (the SPI provider), `NetProbe` (the tap), `NetTaps`, `NetEventLog`, `NetPayloadRenderer`, `NetTickWatcher`.
- `dev.vfyjxf.cloudlib.uitest.agent.expose` — `ExposeRoutes`, `ExposeSessionWatcher`, `ExposeValueRing`.
- `dev.vfyjxf.cloudlib.uitest.agent.snapshot` — `SnapshotRoutes`, `UiSnapshots`, `UiTreeDiff`.
- `dev.vfyjxf.cloudlib.uitest.agent` — `AgentRoutesProvider` (the SPI), `AgentScopes` (the shared registry, `AgentServices.scopes()`).
- `dev.vfyjxf.cloudlib.api.network.payload` — the PayloadTaps production seam `/net` installs into.

## API quick reference

| Signature | Purpose | Contract |
| --- | --- | --- |
| `POST /net/tap {"types":[...], "decode":bool}` | subscribe to payload traffic | `types` are type-id prefixes; `decode` renders bodies; `data{id, types, decode, scope}`; lands in the caller's scope (`NetRoutes.java:51`, `NetProbe.java:108`) |
| `POST /net/tap/remove {"id":N}` · `GET /net/taps` | tap lifecycle | removal refuses another scope's tap; the list shows only the caller's own (`NetRoutes.java:59,66`, `NetProbe.java:122,137`) |
| `GET /net/packets?after&type&direction&limit` | the event ring | `{events:[{seq, tick, direction, type, scope, body?}], latestSeq}`, paged to the caller's scope, ≤500 a page (`NetRoutes.java:71`, `NetEventLog.java:112`) |
| `GET /net/stats` | per-type counts | counts for the caller's scope only (`NetRoutes.java:81`, `NetEventLog.java:146`) |
| `GET /expose/sessions` | the live sessions | `{sessions:[{kindId, locator, state, generation, wanted, granted, values}]}`; hops onto the client thread (`ExposeRoutes.java:48`, `ExposeSessionWatcher.java:138`) |
| `GET /expose/values?kindId&after&limit` | the change ring | rendered `{seq, tick, kindId, locator, channel, from, to}` entries, global, 200 a page by default (`ExposeRoutes.java:56`, `ExposeValueRing.java:97`) |
| `POST /ui/snapshot {"scene":N, "name"?"}` · `GET /ui/snapshots` · `POST /ui/snapshot/remove` | freeze a tree | stores `/ui/tree`'s `data.root` verbatim under the caller's scope; an omitted name becomes `snap-N` (`SnapshotRoutes.java:40`, `UiSnapshots.java:95,114,154`) |
| `GET /ui/diff?a&b` | compare two snapshots | `{added[], removed[], changed:[{route, field, from, to}]}`, keyed by widget route (`SnapshotRoutes.java:60`, `UiTreeDiff.java:60`) |
| PayloadTaps `get()` / `set(tap)` | the production seam | nullable by design, one tap at a time; consulted on both handler paths (PayloadTaps.java:35,44; ClientPayloadInfo.java:25; ServerPayloadInfo.java:26) |
| ExposeClientRuntime `sessionInfos()` | the session view | `@ApiStatus.Internal` records `{session, kindId, locator, state, generation, wanted, granted}` (ExposeClientRuntime.java:167,202) |
| `AgentRoutesProvider.registerRoutes()` | the route SPI | ServiceLoader-discovered; a duplicate method+path is an IllegalStateException at boot (`AgentRoutesProvider.java:15,18`) |

## Minimal example

```bash
BASE=http://127.0.0.1:8790
curl -s -X POST "$BASE/net/tap" -d '{"types":["cloudlib:"],"decode":true}'
curl -s "$BASE/expose/sessions"                     # who is subscribed, in what state
curl -s "$BASE/expose/values?kindId=cloudlib:test"  # did the value move
curl -s -X POST "$BASE/ui/snapshot" -d '{"scene":0,"name":"before"}'
curl -s "$BASE/net/packets?after=0"                 # the packets, with bodies
curl -s -X POST "$BASE/ui/snapshot" -d '{"scene":0,"name":"after"}'
curl -s "$BASE/ui/diff?a=before&b=after"            # what the UI actually changed
```

`agenttools`: `agentNet`, `agentExpose`, `agentUiSnapshot` — scenario:cloudlib.agentNet, scenario:cloudlib.agentExpose, scenario:cloudlib.agentUiSnapshot.

## Contracts & pitfalls

- Every `/net` and `/ui/snapshot` call joins the caller's scope when `scope`+`token` validate, else default scope 0; an invalid pair is 200 NOT_FOUND. A reap — TTL expiry or a scope close — drops that scope's taps, ring events and snapshots through the reap listener, and no other scope's (`AgentScopes.java:55,101`, `NetEventLog.java:161`, `UiSnapshots.java:172`).
- `/expose` data is global: the ring is one shared record of rendered changes and a scope gates access without filtering. Sequence numbers never rewind — `after` is a cursor, not a filter (`ExposeValueRing.java:97,123`).
- A tap without `decode` records only type/direction/tick; a decoded body is a Gson walk bounded by `maxBodyChars` 2048 — the budgeted writer throws to stop the walk, a `byte[]` collapses to `{"bytes":n}`, and a reflection-blocked JDK type falls back to a shallow summary (`NetPayloadRenderer.java:79,107`).
- Until the first tap exists the payload callback costs one volatile read; taps match by type-id prefix, so `cloudlib:` watches everything CloudLib sends (`NetProbe.java:84`, `NetTaps.java`).
- `/expose/sessions` and `POST /ui/snapshot` read live client state and hop onto the client thread; `/expose/values`, the `/net` reads and `/ui/diff` answer from guarded buffers where they are asked (`ExposeRoutes.java:48,56`, `SnapshotRoutes.java:21`).
- The expose watcher samples once per client tick and compares with `Objects.equals`: a value that flips and flips back inside one tick records nothing (`ExposeSessionWatcher.java:104`).
- The SPI file `META-INF/services/dev.vfyjxf.cloudlib.uitest.agent.AgentRoutesProvider` must list every provider; a missing line silently drops that namespace, a duplicate route fails the boot.

## See also

- [08-agent-debug-tools.md](08-agent-debug-tools.md) the envelope and the base routes · [09-agent-jvm-debugger.md](09-agent-jvm-debugger.md) the scope registry's isolation rules · [10-agent-debug-playbook.md](10-agent-debug-playbook.md) which layer answers which question.
- Library KB `../../docs/kb/07-network-payloads.md` — the payload types and the tap seam's producer side.
