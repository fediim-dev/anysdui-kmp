#!/usr/bin/env node
// Detect drift between the vendored A2UI v1.0 stable pin and upstream a2ui-project/a2ui. Issue #326.
// Node builtins only, no dependencies. Upstream calls go through the `gh` CLI (auth: GH_TOKEN or gh login).
// Example: node .fediim/tools/check-a2ui-drift.mjs                      # vendored files vs the pin
//          node .fediim/tools/check-a2ui-drift.mjs --upstream --ref main  # pin vs upstream ref
//          node .fediim/tools/check-a2ui-drift.mjs --self-test
//
// Exit codes: 0 no drift, 1 drift found, 2 usage or upstream-access error.

import { readFileSync, existsSync, writeFileSync } from "node:fs";
import { argv, exit } from "node:process";
import { join, dirname, basename, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";

export const UPSTREAM_REPO = "a2ui-project/a2ui";

/** Pinned upstream commit (RD-5, RD-17). Re-vendoring changes this, `contract/a2ui/PROVENANCE.md` and `contract/a2ui-conformance/NOTICE.md` together. */
export const PIN = "780bb6f0803d90a237d47e9bf733d3389680968f";

/** Upstream directories whose change `--upstream` reports. */
export const WATCHED_PATHS = [
  "specification/v1_0",
  "catalogs/basic/v1",
  "catalogs/mcp/v1",
  "catalogs/vegachart/v1",
  "conformance/core",
  "conformance/test_data/catalogs",
  "conformance/test_data/node",
  "conformance/test_data/validation_schema",
  "conformance/conformance_schema.json",
  "python/a2ui_agent",
];

/**
 * Every vendored file, as `[local path, upstream path]`.
 *
 * [Invariant] Local paths are relative to the repository root. `basic_catalog.json`,
 * `mcp_catalog.json` and `catalogs/vegachart_catalog.json` are the files whose local name differs
 * from their upstream name.
 */
export const VENDORED_FILES = [
  ...[
    "agent_capabilities.json",
    "agent_to_renderer.json",
    "agent_to_renderer_list.json",
    "agent_to_renderer_list_wrapper.json",
    "catalog_definition.json",
    "common_types.json",
    "renderer_capabilities.json",
    "renderer_data_model.json",
    "renderer_to_agent.json",
    "renderer_to_agent_list.json",
    "renderer_to_agent_list_wrapper.json",
    "sample.json",
  ].map((f) => [`contract/a2ui/${f}`, `specification/v1_0/json/${f}`]),
  ["contract/a2ui/basic_catalog.json", "catalogs/basic/v1/catalog.json"],
  ["contract/a2ui/mcp_catalog.json", "catalogs/mcp/v1/catalog.json"],
  ["contract/a2ui/mcp_app_specification.md", "catalogs/mcp/v1/mcp_app_specification.md"],
  ["contract/a2ui/catalogs/vegachart_catalog.json", "catalogs/vegachart/v1/catalog.json"],
  ...["call_function_message.json", "testing_catalog.json"].map((f) => [
    `contract/a2ui/test/${f}`,
    f === "testing_catalog.json" ? `specification/v1_0/test/${f}` : `specification/v1_0/test/cases/${f}`,
  ]),
  ...[
    "accessibility.yaml",
    "actions.yaml",
    "add_catalog.yaml",
    "adapter_conformance.yaml",
    "agent_function_routing.yaml",
    "agent_to_renderer.yaml",
    "catalog.yaml",
    "common_types.yaml",
    "composition_constraints.yaml",
    "data_context.yaml",
    "data_deletion.yaml",
    "data_model.yaml",
    "data_model_pointers.yaml",
    "error_responses.yaml",
    "expressions.yaml",
    "functions.yaml",
    "index_function.yaml",
    "message_processor_scaling.yaml",
    "message_processor_v0_8.yaml",
    "message_processor_v0_9.yaml",
    "message_processor_v1_0.yaml",
    "multi_catalog.yaml",
    "node_resolution.md",
    "node_resolution.yaml",
    "reserved_keys.yaml",
    "rpc_functions.yaml",
    "validation_result.yaml",
    "validator_v0_8.yaml",
    "validator_v0_9.yaml",
    "validator_v1_0.yaml",
  ].map((f) => [`contract/a2ui-conformance/core/${f}`, `conformance/core/${f}`]),
  ["contract/a2ui-conformance/conformance_schema.json", "conformance/conformance_schema.json"],
  ...[
    "catalogs/allowed_callers_catalog_v1_0.json",
    "catalogs/component_metadata_catalog_v1_0.json",
    "catalogs/component_metadata_invalid_key_catalog_v1_0.json",
    "catalogs/composition_catalog_v1_0.json",
    "catalogs/custom_catalog_v1_0.json",
    "catalogs/derive_source_catalog_v1_0.json",
    "catalogs/direct_dynamic_catalog_v1_0.json",
    "catalogs/event_property_catalog_v1_0.json",
    "catalogs/function_metadata_catalog_v1_0.json",
    "catalogs/simplified_catalog_v1_0.json",
    "validation_schema/test_v08_basic_validation_schema.json",
    "validation_schema/test_v09_basic_validation_schema.json",
    "validation_schema/test_v09_custom_validation_schema_flattening.json",
    "validation_schema/test_v10_basic_validation_schema.json",
    "validation_schema/test_v10_custom_validation_schema_leaf_defs.json",
    "node/action.yaml",
    "node/checkbox_flag.yaml",
    "node/direct_dynamic.yaml",
    "node/empty.yaml",
    "node/event_property.yaml",
    "node/inline_create.yaml",
    "node/metadata.yaml",
    "node/pending.yaml",
    "node/shared_child.yaml",
    "node/two_people.yaml",
  ].map((f) => [`contract/a2ui-conformance/test_data/${f}`, `conformance/test_data/${f}`]),
];

/**
 * Git blob SHA-1 of raw file bytes, identical to `git hash-object` on an unfiltered file.
 *
 * [Invariant] Hashes the bytes on disk, so `.gitattributes` or line-ending settings cannot produce
 * false drift or hide real drift.
 */
export function gitBlobSha(bytes) {
  const header = Buffer.from(`blob ${bytes.length}\0`, "utf8");
  return createHash("sha1").update(Buffer.concat([header, bytes])).digest("hex");
}

/**
 * Compares local blob SHAs with upstream blob SHAs.
 *
 * @param {Array<[string, string]>} files - `[local path, upstream path]` pairs.
 * @param {Map<string, string|null>} localShas - local path → SHA, or null when the file is missing.
 * @param {Map<string, string>} upstreamShas - upstream path → SHA at the pin.
 * @returns {string[]} One human-readable line per drifted file; empty when none.
 */
export function diffVendored(files, localShas, upstreamShas) {
  const drift = [];
  for (const [local, upstream] of files) {
    const want = upstreamShas.get(upstream);
    const have = localShas.get(local);
    if (want === undefined) drift.push(`${local}: upstream ${upstream} does not exist at the pin`);
    else if (have === null || have === undefined) drift.push(`${local}: missing locally (upstream ${upstream})`);
    else if (have !== want) drift.push(`${local}: blob ${have.slice(0, 10)} != upstream ${want.slice(0, 10)} (${upstream})`);
  }
  return drift;
}

/**
 * Compares the tree SHAs of watched directories at two refs.
 *
 * @param {Map<string, string|null>} atPin - watched path → tree SHA at the pin (null when absent).
 * @param {Map<string, string|null>} atRef - watched path → tree SHA at the compared ref.
 * @returns {string[]} One line per changed directory; empty when none changed.
 */
export function diffWatched(atPin, atRef) {
  const drift = [];
  for (const [path, pinSha] of atPin) {
    const refSha = atRef.get(path) ?? null;
    if (pinSha !== refSha) {
      drift.push(`${path}: ${pinSha ? pinSha.slice(0, 10) : "(absent)"} -> ${refSha ? refSha.slice(0, 10) : "(absent)"}`);
    }
  }
  return drift;
}

/**
 * Runs [fn] up to [attempts] times with exponential backoff (1 s, 2 s, …) between failures.
 *
 * [SideEffects] Blocks the process while backing off; rethrows the last error.
 */
export function withRetry(fn, attempts = 3, sleep = sleepSync) {
  let lastError;
  for (let i = 0; i < attempts; i++) {
    try {
      return fn();
    } catch (e) {
      lastError = e;
      if (i < attempts - 1) sleep(1000 * 2 ** i);
    }
  }
  throw lastError;
}

function sleepSync(ms) {
  Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, ms);
}

function ghJson(apiPath) {
  return withRetry(() =>
    JSON.parse(execFileSync("gh", ["api", apiPath], { encoding: "utf8", stdio: ["ignore", "pipe", "pipe"] }))
  );
}

/** Entries of the upstream tree `dir` at `ref`, as name → { sha, type }. Empty map when `dir` is absent. */
function upstreamTree(ref, dir) {
  const encoded = encodeURIComponent(`${ref}:${dir}`);
  let tree;
  try {
    tree = ghJson(`repos/${UPSTREAM_REPO}/git/trees/${encoded}`);
  } catch (e) {
    if (String(e.stderr ?? e.message).includes("404")) return new Map();
    throw e;
  }
  return new Map(tree.tree.map((t) => [t.path, { sha: t.sha, type: t.type }]));
}

function repoRoot() {
  return resolve(dirname(fileURLToPath(import.meta.url)), "..");
}

function checkVendored() {
  const root = repoRoot();
  const localShas = new Map(
    VENDORED_FILES.map(([local]) => {
      const p = join(root, local);
      return [local, existsSync(p) ? gitBlobSha(readFileSync(p)) : null];
    })
  );
  const upstreamShas = new Map();
  const dirs = new Set(VENDORED_FILES.map(([, up]) => dirname(up)));
  for (const dir of dirs) {
    for (const [name, entry] of upstreamTree(PIN, dir)) upstreamShas.set(`${dir}/${name}`, entry.sha);
  }
  return diffVendored(VENDORED_FILES, localShas, upstreamShas);
}

function checkUpstream(ref) {
  const shaAt = (r) => {
    const out = new Map();
    for (const path of WATCHED_PATHS) {
      const entry = upstreamTree(r, dirname(path)).get(basename(path));
      out.set(path, entry?.sha ?? null);
    }
    return out;
  };
  return diffWatched(shaAt(PIN), shaAt(ref));
}

// ---------------------------------------------------------------------------
// Hermetic self-tests
// ---------------------------------------------------------------------------

function runSelfTest() {
  const tests = [
    ["gitBlobSha matches git hash-object", () =>
      gitBlobSha(Buffer.from("hello\n")) === "ce013625030ba8dba906f756967f9e9ca394464a"],
    ["gitBlobSha of empty file", () =>
      gitBlobSha(Buffer.alloc(0)) === "e69de29bb2d1d6434b8b29ae775ad8c2e48c5391"],
    ["diffVendored reports nothing when SHAs match", () =>
      diffVendored([["a", "x/a"]], new Map([["a", "1"]]), new Map([["x/a", "1"]])).length === 0],
    ["diffVendored reports a changed file", () =>
      diffVendored([["a", "x/a"]], new Map([["a", "1"]]), new Map([["x/a", "2"]])).length === 1],
    ["diffVendored reports a missing local file", () =>
      diffVendored([["a", "x/a"]], new Map([["a", null]]), new Map([["x/a", "1"]]))[0].includes("missing locally")],
    ["diffVendored reports a file absent upstream", () =>
      diffVendored([["a", "x/a"]], new Map([["a", "1"]]), new Map())[0].includes("does not exist")],
    ["diffWatched reports nothing for equal trees", () =>
      diffWatched(new Map([["p", "1"]]), new Map([["p", "1"]])).length === 0],
    ["diffWatched reports a changed tree", () =>
      diffWatched(new Map([["p", "1"]]), new Map([["p", "2"]])).length === 1],
    ["diffWatched reports a deleted directory", () =>
      diffWatched(new Map([["p", "1"]]), new Map([["p", null]]))[0].includes("(absent)")],
    ["withRetry returns after transient failures", () => {
      let calls = 0;
      const v = withRetry(() => { if (++calls < 3) throw new Error("flaky"); return 7; }, 3, () => {});
      return v === 7 && calls === 3;
    }],
    ["withRetry rethrows after the last attempt", () => {
      let calls = 0;
      try { withRetry(() => { calls++; throw new Error("down"); }, 3, () => {}); return false; }
      catch (e) { return e.message === "down" && calls === 3; }
    }],
    ["every vendored upstream path is unique", () =>
      new Set(VENDORED_FILES.map(([, up]) => up)).size === VENDORED_FILES.length],
  ];
  let failed = 0;
  for (const [name, fn] of tests) {
    let ok = false;
    try { ok = fn(); } catch { ok = false; }
    console.log(`${ok ? "PASS" : "FAIL"} ${name}`);
    if (!ok) failed++;
  }
  console.log(`\n${tests.length - failed}/${tests.length} self-tests passed.`);
  return failed === 0 ? 0 : 1;
}

// ---------------------------------------------------------------------------
// CLI
// ---------------------------------------------------------------------------

function main(args) {
  if (args.includes("--help")) {
    console.log(
      "Usage: check-a2ui-drift.mjs [--vendored | --upstream [--ref <ref>]] [--summary-file <path>] [--self-test]\n" +
        "  --vendored            (default) compare vendored files with the pin's blobs\n" +
        "  --upstream            compare the watched upstream directories at the pin and at --ref\n" +
        "  --ref <ref>           upstream ref for --upstream (default: main)\n" +
        "  --summary-file <path> write the drift report as Markdown to <path> when drift is found\n" +
        "  --self-test           run hermetic self-tests and exit"
    );
    return 0;
  }
  if (args.includes("--self-test")) return runSelfTest();

  const refIdx = args.indexOf("--ref");
  const ref = refIdx >= 0 ? args[refIdx + 1] : "main";
  const summaryIdx = args.indexOf("--summary-file");
  const summaryFile = summaryIdx >= 0 ? args[summaryIdx + 1] : null;
  if ((refIdx >= 0 && !ref) || (summaryIdx >= 0 && !summaryFile)) {
    console.error("check-a2ui-drift: --ref and --summary-file need a value");
    return 2;
  }
  const upstreamMode = args.includes("--upstream");

  let drift;
  try {
    drift = upstreamMode ? checkUpstream(ref) : checkVendored();
  } catch (e) {
    console.error(`check-a2ui-drift: upstream access failed: ${String(e.stderr ?? e.message).trim()}`);
    return 2;
  }

  const scope = upstreamMode
    ? `watched upstream paths, pin ${PIN.slice(0, 10)} vs ${ref}`
    : `vendored files vs pin ${PIN.slice(0, 10)}`;
  if (drift.length === 0) {
    console.log(`no drift (${scope})`);
    return 0;
  }
  console.log(`drift found (${scope}):`);
  for (const line of drift) console.log(`  - ${line}`);
  if (summaryFile) {
    writeFileSync(summaryFile, drift.map((line) => `- \`${line}\``).join("\n") + "\n");
  }
  return 1;
}

if (process.argv[1] && basename(process.argv[1]) === basename(fileURLToPath(import.meta.url))) {
  exit(main(argv.slice(2)));
}
