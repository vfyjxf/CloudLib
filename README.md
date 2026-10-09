# cloudlib

A lib for my mod.

## Documentation

- [Unit conversion API](docs/unit/unit-api.md) — lossless exact conversion across time, energy, item and fluid units.
- [Rich text API](docs/text/rich-text-api.md) — styled text with localization, inline images/items/blocks/entities, interactive fragments, theme color slots and taffy text measurement.

## Agent debug tools

A dev-only debugging surface for driving a running client from outside the game: a loopback HTTP server on `127.0.0.1:8790` plus an out-of-game MCP adapter expose the widget tree, per-element inspect, screenshots, an annotated UI export, an in-game element picker and uitest triggering. It ships in the dev-only `cloudlibuitest` mod, which no production jar and no ordinary run loads.

- [Agent debug tools reference](docs/kb-uitest/08-agent-debug-tools.md) — the HTTP routes, picker and startup flags, their contracts and pitfalls.
- [MCP adapter](tools/cloudlib-debug-mcp/README.md) — the stdlib-only MCP server that proxies the same routes to an MCP host.

Boot a client with it via `./gradlew runAgentClient` (game directory `runs/agent`; `-PclAgentPort=N` overrides the port).

Drive it in-game with `/cloudlib agent server start|stop|status` and `/cloudlib agent pick [cancel]`.
