# Vendored A2UI conformance suite — notice and provenance

The files in this directory, except `NOTICE.md`, `known-failures.json` and
`known-failures.baseline.txt`, are copied byte-for-byte from the upstream A2UI repository.

- Copyright 2024 Google LLC.
- Licensed under the Apache License, Version 2.0: <https://www.apache.org/licenses/LICENSE-2.0>.
- Source: <https://github.com/a2ui-project/a2ui/tree/5086aa3822426e875ad2951a2c8e1a272e01f581/conformance>,
  commit `5086aa3822426e875ad2951a2c8e1a272e01f581` (2026-12-08), first vendored on 2026-09-28 for
  issue #326 and re-vendored on 2026-10-20
  for issue #1205, on 2026-10-26 for issue
  #1282 and on 2026-10-27 for issue
  #1400 and on 2026-10-28 for issue
  #1433 (peer-catalog fixtures removed upstream) and on 2026-11-07 for issue
  #1567 (stable v1.0 pin) and on 2026-11-14 for issue
  #1682 (`@`-prefixed component envelope keys) and on 2026-11-18 for issue
  #1710 (v0.9 catalogs moved, `ChildList` and direct-binding cases) and on 2026-11-22 for issue
  #1731 (`add_catalog.yaml` and `Step.addCatalogPaths`) and on 2026-11-27 for issue
  #1876 (nested `callRendererFunction` caller boundary, no function-call nesting limit) and on 2026-12-01 for issue
  #1940 (`conformance_schema.json` skill-case fields only) and on 2026-12-09 for issue
  #1948 (UAX #31 expression names, numeric-string format bindings, `@` catalog property names, non-boolean `valid`).
- No file was modified. Each file keeps its upstream licence header where upstream has one.

`contract/a2ui/PROVENANCE.md` records the spec schemas vendored at the same commit and the
re-vendoring procedure.

## Files

Only the language-neutral core suite is vendored. The `agent/` and `extensions/` suites test
agent SDKs, not renderers. Of `test_data/`, only the files the core cases reference are vendored:
the `expectFile` goldens, the `catalogPath` catalogs of `core/catalog.yaml`
and the other core suites, and the `fixture` files of `core/node_resolution.yaml`.

| Local file | Upstream path | Blob |
|---|---|---|
| `core/accessibility.yaml` | `conformance/core/accessibility.yaml` | `57d7aa5fef5a` |
| `core/actions.yaml` | `conformance/core/actions.yaml` | `59fe826c1223` |
| `core/add_catalog.yaml` | `conformance/core/add_catalog.yaml` | `a5be4d73472f` |
| `core/adapter_conformance.yaml` | `conformance/core/adapter_conformance.yaml` | `33890d5cd71d` |
| `core/agent_function_routing.yaml` | `conformance/core/agent_function_routing.yaml` | `e77a8b2b0f37` |
| `core/agent_to_renderer.yaml` | `conformance/core/agent_to_renderer.yaml` | `c41d201772ef` |
| `core/catalog.yaml` | `conformance/core/catalog.yaml` | `9e65e001e673` |
| `core/common_types.yaml` | `conformance/core/common_types.yaml` | `726103403baf` |
| `core/composition_constraints.yaml` | `conformance/core/composition_constraints.yaml` | `935b29c3dfe2` |
| `core/data_context.yaml` | `conformance/core/data_context.yaml` | `5647b683cb9b` |
| `core/data_deletion.yaml` | `conformance/core/data_deletion.yaml` | `cfabf109e846` |
| `core/data_model.yaml` | `conformance/core/data_model.yaml` | `7f93ee0fecc9` |
| `core/data_model_pointers.yaml` | `conformance/core/data_model_pointers.yaml` | `17cc87671b67` |
| `core/error_responses.yaml` | `conformance/core/error_responses.yaml` | `03733a387570` |
| `core/expressions.yaml` | `conformance/core/expressions.yaml` | `59a2636285f0` |
| `core/functions.yaml` | `conformance/core/functions.yaml` | `73e62779df9b` |
| `core/index_function.yaml` | `conformance/core/index_function.yaml` | `3f9244c6024c` |
| `core/message_processor_scaling.yaml` | `conformance/core/message_processor_scaling.yaml` | `eb211964d52b` |
| `core/message_processor_v0_8.yaml` | `conformance/core/message_processor_v0_8.yaml` | `d2eac531d405` |
| `core/message_processor_v0_9.yaml` | `conformance/core/message_processor_v0_9.yaml` | `fa962d56633f` |
| `core/message_processor_v1_0.yaml` | `conformance/core/message_processor_v1_0.yaml` | `1f07ac960a3f` |
| `core/multi_catalog.yaml` | `conformance/core/multi_catalog.yaml` | `7180fb4d1228` |
| `core/node_resolution.md` | `conformance/core/node_resolution.md` | `ad770bb23766` |
| `core/node_resolution.yaml` | `conformance/core/node_resolution.yaml` | `ecb35cf60499` |
| `core/reserved_keys.yaml` | `conformance/core/reserved_keys.yaml` | `d6646f8be8ba` |
| `core/rpc_functions.yaml` | `conformance/core/rpc_functions.yaml` | `c614bf1cb2d0` |
| `core/validation_result.yaml` | `conformance/core/validation_result.yaml` | `cad36c2cb9b7` |
| `core/validator_v0_8.yaml` | `conformance/core/validator_v0_8.yaml` | `d5572fdd16d1` |
| `core/validator_v0_9.yaml` | `conformance/core/validator_v0_9.yaml` | `ccb9cf3825b7` |
| `core/validator_v1_0.yaml` | `conformance/core/validator_v1_0.yaml` | `66063f4425ff` |
| `conformance_schema.json` | `conformance/conformance_schema.json` | `8f06480d8160` |
| `test_data/catalogs/allowed_callers_catalog_v1_0.json` | `conformance/test_data/catalogs/allowed_callers_catalog_v1_0.json` | `cabfeef8cccc` |
| `test_data/catalogs/component_metadata_catalog_v1_0.json` | `conformance/test_data/catalogs/component_metadata_catalog_v1_0.json` | `c472e201bbaa` |
| `test_data/catalogs/component_metadata_invalid_key_catalog_v1_0.json` | `conformance/test_data/catalogs/component_metadata_invalid_key_catalog_v1_0.json` | `3b9ce6c06a6d` |
| `test_data/catalogs/composition_catalog_v1_0.json` | `conformance/test_data/catalogs/composition_catalog_v1_0.json` | `e65fcab54032` |
| `test_data/catalogs/custom_catalog_v1_0.json` | `conformance/test_data/catalogs/custom_catalog_v1_0.json` | `a86a0ee17be2` |
| `test_data/catalogs/derive_source_catalog_v1_0.json` | `conformance/test_data/catalogs/derive_source_catalog_v1_0.json` | `7728c5115e26` |
| `test_data/catalogs/direct_dynamic_catalog_v1_0.json` | `conformance/test_data/catalogs/direct_dynamic_catalog_v1_0.json` | `e85a28f87ad3` |
| `test_data/catalogs/event_property_catalog_v1_0.json` | `conformance/test_data/catalogs/event_property_catalog_v1_0.json` | `0891e5830e2a` |
| `test_data/catalogs/function_metadata_catalog_v1_0.json` | `conformance/test_data/catalogs/function_metadata_catalog_v1_0.json` | `d9210ad835dc` |
| `test_data/catalogs/simplified_catalog_v1_0.json` | `conformance/test_data/catalogs/simplified_catalog_v1_0.json` | `bd577e674190` |
| `test_data/validation_schema/test_v08_basic_validation_schema.json` | `conformance/test_data/validation_schema/test_v08_basic_validation_schema.json` | `efc237eb7649` |
| `test_data/validation_schema/test_v09_basic_validation_schema.json` | `conformance/test_data/validation_schema/test_v09_basic_validation_schema.json` | `f52ab2b28b45` |
| `test_data/validation_schema/test_v09_custom_validation_schema_flattening.json` | `conformance/test_data/validation_schema/test_v09_custom_validation_schema_flattening.json` | `54dadf42da5e` |
| `test_data/validation_schema/test_v10_basic_validation_schema.json` | `conformance/test_data/validation_schema/test_v10_basic_validation_schema.json` | `ae32e4bb8174` |
| `test_data/validation_schema/test_v10_custom_validation_schema_leaf_defs.json` | `conformance/test_data/validation_schema/test_v10_custom_validation_schema_leaf_defs.json` | `1001eacd47cd` |
| `test_data/node/action.yaml` | `conformance/test_data/node/action.yaml` | `8b4809c2f70a` |
| `test_data/node/checkbox_flag.yaml` | `conformance/test_data/node/checkbox_flag.yaml` | `6b330f1fb6f4` |
| `test_data/node/direct_dynamic.yaml` | `conformance/test_data/node/direct_dynamic.yaml` | `080f74882bc7` |
| `test_data/node/empty.yaml` | `conformance/test_data/node/empty.yaml` | `b7506cd4b8ea` |
| `test_data/node/event_property.yaml` | `conformance/test_data/node/event_property.yaml` | `227b20a7d69b` |
| `test_data/node/inline_create.yaml` | `conformance/test_data/node/inline_create.yaml` | `97456e805aca` |
| `test_data/node/metadata.yaml` | `conformance/test_data/node/metadata.yaml` | `dc7e0a21c54f` |
| `test_data/node/pending.yaml` | `conformance/test_data/node/pending.yaml` | `ddffb9463614` |
| `test_data/node/shared_child.yaml` | `conformance/test_data/node/shared_child.yaml` | `46847150aff7` |
| `test_data/node/two_people.yaml` | `conformance/test_data/node/two_people.yaml` | `a3a3b7bafd48` |

## Local files

- `known-failures.json`: every applicable case that fails today, mapped to the issue that fixes
  it. `A2uiUpstreamConformanceTest` in `:anysdui-runtime` enforces it.
- `known-failures.baseline.txt`: the number of entries `known-failures.json` must hold. A change
  that adds an entry must raise this number in the same change and cite, in the PR, the issue
  filed for the new failure.
