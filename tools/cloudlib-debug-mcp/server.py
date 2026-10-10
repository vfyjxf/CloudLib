#!/usr/bin/env python3
"""CloudLib debug MCP adapter (stdio transport).

A dependency-free Model Context Protocol server that exposes the CloudLib in-game
debug HTTP API as MCP tools.  The endpoint contract lives in
docs/kb-uitest/08-agent-debug-tools.md and README.md beside this file.  Every tool
is a thin proxy: it maps its MCP arguments onto the matching HTTP request, calls
the dev-only agent server that runs inside the Minecraft client, and hands the
JSON envelope back to the MCP host.

Transport: line-delimited JSON-RPC 2.0 on stdin/stdout (MCP stdio).  Nothing is
ever written to stdout except protocol messages; diagnostics go to stderr.

Configuration (environment):
  CLOUDLIB_DEBUG_URL        base URL of the agent server, default http://127.0.0.1:8790
  CLOUDLIB_DEBUG_INFO       path to the discovery file, overriding the CWD search
  CLOUDLIB_DEBUG_TIMEOUT    per-request timeout in seconds, default 15
  CLOUDLIB_DEBUG_MAX_CHARS  soft cap for a single tool text block, default 500000
  CLOUDLIB_DEBUG_MCP_DEBUG  set to 1 to log every request/response to stderr

---------------------------------------------------------------------------
Extending: adding a new subsystem
---------------------------------------------------------------------------
Tools live in TOOL_GROUPS below, grouped by HTTP namespace (core, ui, picker,
uitest, jvm, world, debug, net, expose).  Adding a new namespace is meant to be
mechanical:

  1. Add a group key (e.g. "net2") to TOOL_GROUPS.
  2. For each new tool append a 4-tuple
     (name, description, input_schema, handler) with the "cloudlib_" prefix,
     e.g. ("cloudlib_net2_sockets", "List open sockets.", _SCHEMA_NET2_SOCKETS,
     _h_net2_sockets).
  3. Write the handler as a one-liner over _proxy(), e.g.
     def _h_net2_sockets(args):
         return _proxy("GET", "/net2/sockets", query={"dump": args.get("dump")})

     Use _proxy for the normal path (it already maps transport failures,
     non-200 statuses and ok=false envelopes onto MCP tool errors).  For a POST
     body build it with _body(...) so omitted (None) members are left out and the
     server's own defaults apply.  On a namespace that takes the optional
     scope/token pair, build the schema with _scoped(...) and thread the pair
     through _body/query the same way.  Only reach for _request()/_ok()/_err()
     directly when a tool needs a custom result shape (see _h_ui_screenshot and
     _h_ui_export, which also emit MCP image blocks).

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
    "the cloudlib_pick_* trio to let a human click the element they mean. When the client looks "
    "frozen, the cloudlib_jvm_* trio reports threads, memory/GC and frame timing; the "
    "cloudlib_world_* quartet reads blocks, nearby entities and the local player; and the "
    "cloudlib_debug_* group drives an in-process JDI debug session (breakpoints — including "
    "conditional, logging and exception breakpoints — watchpoints, event snapshots and "
    "expression evaluation against a parked frame) plus reflection value trackers that need no "
    "session. The cloudlib_net_* "
    "group taps and polls CloudLib network payloads, cloudlib_expose_* reports the client's "
    "expose sessions and their value history, and cloudlib_ui_snapshot/cloudlib_ui_diff capture, "
    "list and difference widget trees. Several callers debugging one client should each open a "
    "cloudlib_debug_scope_open and pass its scope+token on every scope-aware call (debug, net, "
    "expose, ui snapshots)."
)

IMAGE_FIELDS = ("base64", "imageBase64", "pngBase64", "dataBase64")

# The agent server writes its port/pid to this file, relative to the client's
# working directory. The adapter looks for it when CLOUDLIB_DEBUG_URL is unset.
DISCOVERY_FILENAME = "agent-server.json"
DISCOVERY_CANDIDATES = (
    os.path.join("build", "cloudlib-agent", DISCOVERY_FILENAME),
    os.path.join("runs", "agent", "build", "cloudlib-agent", DISCOVERY_FILENAME),
)
# Discovery health probes must be snappy: a dead/stale port must not stall startup.
DISCOVERY_PROBE_TIMEOUT_S = 2.0

START_HINT = (
    "Hint: start the game client with the dev-only agent server enabled first — "
    "`./gradlew runAgentClient` in CloudLib-Agent (optionally `-PclAgentPort=<port>`), or "
    "`/cloudlib agent server start` in any dev client — then retry. The server binds 127.0.0.1 "
    "only and usually listens on 127.0.0.1:8790. With CLOUDLIB_DEBUG_URL unset the adapter also "
    "looks for the discovery file build/cloudlib-agent/agent-server.json (and "
    "runs/agent/build/cloudlib-agent/agent-server.json) under the current directory — the file "
    "sits next to the client's working directory — and adopts that port when a health probe "
    "answers. Otherwise point CLOUDLIB_DEBUG_URL at the port, or set CLOUDLIB_DEBUG_INFO to the "
    "file's path."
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
    """Base URL of the agent server.

    CLOUDLIB_DEBUG_URL wins. Without it the adapter tries to discover the port
    from the in-game discovery file (see _discover_base_url), remembering a hit;
    a miss falls back to DEFAULT_BASE_URL so the caller gets the usual START_HINT
    error, and discovery is retried on the next call (the client may start later).
    """
    configured = _env("CLOUDLIB_DEBUG_URL")
    if configured:
        if "://" not in configured:
            configured = "http://" + configured
        return configured.rstrip("/")

    global _discovered_base_url
    if _discovered_base_url:
        return _discovered_base_url
    found = _discover_base_url()
    if found:
        _discovered_base_url = found
        return found
    return DEFAULT_BASE_URL


# Set once to a discovered URL; never cached while discovery is failing so a
# client that comes up later is still picked up.
_discovered_base_url = None


def _info_path():
    """Locate the agent discovery file, or None."""
    explicit = _env("CLOUDLIB_DEBUG_INFO")
    if explicit:
        return explicit if os.path.isfile(explicit) else None
    for relative in DISCOVERY_CANDIDATES:
        candidate = os.path.abspath(relative)
        if os.path.isfile(candidate):
            return candidate
    return None


def _read_info(path):
    """Decode {port, pid} from the discovery file, or None if it is unusable."""
    try:
        with open(path, "r", encoding="utf-8") as handle:
            payload = json.load(handle)
    except (OSError, ValueError) as exc:
        debug_log("ignoring unreadable discovery file %s (%s)" % (path, exc))
        return None
    if not isinstance(payload, dict):
        return None
    port = payload.get("port")
    pid = payload.get("pid")
    if not isinstance(port, int) or isinstance(port, bool) or not (0 < port < 65536):
        return None
    if not isinstance(pid, int) or isinstance(pid, bool):
        pid = None
    return port, pid


def _pid_alive(pid):
    """True/False for a live/dead pid, None when the platform cannot tell."""
    if not isinstance(pid, int) or pid <= 0 or not hasattr(os, "kill"):
        return None
    try:
        os.kill(pid, 0)
    except PermissionError:
        return True
    except OSError:
        return False
    except Exception:
        return None
    return True


def _probe_health(base):
    """A short GET /health; True only on an ok envelope. Never raises."""
    request = urllib.request.Request(base + "/health", headers={"Accept": "application/json"})
    try:
        with _OPENER.open(request, timeout=DISCOVERY_PROBE_TIMEOUT_S) as response:
            raw = response.read()
    except Exception:
        return False
    try:
        payload = json.loads(_decode(raw))
    except ValueError:
        return False
    return isinstance(payload, dict) and payload.get("ok") is not False


def _discover_base_url():
    """Best-effort base URL from the client's discovery file, or None."""
    path = _info_path()
    if path is None:
        return None
    info = _read_info(path)
    if info is None:
        return None
    port, pid = info
    if _pid_alive(pid) is False:
        debug_log("ignoring discovery file %s: pid %s is gone" % (path, pid))
        return None
    base = "http://127.0.0.1:%d" % port
    if not _probe_health(base):
        debug_log("discovery file %s names port %d but /health did not answer" % (path, port))
        return None
    debug_log("discovered the agent server at %s (from %s)" % (base, path))
    return base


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


def debug_log(message):
    """Diagnostics that must not dirty stderr on a normal run.

    Port-discovery decisions are only interesting while debugging the adapter;
    the caller still learns about a failure from the tool error it raises.
    """
    if debug_enabled():
        log(message)


def _reconfigure_stream(stream, encoding="utf-8", errors="replace"):
    """Best-effort switch of a text stream to a UTF-8 codec.

    MCP payloads are UTF-8 and tool results routinely carry non-ASCII (widget
    keys, class names, em dashes in messages). A host that launched us with a
    non-UTF-8 stdio encoding — PYTHONIOENCODING=ascii on a C locale, say — would
    otherwise crash on the first such reply. reconfigure() exists on TextIOWrapper
    (3.7+); anything without it is left alone.
    """
    reconfigure = getattr(stream, "reconfigure", None)
    if reconfigure is None:
        return
    try:
        reconfigure(encoding=encoding, errors=errors)
    except (ValueError, OSError) as exc:
        log("could not reconfigure a stdio stream to %s (%r)" % (encoding, exc))


def _configure_stdio():
    """Put stdin/stdout on UTF-8 before the read loop starts."""
    _reconfigure_stream(sys.stdout)
    _reconfigure_stream(sys.stdin)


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


def _body(**fields):
    """A JSON request body with unset (None) members dropped.

    _request already drops None query parameters, so an omitted argument falls
    through to the server's own default; the POST tools keep the same contract by
    building their body here instead of sending explicit nulls.
    """
    return {name: value for name, value in fields.items() if value is not None}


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


def _try_json(text):
    """Parse text as JSON, returning None when it is empty or not JSON."""
    try:
        return json.loads(text) if text.strip() else None
    except ValueError:
        return None


def _envelope_error(payload):
    """Extract (code, message) from an ok=false envelope, or None."""
    if not isinstance(payload, dict) or payload.get("ok") is not False:
        return None
    error = payload.get("error")
    if isinstance(error, dict):
        return (error.get("code") or "UNKNOWN", error.get("message") or "no message")
    return ("UNKNOWN", str(error) if error is not None else "server reported ok=false")


def _http_error_message(status, method, url, body):
    """ToolError text for a non-200 response, preferring the envelope's error."""
    envelope = _envelope_error(_try_json(body))
    if envelope is not None:
        head = "HTTP %s from %s %s: [%s] %s" % (status, method, url, envelope[0], envelope[1])
    else:
        detail = _snippet(body)
        head = "HTTP %s from %s %s%s" % (
            status,
            method,
            url,
            (" (body: %s)" % detail) if detail else "",
        )
    return (
        head + "\n\n"
        "Something answered on that port but the request did not succeed, so this is an "
        "HTTP-level failure rather than a dead client. Check the path and parameters "
        "against the HTTP contract, and the client log for a stack trace. A 502/503/504 in "
        "particular also happens when the port is stale and another local service is "
        "answering instead: re-read runs/agent/build/cloudlib-agent/agent-server.json."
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
        raise ToolError(_http_error_message(exc.code, method, url, _decode(exc.read())))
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
        raise ToolError(_http_error_message(status, method, url, text))

    try:
        payload = json.loads(text) if text.strip() else {}
    except ValueError as exc:
        raise ToolError(
            "the agent server returned a non-JSON body from %s %s (%s). Body starts with: %s"
            % (method, url, exc, _snippet(text))
        )

    envelope = _envelope_error(payload)
    if envelope is not None:
        code, message = envelope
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


def _h_jvm_threads(args):
    return _proxy("GET", "/jvm/threads", query={"stacks": args.get("stacks")})


def _h_jvm_memory(args):
    return _proxy("GET", "/jvm/memory")


def _h_jvm_perf(args):
    return _proxy("GET", "/jvm/perf")


def _h_world_block(args):
    return _proxy(
        "GET",
        "/world/block",
        query={"x": args.get("x"), "y": args.get("y"), "z": args.get("z")},
    )


def _h_world_entities(args):
    return _proxy("GET", "/world/entities", query={"radius": args.get("radius")})


def _h_world_entity(args):
    return _proxy("GET", "/world/entity", query={"id": args.get("id")})


def _h_world_player(args):
    return _proxy("GET", "/world/player")


def _h_debug_scope_open(args):
    return _proxy(
        "POST",
        "/debug/scope",
        body=_body(name=args.get("name"), ttlSeconds=args.get("ttlSeconds")),
    )


def _h_debug_scope_close(args):
    return _proxy(
        "POST",
        "/debug/scope/close",
        body={"scope": args.get("scope"), "token": args.get("token")},
    )


def _h_debug_scopes(args):
    return _proxy("GET", "/debug/scopes")


def _h_debug_attach(args):
    return _proxy("POST", "/debug/attach", body=_body(scope=args.get("scope"), token=args.get("token")))


def _h_debug_detach(args):
    return _proxy("POST", "/debug/detach", body=_body(scope=args.get("scope"), token=args.get("token")))


def _h_debug_status(args):
    return _proxy("GET", "/debug/status", query={"scope": args.get("scope"), "token": args.get("token")})


def _h_debug_breakpoint_add(args):
    return _proxy(
        "POST",
        "/debug/breakpoint",
        body=_body(
            scope=args.get("scope"),
            token=args.get("token"),
            className=args.get("className"),
            line=args.get("line"),
            method=args.get("method"),
            hold=args.get("hold", False),
            condition=args.get("condition"),
            log=args.get("log"),
            logHit=args.get("logHit"),
        ),
    )


def _h_debug_breakpoint_remove(args):
    return _proxy(
        "POST",
        "/debug/breakpoint/remove",
        body=_body(scope=args.get("scope"), token=args.get("token"), id=args.get("id")),
    )


def _h_debug_breakpoints(args):
    return _proxy("GET", "/debug/breakpoints", query={"scope": args.get("scope"), "token": args.get("token")})


def _h_debug_exception(args):
    return _proxy(
        "POST",
        "/debug/exception",
        body=_body(
            scope=args.get("scope"),
            token=args.get("token"),
            className=args.get("className"),
            caught=args.get("caught", False),
            uncaught=args.get("uncaught", True),
            hold=args.get("hold", False),
        ),
    )


def _h_debug_exception_remove(args):
    return _proxy(
        "POST",
        "/debug/exception/remove",
        body=_body(scope=args.get("scope"), token=args.get("token"), id=args.get("id")),
    )


def _h_debug_exceptions(args):
    return _proxy("GET", "/debug/exceptions", query={"scope": args.get("scope"), "token": args.get("token")})


def _h_debug_watchpoint_add(args):
    return _proxy(
        "POST",
        "/debug/watchpoint",
        body=_body(
            scope=args.get("scope"),
            token=args.get("token"),
            className=args.get("className"),
            field=args.get("field"),
            access=args.get("access", False),
            modify=args.get("modify", False),
        ),
    )


def _h_debug_watchpoint_remove(args):
    return _proxy(
        "POST",
        "/debug/watchpoint/remove",
        body=_body(scope=args.get("scope"), token=args.get("token"), id=args.get("id")),
    )


def _h_debug_watchpoints(args):
    return _proxy("GET", "/debug/watchpoints", query={"scope": args.get("scope"), "token": args.get("token")})


def _h_debug_events(args):
    return _proxy(
        "GET",
        "/debug/events",
        query={
            "after": args.get("after"),
            "limit": args.get("limit"),
            "scope": args.get("scope"),
            "token": args.get("token"),
        },
    )


def _h_debug_frames(args):
    return _proxy(
        "GET",
        "/debug/frames",
        query={"event": args.get("event"), "scope": args.get("scope"), "token": args.get("token")},
    )


def _h_debug_resume(args):
    return _proxy("POST", "/debug/resume", body=_body(scope=args.get("scope"), token=args.get("token")))


def _h_debug_eval(args):
    return _proxy(
        "POST",
        "/debug/eval",
        body=_body(
            scope=args.get("scope"),
            token=args.get("token"),
            expression=args.get("expression"),
            threadId=args.get("threadId"),
            frame=args.get("frame"),
            allowInvoke=args.get("allowInvoke", False),
            compile=args.get("compile", False),
        ),
    )


def _h_debug_track_add(args):
    return _proxy(
        "POST",
        "/debug/track",
        body=_body(
            scope=args.get("scope"),
            token=args.get("token"),
            name=args.get("name"),
            root=args.get("root"),
            path=args.get("path"),
            fieldOnly=args.get("fieldOnly"),
        ),
    )


def _h_debug_track_remove(args):
    return _proxy(
        "POST",
        "/debug/track/remove",
        body=_body(scope=args.get("scope"), token=args.get("token"), name=args.get("name")),
    )


def _h_debug_tracks(args):
    return _proxy("GET", "/debug/tracks", query={"scope": args.get("scope"), "token": args.get("token")})


def _h_net_tap(args):
    return _proxy(
        "POST",
        "/net/tap",
        body=_body(
            scope=args.get("scope"),
            token=args.get("token"),
            types=args.get("types"),
            decode=args.get("decode", False),
        ),
    )


def _h_net_tap_remove(args):
    return _proxy(
        "POST",
        "/net/tap/remove",
        body=_body(scope=args.get("scope"), token=args.get("token"), id=args.get("id")),
    )


def _h_net_taps(args):
    return _proxy("GET", "/net/taps", query={"scope": args.get("scope"), "token": args.get("token")})


def _h_net_packets(args):
    return _proxy(
        "GET",
        "/net/packets",
        query={
            "after": args.get("after"),
            "type": args.get("type"),
            "direction": args.get("direction"),
            "limit": args.get("limit"),
            "scope": args.get("scope"),
            "token": args.get("token"),
        },
    )


def _h_net_stats(args):
    return _proxy("GET", "/net/stats", query={"scope": args.get("scope"), "token": args.get("token")})


def _h_expose_sessions(args):
    return _proxy("GET", "/expose/sessions", query={"scope": args.get("scope"), "token": args.get("token")})


def _h_expose_values(args):
    return _proxy(
        "GET",
        "/expose/values",
        query={
            "kindId": args.get("kindId"),
            "after": args.get("after"),
            "limit": args.get("limit"),
            "scope": args.get("scope"),
            "token": args.get("token"),
        },
    )


def _h_ui_snapshot(args):
    return _proxy(
        "POST",
        "/ui/snapshot",
        body=_body(
            scope=args.get("scope"),
            token=args.get("token"),
            scene=args.get("scene"),
            name=args.get("name"),
        ),
    )


def _h_ui_snapshots(args):
    return _proxy("GET", "/ui/snapshots", query={"scope": args.get("scope"), "token": args.get("token")})


def _h_ui_diff(args):
    return _proxy(
        "GET",
        "/ui/diff",
        query={"a": args.get("a"), "b": args.get("b"), "scope": args.get("scope"), "token": args.get("token")},
    )


def _h_ui_snapshot_remove(args):
    return _proxy(
        "POST",
        "/ui/snapshot/remove",
        body=_body(scope=args.get("scope"), token=args.get("token"), name=args.get("name")),
    )


# ---------------------------------------------------------------------------
# tool registry
# ---------------------------------------------------------------------------
#
# Grouped by HTTP namespace, so a new subsystem drops in beside the existing
# groups (see the module docstring).  Each entry is the 4-tuple
# (name, description, input_schema, handler); TOOLS is the flat list that
# tools/list serves, TOOL_INDEX the lookup used by tools/call.

_SCHEMA_EMPTY = {"type": "object", "properties": {}, "additionalProperties": False}

_SCHEMA_JVM_THREADS = {
    "type": "object",
    "properties": {
        "stacks": {
            "type": "boolean",
            "default": False,
            "description": "Also return each thread's full stackTrace. The client runs hundreds of "
            "threads and the frames dominate the response, so leave it false unless you need them.",
        },
    },
    "additionalProperties": False,
}

_SCHEMA_WORLD_BLOCK = {
    "type": "object",
    "properties": {
        "x": {"type": "integer", "description": "Block X coordinate."},
        "y": {"type": "integer", "description": "Block Y coordinate."},
        "z": {"type": "integer", "description": "Block Z coordinate."},
    },
    "required": ["x", "y", "z"],
    "additionalProperties": False,
}

_SCHEMA_WORLD_ENTITIES = {
    "type": "object",
    "properties": {
        "radius": {
            "type": "number",
            "exclusiveMinimum": 0,
            "description": "Search radius in blocks around the player (server default 32, capped at "
            "256). Omit to use the default.",
        },
    },
    "additionalProperties": False,
}

_SCHEMA_WORLD_ENTITY = {
    "type": "object",
    "properties": {
        "id": {
            "type": "integer",
            "description": "Entity id from cloudlib_world_entities (entities[].id). An id that is no "
            "longer loaded answers NOT_FOUND.",
        },
    },
    "required": ["id"],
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
            "description": "Crop to this element's absolute bounds. Requires scene; omit both for the "
            "whole frame.",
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

# Every scope-aware tool (the /debug/* surface, plus /net, /expose and the /ui snapshots)
# takes the same optional scope+token pair. A caller that opened a scope with
# cloudlib_debug_scope_open passes both on every later call to work inside it; a call
# that names neither acts on the shared default scope 0, which is the pre-scope
# behaviour and never expires.
_DEBUG_SCOPE_PROPERTIES = {
    "scope": {
        "type": "integer",
        "minimum": 1,
        "description": "Scope id from cloudlib_debug_scope_open. Pass it together with token to act "
        "inside that scope; omit both to act on the shared default scope 0. Another scope's "
        "resource — or a scope whose TTL lapsed — answers NOT_FOUND.",
    },
    "token": {
        "type": "string",
        "description": "Token returned by cloudlib_debug_scope_open; required whenever scope is "
        "given. A missing or mismatched token answers NOT_FOUND.",
    },
}


def _scoped(properties=None, required=()):
    """A scope-aware tool schema: its own properties plus the shared scope/token pair.

    Leaving scope and token out of the request is how a caller reaches the default
    scope, so both stay optional here and the handlers omit them when unset.
    """
    merged = dict(properties or {})
    merged.update(_DEBUG_SCOPE_PROPERTIES)
    schema = {"type": "object", "properties": merged, "additionalProperties": False}
    if required:
        schema["required"] = list(required)
    return schema


# The debug tools whose only parameters are the scope pair (attach, detach, status,
# breakpoints, watchpoints, resume, tracks).
_SCHEMA_DEBUG_SCOPED_EMPTY = _scoped()

_SCHEMA_DEBUG_SCOPE_OPEN = {
    "type": "object",
    "properties": {
        "name": {
            "type": "string",
            "description": "Display name for the scope, shown in cloudlib_debug_scopes. Blank or "
            "omitted becomes 'scope-<id>'.",
        },
        "ttlSeconds": {
            "type": "integer",
            "minimum": 0,
            "description": "How long the scope survives without a call: server default 600, 0 means "
            "never, and anything above 3600 is clamped down to it. A scope that stops being touched "
            "is reclaimed along with its probes and trackers.",
        },
    },
    "additionalProperties": False,
}

_SCHEMA_DEBUG_SCOPE_CLOSE = _scoped(required=["scope", "token"])

_SCHEMA_DEBUG_BREAKPOINT_ADD = _scoped(
    {
        "className": {
            "type": "string",
            "description": "Fully qualified class to break in, e.g. 'dev.vfyjxf.cloudlib.api.ui.Scene'.",
        },
        "line": {
            "type": "integer",
            "minimum": 1,
            "description": "Source line for a line breakpoint. Exactly one of line or method must be "
            "given. The class must have been compiled with line-number information (no -g:none).",
        },
        "method": {
            "type": "string",
            "description": "Break at the first location of this method instead of at a line. Exactly "
            "one of line or method must be given.",
        },
        "hold": {
            "type": "boolean",
            "default": False,
            "description": "true keeps the hitting thread suspended until cloudlib_debug_resume, so "
            "you can inspect it afterwards; false captures the snapshot and releases it immediately. "
            "A hold on the client thread stalls the game until resume.",
        },
        "condition": {
            "type": "string",
            "description": "A boolean expression evaluated against the hitting frame on every hit; "
            "the hit is recorded — and, with hold, the thread parked — only when it evaluates true. "
            "Omit for an unconditional breakpoint.",
        },
        "log": {
            "type": "string",
            "description": "A message template rendered once per hit and appended to the event log, "
            "with each {expression} placeholder replaced by that expression's value (e.g. "
            "'count={this.count} pos={position.x}'). A logging breakpoint never suspends the thread, "
            "so it never needs a resume. Omit for the normal suspend-and-snapshot breakpoint.",
        },
        "logHit": {
            "type": "boolean",
            "description": "true records a 'hit at class.method:line' entry in the event log for "
            "every hit — a cheap always-on trace that needs no resume. Omit for no hit line.",
        },
    },
    ["className"],
)

_SCHEMA_DEBUG_BREAKPOINT_REMOVE = _scoped(
    {
        "id": {
            "type": "integer",
            "description": "Breakpoint id from cloudlib_debug_breakpoint_add or "
            "cloudlib_debug_breakpoints. An unknown id answers NOT_FOUND.",
        },
    },
    ["id"],
)

_SCHEMA_DEBUG_EXCEPTION = _scoped(
    {
        "className": {
            "type": "string",
            "description": "Exception class to break on: a fully qualified class name, a glob like "
            "'com.foo.*' (or 'com.foo.*Exception'), or a bare substring matched against the thrown "
            "class's name. Every thrown exception whose class matches is a candidate hit.",
        },
        "caught": {
            "type": "boolean",
            "default": False,
            "description": "Break on exceptions that some frame catches. Default false, so caught "
            "exceptions pass unnoticed unless you ask for them.",
        },
        "uncaught": {
            "type": "boolean",
            "default": True,
            "description": "Break on exceptions that propagate uncaught. Default true, so an "
            "uncaught exception is the case you get by default.",
        },
        "hold": {
            "type": "boolean",
            "default": False,
            "description": "true keeps the throwing thread suspended until cloudlib_debug_resume, so "
            "you can inspect the throw site with cloudlib_debug_frames; false captures the snapshot "
            "and releases it immediately. A hold on the client thread stalls the game until resume.",
        },
    },
    ["className"],
)

_SCHEMA_DEBUG_EXCEPTION_REMOVE = _scoped(
    {
        "id": {
            "type": "integer",
            "description": "Exception breakpoint id from cloudlib_debug_exception or "
            "cloudlib_debug_exceptions. An unknown id answers NOT_FOUND.",
        },
    },
    ["id"],
)

_SCHEMA_DEBUG_EXCEPTIONS = _scoped()

_SCHEMA_DEBUG_EVAL = _scoped(
    {
        "expression": {
            "type": "string",
            "description": "The expression to evaluate, e.g. 'this.count + 1' or "
            "'position.x > 0 ? \"east\" : \"west\"'. Locals and 'this' come from the parked thread's "
            "frame; field reads ignore Java access control, so private members are in reach. An "
            "expression that does not parse is rejected.",
        },
        "threadId": {
            "type": "integer",
            "description": "JVM thread id (from cloudlib_jvm_threads) of the thread whose parked "
            "frame to evaluate against. Omit to use the thread the debugger is holding.",
        },
        "frame": {
            "type": "integer",
            "minimum": 0,
            "description": "Frame index to evaluate against, 0 being the innermost (the hit frame "
            "itself). Omit for 0.",
        },
        "allowInvoke": {
            "type": "boolean",
            "default": False,
            "description": "Permit real method calls on the game JVM while evaluating (e.g. "
            "'list.size()'). Default false so a probe expression cannot trigger a side effect; field "
            "reads are always allowed and run no debuggee code.",
        },
        "compile": {
            "type": "boolean",
            "default": False,
            "description": "Force the javac snippet tier instead of the interpreter tier. That tier "
            "supports lambdas and method references (which turn it on by themselves), at the cost of "
            "compiling and defining a class in the client JVM. Default false.",
        },
    },
    ["expression"],
)

_SCHEMA_DEBUG_WATCHPOINT_ADD = _scoped(
    {
        "className": {
            "type": "string",
            "description": "Fully qualified class owning the field, e.g. 'dev.vfyjxf.cloudlib.api.ui.Scene'.",
        },
        "field": {"type": "string", "description": "Field name to watch."},
        "access": {
            "type": "boolean",
            "default": False,
            "description": "Report reads of the field. At least one of access or modify must be true.",
        },
        "modify": {
            "type": "boolean",
            "default": False,
            "description": "Report writes of the field. At least one of access or modify must be true.",
        },
    },
    ["className", "field"],
)

_SCHEMA_DEBUG_WATCHPOINT_REMOVE = _scoped(
    {
        "id": {
            "type": "integer",
            "description": "Watchpoint id from cloudlib_debug_watchpoint_add or "
            "cloudlib_debug_watchpoints. An unknown id answers NOT_FOUND.",
        },
    },
    ["id"],
)

_SCHEMA_DEBUG_EVENTS = _scoped(
    {
        "after": {
            "type": "integer",
            "minimum": 0,
            "description": "Cursor: return only events with a sequence number greater than this. "
            "Pass the latestSeq of the previous call to poll incrementally; 0 (default) starts from "
            "the oldest recorded event.",
        },
        "limit": {
            "type": "integer",
            "minimum": 1,
            "description": "Maximum events to return (server default 200, capped at 500).",
        },
    }
)

_SCHEMA_DEBUG_FRAMES = _scoped(
    {
        "event": {
            "type": "integer",
            "minimum": 1,
            "description": "Event sequence number from cloudlib_debug_events (events[].seq). An "
            "unknown sequence answers NOT_FOUND.",
        },
    },
    ["event"],
)

_SCHEMA_DEBUG_TRACK_ADD = _scoped(
    {
        "name": {
            "type": "string",
            "description": "Name for the tracker; it is the key for cloudlib_debug_track_remove and "
            "appears on its track events.",
        },
        "root": {
            "type": "string",
            "enum": ["player", "level", "screen", "entity:<networkId>"],
            "description": "Object the path is walked over: 'player', 'level', 'screen', or "
            "'entity:<networkId>' for one entity (id from cloudlib_world_entities).",
        },
        "path": {
            "type": "string",
            "description": "Dot-separated chain of fields and no-argument getters over the root, e.g. "
            "'position.x' or 'menu.title'. Omit or leave empty to track the root value itself.",
        },
        "fieldOnly": {
            "type": "boolean",
            "description": "Resolve the path through declared fields only and never invoke a getter "
            "(default false). Use it so sampling can never run a getter's side effect — a lazy "
            "initialiser, an allocation, a computation. A path step with no field answers "
            "BAD_REQUEST here.",
        },
    },
    ["name", "root"],
)

_SCHEMA_DEBUG_TRACK_REMOVE = _scoped(
    {
        "name": {
            "type": "string",
            "description": "Tracker name from cloudlib_debug_track_add. An unknown name answers "
            "NOT_FOUND.",
        },
    },
    ["name"],
)

_SCHEMA_NET_TAP = _scoped(
    {
        "types": {
            "type": "array",
            "items": {"type": "string"},
            "minItems": 1,
            "description": "ResourceLocation patterns to capture: either an exact id like "
            "'cloudlib:container_sync' or a prefix ending in '*', e.g. 'cloudlib:*'. Required; an "
            "empty or blank entry answers BAD_REQUEST.",
        },
        "decode": {
            "type": "boolean",
            "default": False,
            "description": "Decode and render each captured payload's body into the packet events "
            "(slower, and larger events). Default false records envelope metadata only.",
        },
    },
    ["types"],
)

_SCHEMA_NET_TAP_REMOVE = _scoped(
    {
        "id": {
            "type": "integer",
            "description": "Tap id from cloudlib_net_tap or cloudlib_net_taps. A tap owned by "
            "another scope, or an unknown id, answers NOT_FOUND.",
        },
    },
    ["id"],
)

_SCHEMA_NET_TAPS = _scoped()

_SCHEMA_NET_PACKETS = _scoped(
    {
        "after": {
            "type": "integer",
            "minimum": 0,
            "description": "Cursor: return only packets with a sequence number greater than this. "
            "Pass the previous call's latestSeq to poll incrementally; 0 (default) starts from the "
            "oldest recorded packet.",
        },
        "type": {
            "type": "string",
            "description": "Prefix filter on the packet's ResourceLocation, e.g. 'cloudlib:' or "
            "'cloudlib:container'. Omit to return every type this scope taps.",
        },
        "direction": {
            "type": "string",
            "enum": ["clientbound", "serverbound"],
            "description": "Return only packets travelling in this direction. Omit for both; any "
            "other value answers BAD_REQUEST.",
        },
        "limit": {
            "type": "integer",
            "minimum": 1,
            "description": "Maximum packets to return (server default 200, capped at 500).",
        },
    }
)

_SCHEMA_NET_STATS = _scoped()

_SCHEMA_EXPOSE_SESSIONS = _scoped()

_SCHEMA_EXPOSE_VALUES = _scoped(
    {
        "kindId": {
            "type": "string",
            "description": "Narrow the page to one expose kind, by the same rendered kindId "
            "cloudlib_expose_sessions reports. Omit for every kind.",
        },
        "after": {
            "type": "integer",
            "minimum": 0,
            "description": "Cursor: return only value changes with a sequence number greater than "
            "this. Pass the previous call's latestSeq to poll incrementally; 0 (default) starts from "
            "the oldest recorded change.",
        },
        "limit": {
            "type": "integer",
            "minimum": 1,
            "description": "Maximum changes to return (server default 200).",
        },
    }
)

_SCHEMA_UI_SNAPSHOT = _scoped(
    {
        "scene": {
            "type": "integer",
            "description": "Scene index from cloudlib_scenes to capture the widget tree of. Requires "
            "a loaded scene: a stale index answers STALE_SCENE and must be re-fetched.",
        },
        "name": {
            "type": "string",
            "description": "Name to store the capture under; the key cloudlib_ui_diff and "
            "cloudlib_ui_snapshot_remove take. Omit for 'snap-<n>'. Capturing with an existing name "
            "overwrites it.",
        },
    },
    ["scene"],
)

_SCHEMA_UI_SNAPSHOTS = _scoped()

_SCHEMA_UI_DIFF = _scoped(
    {
        "a": {
            "type": "string",
            "description": "Name of the 'before' snapshot from cloudlib_ui_snapshots.",
        },
        "b": {
            "type": "string",
            "description": "Name of the 'after' snapshot from cloudlib_ui_snapshots.",
        },
    },
    ["a", "b"],
)

_SCHEMA_UI_SNAPSHOT_REMOVE = _scoped(
    {
        "name": {
            "type": "string",
            "description": "Snapshot name from cloudlib_ui_snapshots. A missing name, or one owned "
            "by another scope, answers NOT_FOUND.",
        },
    },
    ["name"],
)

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
        (
            "cloudlib_ui_snapshot",
            "Capture scene's widget tree under a name, for differencing later. Returns {name, tick, "
            "widgets} — the stored tree is the unfiltered document cloudlib_ui_tree serves (its "
            "slim/routePrefix filters do not apply). name defaults to 'snap-<n>' and capturing an "
            "existing name overwrites it. Snapshots belong to the calling scope: pass scope+token so "
            "only you can list, diff or remove them. Needs a loaded scene (STALE_SCENE otherwise).",
            _SCHEMA_UI_SNAPSHOT,
            _h_ui_snapshot,
        ),
        (
            "cloudlib_ui_snapshots",
            "List the snapshots this scope holds: {snapshots: [{name, tick, widgets}]}. Only the "
            "calling scope's snapshots are returned; the default scope 0 when none is named.",
            _SCHEMA_UI_SNAPSHOTS,
            _h_ui_snapshots,
        ),
        (
            "cloudlib_ui_diff",
            "Diff two snapshots by name: {a, b, added: [...], removed: [...], changed: [{route, "
            "field, from, to}]}. added/removed are widget routes present only in b / only in a; "
            "changed lists per-route field changes between them. Both snapshots must belong to the "
            "calling scope; an unknown name answers NOT_FOUND.",
            _SCHEMA_UI_DIFF,
            _h_ui_diff,
        ),
        (
            "cloudlib_ui_snapshot_remove",
            "Discard one snapshot by name, freeing it from the scope. A missing name — or one owned "
            "by another scope — answers NOT_FOUND.",
            _SCHEMA_UI_SNAPSHOT_REMOVE,
            _h_ui_snapshot_remove,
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
    "jvm": [
        (
            "cloudlib_jvm_threads",
            "Dump the live JVM threads: the counts (threadCount, daemonCount, peakThreadCount), the "
            "deadlocked thread ids, and one entry per thread with id, name, state, daemon, priority "
            "and clientThread (true for the render/client thread). Pass stacks=true to add each "
            "thread's full stackTrace — the client has hundreds of threads, so that response can be "
            "very large and is worth it only when you are hunting a stall or a stuck client thread.",
            _SCHEMA_JVM_THREADS,
            _h_jvm_threads,
        ),
        (
            "cloudlib_jvm_memory",
            "JVM memory: heap and nonHeap usage (init/used/committed/max), every memory pool with its "
            "usage, the garbage collectors (name, collectionCount, collectionTimeMs), the class-loading "
            "totals (loadedClassCount, totalLoadedClassCount, unloadedClassCount) and jvmUptimeMs. Use "
            "it to tell GC pressure and heap exhaustion apart from a stalled client.",
            _SCHEMA_EMPTY,
            _h_jvm_memory,
        ),
        (
            "cloudlib_jvm_perf",
            "Frame-level health of the client: fps, paused, gameState, currentScreen and the level's "
            "gameTime (its tick counter, -1 with no world loaded). Call it when the UI looks frozen to "
            "see whether the client is actually ticking.",
            _SCHEMA_EMPTY,
            _h_jvm_perf,
        ),
    ],
    "world": [
        (
            "cloudlib_world_block",
            "One block at the given coordinates: x, y, z, block (the block id, e.g. "
            "'minecraft:oak_log'), properties (its block-state properties) and blockEntity (the "
            "block-entity data, or null when there is none). Needs a loaded world: without one the "
            "server answers NOT_RUNNING.",
            _SCHEMA_WORLD_BLOCK,
            _h_world_block,
        ),
        (
            "cloudlib_world_entities",
            "Entities around the player: playerPos, the radius actually used, count and one entry "
            "per entity with id, uuid, type, name, pos and distance (plus health/maxHealth when the "
            "entity is a living one) sorted by distance. The ids are what cloudlib_world_entity "
            "takes. Needs a loaded world: without one the server answers NOT_RUNNING.",
            _SCHEMA_WORLD_ENTITIES,
            _h_world_entities,
        ),
        (
            "cloudlib_world_entity",
            "One entity by id: everything cloudlib_world_entities reports for it plus yaw, pitch, "
            "onGround, customName, passengers and vehicle. An id that is not currently loaded "
            "answers NOT_FOUND, so re-fetch the list and use a fresh id.",
            _SCHEMA_WORLD_ENTITY,
            _h_world_entity,
        ),
        (
            "cloudlib_world_player",
            "The local player: id, uuid, type, name, pos, yaw, pitch, onGround, health, maxHealth, "
            "foodLevel, saturation, xpLevel, gameMode and the mainHand/offHand item stacks. Needs a "
            "loaded world: without one the server answers NOT_RUNNING.",
            _SCHEMA_EMPTY,
            _h_world_player,
        ),
    ],
    "debug": [
        (
            "cloudlib_debug_scope_open",
            "Open an isolated debug scope and get its {scope, name, token, ttlSeconds}. Call this "
            "FIRST when several callers (a main agent and its subagents) debug the same client "
            "concurrently: every later cloudlib_debug_* call then carries that scope and token, so "
            "each caller only sees and removes its own breakpoints, watchpoints, trackers, events "
            "and attach hold. The token is returned exactly once here and is never listed again, so "
            "keep it. ttlSeconds is how long the scope survives without a call (default 600, 0 = "
            "never, clamped to 3600); a lapsed scope is reclaimed together with its resources. "
            "Omitting scope and token on later calls acts on the shared default scope 0 instead — "
            "the pre-scope behaviour — which never expires and is what a single caller should use.",
            _SCHEMA_DEBUG_SCOPE_OPEN,
            _h_debug_scope_open,
        ),
        (
            "cloudlib_debug_scope_close",
            "Close a scope and clean up everything it owns: its probes and trackers are removed and "
            "its attach hold is released. Returns {scope, closed, probesRemoved, trackersRemoved, "
            "attachReleased}. Both scope and token are required, and a mismatched token answers "
            "NOT_FOUND (so an id alone cannot close another caller's scope). The default scope 0 "
            "cannot be closed. Closing is the tidy way to end a subagent's debugging.",
            _SCHEMA_DEBUG_SCOPE_CLOSE,
            _h_debug_scope_close,
        ),
        (
            "cloudlib_debug_scopes",
            "List the open named scopes: per entry {scope, name, createdAtMs, lastSeenAtMs, "
            "ttlSeconds, breakpoints, watchpoints, tracks, attachHeld}. Tokens are never listed. "
            "The implicit default scope 0 is not shown. Use it to see who else is attached, which "
            "scope is holding the session, and what is still registered before closing a scope.",
            _SCHEMA_EMPTY,
            _h_debug_scopes,
        ),
        (
            "cloudlib_debug_attach",
            "Connect the in-process debugger to this JVM's JDWP listener (the harness client is "
            "launched with -agentlib:jdwp; its port is the cloudlib.debug.jdwpPort system property, "
            "default 8791) and start the event reader. Idempotent — an already attached session is "
            "returned unchanged. Returns {attached, jdwpPort}; a JVM launched without the JDWP flag "
            "answers INTERNAL with the launch guidance. Attach before any session-bound debug call. "
            "Attach is reference-counted per scope: pass scope+token to hold it for your scope, and "
            "it is only really disconnected once every holder has detached or closed.",
            _SCHEMA_DEBUG_SCOPED_EMPTY,
            _h_debug_attach,
        ),
        (
            "cloudlib_debug_detach",
            "Release this scope's hold on the debug session; the session is only really disconnected "
            "(probes and event log dropped) once no scope still holds it. Returns "
            "{attached:false, detached:true}; answers NOT_RUNNING when nothing is attached. Pass "
            "scope+token to release only your own hold and leave other callers attached. Value "
            "trackers survive a detach — they need no session.",
            _SCHEMA_DEBUG_SCOPED_EMPTY,
            _h_debug_detach,
        ),
        (
            "cloudlib_debug_status",
            "Whether a session is attached, the JDWP port it is on, and the current breakpoints[], "
            "watchpoints[] and tracks[]. Works with or without a session (tracks need none); use it "
            "to re-read the probe state after a hit. With scope+token it reports only that scope's "
            "probes; unscoped it reports the default scope's.",
            _SCHEMA_DEBUG_SCOPED_EMPTY,
            _h_debug_status,
        ),
        (
            "cloudlib_debug_breakpoint_add",
            "Set a breakpoint on className at exactly one of line or method. Returns {id, state} with "
            "state PENDING while the class is not loaded yet, ARMED once its location is bound, and "
            "FAILED (with an error member) when the class did load but could not be resolved. hold=true "
            "keeps the hitting thread suspended until cloudlib_debug_resume — a hold on the client "
            "thread stalls the game — while hold=false captures the snapshot and releases it. A line "
            "breakpoint needs the class to carry line-number information (not compiled with -g:none)."
            " condition makes it conditional (the hit is recorded only when the boolean expression "
            "is true), log turns it into a logging breakpoint (an event per hit whose {expression} "
            "placeholders are rendered — it never suspends) and logHit records a plain "
            "'hit at class.method:line' per hit. Needs an attached session (NOT_RUNNING otherwise). "
            "Pass scope+token so the breakpoint belongs to your scope and only you can list or "
            "remove it.",
            _SCHEMA_DEBUG_BREAKPOINT_ADD,
            _h_debug_breakpoint_add,
        ),
        (
            "cloudlib_debug_breakpoint_remove",
            "Delete one breakpoint and its requests, by the id from cloudlib_debug_breakpoint_add. "
            "Returns the remaining breakpoints; an unknown id answers NOT_FOUND. Needs an attached "
            "session. Pass the same scope+token that created it — a breakpoint owned by another "
            "scope is not found here and cannot be removed.",
            _SCHEMA_DEBUG_BREAKPOINT_REMOVE,
            _h_debug_breakpoint_remove,
        ),
        (
            "cloudlib_debug_breakpoints",
            "Every registered breakpoint with its id, target and state (PENDING/ARMED/FAILED). Needs "
            "an attached session. Returns only the calling scope's breakpoints.",
            _SCHEMA_DEBUG_SCOPED_EMPTY,
            _h_debug_breakpoints,
        ),
        (
            "cloudlib_debug_exception",
            "Set an exception breakpoint on className — a fully qualified class name, a glob like "
            "'com.foo.*' (or 'com.foo.*Exception'), or a bare substring matched against the thrown "
            "class's name. caught/uncaught choose which throws are reported (uncaught defaults true, "
            "caught defaults false), and hold=true parks the throwing thread until "
            "cloudlib_debug_resume — inspect the throw site with cloudlib_debug_frames — while "
            "hold=false records the snapshot and releases it. Returns {id, state} with the same "
            "PENDING/ARMED/FAILED terms as cloudlib_debug_breakpoint_add. Needs an attached session. "
            "Pass scope+token to own the exception breakpoint.",
            _SCHEMA_DEBUG_EXCEPTION,
            _h_debug_exception,
        ),
        (
            "cloudlib_debug_exception_remove",
            "Delete one exception breakpoint and its request, by the id from "
            "cloudlib_debug_exception. Returns the remaining exception breakpoints; an unknown id "
            "answers NOT_FOUND. Needs an attached session. Pass the same scope+token that created "
            "it; another scope's exception breakpoint is NOT_FOUND here.",
            _SCHEMA_DEBUG_EXCEPTION_REMOVE,
            _h_debug_exception_remove,
        ),
        (
            "cloudlib_debug_exceptions",
            "Every registered exception breakpoint with its id, class pattern, caught/uncaught "
            "flags and state. Needs an attached session. Returns only the calling scope's exception "
            "breakpoints.",
            _SCHEMA_DEBUG_EXCEPTIONS,
            _h_debug_exceptions,
        ),
        (
            "cloudlib_debug_watchpoint_add",
            "Watch a field on className for access (reads) and/or modification (writes); at least "
            "one of the two must be true. Same pending-until-the-class-loads terms as a breakpoint, "
            "and the same {id, state}. Needs an attached session; neither flag set answers BAD_REQUEST. "
            "Pass scope+token to own the watchpoint.",
            _SCHEMA_DEBUG_WATCHPOINT_ADD,
            _h_debug_watchpoint_add,
        ),
        (
            "cloudlib_debug_watchpoint_remove",
            "Delete one watchpoint and its requests, by the id from cloudlib_debug_watchpoint_add. "
            "Returns the remaining watchpoints; an unknown id answers NOT_FOUND. Needs an attached "
            "session. Pass the same scope+token that created it; another scope's watchpoint is "
            "NOT_FOUND here.",
            _SCHEMA_DEBUG_WATCHPOINT_REMOVE,
            _h_debug_watchpoint_remove,
        ),
        (
            "cloudlib_debug_watchpoints",
            "Every registered watchpoint with its id, field, access/modify flags and state "
            "(PENDING/ARMED/FAILED). Needs an attached session. Returns only the calling scope's "
            "watchpoints.",
            _SCHEMA_DEBUG_SCOPED_EMPTY,
            _h_debug_watchpoints,
        ),
        (
            "cloudlib_debug_events",
            "Poll the recorded events (kind breakpoint|watchpoint|track) with a cursor: returns the "
            "events with a sequence number greater than after, oldest first, plus latestSeq. Poll by "
            "passing the previous call's latestSeq as after — the log is a bounded ring buffer, so an "
            "old cursor may have been overwritten. limit defaults to 200 and is capped at 500. Needs "
            "an attached session. Returns only the calling scope's events, so pass the same scope "
            "you set the probes with.",
            _SCHEMA_DEBUG_EVENTS,
            _h_debug_events,
        ),
        (
            "cloudlib_debug_frames",
            "The stored hit snapshot of one event (its seq from cloudlib_debug_events): the probe, "
            "the thread, the hit location {class, method, line} and up to 8 frames with their locals, "
            "exactly as captured at the hit. Use it to inspect the state a breakpoint or watchpoint "
            "fired in; an unknown sequence — or one belonging to another scope — answers NOT_FOUND. "
            "Needs an attached session.",
            _SCHEMA_DEBUG_FRAMES,
            _h_debug_frames,
        ),
        (
            "cloudlib_debug_resume",
            "Release threads suspended by a hold=true probe. Returns {resumed:<n>}. Call it after "
            "inspecting the snapshot of a hold hit, or the client thread stays suspended and the "
            "game does not tick. With scope it releases only threads your own probes held; without "
            "it, every held thread. Needs an attached session.",
            _SCHEMA_DEBUG_SCOPED_EMPTY,
            _h_debug_resume,
        ),
        (
            "cloudlib_debug_eval",
            "Evaluate an expression against a held (parked) thread's frame — so a hold breakpoint "
            "(cloudlib_debug_breakpoint_add hold=true, or a hold exception breakpoint) must have hit "
            "first; with no parked thread this answers NOT_RUNNING, and cloudlib_debug_resume releases "
            "it afterwards. Locals and 'this' come from the frame and field reads ignore Java access "
            "control, so private members are in reach. allowInvoke permits real method calls in the "
            "game JVM (they run live code, so leave it false unless the call is what you are studying); "
            "compile forces the javac snippet tier, which is what supports lambdas and method "
            "references. threadId/frame pick which parked thread and how deep in its stack to "
            "evaluate. Returns the evaluated value, or an error explaining why it could not be "
            "evaluated.",
            _SCHEMA_DEBUG_EVAL,
            _h_debug_eval,
        ),
        (
            "cloudlib_debug_track_add",
            "Register a tick-polled value tracker: each client tick the root object is resolved, path "
            "is walked over it, and any change to the ending value is appended to the event log as a "
            "track event (read them with cloudlib_debug_events). The root is evaluated once here, so "
            "an unknown root or an unresolvable path is rejected with BAD_REQUEST before the tracker "
            "exists. Pass fieldOnly=true to walk declared fields only and refuse getters, so "
            "sampling has zero behavioural side effects. Returns {name, root, path, fieldOnly}; "
            "each change after the first carries deltaMs, the milliseconds since the tracker's "
            "previous change. Trackers are plain reflection and do NOT need an attached session; "
            "pass scope+token to own the tracker.",
            _SCHEMA_DEBUG_TRACK_ADD,
            _h_debug_track_add,
        ),
        (
            "cloudlib_debug_track_remove",
            "Remove the tracker with this name. Returns {name, removed}; an unknown name — or one "
            "owned by another scope — answers NOT_FOUND. Needs no attached session; pass the same "
            "scope+token that created it.",
            _SCHEMA_DEBUG_TRACK_REMOVE,
            _h_debug_track_remove,
        ),
        (
            "cloudlib_debug_tracks",
            "Every registered tracker with its name, root and path. Needs no attached session. "
            "Returns only the calling scope's trackers.",
            _SCHEMA_DEBUG_SCOPED_EMPTY,
            _h_debug_tracks,
        ),
    ],
    "net": [
        (
            "cloudlib_net_tap",
            "Start capturing CloudLib network payloads. types is a list of ResourceLocation patterns "
            "— an exact id or a prefix ending in '*', e.g. 'cloudlib:*' — and at least one is "
            "required. Returns {id, types, decode}. Pass decode=true to have each captured payload's "
            "body rendered into its events (slower, larger); the default records envelope metadata "
            "only. Read what it captured with cloudlib_net_packets and summarise with "
            "cloudlib_net_stats. Taps belong to the calling scope, so another scope can neither list "
            "nor remove this one.",
            _SCHEMA_NET_TAP,
            _h_net_tap,
        ),
        (
            "cloudlib_net_tap_remove",
            "Stop one tap by the id from cloudlib_net_tap. Returns {id, removed}; a tap owned by "
            "another scope, or an unknown id, answers NOT_FOUND.",
            _SCHEMA_NET_TAP_REMOVE,
            _h_net_tap_remove,
        ),
        (
            "cloudlib_net_taps",
            "List the taps this scope holds: {taps: [...]}. Returns only the calling scope's taps "
            "(the default scope 0 when no scope is named).",
            _SCHEMA_NET_TAPS,
            _h_net_taps,
        ),
        (
            "cloudlib_net_packets",
            "Poll the tapped payloads with a cursor: {events: [{seq, tick, direction, type, scope, "
            "body?}], latestSeq}. after returns only packets above that sequence — pass the previous "
            "call's latestSeq to poll incrementally (the ring is bounded, so an old cursor may have "
            "been overwritten). type filters by ResourceLocation prefix, direction by "
            "clientbound|serverbound; body is present only for a decode=true tap. limit defaults to "
            "200 and is capped at 500. Returns only the calling scope's events.",
            _SCHEMA_NET_PACKETS,
            _h_net_packets,
        ),
        (
            "cloudlib_net_stats",
            "Per-type payload counters for the calling scope: {counts: {type: n}}.",
            _SCHEMA_NET_STATS,
            _h_net_stats,
        ),
    ],
    "expose": [
        (
            "cloudlib_expose_sessions",
            "The live expose sessions the client holds: {sessions: [{kindId, locator, state, "
            "generation, wanted, granted, values: {channelId: rendered}}]}. values carries the "
            "current rendered value per granted channel (an unreadable value is null, not absent). "
            "A client with no world and no session answers an empty sessions array, which is an "
            "observation rather than an error. Read-only and global: a scope+token pair is checked "
            "but does not filter the answer.",
            _SCHEMA_EXPOSE_SESSIONS,
            _h_expose_sessions,
        ),
        (
            "cloudlib_expose_values",
            "The history of expose value changes: {events: [{seq, tick, kindId, locator, channel, "
            "from, to}], latestSeq}. after is a cursor — pass the previous call's latestSeq to poll "
            "incrementally; kindId narrows to one expose kind by its rendered id. limit defaults to "
            "200. Read-only and global: a scope+token pair is checked but does not filter the ring.",
            _SCHEMA_EXPOSE_VALUES,
            _h_expose_values,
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
    # A failure here (e.g. a stream that still cannot encode the payload) must
    # never take the read loop down with it: a dropped reply costs one tool call,
    # a dead loop costs the whole session.
    try:
        sys.stdout.write(json.dumps(message, ensure_ascii=False) + "\n")
        sys.stdout.flush()
    except Exception as exc:
        log("could not write a protocol message (%r); continuing" % exc)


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
    _configure_stdio()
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
