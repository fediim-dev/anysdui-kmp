"""SPIKE-00 (#327) agent, ported for #436 and #1584: a scripted ADK agent on a2ui-agent-sdk 0.10.0 with
a2ui-adk 0.2.0, served over A2A 0.3. Path S only.

ADK's legacy `A2aAgentExecutor` route converts each ADK event through the SDK's processor-aware
event converter, which reads the model's `<a2ui-json>` content with the processor's format, validates
it against the processor's catalogs and labels each part with its protocol version.

Wiring (env `WIRING`):
  session-state (default): a `before_agent_callback` puts the processor into an `A2uiProcessorStore`
                           keyed by session id, and `A2uiEventConverter` reads it back with
                           `A2uiProcessorStore.get`, as the module documents. The processor cannot live
                           in session state itself (ADK saves that as JSON); 0.9.0 kept the catalogs there.
  direct:                  `A2uiEventConverter` is handed the one processor for every request.
                           Both keep one `RendererState` for the conversation.

SDK 0.10.0 validates v1.0 without an experiment flag, so the 0.6.0 `EXPERIMENTS` switch is gone.
The 0.6.0 recordings and the path-T stream checks are in contract/fixtures/a2a/adk-0.3-a2ui-1.0/
and in git history; the 0.9.0 recordings are in git history.

Run from this directory: `uv run python agent.py` (serves http://localhost:10002/).
"""

from __future__ import annotations

import os
from pathlib import Path

import uvicorn
from a2a.types import AgentCapabilities, AgentCard, AgentSkill
from a2ui.a2a.extension import get_a2ui_agent_extension
from a2ui.adk.a2a.event_converter import A2uiEventConverter
from a2ui.adk.processor_store import A2uiProcessorStore
from a2ui.inference_formats.direct_json import DirectJsonFormatFactory
from a2ui.processor.catalog_config import CatalogConfig
from a2ui.processor import A2uiRequestProcessor
from a2ui.processor.generator import A2uiGenerator
from a2ui.utils import RendererState
from google.adk.a2a.executor.a2a_agent_executor import A2aAgentExecutor
from google.adk.a2a.executor.config import A2aAgentExecutorConfig
from google.adk.a2a.utils.agent_to_a2a import to_a2a
from google.adk.agents import LlmAgent
from google.adk.agents.callback_context import CallbackContext

from scripted_model import BASIC_CATALOG_ID, ScriptedLlm

REPO_ROOT = Path(__file__).resolve().parents[2]
PORT = 10002
WIRING = os.environ.get("WIRING", "session-state")

CATALOG = CatalogConfig.from_path(
    str(REPO_ROOT / "contract/a2ui/basic_catalog.json"), protocol_version="1.0"
)
GENERATOR = A2uiGenerator([CATALOG], inference_format_factory=DirectJsonFormatFactory())
# The renderer the scripted conversation talks to supports the basic catalog.
CAPABILITIES = {"1.0": {"supportedCatalogIds": [BASIC_CATALOG_ID]}}
PROCESSORS = A2uiProcessorStore()


def new_processor() -> A2uiRequestProcessor:
    """A processor for one conversation. Turn 2 updates the surface turn 1 created, so the
    conversation keeps one `RendererState` (a canvas, in the SDK's terms)."""
    return GENERATOR.create_processor(CAPABILITIES, state=RendererState([CATALOG.catalog]))


# [Anti-Pattern] One processor with a state for every request, which the SDK warns about: every
# conversation would share the state. It serves the single scripted conversation of one agent run.
SHARED_PROCESSOR = new_processor()


def put_processor_in_store(callback_context: CallbackContext) -> None:
    """Keep one processor per session in the store, where `A2uiEventConverter` reads it."""
    if PROCESSORS.get(callback_context) is None:
        PROCESSORS.set(callback_context.session.id, new_processor())


agent = LlmAgent(
    name="adk_a2ui_spike",
    model=ScriptedLlm(),
    instruction="Scripted agent for SPIKE-00; the model ignores this instruction.",
    before_agent_callback=put_processor_in_store if WIRING == "session-state" else None,
)

card = AgentCard(
    name="adk_a2ui_spike",
    description="SPIKE-00 (#327): scripted ADK agent emitting A2UI v1.0 via a2ui-agent-sdk 0.10.0",
    url=f"http://localhost:{PORT}/",
    version="0.1.0",
    capabilities=AgentCapabilities(
        streaming=True,
        extensions=[get_a2ui_agent_extension("1.0", supported_catalog_ids=[BASIC_CATALOG_ID])],
    ),
    default_input_modes=["text/plain"],
    default_output_modes=["text/plain", "application/a2ui+json"],
    skills=[AgentSkill(id="signup_form", name="Sign-up form", description="Shows a basic-catalog form", tags=["a2ui"])],
)

event_converter = A2uiEventConverter(
    a2ui_processor=PROCESSORS.get if WIRING == "session-state" else SHARED_PROCESSOR
)

app = to_a2a(
    agent,
    port=PORT,
    agent_card=card,
    agent_executor_factory=lambda runner: A2aAgentExecutor(
        runner=runner,
        config=A2aAgentExecutorConfig(event_converter=event_converter),
        use_legacy=True,
    ),
)

if __name__ == "__main__":
    print(f"WIRING={WIRING}")
    uvicorn.run(app, host="127.0.0.1", port=PORT, log_level="info")
