"""Generate agent skills (SKILL.md) for every AnySDUI catalog with upstream's A2UI skill generator.

Dev-time tool for LLM-03 (#330); not shipped and not a runtime dependency. It reads
`contract/catalogs/*-catalog.json`, inlines the `anysdui_types.<slug>.json` extension definitions each
catalog references, and writes `a2ui-core/SKILL.md` plus one `a2ui-<slug>/SKILL.md` per catalog.

Usage: uv run --project tools/catalog-skills --frozen python tools/catalog-skills/generate.py --out contract/skills

The core skill ends with the static lint checklist (the same text as `LINT_CHECKLIST` in the Kotlin
`SkillGenerator`) and the command that lints a candidate payload.

Invariants:
- Output is deterministic: catalogs are sorted, no timestamps are written, and generation is
  byte-identical across runs.
- The output directory holds generated skills only: `a2ui-*` folders no longer produced are removed.
- Generation fails, rather than writing a skill, when a catalog cannot be loaded, references more
  than one extension file, an extension definition collides or is missing, or a skill would not load
  in ADK, Claude Code or Gemini CLI.
"""

from __future__ import annotations

import argparse
import importlib.metadata
import json
import re
import shutil
import sys
from pathlib import Path
from typing import Any, Callable

from a2ui.core import CatalogApi
from a2ui.inference_formats.direct_json import DirectJsonFormat
from a2ui.parser import to_message_models
from a2ui.processor.catalog_providers import InMemoryCatalogProvider
from a2ui.skill import Skill, SkillGenerator, SkillSet

A2UI_VERSION = "1.0"
SDK_DIST = "a2ui-agent-sdk"
EXTENSION_REF = re.compile(r"^anysdui_types\.([a-z0-9-]+)\.json#/\$defs/(\w+)$")
SKILL_NAME = re.compile(r"^[a-z0-9]+(-[a-z0-9]+)*$")
MAX_NAME_LENGTH = 64
MAX_DESCRIPTION_LENGTH = 1024
# Byte for byte the Kotlin LINT_CHECKLIST (SkillGenerator.kt); SkillComparisonTest pins them equal.
LINT_CHECKLIST = (
    "\nBefore you return a payload, check it:\n"
    "- Flat adjacency list: every component is its own entry, and slots hold ids, never component objects.\n"
    '- No `"properties"` wrapper: properties sit next to `id` and `component`.\n'
    '- Each `{"@path": ...}` points at a `dataModel` value of the type the property expects.\n'
    "- Each form input binds `value` with `@path`, and the submitting event's context lists that path.\n"
)
LINT_COMMAND = (
    "\nLint before returning: save the payload to a file and run"
    ' `./gradlew :anysdui-agent:lintA2ui --args="<candidate.json> <catalog.bundle.json>"`;'
    " it prints the canonical payload and exits 0, or prints the findings and exits 1.\n"
)


def _map_refs(node: Any, fn: Callable[[str], str]) -> Any:
    """Returns a copy of [node] with every `$ref` string passed through [fn]."""
    if isinstance(node, dict):
        return {k: (fn(v) if k == "$ref" and isinstance(v, str) else _map_refs(v, fn)) for k, v in node.items()}
    if isinstance(node, list):
        return [_map_refs(item, fn) for item in node]
    return node


def _collect_refs(node: Any, out: list[str]) -> list[str]:
    if isinstance(node, dict):
        for k, v in node.items():
            if k == "$ref" and isinstance(v, str):
                out.append(v)
            else:
                _collect_refs(v, out)
    elif isinstance(node, list):
        for item in node:
            _collect_refs(item, out)
    return out


def inline_extension_defs(catalog_dir: Path) -> Callable[[dict[str, Any]], dict[str, Any]]:
    """Builds a schema modifier that inlines the extension `$defs` a catalog references.

    SDK 0.10.0 has no schema modifiers, so `load_catalog` applies it to a catalog document before the SDK
    loads it; only a schema with `components` (a catalog) is changed. Refs to `anysdui_types.<slug>.json#/$defs/<Name>` become
    `#/$defs/<Name>`, and the definitions reachable from them (through internal `#/$defs/` refs) are
    added to the catalog's `$defs` in sorted order. A name collision, a missing definition, or a catalog
    referencing more than one extension file raises.
    """

    def modifier(schema: dict[str, Any]) -> dict[str, Any]:
        if "components" not in schema:
            return schema
        external = [m for ref in _collect_refs(schema, []) if (m := EXTENSION_REF.match(ref))]
        if not external:
            return schema
        slugs = sorted({m.group(1) for m in external})
        if len(slugs) != 1:
            raise ValueError(f"catalog references more than one extension file: {slugs}")
        types_path = catalog_dir / f"anysdui_types.{slugs[0]}.json"
        extension_defs = json.loads(types_path.read_text(encoding="utf-8"))["$defs"]

        needed: set[str] = set()
        queue = [m.group(2) for m in external]
        while queue:
            name = queue.pop()
            if name in needed:
                continue
            if name not in extension_defs:
                raise KeyError(f"{types_path.name} has no $defs/{name}")
            needed.add(name)
            queue += [ref.removeprefix("#/$defs/") for ref in _collect_refs(extension_defs[name], []) if ref.startswith("#/$defs/")]

        rewritten = _map_refs(schema, lambda ref: f"#/$defs/{m.group(2)}" if (m := EXTENSION_REF.match(ref)) else ref)
        defs = dict(rewritten.get("$defs", {}))
        for name in sorted(needed):
            if name in defs:
                raise ValueError(f"$defs/{name} from {types_path.name} collides with the catalog's own definition")
            defs[name] = extension_defs[name]
        rewritten["$defs"] = defs
        return rewritten

    return modifier


def load_catalog(path: Path, catalog_dir: Path) -> CatalogApi:
    """Loads the catalog document at [path] with its extension definitions inlined."""
    document = json.loads(path.read_text(encoding="utf-8"))
    return InMemoryCatalogProvider(inline_extension_defs(catalog_dir)(document)).load()


ENVELOPE_KEY_PLACEHOLDER = "anysduiEnvelopeKey_"


def load_profile(path: Path, catalog_dir: Path) -> CatalogApi:
    """Loads the generation profile at [path] like `load_catalog`, its `@` envelope keys masked for the SDK.

    A profile copies the v1.0 envelope keys (`@accessibility`, ...) into each component's own `properties`, which
    the SDK rejects for a 1.0 document (not UAX #31 identifiers); upstream catalogs keep them in `common_types.json`.
    Each such key is renamed to `ENVELOPE_KEY_PLACEHOLDER` + the name without `@`; `restore_envelope_keys` undoes it
    in rendered text. Raises `ValueError` when the profile already contains the placeholder.
    """
    text = path.read_text(encoding="utf-8")
    if ENVELOPE_KEY_PLACEHOLDER in text:
        raise ValueError(f"{path.name} already contains {ENVELOPE_KEY_PLACEHOLDER!r}; its envelope keys cannot be masked")
    document = json.loads(text)
    for component in document.get("components", {}).values():
        properties = component.get("properties") if isinstance(component, dict) else None
        if isinstance(properties, dict):
            component["properties"] = {
                (ENVELOPE_KEY_PLACEHOLDER + key[1:] if key.startswith("@") else key): value for key, value in properties.items()
            }
    return InMemoryCatalogProvider(inline_extension_defs(catalog_dir)(document)).load()


def restore_envelope_keys(text: str) -> str:
    """Text rendered from a `load_profile` catalog with each masked key back to its `@` name."""
    return text.replace(f'"{ENVELOPE_KEY_PLACEHOLDER}', '"@')


def load_examples(catalog_dir: Path, slug: str) -> list[list[Any]]:
    """For the prompt-size check; skills carry none, as with SDK 0.7.0. Every `<catalog_dir>/<slug>/examples/*.json` message list, sorted by file name, as SDK message models."""
    files = sorted((catalog_dir / slug / "examples").glob("*.json"))
    return [to_message_models(json.loads(f.read_text(encoding="utf-8"))) for f in files]


def _metadata(sdk_version: str, source_catalog: str, skill: Skill) -> dict[str, str]:
    return {
        "generated-by": f"tools/catalog-skills ({SDK_DIST} {sdk_version})",
        "source-catalog": source_catalog,
        "a2ui-version": A2UI_VERSION,
        "token-estimate": str(len(skill.content) // 4),
        "token-estimate-method": "body characters / 4 (estimate)",
    }


def _description(catalog: dict[str, Any], slug: str) -> str:
    description = (catalog.get("description") or "").strip()
    if description:
        return description
    label = catalog.get("title") or slug
    return f"Generate AnySDUI layouts with the {label} catalog ({catalog.get('catalogId', slug)})."


def _check_loadable(skill: Skill) -> None:
    """Raises unless [skill] satisfies the frontmatter rules of ADK, Claude Code and Gemini CLI, and every extension ref was inlined."""
    problems = []
    if not SKILL_NAME.match(skill.name) or len(skill.name) > MAX_NAME_LENGTH:
        problems.append(f"name {skill.name!r} is not kebab-case of at most {MAX_NAME_LENGTH} characters")
    if skill.filename != f"{skill.name}/SKILL.md":
        problems.append(f"folder of {skill.filename!r} does not equal the name")
    if not skill.description or len(skill.description) > MAX_DESCRIPTION_LENGTH:
        problems.append(f"description must be 1..{MAX_DESCRIPTION_LENGTH} characters")
    markdown = skill.to_markdown()
    if not markdown.startswith("---\n"):
        problems.append("SKILL.md does not start with YAML frontmatter")
    if "anysdui_types" in markdown:
        problems.append("an anysdui_types reference was not inlined")
    if problems:
        raise ValueError(f"skill {skill.name}: " + "; ".join(problems))


def build_skills(catalog_dir: Path) -> SkillSet:
    """Generates the core skill and one skill per catalog in [catalog_dir], sorted by file name."""
    sdk_version = importlib.metadata.version(SDK_DIST)
    catalog_paths = sorted(catalog_dir.glob("*-catalog.json"))
    if not catalog_paths:
        raise FileNotFoundError(f"no *-catalog.json in {catalog_dir}")

    skills = SkillSet()
    core = SkillGenerator(DirectJsonFormat([load_catalog(p, catalog_dir) for p in catalog_paths])).generate_core_skill()
    core.content += LINT_CHECKLIST + LINT_COMMAND
    core.metadata = _metadata(sdk_version, "none", core)
    skills.add(core)

    for path in catalog_paths:
        slug = path.name.removesuffix("-catalog.json")
        catalog = json.loads(path.read_text(encoding="utf-8"))
        fmt = DirectJsonFormat([load_catalog(path, catalog_dir)])
        skill = SkillGenerator(fmt).generate_catalog_skill(name=f"a2ui-{slug}", description=_description(catalog, slug))
        skill.metadata = _metadata(sdk_version, catalog.get("catalogId", slug), skill)
        skills.add(skill)

    for name in skills:
        _check_loadable(skills[name])
    return skills


def export(skills: SkillSet, out: Path) -> None:
    """Writes [skills] into [out], first removing `a2ui-*` folders that are no longer generated."""
    out.mkdir(parents=True, exist_ok=True)
    current = {filename.split("/", 1)[0] for filename in skills}
    for child in sorted(out.iterdir()):
        if child.is_dir() and child.name.startswith("a2ui-") and child.name not in current:
            shutil.rmtree(child)
    skills.export_to_directory(str(out))


def main(argv: list[str]) -> int:
    repo_root = Path(__file__).resolve().parents[2]
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--out", type=Path, required=True, help="skills directory, e.g. contract/skills")
    parser.add_argument("--catalogs", type=Path, default=repo_root / "contract" / "catalogs")
    args = parser.parse_args(argv)
    skills = build_skills(args.catalogs)
    export(skills, args.out)
    for name in skills:
        print(f"{skills[name].name}: ~{skills[name].metadata['token-estimate']} tokens")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
