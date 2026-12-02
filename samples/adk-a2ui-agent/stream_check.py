"""SPIKE-00 (#327) path T: feed each scripted turn through the SDK's stream parser.

`a2ui.a2a.parts.stream_response_to_parts` is the only caller of `DirectJsonParser.process_chunk`,
which for version "1.0" dispatches to the V09 `DirectJsonStreamParser`. The ADK executor never
calls it, so this script drives it directly, in CHUNK_SIZE-character chunks. Like upstream's
restaurant_finder sample (one stream parser per session, reused across turns), both turns go
through one parser. It records the A2A parts it yields to contract/fixtures/a2a/adk-0.3-a2ui-1.0/03-stream-parser-turn1.json and 04-...turn2.json,
plus 05-stream-parser-unexercised-types.json (an offline check of v1.0 types the turns never send).

Env `PARSER=v10` installs `parser_v10.py`'s override first and writes 03b-/04b- instead.

0.6.0 only (#436): path T was not ported to a2ui-agent-sdk 0.9.0, which removed `streaming_v09`.
Run it with `pyproject.toml` and `uv.lock` checked out at commit 9ef1adf5.
"""

from __future__ import annotations

import asyncio
import json
import os
from pathlib import Path

from a2ui.a2a.parts import stream_response_to_parts
from a2ui.inference_formats.direct_json import DirectJsonFormat
from a2ui.schema.catalog import CatalogConfig

from scripted_model import CHUNK_SIZE, TURN1_MESSAGES, TURN1_TEXT, TURN2_MESSAGES, TURN2_TEXT, turn_text

REPO_ROOT = Path(__file__).resolve().parents[2]
OUT = REPO_ROOT / "contract/fixtures/a2a/adk-0.3-a2ui-1.0"
PARSER = os.environ.get("PARSER", "v09")


def session_parser():
    """Return a parser for one session; the SDK caches the stream parser on it across turns."""
    fmt = DirectJsonFormat(
        "1.0",
        catalogs=[CatalogConfig.from_path("basic", str(REPO_ROOT / "contract/a2ui/basic_catalog.json"))],
        experiments={"version_1_0"},
    )
    return fmt.parser


async def chunks(text: str):
    for i in range(0, len(text), CHUNK_SIZE):
        yield text[i : i + CHUNK_SIZE]


async def run_turn(parser, text: str, messages: list[dict]) -> dict:
    """Stream one turn through `parser`; any parser exception is captured in `error`, not raised."""
    parts, error = [], None
    try:
        async for part in stream_response_to_parts(parser, chunks(turn_text(text, messages)), version="1.0"):
            parts.append(part.model_dump(mode="json", exclude_none=True))
    except Exception as e:  # the finding is the exception itself
        error = f"{type(e).__name__}: {e}"
    return {
        "parser": type(parser._stream_parser).__name__ if getattr(parser, "_stream_parser", None) else None,
        "chunkSize": CHUNK_SIZE,
        "parts": parts,
        "error": error,
    }


UNEXERCISED = [
    # Message types the scripted exchanges never send; checked offline for the parser under test.
    {"version": "v1.0", "createSurface": {"surfaceId": "offline", "catalogId": "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"}},
    {"version": "v1.0", "callRendererFunction": {"functionCallId": "call-1", "callFunction": {"call": "openUrl", "catalogId": "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json", "args": {"url": "https://a2ui.org"}}}},
    {"version": "v1.0", "agentFunctionResponse": {"functionCallId": "agent-call-1", "value": {"ok": True}}},
    {"version": "v1.0", "deleteSurface": {"surfaceId": "offline"}},
]


async def offline_check() -> dict:
    """Return the unexercised v1.0 messages sent and those the parser yielded, in its own session."""
    result = await run_turn(session_parser(), "offline check", UNEXERCISED)
    return {
        "sent": UNEXERCISED,
        "yielded": [p["data"] for p in result["parts"] if p.get("kind") == "data"],
        "error": result["error"],
    }


async def main() -> None:
    if PARSER == "v10":
        import parser_v10

        parser_v10.install()
    suffix = "b" if PARSER == "v10" else ""
    parser = session_parser()
    for n, (text, messages) in ((3, (TURN1_TEXT, TURN1_MESSAGES)), (4, (TURN2_TEXT, TURN2_MESSAGES))):
        result = await run_turn(parser, text, messages)
        name = f"0{n}{suffix}-stream-parser-turn{n - 2}.json"
        (OUT / name).write_text(json.dumps(result, indent=2, ensure_ascii=False) + "\n")
        print(name, result["parser"], len(result["parts"]), "parts", "error:" if result["error"] else "", result["error"] or "")
    offline = await offline_check()
    name = f"05{suffix}-stream-parser-unexercised-types.json"
    (OUT / name).write_text(json.dumps(offline, indent=2) + "\n")
    print(name, [next(k for k in m if k != "version") for m in offline["yielded"]], offline["error"])


if __name__ == "__main__":
    asyncio.run(main())
