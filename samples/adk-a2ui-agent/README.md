# ADK + a2ui-agent-sdk + A2UI v1.0 spike (#327, ported in #436)

A scripted ADK agent that emits A2UI v1.0 through `a2ui-agent-sdk` 0.10.0 with `a2ui-adk` 0.2.0 and `a2ui-a2a` 0.2.0, served over A2A 0.3. It produces the path-S recordings in `contract/fixtures/a2a/adk-0.3-a2ui-1.0-sdk010/` (#436, #1584). The original 0.6.0 run produced `contract/fixtures/a2a/adk-0.3-a2ui-1.0/`. The findings are in `docs/plans/spike-adk-a2ui-1.0.md`.

This is a sample. It is not a Gradle module, and nothing here is published or used at runtime.

Do not expose it: it binds 127.0.0.1, sends A2UI with fixed renderer capabilities instead of reading each turn's `a2uiRendererCapabilities`, and never evicts its per-session processors.

| File | Role |
|---|---|
| `scripted_model.py` | `BaseLlm` replaying two fixed turns, streamed in 16-character chunks; `python scripted_model.py` writes the ground truth to `scripted/` |
| `agent.py` | The agent, served by `to_a2a` on the legacy `A2aAgentExecutor` route with the SDK's processor-aware `A2uiEventConverter` (env `WIRING`: a per-session `A2uiProcessorStore`, or one processor) |
| `record.py` | Path S: records the card and two `message/stream` exchanges (env `RUN_SUFFIX`) |
| `stream_check.py` | 0.6.0 only. Path T: feeds the scripted text through the SDK's stream parser, one parser per session for both turns (env `PARSER=v10` for the fixed parser) |
| `parser_v10.py` | 0.6.0 only. Option A: `DirectJsonStreamParserV10`, installed at runtime |
| `validate.py` | Writes `validation.json`: schema verdicts against the pinned spec, diffs against the script, and extra messages |
| `UPSTREAM_PR.md` | The prepared upstream pull request (not opened; see the report) |

## Reproduce

Run from this directory, with `uv` installed (`a2ui-agent-sdk` 0.10.0, path S; no model key is needed or read):

```bash
uv sync --frozen
uv run python scripted_model.py
WIRING=session-state uv run python agent.py &
RUN_SUFFIX=.session-state uv run python record.py; kill %1
WIRING=direct uv run python agent.py &
uv run python record.py; kill %1
uv run python validate.py
```

The 0.6.0 recordings and path T (`stream_check.py`, `parser_v10.py`) need the 0.6.0 environment: check out `pyproject.toml`, `uv.lock`, `agent.py`, `scripted_model.py`, `record.py` and `validate.py` at commit 9ef1adf5 and follow this README as it was there.

The recordings contain generated ids and timestamps, so a rerun differs in those fields only.
