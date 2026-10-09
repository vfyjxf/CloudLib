#!/usr/bin/env python3
"""CloudLib debug MCP adapter (stdio transport).

A dependency-free Model Context Protocol server that exposes the CloudLib in-game
debug HTTP API (see the "HTTP API v1" frozen contract, plan section 4) as MCP
tools.  Every tool is a thin proxy: it maps its MCP arguments onto the matching
HTTP request, calls the dev-only agent server that runs inside the Minecraft
client, and hands the JSON envelope back to the MCP host.

Transport: line-delimited JSON-RPC 2.0 on stdin/stdout (MCP stdio).  Nothing is
ever written to stdout except protocol messages; diagnostics go to stderr.

Configuration (environment):
  CLOUDLIB_DEBUG_URL        base URL of the agent server, default http://127.0.0.1:8790
  CLOUDLIB_DEBUG_TIMEOUT    per-request timeout in seconds, default 15
  CLOUDLIB_DEBUG_MAX_CHARS  soft cap for a single tool text block, default 500000
  CLOUDLIB_DEBUG_MCP_DEBUG  set to 1 to log every request/response to stderr

---------------------------------------------------------------------------
Extending: adding jvm.* / world.* subtools
---------------------------------------------------------------------------
Tools live in TOOL_GROUPS below, grouped by HTTP namespace.  Adding a future
subsystem is meant to be mechanical:

  1. Add a group key ("jvm" or "world") to TOOL_GROUPS.
  2. For each new tool append a 4-tuple
     (name, description, input_schema, handler) with the "cloudlib_" prefix,
     e.g. ("cloudlib_jvm_threads", "Dump live JVM threads.", _SCHEMA_JVM_THREADS,
     _h_jvm_threads).
  3. Write the handler as a one-liner over _proxy(), e.g.
     def _h_jvm_threads(args):
         return _proxy("GET", "/jvm/threads", query={"dump": args.get("dump")})

     Use _proxy for the normal path (it already maps transport failures,
     non-200 statuses and ok=false envelopes onto MCP tool errors).  Only reach
     for _request()/_ok()/_err() directly when a tool needs a custom result
     shape (see _h_ui_screenshot, which also emits an MCP image block).

Nothing else changes: TOOLS/TOOL_INDEX are derived from TOOL_GROUPS at import
time, so tools/list and tools/call pick the new entries up automatically.
"""

import json
import os
import socket
import sys
import urllib.error
import urllib.parse
import urllib.request

SERVER_NAME = "cloudlib-debug-mcp"
SERVER_VERSION = "1.0.0"

DEFAULT_BASE_URL = "http://127.0.0.1:8790"
DEFAULT_TIMEOUT_S = 15.0
DEFAULT_MAX_TEXT_CHARS = 500_000

# MCP revision this adapter is written against.  Older/newer revisions in the
# list are protocol-compatible for the tools-only subset implemented here, so a
# client asking for one of them gets its own version echoed back.
DEFAULT_PROTOCOL_VERSION = "2024-11-05"
SUPPORTED_PROTOCOL_VERSIONS = (
    "2024-11-05",
    "2024-10-07",
    "2025-03-26",
    "2025-06-18",
)

SERVER_INSTRUCTIONS = (
    "CloudLib in-game UI debugger. These tools talk to the dev-only agent HTTP server that runs "
    "inside a Minecraft client started with `./gradlew runAgentClient` in CloudLib-Agent (or with "
    "the in-game command `/cloudlib agent server start`). Typical flow: cloudlib_health to confirm "
    "the client is up, cloudlib_scenes for a scene index, cloudlib_ui_tree for the whole widget "
    "tree, cloudlib_ui_inspect for one element, cloudlib_ui_screenshot for pixels, "
    "cloudlib_ui_export for a badge-annotated frame when you need to find a widget visually, then "
    "the cloudlib_pick_* trio to let a human click the element they mean."
)

IMAGE_FIELDS = ("base64", "imageBase64", "pngBase64", "dataBase64")

START_HINT = (
    "Hint: start the game client with the dev-only agent server enabled first — "
    "`./gradlew runAgentClient` in CloudLib-Agent (optionally `-PclAgentPort=<port>`), or "
    "`/cloudlib agent server start` in any dev client — then retry. The server binds 127.0.0.1 "
    "only and usually listens on 127.0.0.1:8790. If it picked another port, read "
    "runs/agent/build/cloudlib-agent/agent-server.json under the CloudLib-Agent repo "
    "(the file sits next to the client's working directory) and point CLOUDLIB_DEBUG_URL at it."
)


class ToolError(Exception):
    """A failure that must surface to the MCP host as a tool error result."""


# ---------------------------------------------------------------------------
# configuration
# ---------------------------------------------------------------------------


def _env(name):
    value = os.environ.get(name)
    if value is None:
        return None
    value = value.strip()
    return value or None


def base_url():
    url = _env("CLOUDLIB_DEBUG_URL") or DEFAULT_BASE_URL
    if "://" not in url:
        url = "http://" + url
    return url.rstrip("/")


def timeout_s():
    raw = _env("CLOUDLIB_DEBUG_TIMEOUT")
    if raw is None:
        return DEFAULT_TIMEOUT_S
    try:
        value = float(raw)
    except ValueError:
        return DEFAULT_TIMEOUT_S
    return value if value > 0 else DEFAULT_TIMEOUT_S


def max_text_chars():
    raw = _env("CLOUDLIB_DEBUG_MAX_CHARS")
    if raw is None:
        return DEFAULT_MAX_TEXT_CHARS
    try:
        value = int(raw)
    except ValueError:
        return DEFAULT_MAX_TEXT_CHARS
    return value if value > 0 else DEFAULT_MAX_TEXT_CHARS


def debug_enabled():
    return (_env("CLOUDLIB_DEBUG_MCP_DEBUG") or "").lower() in ("1", "true", "yes", "on")


def log(message):
    sys.stderr.write("[%s] %s\n" % (SERVER_NAME, message))
    sys.stderr.flush()


# ---------------------------------------------------------------------------
# HTTP plumbing
# ---------------------------------------------------------------------------


# The agent server is always a local endpoint (127.0.0.1). urllib would otherwise
# honour proxy environment variables and, on macOS, the system proxy settings — a
# Clash/VPN proxy on the machine then answers the request itself (typically 502)
# instead of letting it reach the game. An opener with no proxy handlers keeps
# every call direct.
_OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))


def _decode(raw):
    if raw is None:
        return ""
    if isinstance(raw, bytes):
        return raw.decode("utf-8", "replace")
    return raw


def _qstr(value):
    if isinstance(value, bool):
        return "true" if value else "false"
    return str(value)


def _snippet(text, limit=300):
    text = (text or "").strip().replace("\n", " ")
    if len(text) > limit:
        return text[:limit] + "..."
    return text


def _unreachable_text(base, reason):
    return (
        "cannot reach the CloudLib agent server at %s (%s).\n\n%s"
        % (base, reason or "connection failed", START_HINT)
    )


def _request(method, path, query=None, body=None):
    """Perform one call against the agent server and return the decoded JSON.

    Raises ToolError (with a readable, actionable reason) when the transport
    fails, the HTTP status is not 200, the body is not JSON, or the envelope
    carries ok=false.
    """
    base = base_url()
    url = base + path
    pairs = [(key, _qstr(value)) for key, value in (query or {}).items() if value is not None]
    if pairs:
        url += ("&" if "?" in url else "?") + urllib.parse.urlencode(pairs, quote_via=urllib.parse.quote)

    data = None
    headers = {"Accept": "application/json"}
    if method == "POST":
        data = json.dumps(body if body is not None else {}).encode("utf-8")
        headers["Content-Type"] = "application/json"
    request = urllib.request.Request(url, data=data, headers=headers, method=method)

    if debug_enabled():
        log("--> %s %s" % (method, url))

    try:
        with _OPENER.open(request, timeout=timeout_s()) as response:
            status = getattr(response, "status", None) or response.getcode()
            raw = response.read()
    except urllib.error.HTTPError as exc:
        detail = _snippet(_decode(exc.read()))
        raise ToolError(
            "HTTP %s from %s %s%s\n\n%s"
            % (
                exc.code,
                method,
                url,
                (" (body: %s)" % detail) if detail else "",
                "Something answered on that port but the request did not succeed, so this is an "
                "HTTP-level failure rather than a dead client. Check the path and parameters "
                "against the HTTP contract, and the client log for a stack trace. A 502/503/504 in "
                "particular also happens when the port is stale and another local service is "
                "answering instead: re-read runs/agent/build/cloudlib-agent/agent-server.json.",
            )
        )
    except urllib.error.URLError as exc:
        raise ToolError(_unreachable_text(base, exc.reason))
    except (TimeoutError, socket.timeout):
        raise ToolError(
            "timed out after %ss waiting for %s %s.\n\n%s"
            % (
                timeout_s(),
                method,
                url,
                "The client is probably busy or paused (a modal screen, a world still loading, or "
                "the debugger stopped at a breakpoint). Unpause the client and retry, or raise "
                "CLOUDLIB_DEBUG_TIMEOUT for a slow first frame.",
            )
        )
    except OSError as exc:
        raise ToolError(_unreachable_text(base, exc))
    except ValueError as exc:
        raise ToolError("invalid agent server URL %r (%s). Check CLOUDLIB_DEBUG_URL." % (base, exc))

    text = _decode(raw)
    if debug_enabled():
        log("<-- %s %s" % (status, _snippet(text, 200)))

    if status != 200:
        raise ToolError(
            "HTTP %s from %s %s (body: %s)"
            % (status, method, url, _snippet(text) or "<empty>")
        )

    try:
        payload = json.loads(text) if text.strip() else {}
    except ValueError as exc:
        raise ToolError(
            "the agent server returned a non-JSON body from %s %s (%s). Body starts with: %s"
            % (method, url, exc, _snippet(text))
        )

    if isinstance(payload, dict) and payload.get("ok") is False:
        error = payload.get("error")
        if isinstance(error, dict):
            code = error.get("code") or "UNKNOWN"
            message = error.get("message") or "no message"
        else:
            code = "UNKNOWN"
            message = str(error) if error is not None else "server reported ok=false"
        raise ToolError(
            "the agent server rejected the request: [%s] %s\n\n"
            "This came from the game-side tool service (the HTTP call itself succeeded), so the "
            "client is running. Common causes: STALE_SCENE — re-fetch cloudlib_scenes and use a "
            "fresh index; ROUTE_NOT_FOUND — re-check the route against cloudlib_ui_tree; "
            "NOT_RUNNING / TIMEOUT — the client thread did not answer in time, try again."
            % (code, message)
        )

    return payload


# ---------------------------------------------------------------------------
# MCP result shaping
# ---------------------------------------------------------------------------


def _json_text(payload):
    text = json.dumps(payload, ensure_ascii=False, indent=2, default=str)
    limit = max_text_chars()
    if limit and len(text) > limit:
        text = (
            text[:limit]
            + "\n... [truncated by %s at %d chars; narrow the query (e.g. maxDepth/routePrefix) "
            "or raise CLOUDLIB_DEBUG_MAX_CHARS]" % (SERVER_NAME, limit)
        )
    return text


def _ok(payload, extra_content=None):
    content = [{"type": "text", "text": _json_text(payload)}]
    if extra_content:
        content.extend(extra_content)
    return {"content": content, "isError": False}


def _err(message):
    return {"content": [{"type": "text", "text": message}], "isError": True}


def _proxy(method, path, query=None, body=None):
    """The whole body of a plain thin-proxy tool."""
    return _ok(_request(method, path, query=query, body=body))


# ---------------------------------------------------------------------------
# tool handlers
# ---------------------------------------------------------------------------


def _h_health(args):
    return _proxy("GET", "/health")


def _h_scenes(args):
    return _proxy("GET", "/scenes")


def _h_ui_tree(args):
    # The server's own default is slim=false; the adapter defaults to true because
    # the style categories dominate a tree dump and an LLM rarely needs them.
    slim = args.get("slim")
    if slim is None:
        slim = True
    return _proxy(
        "GET",
        "/ui/tree",
        query={
            "scene": args.get("scene"),
            "maxDepth": args.get("maxDepth"),
            "routePrefix": args.get("routePrefix"),
            "slim": slim,
        },
    )


def _h_ui_inspect(args):
    return _proxy("GET", "/ui/inspect", query={"scene": args.get("scene"), "route": args.get("route")})


def _h_ui_screenshot(args):
    payload = _request(
        "GET",
        "/ui/screenshot",
        query={
            "scene": args.get("scene"),
            "route": args.get("route"),
            "pad": args.get("pad"),
            "format": args.get("format"),
        },
    )

    data = payload.get("data") if isinstance(payload, dict) else None
    if not isinstance(data, dict):
        return _ok(payload)

    for field in IMAGE_FIELDS:
        encoded = data.get(field)
        if not isinstance(encoded, str) or len(encoded) < 128:
            continue
        mime = data.get("mimeType") or data.get("mime") or "image/png"
        if not isinstance(mime, str) or "/" not in mime:
            mime = "image/png"
        # The full base64 blob would double the payload and is useless as text:
        # elide it in the JSON and hand the pixels over as a real image block.
        trimmed = dict(payload)
        trimmed["data"] = dict(data)
        trimmed["data"][field] = "<%d base64 chars elided; delivered as an MCP image block>" % len(encoded)
        return _ok(trimmed, extra_content=[{"type": "image", "data": encoded, "mimeType": mime}])

    return _ok(payload)


def _elide_export_base64(payload):
    """Copy of a /ui/export envelope with data.image.base64 removed.

    The annotated PNG is delivered as a real MCP image block, so the base64 blob
    only repeats itself (and inflates the text) if it stays in the manifest JSON.
    """
    data = payload.get("data") if isinstance(payload, dict) else None
    if not isinstance(data, dict):
        return payload
    image = data.get("image")
    if not isinstance(image, dict) or "base64" not in image:
        return payload
    trimmed = dict(payload)
    trimmed["data"] = dict(data)
    trimmed["data"]["image"] = {key: value for key, value in image.items() if key != "base64"}
    return trimmed


def _h_ui_export(args):
    # The whole point is one vision call: always ask for inline pixels, then hand
    # the annotated PNG over as an image block and the badge manifest as text.
    payload = _request(
        "GET",
        "/ui/export",
        query={
            "scene": args.get("scene"),
            "all": args.get("all"),
            "maxMarks": args.get("maxMarks"),
            "format": "base64",
        },
    )

    manifest = _elide_export_base64(payload)

    data = payload.get("data") if isinstance(payload, dict) else None
    image = data.get("image") if isinstance(data, dict) else None
    encoded = image.get("base64") if isinstance(image, dict) else None
    if not isinstance(encoded, str) or len(encoded) < 128:
        return _ok(manifest)

    mime = image.get("mimeType") or image.get("mime") or "image/png"
    if not isinstance(mime, str) or "/" not in mime:
        mime = "image/png"
    return _ok(manifest, extra_content=[{"type": "image", "data": encoded, "mimeType": mime}])


def _h_pick_start(args):
    return _proxy("POST", "/picker/start", body={})


def _h_pick_status(args):
    return _proxy("GET", "/picker/status")


def _h_pick_cancel(args):
    return _proxy("POST", "/picker/cancel", body={})


def _h_uitest_run(args):
    return _proxy("POST", "/uitest/run", body={"selection": args.get("selection")})


def _h_uitest_report(args):
    return _proxy("GET", "/uitest/report")


# ---------------------------------------------------------------------------
# tool registry
# ---------------------------------------------------------------------------
#
# Grouped by HTTP namespace so future `jvm` / `world` subsystems drop in beside
# the existing groups (see the module docstring).  Each entry is the 4-tuple
# (name, description, input_schema, handler); TOOLS is the flat list that
# tools/list serves, TOOL_INDEX the lookup used by tools/call.

_SCHEMA_EMPTY = {"type": "object", "properties": {}, "additionalProperties": False}

_SCHEMA_SCENE = {
    "type": "object",
    "properties": {
        "scene": {
            "type": "integer",
            "description": "Scene index from cloudlib_scenes (sceneRef). Capture it right "
            "before use: a scene that went away answers STALE_SCENE and must be re-fetched.",
        },
    },
    "required": ["scene"],
    "additionalProperties": False,
}

_SCHEMA_UI_TREE = {
    "type": "object",
    "properties": {
        "scene": {"type": "integer", "description": "Scene index from cloudlib_scenes."},
        "maxDepth": {
            "type": "integer",
            "minimum": 0,
            "description": "Truncate the tree below this depth (0 = roots only). Omit for the full tree.",
        },
        "routePrefix": {
            "type": "string",
            "description": "Return only the subtree under this route, e.g. 'Inventory#0/Panel#1'.",
        },
        "slim": {
            "type": "boolean",
            "default": True,
            "description": "Drop every style-* category from every node — the bulk of a tree's "
            "size. Defaults to true here to save tokens; pass false to get the style categories "
            "back when you are debugging rendering.",
        },
    },
    "required": ["scene"],
    "additionalProperties": False,
}

_SCHEMA_UI_INSPECT = {
    "type": "object",
    "properties": {
        "scene": {"type": "integer", "description": "Scene index from cloudlib_scenes."},
        "route": {
            "type": "string",
            "description": "Route from cloudlib_ui_tree, e.g. 'Inventory#0/Panel#1/Button#0~1'.",
        },
    },
    "required": ["scene", "route"],
    "additionalProperties": False,
}

_SCHEMA_UI_SCREENSHOT = {
    "type": "object",
    "properties": {
        "scene": {"type": "integer", "description": "Scene index from cloudlib_scenes. Omit for the whole frame."},
        "route": {
            "type": "string",
            "description": "Crop to this element's absolute bounds. Omit for the whole frame.",
        },
        "pad": {"type": "integer", "minimum": 0, "description": "Extra pixels around the cropped element (default 8)."},
        "format": {
            "type": "string",
            "enum": ["path", "base64"],
            "description": "path (default) returns the PNG path on disk; base64 returns inline pixel "
            "data, which this adapter forwards to the host as an MCP image block.",
        },
    },
    "additionalProperties": False,
}

_SCHEMA_UI_EXPORT = {
    "type": "object",
    "properties": {
        "scene": {"type": "integer", "description": "Scene index from cloudlib_scenes."},
        "all": {
            "type": "boolean",
            "default": False,
            "description": "Annotate every visible widget instead of only the interactive ones. "
            "Default false; use true when the widget you mean is not reported as interactive.",
        },
        "maxMarks": {
            "type": "integer",
            "minimum": 1,
            "description": "Cap the number of marked widgets (the manifest is truncated to this and "
            "the rest are counted in 'omitted'). Omit for the server default.",
        },
    },
    "required": ["scene"],
    "additionalProperties": False,
}

_SCHEMA_UITEST_RUN = {
    "type": "object",
    "properties": {
        "selection": {
            "type": "string",
            "description": "UITest selection, same syntax as the in-game command: a scenario name, "
            "'group:smoke', 'tag:...' or 'regex:...'.",
        },
    },
    "required": ["selection"],
    "additionalProperties": False,
}

TOOL_GROUPS = {
    "core": [
        (
            "cloudlib_health",
            "Check that the in-game CloudLib agent server is alive. Returns the game state, current "
            "screen class, FPS and the server port. Call this first: every other tool needs a live client.",
            _SCHEMA_EMPTY,
            _h_health,
        ),
        (
            "cloudlib_scenes",
            "List the live CloudLib scenes (screens and overlays) with their scene index, kind, screen "
            "class, root widget type and widget count. The index is the sceneRef used by the ui tools.",
            _SCHEMA_EMPTY,
            _h_scenes,
        ),
    ],
    "ui": [
        (
            "cloudlib_ui_tree",
            "Dump the widget tree of a scene as JSON (type, key, route, categories, children per "
            "node — the same shape as the harness tree snapshots) with the stable routes used by "
            "cloudlib_ui_inspect. Use maxDepth or routePrefix to keep large trees manageable. "
            "slim defaults to true and drops every style-* category (the bulk of the tree's size); "
            "pass slim=false when you need the style categories.",
            _SCHEMA_UI_TREE,
            _h_ui_tree,
        ),
        (
            "cloudlib_ui_inspect",
            "Deep-dump a single widget by route: categories, absolute bounds, visibility, "
            "interactivity, layout (margin/border/padding), state flags, parent route and child routes.",
            _SCHEMA_UI_INSPECT,
            _h_ui_inspect,
        ),
        (
            "cloudlib_ui_screenshot",
            "Screenshot the whole frame, or crop it to one widget when a route is given. Returns the "
            "PNG size and, unless format is base64, its absolute path (under the client run's "
            "build/cloudlib-agent/shots/, i.e. runs/agent/build/... under runAgentClient).",
            _SCHEMA_UI_SCREENSHOT,
            _h_ui_screenshot,
        ),
        (
            "cloudlib_ui_export",
            "Annotated scene export for locating a widget in one vision call. Returns the frame PNG "
            "with a numbered badge drawn on each marked widget, plus a manifest whose marks[].n is "
            "that badge number and whose marks[].route is the route to hand to cloudlib_ui_inspect. "
            "By default only interactive widgets are marked; pass all=true to annotate every visible "
            "widget (needed when the widget you mean is not interactive). The PNG is delivered as an "
            "MCP image block and the manifest as JSON text; the manifest also carries the frame and "
            "image sizes, scaleX/scaleY, markCount and omitted (widgets dropped by maxMarks or "
            "off-frame).",
            _SCHEMA_UI_EXPORT,
            _h_ui_export,
        ),
    ],
    "picker": [
        (
            "cloudlib_pick_start",
            "Arm agent pick mode: the human hovers to highlight a CloudLib element and clicks to "
            "select it (the click does not reach the UI). Poll cloudlib_pick_status for the result. "
            "This is how a person shows the agent which element they mean.",
            _SCHEMA_EMPTY,
            _h_pick_start,
        ),
        (
            "cloudlib_pick_status",
            "Poll pick mode: whether it is active, which scenes are watched or skipped (with reason), "
            "the last pick (route, type, bounds, screenshot path, timestamp) and the recent history.",
            _SCHEMA_EMPTY,
            _h_pick_status,
        ),
        (
            "cloudlib_pick_cancel",
            "Disarm agent pick mode without selecting anything. Use it after a successful pick or to "
            "abandon the interaction.",
            _SCHEMA_EMPTY,
            _h_pick_cancel,
        ),
    ],
    "uitest": [
        (
            "cloudlib_uitest_run",
            "Trigger the in-game UITest harness with the given selection (scenario name, 'group:...', "
            "'tag:...', 'regex:...'). Returns once the run has been started; fetch the outcome with "
            "cloudlib_uitest_report.",
            _SCHEMA_UITEST_RUN,
            _h_uitest_run,
        ),
        (
            "cloudlib_uitest_report",
            "Summarize the most recent UITest report (totals plus per-scenario status and the report "
            "file path).",
            _SCHEMA_EMPTY,
            _h_uitest_report,
        ),
    ],
}

TOOLS = [tool for group in TOOL_GROUPS.values() for tool in group]
TOOL_INDEX = {tool[0]: tool for tool in TOOLS}


# ---------------------------------------------------------------------------
# JSON-RPC / MCP dispatch
# ---------------------------------------------------------------------------


def _tool_descriptor(tool):
    name, description, input_schema, _handler = tool
    return {"name": name, "description": description, "inputSchema": input_schema}


def _handle_initialize(params):
    requested = params.get("protocolVersion") if isinstance(params, dict) else None
    version = requested if requested in SUPPORTED_PROTOCOL_VERSIONS else DEFAULT_PROTOCOL_VERSION
    return {
        "protocolVersion": version,
        "capabilities": {"tools": {"listChanged": False}},
        "serverInfo": {"name": SERVER_NAME, "version": SERVER_VERSION},
        "instructions": SERVER_INSTRUCTIONS,
    }


def _handle_tools_list(params):
    return {"tools": [_tool_descriptor(tool) for tool in TOOLS]}


def _handle_tools_call(params):
    if not isinstance(params, dict):
        return _err("tools/call expects an object with 'name' and optional 'arguments'.")
    name = params.get("name")
    arguments = params.get("arguments")
    if arguments is None:
        arguments = {}
    if not isinstance(arguments, dict):
        return _err("tool arguments for %r must be a JSON object, got %s." % (name, type(arguments).__name__))

    tool = TOOL_INDEX.get(name)
    if tool is None:
        known = ", ".join(sorted(TOOL_INDEX))
        return _err("unknown tool %r. Known tools: %s" % (name, known))

    handler = tool[3]
    try:
        return handler(arguments)
    except ToolError as exc:
        return _err("%s failed: %s" % (name, exc))
    except Exception as exc:  # never let a handler bug kill the session
        log("unexpected error in %s: %r" % (name, exc))
        return _err("%s failed: unexpected adapter error: %r" % (name, exc))


def _handle_request(message):
    """Return the JSON-RPC response object for one request message."""
    request_id = message.get("id")
    method = message.get("method")
    params = message.get("params")
    if not isinstance(params, dict):
        params = {}

    if method == "initialize":
        result = _handle_initialize(params)
    elif method == "tools/list":
        result = _handle_tools_list(params)
    elif method == "tools/call":
        result = _handle_tools_call(params)
    elif method == "ping":
        result = {}
    else:
        return {
            "jsonrpc": "2.0",
            "id": request_id,
            "error": {"code": -32601, "message": "Method not found: %s" % method},
        }

    return {"jsonrpc": "2.0", "id": request_id, "result": result}


def _write(message):
    sys.stdout.write(json.dumps(message, ensure_ascii=False) + "\n")
    sys.stdout.flush()


def _handle_line(line):
    try:
        message = json.loads(line)
    except ValueError as exc:
        _write(
            {
                "jsonrpc": "2.0",
                "id": None,
                "error": {"code": -32700, "message": "Parse error: %s" % exc},
            }
        )
        return

    if not isinstance(message, dict):
        _write(
            {
                "jsonrpc": "2.0",
                "id": None,
                "error": {"code": -32600, "message": "Invalid Request: expected a JSON object"},
            }
        )
        return

    # Notifications carry no id and never get a reply: notifications/initialized
    # in particular is silent by design, as are notifications/cancelled etc.
    if "id" not in message or message.get("id") is None:
        return

    try:
        response = _handle_request(message)
    except Exception as exc:  # defensive: a dispatch bug must not end the session
        log("unexpected dispatch error: %r" % exc)
        response = {
            "jsonrpc": "2.0",
            "id": message.get("id"),
            "error": {"code": -32603, "message": "Internal error: %r" % exc},
        }
    _write(response)


def main():
    if debug_enabled():
        log("starting %s %s (base=%s, timeout=%ss)" % (SERVER_NAME, SERVER_VERSION, base_url(), timeout_s()))
    while True:
        try:
            line = sys.stdin.readline()
        except KeyboardInterrupt:
            break
        if line == "":
            break
        line = line.strip()
        if not line:
            continue
        _handle_line(line)
    return 0


if __name__ == "__main__":
    sys.exit(main())
