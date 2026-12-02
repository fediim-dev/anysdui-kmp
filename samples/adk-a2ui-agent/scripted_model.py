"""Scripted ADK model for SPIKE-00 (#327): fixed A2UI v1.0 responses, no network, no LLM spend.

Turn 1 answers any user text with a basic-catalog form. Turn 2 answers the renderer `action`
with a confirmation. Each response wraps its A2UI messages in `<a2ui-json>...</a2ui-json>`, the
delimiters the a2ui-agent-sdk parsers look for, and is streamed as several partial chunks
followed by the aggregated final response.
"""

from __future__ import annotations

import json
from pathlib import Path
from typing import AsyncGenerator

from google.adk.models.base_llm import BaseLlm
from google.adk.models.llm_request import LlmRequest
from google.adk.models.llm_response import LlmResponse
from google.genai import types

BASIC_CATALOG_ID = "https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"
SURFACE_ID = "spike_form"
CHUNK_SIZE = 16
SCRIPTED_DIR = Path(__file__).parent / "scripted"

TURN1_TEXT = "Here is the sign-up form."
TURN1_MESSAGES = [
    {"version": "1.0", "createSurface": {"surfaceId": SURFACE_ID, "catalogId": BASIC_CATALOG_ID}},
    {
        "version": "1.0",
        "updateComponents": {
            "surfaceId": SURFACE_ID,
            "components": [
                {"id": "root", "component": "Column", "children": ["title", "email", "submit"]},
                {"id": "title", "component": "Text", "text": "Join the beta"},
                {"id": "email", "component": "TextField", "label": "Email", "value": {"@path": "/form/email"}},
                {"id": "submit_label", "component": "Text", "text": "Submit"},
                {
                    "id": "submit",
                    "component": "Button",
                    "child": "submit_label",
                    "action": {"event": {"name": "submit", "context": {"email": {"@path": "/form/email"}}}},
                },
            ],
        },
    },
    {"version": "1.0", "updateDataModel": {"surfaceId": SURFACE_ID, "path": "/form", "value": {"email": ""}}},
]

TURN2_TEXT = "Thanks, you are on the list."
TURN2_MESSAGES = [
    {
        "version": "1.0",
        "updateComponents": {
            "surfaceId": SURFACE_ID,
            "components": [
                {"id": "root", "component": "Column", "children": ["title"]},
                {"id": "title", "component": "Text", "text": "Thanks, you are on the list"},
            ],
        },
    },
]


def turn_text(text: str, messages: list[dict]) -> str:
    """Return the model's full text for one turn: plain text, then the delimited A2UI message list."""
    return f"{text}\n<a2ui-json>{json.dumps(messages)}</a2ui-json>"


def turn_for(llm_request: LlmRequest) -> tuple[str, list[dict]]:
    """Return turn 2 when the latest user content carries an A2UI `action`, otherwise turn 1."""
    latest = llm_request.contents[-1] if llm_request.contents else None
    # ADK hands an A2A DataPart to the model as inline_data bytes, so decode those as well as text.
    blob = " ".join(
        p.text or (p.inline_data.data.decode("utf-8", "replace") if p.inline_data and p.inline_data.data else "")
        for p in (latest.parts or [])
    ) if latest else ""
    return (TURN2_TEXT, TURN2_MESSAGES) if '"action"' in blob else (TURN1_TEXT, TURN1_MESSAGES)


def write_ground_truth() -> None:
    """Write the ground truth the recordings are diffed against to scripted/turn1.json and scripted/turn2.json."""
    SCRIPTED_DIR.mkdir(exist_ok=True)
    (SCRIPTED_DIR / "turn1.json").write_text(json.dumps({"text": TURN1_TEXT, "messages": TURN1_MESSAGES}, indent=2) + "\n")
    (SCRIPTED_DIR / "turn2.json").write_text(json.dumps({"text": TURN2_TEXT, "messages": TURN2_MESSAGES}, indent=2) + "\n")


class ScriptedLlm(BaseLlm):
    """Replay the two scripted turns: with `stream=True`, CHUNK_SIZE-character partial chunks, then
    always the whole text as the final response; never calls a model."""

    model: str = "scripted-a2ui-1.0"

    @classmethod
    def supported_models(cls) -> list[str]:
        return [r"scripted-.*"]

    async def generate_content_async(
        self, llm_request: LlmRequest, stream: bool = False
    ) -> AsyncGenerator[LlmResponse, None]:
        text, messages = turn_for(llm_request)
        full = turn_text(text, messages)
        if stream:
            for i in range(0, len(full), CHUNK_SIZE):
                yield LlmResponse(
                    content=types.Content(role="model", parts=[types.Part(text=full[i : i + CHUNK_SIZE])]),
                    partial=True,
                )
        yield LlmResponse(content=types.Content(role="model", parts=[types.Part(text=full)]), turn_complete=True)


if __name__ == "__main__":
    write_ground_truth()
