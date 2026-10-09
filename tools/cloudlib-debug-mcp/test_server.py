#!/usr/bin/env python3
"""Smoke tests for the cloudlib-debug MCP adapter (stdlib unittest only).

Run either way:
    python3 tools/cloudlib-debug-mcp/test_server.py
    python3 -m unittest discover -s tools/cloudlib-debug-mcp

The subprocess test exercises the real stdio protocol; the rest import server.py
and monkeypatch _request (the one function that performs the HTTP GET) so no
client is needed.
"""

import json
import os
import subprocess
import sys
import unittest
from unittest import mock

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import server  # noqa: E402  (import after the path is set)

SERVER_PY = os.path.join(os.path.dirname(os.path.abspath(__file__)), "server.py")
EXPECTED_TOOL_COUNT = 11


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


class ToolsListSubprocessTest(unittest.TestCase):
    def test_lists_eleven_tools_including_export(self):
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


class RequestCaptureMixin:
    """Replace server._request with a recorder plus a canned envelope."""

    def capture(self, envelope):
        calls = []

        def fake_request(method, path, query=None, body=None):
            calls.append((method, path, dict(query or {})))
            return envelope

        patcher = mock.patch.object(server, "_request", fake_request)
        patcher.start()
        self.addCleanup(patcher.stop)
        return calls


class UiExportHandlerTest(RequestCaptureMixin, unittest.TestCase):
    def test_requests_base64_and_emits_image_with_stripped_manifest(self):
        calls = self.capture(_fake_export_envelope())

        result = server._h_ui_export({"scene": 0, "all": True, "maxMarks": 5})

        method, path, query = calls[0]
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


if __name__ == "__main__":
    unittest.main(verbosity=2)
