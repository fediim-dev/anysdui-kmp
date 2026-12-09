# Vendored A2UI v1.0 stable schemas — provenance

These files are copied byte-for-byte from the upstream A2UI repository at the pinned stable v1.0
(declared stable in dee8167996, 2026-11-06; no 1.0 tag). Together with the conformance suite in
`contract/a2ui-conformance/`, they are the authority AnySDUI's v1.0 conformance is measured against (issue
#326, operator decisions RD-5 and RD-17).

**Do not hand-edit them.** If a fix is needed, re-vendor from upstream and update this record.
Editing a vendored schema to make a test pass defeats the purpose of having it.

The envelope suites (`A2uiConformanceTest`, `SduiMessageBuilderConformanceTest`) validate against
these files too, since MIG-03 (#332)
migrated the envelopes and removed the previous July 2026 draft snapshot.

## Source

| | |
|---|---|
| Repository | <https://github.com/a2ui-project/a2ui> |
| Commit | `5086aa3822426e875ad2951a2c8e1a272e01f581` (`fix(ci): improve api_surface for stacked PRs, TS worktrees, and Python (#4652)`) |
| Commit date | 2026-12-08T23:51:49Z |
| Vendored on | 2026-12-09 (re-pinned from `780bb6f080` for #1948) |
| Licence | Apache-2.0 (see upstream `LICENSE`) |

## Files

The blob column is the file's git blob SHA (first 12 hex digits), equal to the upstream blob at
the pin. `node tools/check-a2ui-drift.mjs` recomputes it from the bytes on disk and
compares it with upstream; it reports `no drift` while this table holds.

| Local file | Upstream path | Blob |
|---|---|---|
| `agent_capabilities.json` | `specification/v1_0/json/agent_capabilities.json` | `1f4a5a75a88c` |
| `agent_to_renderer.json` | `specification/v1_0/json/agent_to_renderer.json` | `bfa0dfbc43fe` |
| `agent_to_renderer_list.json` | `specification/v1_0/json/agent_to_renderer_list.json` | `7dc1b51cd989` |
| `agent_to_renderer_list_wrapper.json` | `specification/v1_0/json/agent_to_renderer_list_wrapper.json` | `8f0eaa3e5b39` |
| `catalog_definition.json` | `specification/v1_0/json/catalog_definition.json` | `68400640b3f7` |
| `common_types.json` | `specification/v1_0/json/common_types.json` | `166fd3b39e5f` |
| `renderer_capabilities.json` | `specification/v1_0/json/renderer_capabilities.json` | `fb793839f782` |
| `renderer_data_model.json` | `specification/v1_0/json/renderer_data_model.json` | `8fac05f765be` |
| `renderer_to_agent.json` | `specification/v1_0/json/renderer_to_agent.json` | `07c0d9fea9e3` |
| `renderer_to_agent_list.json` | `specification/v1_0/json/renderer_to_agent_list.json` | `e6de077b1728` |
| `renderer_to_agent_list_wrapper.json` | `specification/v1_0/json/renderer_to_agent_list_wrapper.json` | `d95a2e0341a9` |
| `sample.json` | `specification/v1_0/json/sample.json` | `ca54959a317e` |
| `basic_catalog.json` | `catalogs/basic/v1/catalog.json` | `2b1bd647f95c` |
| `mcp_catalog.json` | `catalogs/mcp/v1/catalog.json` | `e56b21899471` |
| `mcp_app_specification.md` | `catalogs/mcp/v1/mcp_app_specification.md` | `e800de478811` |
| `catalogs/vegachart_catalog.json` | `catalogs/vegachart/v1/catalog.json` | `95ff70326d9d` |
| `test/call_function_message.json` | `specification/v1_0/test/cases/call_function_message.json` | `a46529bf6a5f` |
| `test/testing_catalog.json` | `specification/v1_0/test/testing_catalog.json` | `da74a6c37f45` |

`mcp_app_specification.md` is the normative text of the MCP catalog's app protocol (#1209), not a
schema; `A2uiSchemas` reads only `*.json`, so it is never served as one.

The `*_list.json` and `*_list_wrapper.json` schemas describe the message lists A2A data parts
carry. The two `test/` files are upstream's schema test cases for `callRendererFunction` and the
catalog they validate against (#1206); they sit in a subdirectory so `A2uiSchemas`, which serves
only `contract/a2ui/*.json`, does not treat them as schemas. `catalogs/vegachart_catalog.json` is
upstream's VegaChart catalog, read only by `core/catalog.yaml`'s published-catalog case (#1282); it
sits in a subdirectory for the same reason.

## Re-vendoring

```bash
SHA=<upstream commit sha>
fetch() { gh api -H 'Accept: application/vnd.github.raw' "repos/a2ui-project/a2ui/contents/$1?ref=$SHA" > "$2"; }
for f in $(gh api "repos/a2ui-project/a2ui/contents/specification/v1_0/json?ref=$SHA" --jq '.[].name'); do
  fetch "specification/v1_0/json/$f" "contract/a2ui/$f"
done
fetch catalogs/basic/v1/catalog.json contract/a2ui/basic_catalog.json
fetch catalogs/mcp/v1/catalog.json contract/a2ui/mcp_catalog.json
fetch catalogs/mcp/v1/mcp_app_specification.md contract/a2ui/mcp_app_specification.md
mkdir -p contract/a2ui/catalogs
fetch catalogs/vegachart/v1/catalog.json contract/a2ui/catalogs/vegachart_catalog.json
mkdir -p contract/a2ui/test
fetch specification/v1_0/test/cases/call_function_message.json contract/a2ui/test/call_function_message.json
fetch specification/v1_0/test/testing_catalog.json contract/a2ui/test/testing_catalog.json
```

Re-vendor `contract/a2ui-conformance/` at the same commit (see its `NOTICE.md`), then:

1. Update `PIN` (and `VENDORED_FILES` if the file set changed) in
   `tools/check-a2ui-drift.mjs`, and the commit, dates and blob tables here and in
   `contract/a2ui-conformance/NOTICE.md`.
2. Run `node tools/check-a2ui-drift.mjs` (expect `no drift`) and
   `./gradlew :anysdui-runtime:jvmTest --tests "*A2uiUpstreamConformanceTest*"`.
3. Reconcile `contract/a2ui-conformance/known-failures.json` and `known-failures.baseline.txt`
   with the new results. A case that newly fails is a real finding: file an issue for it, never
   silence it.
4. Update what records the case tally: the totals asserted in `CaseApplicabilityTest`, assumption
   L1 in `326.md`, and the tables in
   `docs/reference/a2ui-conformance.md`.
