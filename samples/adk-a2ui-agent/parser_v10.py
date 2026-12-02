"""SPIKE-00 (#327) option A: a v1.0 stream parser for a2ui-agent-sdk 0.6.0.

0.6.0 only (#436): path T was not ported to a2ui-agent-sdk 0.9.0, which removed `streaming_v09`.
Run it with `pyproject.toml` and `uv.lock` checked out at commit 9ef1adf5.

`DirectJsonStreamParser` sends every version except "0.8" to `DirectJsonStreamParserV09`, which has
two defects for v1.0 that the recordings show:

1. It stamps the partial `updateComponents` it builds with a hardcoded `"version": "v0.9"`
   (`_construct_partial_message`). The v1.0 validator rejects them (`"version": {"const": "v1.0"}`)
   and `_yield_messages` drops them after a debug log, so no `updateComponents` is ever yielded
   (recording 03).
2. It never yields the component a single `Child` field names (for example `Button.child`). In v1.0
   that field is `{"$ref": "common_types.json#/$defs/Child"}`, a cross-file ref to `ComponentId`.
   a2ui_core's ref extraction follows only local `#/` refs and recognises only refs ending in
   `/ComponentId` or `/ChildList`, so `Button`, `Card` and `Modal` get no entry in the reference map.

`DirectJsonStreamParserV10` fixes those two defects and nothing else. Still unfixed:
- `Tabs.tabs[].child`, which sits inside array items the reference map cannot express;
- V09's sniffed partial `updateDataModel`, which is stamped `v0.9` and dropped like (1). It is left
  alone: it omits `path`, so yielding it would replace the whole data model (see the report).

The offline check (recording 05) shows V09 already passes complete `deleteSurface`,
`callRendererFunction` and `agentFunctionResponse` messages through. `install()` routes "1.0" to
this parser at runtime; nothing in site-packages is edited. This is the code proposed upstream
(see UPSTREAM_PR.md).
"""

from __future__ import annotations

from typing import Any, Dict, List, Set

from a2ui.inference_formats.direct_json import streaming
from a2ui.inference_formats.direct_json.streaming_v09 import DirectJsonStreamParserV09
from a2ui.parser.constants import MSG_TYPE_UPDATE_COMPONENTS
from a2ui.schema.constants import CATALOG_COMPONENTS_KEY, SURFACE_ID_KEY, VERSION_1_0

V10_VERSION = "v1.0"


def single_child_ref_fields(catalog_schema: Dict[str, Any]) -> Dict[str, Set[str]]:
    """Return, per component, its properties typed `common_types.json#/$defs/Child`.

    Scans each component's top-level `properties` and those of its `allOf`/`oneOf`/`anyOf` members.
    Fields nested inside array items (`Tabs.tabs[].child`) are not returned.
    """
    result: Dict[str, Set[str]] = {}
    for name, definition in (catalog_schema.get("components") or {}).items():
        branches = [definition]
        for key in ("allOf", "oneOf", "anyOf"):
            branches.extend(definition.get(key) or [])
        fields = {
            prop
            for branch in branches
            for prop, spec in (branch.get("properties") or {}).items()
            if isinstance(spec, dict) and str(spec.get("$ref", "")).endswith("/Child")
        }
        if fields:
            result[name] = fields
    return result


class DirectJsonStreamParserV10(DirectJsonStreamParserV09):
    """Stream parser for A2UI v1.0: the v0.9 flat component model with v1.0 envelopes."""

    def __init__(self, catalog):
        super().__init__(catalog=catalog)
        merged = dict(self._ref_fields_map)
        for name, single in single_child_ref_fields(catalog.catalog_schema).items():
            known_single, known_many = merged.get(name, (set(), set()))
            merged[name] = (set(known_single) | single, set(known_many))
        self._ref_fields_map = merged

    def _construct_partial_message(
        self, processed_components: List[Dict[str, Any]], active_msg_type: str
    ) -> Dict[str, Any]:
        payload: Dict[str, Any] = {CATALOG_COMPONENTS_KEY: processed_components}
        if self.surface_id:
            payload[SURFACE_ID_KEY] = self.surface_id
        return {"version": V10_VERSION, MSG_TYPE_UPDATE_COMPONENTS: payload}


_original_new = streaming.DirectJsonStreamParser.__new__


def install() -> None:
    """Route catalogs of version "1.0" to `DirectJsonStreamParserV10`; other versions are unchanged.

    [SideEffects] Monkeypatches `DirectJsonStreamParser.__new__` for the whole process, with no
    uninstall; only parsers built after the call are affected, so call it before building a
    `DirectJsonFormat`.
    """

    def __new__(cls, catalog):
        if cls is streaming.DirectJsonStreamParser and catalog.version == VERSION_1_0:
            return DirectJsonStreamParserV10(catalog=catalog)
        return _original_new(cls, catalog)

    streaming.DirectJsonStreamParser.__new__ = __new__
