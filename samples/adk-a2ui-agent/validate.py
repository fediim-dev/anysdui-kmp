"""SPIKE-00 (#327): validate every recording and diff it against the scripted ground truth.

Writes contract/fixtures/a2a/adk-0.3-a2ui-1.0-sdk010/validation.json (the 0.6.0 run wrote adk-0.3-a2ui-1.0/). For each recording file:
  - every A2UI message is validated against the pinned v1.0 RC schema for its direction:
    agent -> renderer messages against contract/a2ui/agent_to_renderer.json, the renderer
    `action` against contract/a2ui/renderer_to_agent.json;
  - validation is end-to-end: `https://a2ui.org/specification/v1_0/catalog.json`, which the
    envelope schemas reference for `anyComponent`/`anyFunction`, is served as the pinned basic
    catalog (mirroring contract/testing/kotlin/.../A2uiSchemas.kt);
  - every scripted message is classified as delivered verbatim, delivered with components
    reordered, rewritten (with a diff) or missing, and every delivered message that matches no
    scripted message is listed as an extra (for example the stream parser's progressive partial
    updates), so neither rewrites nor additions that stay schema-valid go unseen; DataPart MIME
    types are recorded;
  - files that carry no A2UI message are marked "n/a (no A2UI message)".
`verdict` is schema validity only. For the 05 offline checks it also requires that every sent
message was yielded unchanged. `delivery` (complete / complete + extras / rewritten / incomplete) says whether the
scripted messages arrived, so a file that validates but lost a message is still visible.
"""

from __future__ import annotations

import copy
import json
from pathlib import Path

from jsonschema import Draft202012Validator
from referencing import Registry, Resource
from referencing.jsonschema import DRAFT202012

REPO_ROOT = Path(__file__).resolve().parents[2]
SPEC = REPO_ROOT / "contract/a2ui"
REC = REPO_ROOT / "contract/fixtures/a2a/adk-0.3-a2ui-1.0-sdk010"
SCRIPTED = Path(__file__).parent / "scripted"
BASE = "https://a2ui.org/specification/v1_0"
A2UI_MIME_TYPES = ("application/a2ui+json", "application/json+a2ui")


def build_registry() -> Registry:
    resources = []
    for f in sorted(SPEC.glob("*.json")):
        contents = json.loads(f.read_text())
        resources.append((f"{BASE}/{f.name}", Resource(contents, DRAFT202012)))
        if isinstance(contents, dict) and contents.get("$id"):
            resources.append((contents["$id"], Resource(contents, DRAFT202012)))
    catalog = copy.deepcopy(json.loads((SPEC / "basic_catalog.json").read_text()))
    catalog["$id"] = f"{BASE}/catalog.json"  # so its relative common_types.json refs resolve under BASE
    resources.append((f"{BASE}/catalog.json", Resource(catalog, DRAFT202012)))
    return Registry().with_resources(resources)


REGISTRY = build_registry()
A2R = Draft202012Validator(json.loads((SPEC / "agent_to_renderer.json").read_text()), registry=REGISTRY)
R2A = Draft202012Validator(json.loads((SPEC / "renderer_to_agent.json").read_text()), registry=REGISTRY)


def errors(validator: Draft202012Validator, message: dict) -> list[str]:
    return [f"{'/'.join(map(str, e.absolute_path)) or '<root>'}: {e.message[:200]}" for e in validator.iter_errors(message)]


def data_parts(node) -> list[dict]:
    """Return every A2A DataPart in `node`, in document order."""
    found: list[dict] = []
    if isinstance(node, dict):
        if node.get("kind") == "data":
            found.append(node)
        for value in node.values():
            found.extend(data_parts(value))
    elif isinstance(node, list):
        for value in node:
            found.extend(data_parts(value))
    return found


def message_type(message: dict) -> str:
    return next((k for k in message if k != "version"), "?")


def surface_of(message: dict):
    body = message.get(message_type(message))
    return body.get("surfaceId") if isinstance(body, dict) else None


def diff(expected, actual, path="") -> list[str]:
    """Return human-readable structural differences: at most 12 entries, values cut to 80 characters."""
    out: list[str] = []
    if isinstance(expected, dict) and isinstance(actual, dict):
        for k in sorted(set(expected) | set(actual)):
            if k not in actual:
                out.append(f"{path}/{k}: missing")
            elif k not in expected:
                out.append(f"{path}/{k}: added {json.dumps(actual[k])[:80]}")
            else:
                out.extend(diff(expected[k], actual[k], f"{path}/{k}"))
    elif isinstance(expected, list) and isinstance(actual, list) and len(expected) == len(actual):
        for i, (e, a) in enumerate(zip(expected, actual)):
            out.extend(diff(e, a, f"{path}/{i}"))
    elif expected != actual:
        out.append(f"{path or '/'}: {json.dumps(expected)[:80]} -> {json.dumps(actual)[:80]}")
    return out[:12]


def normalized(message: dict) -> dict:
    """`updateComponents` with its components keyed by id, so component order is not a rewrite."""
    body = message.get("updateComponents")
    if not isinstance(body, dict) or not isinstance(body.get("components"), list):
        return message
    comps = {c.get("id"): c for c in body["components"] if isinstance(c, dict)}
    return {**message, "updateComponents": {**body, "components": comps}}


def classify(scripted: list[dict], delivered: list[dict]) -> list[dict]:
    """For each scripted message: verbatim, reordered, rewritten (closest same-type message) or missing."""
    result = []
    for s in scripted:
        if s in delivered:
            result.append({"type": message_type(s), "status": "delivered verbatim"})
            continue
        if any(normalized(d) == normalized(s) for d in delivered):
            result.append({"type": message_type(s), "status": "delivered (components reordered)"})
            continue
        same = [d for d in delivered if message_type(d) == message_type(s) and surface_of(d) in (surface_of(s), None)]
        if not same:
            result.append({"type": message_type(s), "status": "missing"})
            continue
        closest = min(same, key=lambda d: len(diff(normalized(s), normalized(d))))
        result.append({"type": message_type(s), "status": "rewritten", "diff": diff(normalized(s), normalized(closest))})
    return result


def extras(scripted: list[dict], delivered: list[dict]) -> list[str]:
    """Return a short description of each delivered message that equals no scripted message (order-insensitive)."""
    wanted = [normalized(s) for s in scripted]
    out = []
    for d in delivered:
        if normalized(d) in wanted:
            continue
        body = d.get("updateComponents") or {}
        comps = body.get("components") if isinstance(body, dict) else None
        if isinstance(comps, list):
            out.append("updateComponents: " + ", ".join(
                f"{c.get('id')}({c.get('component')}{': ' + json.dumps(c['text']) if 'text' in c else ''})" for c in comps
            ))
        else:
            out.append(json.dumps(d)[:160])
    return out


def load_events(path: Path) -> list:
    if path.suffix == ".jsonl":
        return [json.loads(line) for line in path.read_text().splitlines()[1:]]  # skip the _headers line
    return json.loads(path.read_text())


def scripted_turn(name: str) -> list[dict] | None:
    turn = 1 if name.startswith(("01", "03")) else 2 if name.startswith(("02", "04")) else None
    return json.loads((SCRIPTED / f"turn{turn}.json").read_text())["messages"] if turn else None


def verdict_for(path: Path) -> dict:
    name = path.name
    if name.startswith("05"):
        data = json.loads(path.read_text())
        results = [{"type": message_type(m), "direction": "agent_to_renderer", "errors": errors(A2R, m)} for m in data["yielded"]]
        unchanged = data["yielded"] == data["sent"]
        ok = unchanged and not data["error"] and all(not r["errors"] for r in results)
        return {"kind": "offline check", "messages": results, "yieldedUnchanged": unchanged,
                "verdict": "valid" if ok else "invalid"}
    content = load_events(path) if name.endswith((".jsonl", ".json")) else None
    if name.endswith(".request.json"):
        parts = [p for p in data_parts(content) if (p.get("metadata") or {}).get("mimeType") in A2UI_MIME_TYPES]
        if not parts:
            return {"verdict": "n/a (no A2UI message)"}
        results = [{"type": message_type(p["data"]), "direction": "renderer_to_agent", "errors": errors(R2A, p["data"])} for p in parts]
        return {"messages": results, "verdict": "valid" if all(not r["errors"] for r in results) else "invalid"}
    parts = data_parts(content)
    a2ui_parts = [p for p in parts if (p.get("metadata") or {}).get("mimeType") in A2UI_MIME_TYPES]
    scripted = scripted_turn(name)
    if not [p for p in a2ui_parts if "action" not in p["data"]]:
        report = {"verdict": "n/a (no A2UI message)"}
        if scripted is not None:
            report["againstScript"] = classify(scripted, [])
            report["delivery"] = "incomplete"
        return report
    agent_parts = [p for p in a2ui_parts if "action" not in p["data"]]  # the echoed user action is renderer->agent
    messages = [p["data"] for p in agent_parts]
    results = [{"type": message_type(m), "direction": "agent_to_renderer", "errors": errors(A2R, m)} for m in messages]
    report = {
        "mimeTypes": sorted({(p.get("metadata") or {}).get("mimeType") for p in agent_parts}),
        "messageCount": len(messages),
        "messages": results,
        "verdict": "valid" if messages and all(not r["errors"] for r in results) else "invalid",
    }
    if scripted is not None:
        report["againstScript"] = classify(scripted, messages)
        report["extraMessages"] = extras(scripted, messages)
        statuses = {a["status"] for a in report["againstScript"]}
        report["delivery"] = (
            "incomplete" if "missing" in statuses
            else "rewritten" if "rewritten" in statuses
            else "complete + extras" if report["extraMessages"]
            else "complete"
        )
    return report


def main() -> None:
    files = sorted(p for p in REC.iterdir() if p.suffix in (".json", ".jsonl") and p.name not in ("validation.json",))
    out = {"schemas": {"agent_to_renderer": "contract/a2ui/agent_to_renderer.json", "renderer_to_agent": "contract/a2ui/renderer_to_agent.json",
                       "catalog.json": "contract/a2ui/basic_catalog.json (end-to-end)"},
           "files": {}}
    for p in files:
        out["files"][p.name] = {"verdict": "n/a (no A2UI message)"} if p.name == "00-agent-card.json" else verdict_for(p)
    (REC / "validation.json").write_text(json.dumps(out, indent=2) + "\n")
    for name, v in out["files"].items():
        extra = ""
        if "againstScript" in v:
            extra = " | " + ", ".join(f"{a['type']}={a['status']}" for a in v["againstScript"])
        if v.get("extraMessages"):
            extra += f" | {len(v['extraMessages'])} extra"
        print(f"{v['verdict']:<22} {v.get('delivery', ''):<17} {name}{extra}")


if __name__ == "__main__":
    main()
