# Prepared upstream pull request: google/A2UI (not opened)

**Status:** prepared by SPIKE-00 (#327); not opened. Opening a pull request on google/A2UI publishes to a third-party public repository. It waits for the operator's explicit approval on #327, and needs a signed Google CLA for the contributing account.

**Target:** `python/a2ui_agent` (`a2ui-agent-sdk`). Checked against 0.6.0, and upstream `main` as of 2026-09-28. Upstream's `v1_0_implementation_plan.md` restructures this package around blueprints, so the maintainers may prefer the fix inside that rework. The pull request says so.

## Title
`a2ui_agent: stream-parse A2UI v1.0 without dropping updateComponents; add a 1.0 basic catalog path`

## Summary
With `DirectJsonFormat(version="1.0")`, `DirectJsonStreamParser` resolves to `DirectJsonStreamParserV09`. For v1.0 that parser:

1. **Stamps partial `updateComponents` messages as `"version": "v0.9"`.** It does this in `_construct_partial_message`. The v1.0 validator rejects those messages (`"version": {"const": "v1.0"}`), and `_yield_messages` drops them after a debug log. Result: no `updateComponents` is ever yielded. A reproduction with a fixed 16-character chunked stream and one parser per session is attached.
2. **Never yields the target of a single `Child` field.** Examples are `Button.child`, `Card.child` and `Modal.trigger`/`content`. In v1.0 that field is `{"$ref": "common_types.json#/$defs/Child"}`, a cross-file ref to `ComponentId`. `CatalogSchemaValidator`'s ref-field extraction follows only local `#/` refs and recognises only refs ending in `/ComponentId` or `/ChildList`, so these components get no entry in the reference map.

## Change
- **Ref extraction:** resolve `common_types.json#/$defs/...` refs, or treat refs ending in `/Child` as single component ids.
  - Ideally this goes in `CatalogSchemaValidator`'s extraction, so every consumer benefits.
  - The sample does it in the parser, as `single_child_ref_fields`.
  - `Tabs.tabs[].child` (a child inside array items) needs the reference map to support nested paths. That is out of scope and noted.
- **Parser:** add `DirectJsonStreamParserV10(DirectJsonStreamParserV09)`, which stamps `"v1.0"` on the partial `updateComponents` it builds. Route `"1.0"` to it in `DirectJsonStreamParser.__new__`.
  - It deliberately does **not** re-enable V09's sniffed partial `updateDataModel`. That message omits `path`, which in v1.0 means "replace the whole data model". A v1.0 version should carry `path`, or skip the partial.
- **Basic catalog:** add a `"1.0"` entry to `BASIC_CATALOG_PATHS` for `specification/v1_0/catalogs/basic/catalog.json`.
- **Tests:** extend the streaming conformance cases with a v1.0 form streamed in small chunks. Assert every component, including a Button's `child`, is yielded, and every yielded message validates against the v1.0 schema.

The reference implementation is `samples/adk-a2ui-agent/parser_v10.py` in fediim-dev/anysdui-kmp, written as a runtime subclass so the spike needed no patched install.

## Related findings (reported in the issue text, not fixed by this PR)
- **v1.0 validation needs an experiment flag.** `A2uiValidator` refuses v1.0 unless `experiments={"version_1_0"}` is set.
- **Converter defaults to 0.8 and the old MIME type.** `A2uiEventConverter` builds `A2uiPartConverter` without a version, which defaults to `"0.8"`. v1.0 parts are therefore stamped with the deprecated `application/json+a2ui`.
- **First turn is not converted.** A catalog stored in session state by `before_agent_callback` is not visible to `A2uiEventConverter` on the first turn, so that turn goes out as raw `<a2ui-json>` text.
- **Capabilities key is the v0.9 one.** Capabilities are read under `a2uiClientCapabilities` (v0.9 name); v1.0 uses `a2uiRendererCapabilities`.
- **Stale content on follow-up turns.** With one parser per session, an early partial update of a follow-up turn (the second, in the attached reproduction) re-sends the previous turn's component content before the new content streams in.
