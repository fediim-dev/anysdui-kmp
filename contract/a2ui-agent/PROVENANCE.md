# Vendored A2UI agent blueprint and conformance suites — provenance

These files are copied byte-for-byte from the upstream A2UI repository. They are what the Kotlin agent SDK
(`anysdui-agent`, RFC-0008) implements and is measured against.

**This is the agent pin, not the wire pin.** The wire schemas in `contract/a2ui/` and the renderer suite in
`contract/a2ui-conformance/` stay at the commit `contract/a2ui/PROVENANCE.md` records (CONSTRAINTS C2). The agent
blueprint changes faster, so it is pinned on its own (RFC-0008 AD-9, §7).

**Do not hand-edit a vendored file.** Editing a suite to make a test pass defeats the purpose of having it.

## Source

| | |
|---|---|
| Repository | <https://github.com/a2ui-project/a2ui> |
| Commit | `780bb6f0803d90a237d47e9bf733d3389680968f` (`fix(triage): annotate pattern variables in analysis_comment.dart (#4446)`) |
| Commit date | 2026-11-30T22:41:04Z |
| Vendored on | 2026-12-02 (re-pinned from `07aa6a72f9` for #1950) |
| Licence | Apache-2.0 (see `NOTICE.md`) |

## Files

Each file keeps its upstream path under this directory. The second column is the SHA-256 of the file's bytes;
`AgentConformanceSuiteTest` recomputes it and fails when a file differs, is missing, or is not in this table.

| File | SHA-256 |
|---|---|
| `blueprints/modules/a2ui_agent.blueprint.md` | `42265c8e7afe59166616fcaa9fd6e6dd7abcc7f58f0ff5e9b6446a19c4138414` |
| `blueprints/modules/a2ui_framework_adapter.blueprint.md` | `09725b0de6d6dca8fc861fad4fb1453c2e1d580cda10e658b278fb8a835f5622` |
| `blueprints/features/skill_generator.blueprint.md` | `83dfec70c1d1431eb69e6291bba27c9b7e684a32a8856207d82645941377728f` |
| `conformance/agent/catalog_provider.yaml` | `cc04a1df5d405864d6148c706537185ae9cb9ef007bad65f320fb9440f3f9741` |
| `conformance/agent/catalog_resolution.yaml` | `d6b5c29f5b616aa4299a5adc39f9c90c7b37b6d71afe86782cadba0c0e50026b` |
| `conformance/agent/catalog_transformer.yaml` | `72e854601810e57230a835ac4dc50f1a0ce2704ae6aa3118a10dd02db37ad2fb` |
| `conformance/agent/multi_catalog_formats.yaml` | `8d9104010ae164108f03edfd2139511ae7d86387c7cd0a616f13444ecfd630b5` |
| `conformance/agent/streamed_answer.yaml` | `b29b31cf81364e325a5f7f0d341780f6b61a35676ed47e3ce1627e319e23048d` |
| `conformance/agent/direct_json/scaling.yaml` | `e0aad6b4bfc4eefd8fb199789cc1cc5bfc3f97685017a7c662f1b676c0e9b87f` |
| `conformance/agent/request_processor.yaml` | `8890e1f17464a1caeaf9aa45d8702dd4569629998beb1dc8077b75d0ab394ef6` |
| `conformance/agent/skill.yaml` | `8bcfb42230896f27e24857c94ac1d5a3fe57a170c57502205498e589670eb135` |
| `conformance/agent/direct_json/compiler.yaml` | `30fc20fd1c6a9334adbca3f17d2135f95ce4e8eca7aa437e0a185fc82d642e4f` |
| `conformance/agent/direct_json/decompiler.yaml` | `84ede3ded8a63018c6e2dc37835b1f20fc5926a43a9e7a2bcb6491e45eca40e2` |
| `conformance/agent/direct_json/prompt_generator.yaml` | `75b218809346c856e1ac6d02faca232db5c513afe8894bbf389571a25af5d696` |
| `conformance/agent/direct_json/response_parser.yaml` | `84dfebe621071cf7c944c858b8a5e6185d5241f508e5fabd53d46e0152f43e64` |
| `conformance/agent/direct_json/response_streaming.yaml` | `c067426a1fc1ad303c7fa6832f96c7ea58bb27cd0e1b41710226a59becc2fa36` |
| `conformance/test_data/catalogs/agent_functions_catalog_v1_0.json` | `5d3b69e500a3354cfe9d1a8d1caeacc18f6e6948d05ef36274735350491835d5` |
| `conformance/test_data/catalogs/allowed_callers_catalog_v1_0.json` | `ff64ae8bb8f6f82d2d9efb6f70928cd4c016d7dd11dc759032650ace03c7d16a` |
| `conformance/test_data/catalogs/catalog_malformed.json` | `1746050885492e1f86a7dfaad93a5d44ce5190d46b345fd6bf626838358b243b` |
| `conformance/test_data/catalogs/catalog_without_id.json` | `36d69f11a8ae6580b3c37a1b392233c298468fc53f7b6ca09fc1da9d7b50da12` |
| `conformance/test_data/catalogs/custom_catalog_v1_0.json` | `1516a4322ef4a710cea7d9bacde94c43ded4d66b96d8877a844ba481dfd082e2` |
| `conformance/test_data/catalogs/simplified_catalog_v1_0.json` | `ea36c589254090e8bb3c942d0bc6b544a8c945241b153813070c87fb07bc56c4` |
| `conformance/test_data/catalogs/streaming_catalog_v0_8.json` | `3686ace00bcef5c704531785796949d6453bb889d2d4a7e23bb4816b21ab85c3` |
| `conformance/test_data/catalogs/streaming_catalog_v0_9.json` | `035148ec4e8b13336ea603609fcbdc69700643f90e2bb95b89156a695704b40b` |
| `conformance/test_data/examples/chart_series.json` | `a0a1f14a3aaf8a3c06c31c1a7750aa9a081c2016d2d06ac1750852be3686d590` |
| `conformance/test_data/examples/greeting_surface.json` | `aa67d214e94faf2b9fe52556173361d78a7a06910d41f7c6c7beace75964eef3` |
| `conformance/test_data/prompts/direct_json/allowed_messages.txt` | `909f22fb6115d737157e1f3b3dee80676e66314c912f4cb7a45d9b25ab58e647` |
| `conformance/test_data/prompts/direct_json/multi_catalog_examples.txt` | `6cec4ef268d56f9c9d5a930b347e0bdaf1b6c5940d5a741d1bf9f53ea1870fbe` |
| `conformance/test_data/prompts/direct_json/pruned_components.txt` | `ab7f27771ad295fce828541e7c0698d5d0aca18ee9fbb2ee6d31a3dd9c20aec0` |
| `conformance/test_data/prompts/direct_json/pruned_functions.txt` | `151d6ba8299185dd83de6626e5919e7d235c14c827834e8b17211145ca34ce60` |
| `conformance/test_data/prompts/direct_json/simplified_catalog.txt` | `367cbddd11d07317629360bef713fc0d0a6ab2915a0398bd93c24baa2e5885e2` |
| `conformance/test_data/prompts/direct_json/single_example.txt` | `a6fc36c115554cd5c9cd4743a40b2478c257929838f40ea1b0e4867efce4ae99` |
| `conformance/test_data/prompts/direct_json/two_catalogs.txt` | `b76cdec1c3d080d3c4a8155f42a5bd0617668644bc8c2874306a9a7fcb2d488c` |
| `conformance/test_data/prompts/direct_json/two_catalogs_pruned.txt` | `e81d34b453bc2f5a3f68f3d1b3f0d450193de7bc72ea19d68973d462bfd1baa1` |
| `conformance/test_data/prompts/direct_json/two_catalogs_single_example.txt` | `090565b4ad8978fff209966045d61193ab4e43b1ba0c27afab2789fbd086c35b` |
| `catalogs/basic/v1/catalog.json` | `d4ce11f8fff2da8d5fd0b2793db524f6aa7eef541eefb6fe2b71f0efc17cbfa9` |
| `catalogs/vegachart/v1/catalog.json` | `b48885828364af9a40247f9cf572f7337d0c5952cf69d54e0f6813d6a5f7b627` |

Not vendored, on purpose: `conformance/agent/express/`, `legacy/`, `builder/`, `macros/`, `atom/` and `elemental/`
(out of scope, RFC-0008 AD-12), `conformance/README.md`, and every other upstream file. The suites `agent_functions`,
`renderer_function_calls` and `renderer_state` test features no RFC-0008 issue covers and are not vendored. The Direct JSON
suites `streamed_answer` and `direct_json/scaling` are vendored with adapters
(#1605).

Some paths the suites name are not files: `test_data/catalogs/catalog_not_here.json` (a case about a missing
file), and the skill filenames of `skill.yaml` (`a2ui-core/SKILL.md`, `a2ui-basic/SKILL.md` and the like: names of
generated skills, and the files the `export_to_directory` cases write).

## What the suites show about scope

- **`skill.yaml` has 23 cases**: 16 use the Express format, which RFC-0008 AD-12 puts out of scope
  (#820); only they state the skill case format of upstream
  `6330c21713` (`expected_frontmatter`, `expected_filename`, `expect_contains`, `expect_absent`, `expected_lookups`).
  Two Direct JSON `monolithic_skill_equals_prompt_snippet` cases and the Direct JSON `skill_set` case pass against
  `SkillGenerator`; four `export_to_directory` cases pass against `exportSkills`
  (#1604).
- **`direct_json/response_streaming.yaml` also covers protocol versions 0.8 and 0.9**: of its 140 cases, 39 read
  `streaming_catalog_v0_8.json`, 43 read `streaming_catalog_v0_9.json` and 58 read a v1.0 catalog. The 82 for 0.8
  and 0.9 are out of scope too
  (#815).
- **`streamed_answer.yaml` tests `StreamedAnswer`, which the SDK does not have**: all six cases are listed as a standing
  deviation under #820, because the type belongs to upstream's
  optional `agent_renderer_app` and RFC-0008 has no renderer processor (AD-6).
- **`direct_json/scaling.yaml` is timed**: the six cases that read a v1.0 catalog run alone in `:anysdui-agent:jvmScalingTest`, never beside other tasks, and
  the case that reads `streaming_catalog_v0_9.json` is listed under
  #820, since protocol 0.9 is out of scope. A timing case that
  turns red later, locally or in CI, is rerun alone on a quiet machine. It is never listed and never retuned; if it is
  red again alone it is escalated as a finding. The one exception: with `CI=true` the harness doubles every
  `max_ratio` (`CI_RATIO_SLACK`), since the shared runners put linear cases above 8 even alone; local runs and the
  vendored file keep the suite's ratios. A listed timing case that passes later is rerun alone too; if it passes
  alone it is intermittent and escalated, and it is never deleted or relisted to get back to green.

## Known failures

`known-failures/<suite>.json` holds one file per suite (a suite in a sub-directory is named with `_`:
`direct_json_compiler.json`), each mapping a case name to an issue and a reason. The issue is the one that will make the case pass or, for a
standing deviation, the one that recorded it: the entries under
#820 are listed in
RFC-0008 §16; no issue is expected to make them pass: since
#1205 the wire pin reads `@call` and `@path`, so no entry waits for a
wire re-pin. These files are ours, not upstream's.

- Every case of a suite is either run by that suite's test or listed here. A suite's test reports every case; one it
  cannot run is reported as failed and stays listed.
- A listed case that passes fails the build until it is removed: the list only shrinks by passing.
- A case may be listed only with an integer issue and a reason.
- A case that needs wire behaviour newer than the wire pin is listed with the reason `needs wire re-pin`; it is not
  worked around in the SDK.

## Re-pinning

One pull request, labelled `kotlin-agent-sdk`. At most one is open at a time, and none starts while an
implementation issue is in review.

1. Copy every file of the table from the new commit (`git show <sha>:<path>`), add files the suites newly
   reference, and remove files upstream removed. Out-of-scope suites stay out.
2. Update the commit, the dates and the SHA-256 table here, the commit in `NOTICE.md`, and the case counts pinned in
   `AgentConformanceSuiteTest`.
3. Run `./gradlew :anysdui-agent:jvmTest` and reconcile the known-failures files: new cases are listed with an
   issue and a reason, removed cases are deleted, and a case that newly fails is a finding, never silenced.
4. List the blueprint sections that changed in the pull request. A small interface change is adapted in the same
   pull request; a larger one lands as known failures plus a new `kotlin-agent-sdk` issue.

C2 binds the wire pin (`contract/a2ui`). The vendored suites are upstream input: they are never hand-edited.

Why the agent pin lagged the wire pin: the agent pin stayed at `07aa6a72f9` through the `@`-prefixed envelope
migration (#1701), and the wire re-pin to `780bb6f080` (#1940) left it there because that `skill.yaml` still used
`expected_file` and the skill runner reads only the files of this table, never the wire
`contract/a2ui-conformance/conformance_schema.json`, so each pin was consistent on its own. Moving it changed 26 of the
39 files of the table and removed the three `test_data/skills/express_*.skill.md` goldens. Since
#1950 the two pins are equal at `780bb6f080`: every case
gained an upstream `features` list (feature-coverage tags, read by no adapter and allowed everywhere), the skill cases
use `expected_frontmatter`, an inline catalog reusing an active id is dropped, an inline catalog with an unresolvable
local `$ref` is refused, and a call nested in a `callRendererFunction` runs under the agent caller boundary.

The wire re-pin to `5086aa3822` (#1948) leaves the agent pin at
`780bb6f080`: the agent paths that moved upstream (`conformance/agent/renderer_state.yaml`, the Express
`prompt_generator.yaml` and `python/a2ui_agent`) belong to this table's own re-pin procedure, and no wire code reads them.
