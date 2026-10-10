#!/usr/bin/env python3
"""Smoke tests for the cloudlib-debug MCP adapter (stdlib unittest only).

Run either way:
    python3 tools/cloudlib-debug-mcp/test_server.py
    python3 -m unittest discover -s tools/cloudlib-debug-mcp

The subprocess tests exercise the real stdio protocol; the unit tests import server.py
and monkeypatch _request (the HTTP GET) or _OPENER (the urllib opener) so no running
client is needed.
"""

import io
import json
import os
import subprocess
import sys
import tempfile
import unittest
import urllib.error
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import server  # noqa: E402  (import after the path is set)

SERVER_PY = os.path.join(os.path.dirname(os.path.abspath(__file__)), "server.py")
EXPECTED_TOOL_COUNT = 51


def _rpc_lines():
    return "\n".join(
        [
            json.dumps(
                {
                    "jsonrpc": "2.0",
                    "id": 1,
                    "method": "initialize",
                    "params": {
                        "protocolVersion": "2024-11-05",
                        "capabilities": {},
                        "clientInfo": {"name": "smoke", "version": "0"},
                    },
                }
            ),
            json.dumps({"jsonrpc": "2.0", "method": "notifications/initialized"}),
            json.dumps({"jsonrpc": "2.0", "id": 2, "method": "tools/list"}),
        ]
    ) + "\n"


def _fake_export_envelope(base64_value="A" * 256):
    """A /ui/export envelope shaped like AgentToolServiceImpl.uiExport."""
    return {
        "schema": 1,
        "ok": True,
        "tick": 7,
        "data": {
            "schema": 1,
            "scene": 0,
            "liveScenesVersion": 3,
            "kind": "screen",
            "screenClass": "FakeScreen",
            "filter": "all",
            "frame": {
                "pixelWidth": 320,
                "pixelHeight": 240,
                "guiWidth": 320,
                "guiHeight": 240,
                "scaleX": 1.0,
                "scaleY": 1.0,
            },
            "image": {"path": "/tmp/fake-export.png", "width": 320, "height": 240, "base64": base64_value},
            "marks": [
                {
                    "n": 1,
                    "route": "Fake#0/Panel#1",
                    "type": "panel",
                    "key": "panel",
                    "text": "",
                    "boundsGui": {"x": 0, "y": 0, "width": 10, "height": 10},
                    "boundsPixel": {"x": 0, "y": 0, "width": 10, "height": 10},
                    "visible": True,
                    "interactive": True,
                    "focused": False,
                    "zIndex": 0,
                    "parentRoute": "Fake#0",
                    "clipped": False,
                }
            ],
            "markCount": 1,
            "omitted": 0,
        },
    }


class _FakeResponse:
    status = 200

    def __init__(self, body):
        self._body = body

    def getcode(self):
        return self.status

    def read(self):
        return self._body

    def __enter__(self):
        return self

    def __exit__(self, *exc):
        return False


class _FakeOpener:
    """Stands in for server._OPENER; either answers with a body or raises."""

    def __init__(self, body=None, error=None):
        self.body = body
        self.error = error

    def open(self, request, timeout=None):
        if self.error is not None:
            raise self.error
        return _FakeResponse(self.body)


HEALTH_OK = json.dumps({"schema": 1, "ok": True, "tick": 1, "data": {"gameState": "IN_GAME"}}).encode("utf-8")


class _RecordingOpener:
    """Answers every request with one body and keeps the URLs and bodies it saw."""

    def __init__(self, body):
        self.body = body
        self.urls = []
        self.bodies = []

    def open(self, request, timeout=None):
        self.urls.append(request.full_url)
        self.bodies.append(request.data)
        return _FakeResponse(self.body)


class ToolsListSubprocessTest(unittest.TestCase):
    def test_lists_all_tools_including_export(self):
        proc = subprocess.run(
            [sys.executable, SERVER_PY],
            input=_rpc_lines(),
            capture_output=True,
            text=True,
            timeout=60,
        )
        self.assertEqual(proc.returncode, 0, proc.stderr)

        responses = {}
        for line in proc.stdout.splitlines():
            line = line.strip()
            if line:
                message = json.loads(line)
                responses[message.get("id")] = message

        self.assertIn(2, responses, "no tools/list response on stdout")
        tools = responses[2]["result"]["tools"]
        self.assertEqual(len(tools), EXPECTED_TOOL_COUNT)
        names = [tool["name"] for tool in tools]
        self.assertIn("cloudlib_ui_export", names)

        export = next(tool for tool in tools if tool["name"] == "cloudlib_ui_export")
        self.assertIn("scene", export["inputSchema"]["required"])
        self.assertIn("all", export["inputSchema"]["properties"])
        self.assertIn("maxMarks", export["inputSchema"]["properties"])

        tree = next(tool for tool in tools if tool["name"] == "cloudlib_ui_tree")
        self.assertIn("slim", tree["inputSchema"]["properties"])

        screenshot = next(tool for tool in tools if tool["name"] == "cloudlib_ui_screenshot")
        self.assertIn("scene", screenshot["inputSchema"]["properties"]["route"]["description"])

        self.assertIn("cloudlib_jvm_threads", names)
        self.assertIn("cloudlib_jvm_memory", names)
        self.assertIn("cloudlib_jvm_perf", names)

        threads = next(tool for tool in tools if tool["name"] == "cloudlib_jvm_threads")
        self.assertEqual(threads["inputSchema"]["properties"]["stacks"]["default"], False)

        self.assertIn("cloudlib_world_block", names)
        self.assertIn("cloudlib_world_entities", names)
        self.assertIn("cloudlib_world_entity", names)
        self.assertIn("cloudlib_world_player", names)

        block = next(tool for tool in tools if tool["name"] == "cloudlib_world_block")
        self.assertEqual(block["inputSchema"]["required"], ["x", "y", "z"])
        entity = next(tool for tool in tools if tool["name"] == "cloudlib_world_entity")
        self.assertEqual(entity["inputSchema"]["required"], ["id"])

        debug_names = [name for name in names if name.startswith("cloudlib_debug_")]
        self.assertEqual(len(debug_names), 22)
        self.assertIn("cloudlib_debug_scope_open", names)
        self.assertIn("cloudlib_debug_scope_close", names)
        self.assertIn("cloudlib_debug_scopes", names)
        self.assertIn("cloudlib_debug_attach", names)
        self.assertIn("cloudlib_debug_frames", names)
        self.assertIn("cloudlib_debug_track_add", names)

        breakpoint_add = next(tool for tool in tools if tool["name"] == "cloudlib_debug_breakpoint_add")
        self.assertEqual(breakpoint_add["inputSchema"]["required"], ["className"])
        self.assertEqual(
            sorted(breakpoint_add["inputSchema"]["properties"]),
            ["className", "condition", "hold", "line", "log", "logHit", "method", "scope", "token"],
        )
        # condition/log/logHit are the optional extras; only className is required.
        for extra in ("condition", "log", "logHit"):
            self.assertIn(extra, breakpoint_add["inputSchema"]["properties"])

        exception = next(tool for tool in tools if tool["name"] == "cloudlib_debug_exception")
        self.assertEqual(exception["inputSchema"]["required"], ["className"])
        self.assertEqual(
            sorted(exception["inputSchema"]["properties"]),
            ["caught", "className", "hold", "scope", "token", "uncaught"],
        )
        self.assertEqual(exception["inputSchema"]["properties"]["caught"]["default"], False)
        self.assertEqual(exception["inputSchema"]["properties"]["uncaught"]["default"], True)

        exception_remove = next(tool for tool in tools if tool["name"] == "cloudlib_debug_exception_remove")
        self.assertEqual(exception_remove["inputSchema"]["required"], ["id"])

        exceptions = next(tool for tool in tools if tool["name"] == "cloudlib_debug_exceptions")
        self.assertEqual(sorted(exceptions["inputSchema"]["properties"]), ["scope", "token"])
        self.assertNotIn("required", exceptions["inputSchema"])

        eval_tool = next(tool for tool in tools if tool["name"] == "cloudlib_debug_eval")
        self.assertEqual(eval_tool["inputSchema"]["required"], ["expression"])
        self.assertEqual(
            sorted(eval_tool["inputSchema"]["properties"]),
            ["allowInvoke", "compile", "expression", "frame", "scope", "threadId", "token"],
        )
        self.assertEqual(eval_tool["inputSchema"]["properties"]["allowInvoke"]["default"], False)
        self.assertEqual(eval_tool["inputSchema"]["properties"]["compile"]["default"], False)

        watchpoint_add = next(tool for tool in tools if tool["name"] == "cloudlib_debug_watchpoint_add")
        self.assertEqual(watchpoint_add["inputSchema"]["required"], ["className", "field"])

        scope_close = next(tool for tool in tools if tool["name"] == "cloudlib_debug_scope_close")
        self.assertEqual(scope_close["inputSchema"]["required"], ["scope", "token"])

        # Every scoped debug tool offers scope+token; only scope_close requires them.
        unscoped = {"cloudlib_debug_scope_open", "cloudlib_debug_scopes"}
        for tool in tools:
            if tool["name"].startswith("cloudlib_debug_") and tool["name"] not in unscoped:
                properties = tool["inputSchema"]["properties"]
                self.assertIn("scope", properties, tool["name"])
                self.assertIn("token", properties, tool["name"])
                if tool["name"] != "cloudlib_debug_scope_close":
                    self.assertNotIn("scope", tool["inputSchema"].get("required", []), tool["name"])

        new_names = [
            "cloudlib_net_tap",
            "cloudlib_net_tap_remove",
            "cloudlib_net_taps",
            "cloudlib_net_packets",
            "cloudlib_net_stats",
            "cloudlib_expose_sessions",
            "cloudlib_expose_values",
            "cloudlib_ui_snapshot",
            "cloudlib_ui_snapshots",
            "cloudlib_ui_diff",
            "cloudlib_ui_snapshot_remove",
        ]
        for name in new_names:
            self.assertIn(name, names, name)

        # The whole net/expose/snapshot surface is scope-aware, and none of it requires the pair.
        for tool in tools:
            if tool["name"].startswith(("cloudlib_net_", "cloudlib_expose_")):
                properties = tool["inputSchema"]["properties"]
                self.assertIn("scope", properties, tool["name"])
                self.assertIn("token", properties, tool["name"])
                self.assertNotIn("scope", tool["inputSchema"].get("required", []), tool["name"])

        snapshot = next(tool for tool in tools if tool["name"] == "cloudlib_ui_snapshot")
        self.assertEqual(snapshot["inputSchema"]["required"], ["scene"])
        self.assertEqual(sorted(snapshot["inputSchema"]["properties"]), ["name", "scene", "scope", "token"])

        net_tap = next(tool for tool in tools if tool["name"] == "cloudlib_net_tap")
        self.assertEqual(net_tap["inputSchema"]["required"], ["types"])
        self.assertEqual(net_tap["inputSchema"]["properties"]["decode"]["default"], False)

        diff = next(tool for tool in tools if tool["name"] == "cloudlib_ui_diff")
        self.assertEqual(diff["inputSchema"]["required"], ["a", "b"])

    def test_survives_ascii_stdio_encoding(self):
        env = dict(os.environ)
        env["PYTHONIOENCODING"] = "ascii"
        env.pop("CLOUDLIB_DEBUG_URL", None)

        proc = subprocess.run(
            [sys.executable, SERVER_PY],
            input=_rpc_lines(),
            capture_output=True,
            text=True,
            timeout=60,
            env=env,
        )

        self.assertEqual(proc.returncode, 0, proc.stderr)
        self.assertEqual(proc.stderr, "", "the adapter must keep stderr silent on a clean run")
        responses = [json.loads(line) for line in proc.stdout.splitlines() if line.strip()]
        listing = next(message for message in responses if message.get("id") == 2)
        tools = listing["result"]["tools"]
        self.assertEqual(len(tools), EXPECTED_TOOL_COUNT)
        self.assertIn("cloudlib_ui_export", [tool["name"] for tool in tools])


class RequestCaptureMixin:
    """Replace server._request with a recorder plus a canned envelope.

    Each recorded call is the 4-tuple (method, path, query, body); GET tools
    leave body None and POST tools leave query empty.
    """

    def capture(self, envelope):
        calls = []

        def fake_request(method, path, query=None, body=None):
            calls.append((method, path, dict(query or {}), body))
            return envelope

        patcher = mock.patch.object(server, "_request", fake_request)
        patcher.start()
        self.addCleanup(patcher.stop)
        return calls


class UiExportHandlerTest(RequestCaptureMixin, unittest.TestCase):
    def test_requests_base64_and_emits_image_with_stripped_manifest(self):
        calls = self.capture(_fake_export_envelope())

        result = server._h_ui_export({"scene": 0, "all": True, "maxMarks": 5})

        method, path, query, _recorded_body = calls[0]
        self.assertEqual((method, path), ("GET", "/ui/export"))
        self.assertEqual(query["scene"], 0)
        self.assertTrue(query["all"])
        self.assertEqual(query["maxMarks"], 5)
        self.assertEqual(query["format"], "base64")

        self.assertFalse(result["isError"])
        images = [block for block in result["content"] if block["type"] == "image"]
        self.assertEqual(len(images), 1)
        self.assertEqual(images[0]["data"], "A" * 256)
        self.assertEqual(images[0]["mimeType"], "image/png")

        texts = [block for block in result["content"] if block["type"] == "text"]
        self.assertEqual(len(texts), 1)
        self.assertNotIn("base64", texts[0]["text"])
        manifest = json.loads(texts[0]["text"])
        self.assertNotIn("base64", manifest["data"]["image"])
        self.assertEqual(manifest["data"]["markCount"], 1)
        self.assertEqual(manifest["data"]["marks"][0]["n"], 1)
        self.assertEqual(manifest["data"]["marks"][0]["route"], "Fake#0/Panel#1")

    def test_tiny_base64_yields_no_image_block(self):
        calls = self.capture(_fake_export_envelope(base64_value="QUJD"))

        result = server._h_ui_export({"scene": 0})

        self.assertEqual(calls[0][2]["format"], "base64")
        self.assertEqual([block for block in result["content"] if block["type"] == "image"], [])
        manifest = json.loads(result["content"][0]["text"])
        self.assertNotIn("base64", manifest["data"]["image"])


class UiTreeSlimTest(RequestCaptureMixin, unittest.TestCase):
    def test_slim_defaults_true(self):
        calls = self.capture({"schema": 1, "ok": True, "tick": 1, "data": {}})

        server._h_ui_tree({"scene": 0})

        self.assertIs(calls[0][2]["slim"], True)

    def test_slim_false_passes_through(self):
        calls = self.capture({"schema": 1, "ok": True, "tick": 1, "data": {}})

        server._h_ui_tree({"scene": 0, "slim": False})

        self.assertIs(calls[0][2]["slim"], False)


class JvmToolsTest(RequestCaptureMixin, unittest.TestCase):
    ENVELOPE = {"schema": 1, "ok": True, "tick": 5, "data": {}}

    def test_threads_omits_stacks_by_default(self):
        calls = self.capture(self.ENVELOPE)

        server._h_jvm_threads({})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/jvm/threads"))
        # _request drops None values, so the default request carries no stacks param
        # at all and the server's own default (false) applies.
        self.assertIs(calls[0][2]["stacks"], None)

    def test_threads_default_url_has_no_stacks_param(self):
        opener = _RecordingOpener(json.dumps(self.ENVELOPE).encode("utf-8"))
        with mock.patch.object(server, "_OPENER", opener), mock.patch.dict(
            os.environ, {"CLOUDLIB_DEBUG_URL": "http://127.0.0.1:8790"}
        ):
            result = server._h_jvm_threads({})

        self.assertFalse(result["isError"])
        self.assertEqual(opener.urls, ["http://127.0.0.1:8790/jvm/threads"])

    def test_threads_passes_stacks_true(self):
        calls = self.capture(self.ENVELOPE)

        server._h_jvm_threads({"stacks": True})

        self.assertEqual(calls[0][1], "/jvm/threads")
        self.assertIs(calls[0][2]["stacks"], True)

    def test_memory_is_a_bare_get(self):
        calls = self.capture(self.ENVELOPE)

        result = server._h_jvm_memory({})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/jvm/memory"))
        self.assertEqual(calls[0][2], {})
        self.assertFalse(result["isError"])

    def test_perf_is_a_bare_get(self):
        calls = self.capture(self.ENVELOPE)

        result = server._h_jvm_perf({})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/jvm/perf"))
        self.assertEqual(calls[0][2], {})
        self.assertFalse(result["isError"])


class WorldToolsTest(RequestCaptureMixin, unittest.TestCase):
    ENVELOPE = {"schema": 1, "ok": True, "tick": 9, "data": {}}

    def test_block_sends_all_three_coordinates(self):
        calls = self.capture(self.ENVELOPE)

        result = server._h_world_block({"x": 1, "y": -60, "z": 42})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/world/block"))
        self.assertEqual(calls[0][2], {"x": 1, "y": -60, "z": 42})
        self.assertFalse(result["isError"])

    def test_block_default_url_carries_every_coordinate(self):
        opener = _RecordingOpener(json.dumps(self.ENVELOPE).encode("utf-8"))
        with mock.patch.object(server, "_OPENER", opener), mock.patch.dict(
            os.environ, {"CLOUDLIB_DEBUG_URL": "http://127.0.0.1:8790"}
        ):
            server._h_world_block({"x": 1, "y": -60, "z": 42})

        self.assertEqual(opener.urls, ["http://127.0.0.1:8790/world/block?x=1&y=-60&z=42"])

    def test_entities_passes_explicit_radius(self):
        calls = self.capture(self.ENVELOPE)

        server._h_world_entities({"radius": 12.5})

        self.assertEqual(calls[0][1], "/world/entities")
        self.assertEqual(calls[0][2]["radius"], 12.5)

    def test_entities_omits_radius_when_absent(self):
        calls = self.capture(self.ENVELOPE)

        server._h_world_entities({})

        self.assertEqual(calls[0][1], "/world/entities")
        # _request drops None values, so the default request carries no radius param
        # at all and the server's own default (32, max 256) applies.
        self.assertIs(calls[0][2]["radius"], None)

    def test_entities_default_url_has_no_radius_param(self):
        opener = _RecordingOpener(json.dumps(self.ENVELOPE).encode("utf-8"))
        with mock.patch.object(server, "_OPENER", opener), mock.patch.dict(
            os.environ, {"CLOUDLIB_DEBUG_URL": "http://127.0.0.1:8790"}
        ):
            server._h_world_entities({})

        self.assertEqual(opener.urls, ["http://127.0.0.1:8790/world/entities"])

    def test_entities_null_radius_is_also_omitted(self):
        calls = self.capture(self.ENVELOPE)

        server._h_world_entities({"radius": None})

        self.assertIs(calls[0][2]["radius"], None)

    def test_entity_sends_the_id(self):
        calls = self.capture(self.ENVELOPE)

        server._h_world_entity({"id": 7})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/world/entity"))
        self.assertEqual(calls[0][2], {"id": 7})

    def test_player_is_a_bare_get(self):
        calls = self.capture(self.ENVELOPE)

        result = server._h_world_player({})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/world/player"))
        self.assertEqual(calls[0][2], {})
        self.assertFalse(result["isError"])


class DebugToolsTest(RequestCaptureMixin, unittest.TestCase):
    ENVELOPE = {"schema": 1, "ok": True, "tick": 11, "data": {}}

    def test_attach_is_a_bare_post(self):
        calls = self.capture(self.ENVELOPE)

        result = server._h_debug_attach({})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/debug/attach"))
        self.assertEqual(calls[0][3], {})
        self.assertFalse(result["isError"])

    def test_detach_is_a_bare_post(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_detach({})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/debug/detach"))
        self.assertEqual(calls[0][3], {})

    def test_status_is_a_bare_get(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_status({})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/debug/status"))
        # _request drops None, so an unscoped call sends no scope/token params at all.
        self.assertIs(calls[0][2]["scope"], None)
        self.assertIs(calls[0][2]["token"], None)

    def test_breakpoint_add_sends_line_and_hold(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_breakpoint_add({"className": "a.B", "line": 42, "hold": True})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/debug/breakpoint"))
        self.assertEqual(calls[0][3], {"className": "a.B", "line": 42, "hold": True})

    def test_breakpoint_add_omits_the_unused_locator(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_breakpoint_add({"className": "a.B", "method": "tick"})

        # hold defaults false and method is used, so line must not be sent as null.
        self.assertEqual(calls[0][3], {"className": "a.B", "method": "tick", "hold": False})

    def test_breakpoint_remove_sends_the_id(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_breakpoint_remove({"id": 3})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/debug/breakpoint/remove"))
        self.assertEqual(calls[0][3], {"id": 3})

    def test_breakpoints_is_a_bare_get(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_breakpoints({})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/debug/breakpoints"))

    def test_watchpoint_add_sends_field_and_flags(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_watchpoint_add({"className": "a.B", "field": "count", "modify": True})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/debug/watchpoint"))
        self.assertEqual(calls[0][3], {"className": "a.B", "field": "count", "access": False, "modify": True})

    def test_watchpoint_add_defaults_both_flags_false(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_watchpoint_add({"className": "a.B", "field": "count"})

        self.assertEqual(calls[0][3], {"className": "a.B", "field": "count", "access": False, "modify": False})

    def test_watchpoint_remove_sends_the_id(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_watchpoint_remove({"id": 9})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/debug/watchpoint/remove"))
        self.assertEqual(calls[0][3], {"id": 9})

    def test_watchpoints_is_a_bare_get(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_watchpoints({})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/debug/watchpoints"))

    def test_events_passes_cursor_and_limit(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_events({"after": 17, "limit": 50})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/debug/events"))
        self.assertEqual(calls[0][2]["after"], 17)
        self.assertEqual(calls[0][2]["limit"], 50)

    def test_events_omits_absent_cursor_and_limit(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_events({})

        # _request drops None query values, so the server defaults (after=0, limit=200) apply.
        self.assertIs(calls[0][2]["after"], None)
        self.assertIs(calls[0][2]["limit"], None)

    def test_events_default_url_has_no_cursor_params(self):
        opener = _RecordingOpener(json.dumps(self.ENVELOPE).encode("utf-8"))
        with mock.patch.object(server, "_OPENER", opener), mock.patch.dict(
            os.environ, {"CLOUDLIB_DEBUG_URL": "http://127.0.0.1:8790"}
        ):
            server._h_debug_events({})

        self.assertEqual(opener.urls, ["http://127.0.0.1:8790/debug/events"])

    def test_frames_sends_the_event_seq(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_frames({"event": 4})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/debug/frames"))
        self.assertEqual(calls[0][2]["event"], 4)
        self.assertIs(calls[0][2]["scope"], None)

    def test_resume_is_a_bare_post(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_resume({})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/debug/resume"))
        self.assertEqual(calls[0][3], {})

    def test_track_add_sends_name_root_and_path(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_track_add({"name": "px", "root": "player", "path": "position.x"})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/debug/track"))
        self.assertEqual(calls[0][3], {"name": "px", "root": "player", "path": "position.x"})

    def test_track_add_omits_absent_path(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_track_add({"name": "px", "root": "screen"})

        # No path means the root value itself; the server resolves "" for an absent path.
        self.assertEqual(calls[0][3], {"name": "px", "root": "screen"})

    def test_track_add_omits_absent_field_only(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_track_add({"name": "px", "root": "screen", "path": "marker"})

        # fieldOnly defaults to false server-side, so an unset argument is not sent at all.
        self.assertEqual(calls[0][3], {"name": "px", "root": "screen", "path": "marker"})
        self.assertNotIn("fieldOnly", calls[0][3])

    def test_track_add_passes_field_only(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_track_add({"name": "px", "root": "screen", "path": "marker", "fieldOnly": True})

        self.assertEqual(
            calls[0][3],
            {"name": "px", "root": "screen", "path": "marker", "fieldOnly": True},
        )

    def test_track_remove_sends_the_name(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_track_remove({"name": "px"})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/debug/track/remove"))
        self.assertEqual(calls[0][3], {"name": "px"})

    def test_tracks_is_a_bare_get(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_tracks({})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/debug/tracks"))

    def test_breakpoint_add_posts_a_json_body(self):
        opener = _RecordingOpener(json.dumps(self.ENVELOPE).encode("utf-8"))
        with mock.patch.object(server, "_OPENER", opener), mock.patch.dict(
            os.environ, {"CLOUDLIB_DEBUG_URL": "http://127.0.0.1:8790"}
        ):
            result = server._h_debug_breakpoint_add({"className": "a.B", "line": 42, "hold": True})

        self.assertFalse(result["isError"])
        self.assertEqual(opener.urls, ["http://127.0.0.1:8790/debug/breakpoint"])
        self.assertEqual(
            json.loads(opener.bodies[0].decode("utf-8")),
            {"className": "a.B", "line": 42, "hold": True},
        )


class DebugScopeTest(RequestCaptureMixin, unittest.TestCase):
    ENVELOPE = {"schema": 1, "ok": True, "tick": 12, "data": {}}
    SCOPE = {"scope": 7, "token": "11111111-2222-3333-4444-555555555555"}

    def test_scope_open_posts_name_and_ttl(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_scope_open({"name": "subagent", "ttlSeconds": 120})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/debug/scope"))
        self.assertEqual(calls[0][3], {"name": "subagent", "ttlSeconds": 120})

    def test_scope_open_omits_absent_name_and_ttl(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_scope_open({})

        # The server then applies name 'scope-<id>' and ttlSeconds 600.
        self.assertEqual(calls[0][3], {})

    def test_scope_close_posts_scope_and_token(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_scope_close({"scope": 7, "token": "tok"})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/debug/scope/close"))
        self.assertEqual(calls[0][3], {"scope": 7, "token": "tok"})

    def test_scopes_is_a_bare_get(self):
        calls = self.capture(self.ENVELOPE)

        result = server._h_debug_scopes({})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/debug/scopes"))
        self.assertEqual(calls[0][2], {})
        self.assertFalse(result["isError"])

    def test_post_tools_omit_absent_scope_and_token(self):
        # attach/detach/resume are body-only, so an unscoped call is still an empty body.
        for handler in (server._h_debug_attach, server._h_debug_detach, server._h_debug_resume):
            with self.subTest(handler=handler.__name__):
                calls = self.capture(self.ENVELOPE)
                handler({})
                self.assertEqual(calls[0][3], {})

    def test_get_tools_omit_absent_scope_and_token(self):
        for handler, args in (
            (server._h_debug_status, {}),
            (server._h_debug_breakpoints, {}),
            (server._h_debug_watchpoints, {}),
            (server._h_debug_tracks, {}),
            (server._h_debug_events, {}),
            (server._h_debug_frames, {"event": 4}),
        ):
            with self.subTest(handler=handler.__name__):
                calls = self.capture(self.ENVELOPE)
                handler(args)
                # _request drops None, so neither scope nor token reaches the URL.
                self.assertIs(calls[0][2]["scope"], None)
                self.assertIs(calls[0][2]["token"], None)

    def test_scoped_get_url_carries_scope_and_token(self):
        opener = _RecordingOpener(json.dumps(self.ENVELOPE).encode("utf-8"))
        with mock.patch.object(server, "_OPENER", opener), mock.patch.dict(
            os.environ, {"CLOUDLIB_DEBUG_URL": "http://127.0.0.1:8790"}
        ):
            server._h_debug_breakpoints(dict(self.SCOPE))

        self.assertEqual(
            opener.urls,
            [
                "http://127.0.0.1:8790/debug/breakpoints?scope=7"
                "&token=11111111-2222-3333-4444-555555555555"
            ],
        )

    def test_scoped_body_carries_scope_and_token(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_attach(dict(self.SCOPE))

        self.assertEqual(
            calls[0][3],
            {"scope": 7, "token": "11111111-2222-3333-4444-555555555555"},
        )

    def test_scoped_breakpoint_add_merges_scope_with_its_own_fields(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_breakpoint_add(dict(self.SCOPE, className="a.B", line=3))

        self.assertEqual(
            calls[0][3],
            {
                "scope": 7,
                "token": "11111111-2222-3333-4444-555555555555",
                "className": "a.B",
                "line": 3,
                "hold": False,
            },
        )

    def test_scoped_events_keeps_cursor_and_scope(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_events(dict(self.SCOPE, after=9, limit=25))

        self.assertEqual(
            calls[0][2],
            {"after": 9, "limit": 25, "scope": 7, "token": "11111111-2222-3333-4444-555555555555"},
        )

    def test_scoped_track_add_merges_scope_with_its_own_fields(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_track_add(dict(self.SCOPE, name="px", root="player", path="position.x"))

        self.assertEqual(
            calls[0][3],
            {
                "scope": 7,
                "token": "11111111-2222-3333-4444-555555555555",
                "name": "px",
                "root": "player",
                "path": "position.x",
            },
        )

    def test_scoped_remove_tools_merge_scope_with_their_key(self):
        for handler, key, value in (
            (server._h_debug_breakpoint_remove, "id", 3),
            (server._h_debug_watchpoint_remove, "id", 9),
            (server._h_debug_track_remove, "name", "px"),
        ):
            with self.subTest(handler=handler.__name__):
                calls = self.capture(self.ENVELOPE)
                handler(dict(self.SCOPE, **{key: value}))
                self.assertEqual(
                    calls[0][3],
                    {"scope": 7, "token": "11111111-2222-3333-4444-555555555555", key: value},
                )


class DebugExceptionToolsTest(RequestCaptureMixin, unittest.TestCase):
    ENVELOPE = {"schema": 1, "ok": True, "tick": 16, "data": {}}
    SCOPE = {"scope": 5, "token": "eeee-1111-2222"}

    def test_exception_defaults_materialize(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_exception({"className": "com.foo.Bar"})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/debug/exception"))
        # caught=False, uncaught=True and hold=False are the documented adapter defaults.
        self.assertEqual(
            calls[0][3],
            {"className": "com.foo.Bar", "caught": False, "uncaught": True, "hold": False},
        )

    def test_exception_sends_class_name_and_flags(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_exception({"className": "com.foo.*", "caught": True, "uncaught": False, "hold": True})

        self.assertEqual(
            calls[0][3],
            {"className": "com.foo.*", "caught": True, "uncaught": False, "hold": True},
        )

    def test_exception_omits_absent_scope_and_token(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_exception({"className": "Bar"})

        self.assertNotIn("scope", calls[0][3])
        self.assertNotIn("token", calls[0][3])

    def test_exception_scoped_body_carries_scope_and_token(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_exception(dict(self.SCOPE, className="Bar"))

        self.assertEqual(
            calls[0][3],
            {
                "scope": 5,
                "token": "eeee-1111-2222",
                "className": "Bar",
                "caught": False,
                "uncaught": True,
                "hold": False,
            },
        )

    def test_exception_remove_sends_the_id(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_exception_remove({"id": 6})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/debug/exception/remove"))
        self.assertEqual(calls[0][3], {"id": 6})

    def test_exception_remove_scoped_body_carries_scope_and_token(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_exception_remove(dict(self.SCOPE, id=6))

        self.assertEqual(calls[0][3], {"scope": 5, "token": "eeee-1111-2222", "id": 6})

    def test_exceptions_is_a_bare_get(self):
        calls = self.capture(self.ENVELOPE)

        result = server._h_debug_exceptions({})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/debug/exceptions"))
        self.assertIs(calls[0][2]["scope"], None)
        self.assertIs(calls[0][2]["token"], None)
        self.assertFalse(result["isError"])

    def test_exceptions_scoped_url_carries_scope_and_token(self):
        opener = _RecordingOpener(json.dumps(self.ENVELOPE).encode("utf-8"))
        with mock.patch.object(server, "_OPENER", opener), mock.patch.dict(
            os.environ, {"CLOUDLIB_DEBUG_URL": "http://127.0.0.1:8790"}
        ):
            server._h_debug_exceptions(dict(self.SCOPE))

        self.assertEqual(
            opener.urls,
            ["http://127.0.0.1:8790/debug/exceptions?scope=5&token=eeee-1111-2222"],
        )


class DebugEvalToolsTest(RequestCaptureMixin, unittest.TestCase):
    ENVELOPE = {"schema": 1, "ok": True, "tick": 17, "data": {"value": "42"}}
    SCOPE = {"scope": 3, "token": "cccc-dddd"}

    def test_eval_omits_unset_optionals_and_materializes_defaults(self):
        calls = self.capture(self.ENVELOPE)

        result = server._h_debug_eval({"expression": "this.count + 1"})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/debug/eval"))
        # threadId/frame are omitted so the server picks the parked thread and frame 0, while the
        # two booleans are written out explicitly at their defaults.
        self.assertEqual(calls[0][3], {"expression": "this.count + 1", "allowInvoke": False, "compile": False})
        self.assertNotIn("threadId", calls[0][3])
        self.assertNotIn("frame", calls[0][3])
        self.assertFalse(result["isError"])

    def test_eval_sends_thread_frame_and_flags(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_eval({"expression": "list.size()", "threadId": 12, "frame": 2, "allowInvoke": True, "compile": True})

        self.assertEqual(
            calls[0][3],
            {
                "expression": "list.size()",
                "threadId": 12,
                "frame": 2,
                "allowInvoke": True,
                "compile": True,
            },
        )

    def test_eval_omits_absent_scope_and_token(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_eval({"expression": "1 + 1"})

        self.assertNotIn("scope", calls[0][3])
        self.assertNotIn("token", calls[0][3])

    def test_eval_scoped_body_carries_scope_and_token(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_eval(dict(self.SCOPE, expression="this", threadId=12))

        self.assertEqual(
            calls[0][3],
            {
                "scope": 3,
                "token": "cccc-dddd",
                "expression": "this",
                "threadId": 12,
                "allowInvoke": False,
                "compile": False,
            },
        )

    def test_eval_posts_a_json_body(self):
        opener = _RecordingOpener(json.dumps(self.ENVELOPE).encode("utf-8"))
        with mock.patch.object(server, "_OPENER", opener), mock.patch.dict(
            os.environ, {"CLOUDLIB_DEBUG_URL": "http://127.0.0.1:8790"}
        ):
            result = server._h_debug_eval({"expression": "this"})

        self.assertFalse(result["isError"])
        self.assertEqual(opener.urls, ["http://127.0.0.1:8790/debug/eval"])
        self.assertEqual(
            json.loads(opener.bodies[0].decode("utf-8")),
            {"expression": "this", "allowInvoke": False, "compile": False},
        )


class DebugBreakpointOptionsTest(RequestCaptureMixin, unittest.TestCase):
    ENVELOPE = {"schema": 1, "ok": True, "tick": 18, "data": {}}
    SCOPE = {"scope": 8, "token": "aaaa-9999"}

    def test_breakpoint_omits_condition_log_and_log_hit_when_unset(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_breakpoint_add({"className": "a.B", "line": 7})

        self.assertEqual(calls[0][3], {"className": "a.B", "line": 7, "hold": False})
        for extra in ("condition", "log", "logHit"):
            self.assertNotIn(extra, calls[0][3])

    def test_breakpoint_passes_condition(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_breakpoint_add({"className": "a.B", "line": 7, "condition": "this.count > 3"})

        self.assertEqual(
            calls[0][3],
            {"className": "a.B", "line": 7, "hold": False, "condition": "this.count > 3"},
        )

    def test_breakpoint_passes_log_and_log_hit(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_breakpoint_add({"className": "a.B", "method": "tick", "log": "count={this.count}", "logHit": True})

        self.assertEqual(
            calls[0][3],
            {"className": "a.B", "method": "tick", "hold": False, "log": "count={this.count}", "logHit": True},
        )

    def test_breakpoint_scoped_body_merges_options(self):
        calls = self.capture(self.ENVELOPE)

        server._h_debug_breakpoint_add(
            dict(self.SCOPE, className="a.B", line=7, condition="true", log="x={this}", logHit=False)
        )

        self.assertEqual(
            calls[0][3],
            {
                "scope": 8,
                "token": "aaaa-9999",
                "className": "a.B",
                "line": 7,
                "hold": False,
                "condition": "true",
                "log": "x={this}",
                "logHit": False,
            },
        )


class NetToolsTest(RequestCaptureMixin, unittest.TestCase):
    ENVELOPE = {"schema": 1, "ok": True, "tick": 13, "data": {}}
    SCOPE = {"scope": 4, "token": "aaaa-bbbb-cccc"}

    def test_tap_posts_types_and_decode(self):
        calls = self.capture(self.ENVELOPE)

        server._h_net_tap({"types": ["cloudlib:*", "minecraft:custom_payload"], "decode": True})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/net/tap"))
        self.assertEqual(
            calls[0][3],
            {"types": ["cloudlib:*", "minecraft:custom_payload"], "decode": True},
        )

    def test_tap_defaults_decode_to_false(self):
        calls = self.capture(self.ENVELOPE)

        server._h_net_tap({"types": ["cloudlib:*"]})

        self.assertEqual(calls[0][3], {"types": ["cloudlib:*"], "decode": False})

    def test_tap_omits_absent_scope_and_token(self):
        calls = self.capture(self.ENVELOPE)

        server._h_net_tap({"types": ["cloudlib:*"]})

        self.assertNotIn("scope", calls[0][3])
        self.assertNotIn("token", calls[0][3])

    def test_tap_scoped_body_carries_scope_and_token(self):
        calls = self.capture(self.ENVELOPE)

        server._h_net_tap(dict(self.SCOPE, types=["cloudlib:*"]))

        self.assertEqual(calls[0][3], {"scope": 4, "token": "aaaa-bbbb-cccc", "types": ["cloudlib:*"], "decode": False})

    def test_tap_remove_sends_the_id(self):
        calls = self.capture(self.ENVELOPE)

        server._h_net_tap_remove({"id": 3})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/net/tap/remove"))
        self.assertEqual(calls[0][3], {"id": 3})

    def test_taps_is_a_bare_get(self):
        calls = self.capture(self.ENVELOPE)

        result = server._h_net_taps({})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/net/taps"))
        self.assertIs(calls[0][2]["scope"], None)
        self.assertIs(calls[0][2]["token"], None)
        self.assertFalse(result["isError"])

    def test_packets_passes_filters_and_cursor(self):
        calls = self.capture(self.ENVELOPE)

        server._h_net_packets({"after": 12, "type": "cloudlib:", "direction": "clientbound", "limit": 25})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/net/packets"))
        self.assertEqual(calls[0][2]["after"], 12)
        self.assertEqual(calls[0][2]["type"], "cloudlib:")
        self.assertEqual(calls[0][2]["direction"], "clientbound")
        self.assertEqual(calls[0][2]["limit"], 25)

    def test_packets_omits_absent_filters(self):
        calls = self.capture(self.ENVELOPE)

        server._h_net_packets({})

        for key in ("after", "type", "direction", "limit", "scope", "token"):
            self.assertIs(calls[0][2][key], None, key)

    def test_packets_default_url_has_no_params(self):
        opener = _RecordingOpener(json.dumps(self.ENVELOPE).encode("utf-8"))
        with mock.patch.object(server, "_OPENER", opener), mock.patch.dict(
            os.environ, {"CLOUDLIB_DEBUG_URL": "http://127.0.0.1:8790"}
        ):
            server._h_net_packets({})

        self.assertEqual(opener.urls, ["http://127.0.0.1:8790/net/packets"])

    def test_packets_scoped_url_carries_scope_and_token(self):
        opener = _RecordingOpener(json.dumps(self.ENVELOPE).encode("utf-8"))
        with mock.patch.object(server, "_OPENER", opener), mock.patch.dict(
            os.environ, {"CLOUDLIB_DEBUG_URL": "http://127.0.0.1:8790"}
        ):
            server._h_net_packets(dict(self.SCOPE, after=0, limit=64))

        self.assertEqual(
            opener.urls,
            ["http://127.0.0.1:8790/net/packets?after=0&limit=64&scope=4&token=aaaa-bbbb-cccc"],
        )

    def test_stats_is_a_bare_get(self):
        calls = self.capture(self.ENVELOPE)

        server._h_net_stats({})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/net/stats"))
        self.assertIs(calls[0][2]["scope"], None)


class ExposeToolsTest(RequestCaptureMixin, unittest.TestCase):
    ENVELOPE = {"schema": 1, "ok": True, "tick": 14, "data": {}}
    SCOPE = {"scope": 2, "token": "dddd-eeee"}

    def test_sessions_is_a_bare_get(self):
        calls = self.capture(self.ENVELOPE)

        result = server._h_expose_sessions({})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/expose/sessions"))
        self.assertIs(calls[0][2]["scope"], None)
        self.assertIs(calls[0][2]["token"], None)
        self.assertFalse(result["isError"])

    def test_values_passes_kind_cursor_and_limit(self):
        calls = self.capture(self.ENVELOPE)

        server._h_expose_values({"kindId": "cloudlib:container", "after": 5, "limit": 10})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/expose/values"))
        self.assertEqual(calls[0][2]["kindId"], "cloudlib:container")
        self.assertEqual(calls[0][2]["after"], 5)
        self.assertEqual(calls[0][2]["limit"], 10)

    def test_values_omits_absent_scope_and_token(self):
        calls = self.capture(self.ENVELOPE)

        server._h_expose_values({"after": 0})

        self.assertIs(calls[0][2]["scope"], None)
        self.assertIs(calls[0][2]["token"], None)

    def test_values_scoped_url_carries_scope_and_token(self):
        opener = _RecordingOpener(json.dumps(self.ENVELOPE).encode("utf-8"))
        with mock.patch.object(server, "_OPENER", opener), mock.patch.dict(
            os.environ, {"CLOUDLIB_DEBUG_URL": "http://127.0.0.1:8790"}
        ):
            server._h_expose_values(dict(self.SCOPE, after=0, limit=64))

        self.assertEqual(
            opener.urls,
            ["http://127.0.0.1:8790/expose/values?after=0&limit=64&scope=2&token=dddd-eeee"],
        )


class UiSnapshotToolsTest(RequestCaptureMixin, unittest.TestCase):
    ENVELOPE = {"schema": 1, "ok": True, "tick": 15, "data": {}}
    SCOPE = {"scope": 9, "token": "ffff-0000"}

    def test_snapshot_posts_scene_and_name(self):
        calls = self.capture(self.ENVELOPE)

        server._h_ui_snapshot({"scene": 3, "name": "before"})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/ui/snapshot"))
        self.assertEqual(calls[0][3], {"scene": 3, "name": "before"})

    def test_snapshot_omits_absent_name_scope_and_token(self):
        calls = self.capture(self.ENVELOPE)

        server._h_ui_snapshot({"scene": 3})

        # name omitted → the server generates 'snap-<n>'.
        self.assertEqual(calls[0][3], {"scene": 3})

    def test_snapshot_scoped_body_carries_scope_and_token(self):
        calls = self.capture(self.ENVELOPE)

        server._h_ui_snapshot(dict(self.SCOPE, scene=3, name="before"))

        self.assertEqual(
            calls[0][3],
            {"scope": 9, "token": "ffff-0000", "scene": 3, "name": "before"},
        )

    def test_snapshots_is_a_bare_get(self):
        calls = self.capture(self.ENVELOPE)

        result = server._h_ui_snapshots({})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/ui/snapshots"))
        self.assertIs(calls[0][2]["scope"], None)
        self.assertFalse(result["isError"])

    def test_diff_sends_both_names(self):
        calls = self.capture(self.ENVELOPE)

        server._h_ui_diff({"a": "before", "b": "after"})

        self.assertEqual((calls[0][0], calls[0][1]), ("GET", "/ui/diff"))
        self.assertEqual(calls[0][2]["a"], "before")
        self.assertEqual(calls[0][2]["b"], "after")
        self.assertIs(calls[0][2]["scope"], None)

    def test_diff_scoped_url_carries_scope_and_token(self):
        opener = _RecordingOpener(json.dumps(self.ENVELOPE).encode("utf-8"))
        with mock.patch.object(server, "_OPENER", opener), mock.patch.dict(
            os.environ, {"CLOUDLIB_DEBUG_URL": "http://127.0.0.1:8790"}
        ):
            server._h_ui_diff(dict(self.SCOPE, a="before", b="after"))

        self.assertEqual(
            opener.urls,
            ["http://127.0.0.1:8790/ui/diff?a=before&b=after&scope=9&token=ffff-0000"],
        )

    def test_snapshot_remove_sends_the_name(self):
        calls = self.capture(self.ENVELOPE)

        server._h_ui_snapshot_remove({"name": "before"})

        self.assertEqual((calls[0][0], calls[0][1]), ("POST", "/ui/snapshot/remove"))
        self.assertEqual(calls[0][3], {"name": "before"})

    def test_snapshot_remove_scoped_body_carries_scope_and_token(self):
        calls = self.capture(self.ENVELOPE)

        server._h_ui_snapshot_remove(dict(self.SCOPE, name="before"))

        self.assertEqual(
            calls[0][3],
            {"scope": 9, "token": "ffff-0000", "name": "before"},
        )


class StdioEncodingTest(unittest.TestCase):
    def test_write_survives_unencodable_stdout(self):
        ascii_stdout = io.TextIOWrapper(io.BytesIO(), encoding="ascii")
        stderr = io.StringIO()
        with mock.patch.object(server.sys, "stdout", ascii_stdout), mock.patch.object(server.sys, "stderr", stderr):
            server._handle_line(json.dumps({"jsonrpc": "2.0", "id": 1, "method": "tools/list"}))
            server._handle_line(json.dumps({"jsonrpc": "2.0", "id": 2, "method": "ping"}))

        self.assertIn("could not write", stderr.getvalue())

    def test_configure_stdio_reconfigures_streams_to_utf8(self):
        stream = io.TextIOWrapper(io.BytesIO(), encoding="ascii")
        with mock.patch.object(server.sys, "stdout", stream), mock.patch.object(server.sys, "stdin", stream):
            server._configure_stdio()
            self.assertEqual(stream.encoding.lower(), "utf-8")
            stream.write("café — ✓")
            stream.flush()


class DiscoveryTest(unittest.TestCase):
    def setUp(self):
        server._discovered_base_url = None
        self.addCleanup(setattr, server, "_discovered_base_url", None)

        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.tmpdir = tmp.name
        cwd = os.getcwd()
        self.addCleanup(os.chdir, cwd)
        os.chdir(self.tmpdir)

        env = mock.patch.dict(os.environ, {"CLOUDLIB_DEBUG_URL": "", "CLOUDLIB_DEBUG_INFO": ""}, clear=False)
        env.start()
        self.addCleanup(env.stop)

        quiet = mock.patch.object(server, "debug_log", lambda message: None)
        quiet.start()
        self.addCleanup(quiet.stop)

    def _write_info(self, port, pid, relative="build/cloudlib-agent/agent-server.json"):
        path = os.path.join(self.tmpdir, relative)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as handle:
            json.dump({"port": port, "pid": pid}, handle)
        return path

    def test_discovers_port_when_health_answers(self):
        self._write_info(8899, os.getpid())

        with mock.patch.object(server, "_OPENER", _FakeOpener(body=HEALTH_OK)):
            self.assertEqual(server.base_url(), "http://127.0.0.1:8899")

    def test_also_finds_the_runs_agent_path(self):
        self._write_info(8900, os.getpid(), relative="runs/agent/build/cloudlib-agent/agent-server.json")

        with mock.patch.object(server, "_OPENER", _FakeOpener(body=HEALTH_OK)):
            self.assertEqual(server.base_url(), "http://127.0.0.1:8900")

    def test_falls_through_when_health_does_not_answer(self):
        self._write_info(8899, os.getpid())

        with mock.patch.object(server, "_OPENER", _FakeOpener(error=urllib.error.URLError("refused"))):
            self.assertEqual(server.base_url(), server.DEFAULT_BASE_URL)

    def test_dead_pid_is_ignored(self):
        self._write_info(8899, 999999)

        with mock.patch.object(server, "_pid_alive", return_value=False), mock.patch.object(
            server, "_OPENER", _FakeOpener(body=HEALTH_OK)
        ):
            self.assertEqual(server.base_url(), server.DEFAULT_BASE_URL)

    def test_info_env_var_points_at_the_file(self):
        path = os.path.join(self.tmpdir, "elsewhere.json")
        with open(path, "w", encoding="utf-8") as handle:
            json.dump({"port": 8901, "pid": os.getpid()}, handle)

        with mock.patch.dict(os.environ, {"CLOUDLIB_DEBUG_INFO": path}), mock.patch.object(
            server, "_OPENER", _FakeOpener(body=HEALTH_OK)
        ):
            self.assertEqual(server.base_url(), "http://127.0.0.1:8901")

    def test_configured_url_wins_without_touching_the_network(self):
        with mock.patch.dict(os.environ, {"CLOUDLIB_DEBUG_URL": "127.0.0.1:1234"}), mock.patch.object(
            server, "_OPENER", _FakeOpener(error=AssertionError("discovery must not probe when the URL is set"))
        ):
            self.assertEqual(server.base_url(), "http://127.0.0.1:1234")


class HttpErrorEnvelopeTest(unittest.TestCase):
    def _raise(self, status, body):
        error = urllib.error.HTTPError("http://127.0.0.1:8790/x", status, "error", {}, io.BytesIO(body))
        patcher = mock.patch.object(server, "_OPENER", _FakeOpener(error=error))
        patcher.start()
        self.addCleanup(patcher.stop)

    def test_http_error_surfaces_the_envelope_code(self):
        body = json.dumps(
            {"schema": 1, "ok": False, "tick": 3, "error": {"code": "ROUTE_NOT_FOUND", "message": "no widget there"}}
        ).encode("utf-8")
        self._raise(404, body)

        with mock.patch.dict(os.environ, {"CLOUDLIB_DEBUG_URL": "http://127.0.0.1:8790"}):
            with self.assertRaises(server.ToolError) as ctx:
                server._request("GET", "/ui/inspect", query={"scene": 0, "route": "Nope#0"})

        message = str(ctx.exception)
        self.assertIn("[ROUTE_NOT_FOUND]", message)
        self.assertIn("no widget there", message)

    def test_http_error_without_an_envelope_keeps_the_body_snippet(self):
        self._raise(500, b"<html>proxy boom</html>")

        with mock.patch.dict(os.environ, {"CLOUDLIB_DEBUG_URL": "http://127.0.0.1:8790"}):
            with self.assertRaises(server.ToolError) as ctx:
                server._request("GET", "/health")

        message = str(ctx.exception)
        self.assertIn("HTTP 500", message)
        self.assertIn("proxy boom", message)


class SchemaNitsTest(unittest.TestCase):
    def test_unused_scene_schema_is_gone(self):
        self.assertFalse(hasattr(server, "_SCHEMA_SCENE"))

    def test_start_hint_describes_the_discovery_search(self):
        self.assertIn("agent-server.json", server.START_HINT)
        self.assertIn("CLOUDLIB_DEBUG_INFO", server.START_HINT)


if __name__ == "__main__":
    unittest.main(verbosity=2)
