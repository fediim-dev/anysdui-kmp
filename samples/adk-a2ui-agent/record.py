"""SPIKE-00 (#327): record path S against the running agent (`agent.py`) over A2A 0.3.

Writes into contract/fixtures/a2a/adk-0.3-a2ui-1.0-sdk010/ (the 0.6.0 run wrote adk-0.3-a2ui-1.0/):
  00-agent-card.json                         the fetched agent card
  01-user-text.request.json / .sse.jsonl     user text -> createSurface/updateComponents/updateDataModel
  02-action.request.json / .sse.jsonl        renderer v1.0 `action` DataPart -> follow-up
Every SSE event is stored verbatim, one JSON object per line; a leading `_headers` line holds
the response's `X-A2A-Extensions` header.
"""

from __future__ import annotations

import json
import os
import uuid
from datetime import datetime, timezone
from pathlib import Path

import httpx

BASE = "http://localhost:10002"
EXTENSION_URI = "https://a2ui.org/a2a-extension/a2ui/v1.0"
OUT = Path(__file__).resolve().parents[2] / "contract/fixtures/a2a/adk-0.3-a2ui-1.0-sdk010"
HEADERS = {"X-A2A-Extensions": EXTENSION_URI, "Accept": "text/event-stream"}
SUFFIX = os.environ.get("RUN_SUFFIX", "")  # e.g. ".session-state" for the session-state wiring


def write_json(name: str, data) -> None:
    (OUT / name).write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n")


def stream(client: httpx.Client, name: str, message: dict) -> list[dict]:
    """Send `message/stream`, store the request and SSE events, and return the parsed events."""
    request = {"jsonrpc": "2.0", "id": str(uuid.uuid4()), "method": "message/stream", "params": {"message": message}}
    write_json(f"{name}{SUFFIX}.request.json", request)
    events: list[dict] = []
    with client.stream("POST", f"{BASE}/", json=request, headers=HEADERS, timeout=60) as response:
        response.raise_for_status()
        header_line = {"_headers": {"X-A2A-Extensions": response.headers.get("X-A2A-Extensions")}}
        for line in response.iter_lines():
            if line.startswith("data:"):
                events.append(json.loads(line[5:].strip()))
    with (OUT / f"{name}{SUFFIX}.sse.jsonl").open("w") as f:
        f.write(json.dumps(header_line) + "\n")
        for event in events:
            f.write(json.dumps(event, ensure_ascii=False) + "\n")
    return events


def a2ui_messages(events: list[dict]) -> list[dict]:
    """Return the A2UI messages carried in DataParts of the recorded events, in order."""
    found: list[dict] = []

    def walk(node) -> None:
        if isinstance(node, dict):
            if node.get("kind") == "data" and isinstance(node.get("data"), dict):
                found.append(node["data"])
            for value in node.values():
                walk(value)
        elif isinstance(node, list):
            for value in node:
                walk(value)

    walk(events)
    return found


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    with httpx.Client() as client:
        write_json("00-agent-card.json", client.get(f"{BASE}/.well-known/agent-card.json").json())

        turn1 = stream(client, "01-user-text", {
            "kind": "message", "role": "user", "messageId": str(uuid.uuid4()),
            "parts": [{"kind": "text", "text": "Show me the sign-up form"}],
        })
        context_id = next((e["result"].get("contextId") for e in turn1 if isinstance(e.get("result"), dict)), None)

        messages = a2ui_messages(turn1)
        button = next(
            (c for m in messages for c in m.get("updateComponents", {}).get("components", []) if c.get("component") == "Button"),
            None,
        )
        surface_id = next((m["createSurface"]["surfaceId"] for m in messages if "createSurface" in m), "spike_form")
        action = {
            "version": "1.0",
            "action": {
                "name": (button or {}).get("action", {}).get("event", {}).get("name", "submit"),
                "surfaceId": surface_id,
                "sourceComponentId": (button or {}).get("id", "submit"),
                "timestamp": datetime(2026, 9, 28, 12, 0, tzinfo=timezone.utc).isoformat().replace("+00:00", "Z"),
                "context": {"email": "ada@example.com"},
            },
        }
        stream(client, "02-action", {
            "kind": "message", "role": "user", "messageId": str(uuid.uuid4()), "contextId": context_id,
            "parts": [{"kind": "data", "data": action, "metadata": {"mimeType": "application/a2ui+json"}}],
        })
    print(f"recorded into {OUT}")


if __name__ == "__main__":
    main()
