#!/usr/bin/env node
// Parse every Mermaid diagram under docs/ with Mermaid's own parser, so a syntax error fails the build
// instead of rendering as an error box on the docs site. Issue #351.
// Runs mermaid (same major version mkdocs-material loads) in Playwright's Chromium, because mermaid.parse
// needs a DOM. Both come from the locked tools/docs-check package: run `make docs-tooling-install` once.
// Example: node .fediim/tools/check-mermaid.mjs              (checks docs/)
//          node .fediim/tools/check-mermaid.mjs --self-test
// A CLI, not a library: it runs the check on load, so do not import it.

import { readFileSync, readdirSync, statSync } from "node:fs";
import { argv, exit } from "node:process";
import { join, relative, resolve, sep } from "node:path";
import { createRequire } from "node:module";
import { fileURLToPath, pathToFileURL } from "node:url";

// Both resolved from this script's location, so the check works from any working directory and any checkout path.
const REPO_ROOT = resolve(fileURLToPath(new URL("..", import.meta.url)));
const DOCS_DIR = join(REPO_ROOT, "docs");
const TOOLING_DIR = join(REPO_ROOT, "tools", "docs-check");
const toolingRequire = createRequire(join(TOOLING_DIR, "package.json"));

/**
 * Resolves [specifier] from the locked tools/docs-check package only. Node would otherwise fall back to any
 * node_modules further up (such as an untracked one at the repo root), so CI and local runs could differ.
 */
function resolveTooling(specifier) {
  let path = null;
  try {
    path = toolingRequire.resolve(specifier);
  } catch {
    // Not installed anywhere: reported below like a wrong location.
  }
  if (path === null || !path.startsWith(join(TOOLING_DIR, "node_modules") + sep)) {
    console.error(`check-mermaid: '${specifier}' is not installed in tools/docs-check; run make docs-tooling-install.`);
    exit(2);
  }
  return path;
}

/**
 * Finds the Mermaid blocks in one Markdown text, in the fence forms pymdownx.superfences renders:
 * a fence of 3 or more backticks or tildes at any indentation, whose info string's first word is
 * `mermaid`, closed by a fence of the same character at least as long. Content inside any other
 * fenced block is skipped, so a Mermaid example quoted inside a code block is not a diagram.
 * A Mermaid fence still open at the end of the text is returned with `unclosed: true`.
 *
 * @returns {Array<{line: number, source: string, unclosed: boolean}>} each block's 1-based opening-fence line and its text, dedented by the fence's indentation
 */
function extractMermaidBlocks(text) {
  const lines = text.split(/\r?\n/);
  const blocks = [];
  let open = null; // { char, length, indent, mermaid, line, body }
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];
    if (open === null) {
      const start = /^(\s*)(`{3,}|~{3,})\s*([^\s`]*)(.*)$/.exec(line);
      if (start) {
        open = {
          char: start[2][0],
          length: start[2].length,
          indent: start[1].length,
          mermaid: start[3] === "mermaid",
          line: i + 1,
          body: [],
        };
      }
      continue;
    }
    const close = /^\s*(`{3,}|~{3,})\s*$/.exec(line);
    if (close && close[1][0] === open.char && close[1].length >= open.length) {
      if (open.mermaid) blocks.push({ line: open.line, source: open.body.join("\n"), unclosed: false });
      open = null;
      continue;
    }
    open.body.push(line.slice(Math.min(open.indent, line.length - line.trimStart().length)));
  }
  // superfences renders an unclosed fence to the end of the page; report it rather than skip it.
  if (open?.mermaid) blocks.push({ line: open.line, source: open.body.join("\n"), unclosed: true });
  return blocks;
}

/** Lists every Markdown file under [dir], sorted, as paths relative to the working directory. */
function markdownFiles(dir) {
  const out = [];
  for (const name of readdirSync(dir).sort()) {
    const path = join(dir, name);
    if (statSync(path).isDirectory()) out.push(...markdownFiles(path));
    else if (name.endsWith(".md")) out.push(relative(REPO_ROOT, path));
  }
  return out;
}

/**
 * Parses each source with mermaid.parse in one headless Chromium, launched and closed per call.
 * [SideEffects] Exits the process with code 2 if the tooling is not installed in tools/docs-check, and rejects
 * if Playwright's Chromium is not installed (run `make docs-tooling-install`).
 *
 * @returns {Promise<Array<string|null>>} per source, null when it parses, else the parser's full message
 */
async function parseAll(sources) {
  // require.resolve yields Playwright's CommonJS entry, whose exports arrive on `default` when imported.
  const playwright = await import(pathToFileURL(resolveTooling("@playwright/test")).href);
  const chromium = playwright.chromium ?? playwright.default.chromium;
  const browser = await chromium.launch();
  try {
    const page = await browser.newPage();
    await page.setContent("<!doctype html><html><body></body></html>");
    await page.addScriptTag({ path: resolveTooling("mermaid/dist/mermaid.min.js") });
    return await page.evaluate(async (texts) => {
      window.mermaid.initialize({ startOnLoad: false });
      const results = [];
      for (const text of texts) {
        try {
          await window.mermaid.parse(text);
          results.push(null);
        } catch (e) {
          results.push(String(e?.message ?? e));
        }
      }
      return results;
    }, sources);
  } finally {
    await browser.close();
  }
}

async function selfTest() {
  const failures = [];
  const sample = [
    "```mermaid", "graph TD", "  A --> B", "```",
    "~~~mermaid", "graph TD", "  C --> D", "~~~",
    "- item", "    ```mermaid", "    graph TD", "      E --> F", "    ```",
    "```mermaid title=\"x\"", "graph TD", "  G --> H", "```",
    "````markdown", "```mermaid", "not a diagram, only quoted", "```", "````",
  ].join("\n");
  const blocks = extractMermaidBlocks(sample);
  if (blocks.length !== 4) failures.push(`extractor found ${blocks.length} blocks, expected 4`);
  if (blocks.some((b) => b.unclosed)) failures.push("a closed block was reported as unclosed");
  const unclosed = extractMermaidBlocks("text\n```mermaid\ngraph TD\n  A --> B");
  if (unclosed.length !== 1 || !unclosed[0].unclosed) failures.push("an unclosed Mermaid fence was not reported");
  if (blocks[2]?.source !== "graph TD\n  E --> F") failures.push(`list-indented block not dedented: ${JSON.stringify(blocks[2]?.source)}`);

  // Each row: a diagram, the start of the message the locked Mermaid gives for it, and the diagram line it names.
  // The start is pinned so that a Mermaid release that rewords a message fails here, not by reporting the fence line.
  const located = [
    ["graph TD\n  A -->", "Parse error on line 3:", 3],
    ['xychart-beta\n  title "x"\n  x-axis [a, b]\n  ???', "Lexical error on line 4. Unrecognized text.", 4],
    ['pie\n  "a" : 1\n  ???', "Parsing failed: Lexer error on line 3, column 3:", 3],
  ];
  const [good, badType, ...locatedErrors] = await parseAll(["graph TD\n  A --> B", "notADiagram\n  x", ...located.map((row) => row[0])]);
  if (good !== null) failures.push(`known-good diagram failed: ${good}`);
  if (badType === null) failures.push("known-bad diagram 'notADiagram' parsed");
  located.forEach(([source, messageStart, diagramLine], i) => {
    if (locatedErrors[i] === null) return failures.push(`known-bad diagram ${JSON.stringify(source)} parsed`);
    const described = describeParseError({ file: "doc.md", line: 10 }, locatedErrors[i]);
    const expected = `doc.md:${10 + diagramLine}: ${messageStart}`;
    if (!described.startsWith(expected)) failures.push(`${JSON.stringify(source)} reported as ${JSON.stringify(described)}, expected it to start ${JSON.stringify(expected)}`);
  });

  for (const f of failures) console.error(`self-test: ${f}`);
  if (failures.length > 0) exit(1);
  console.log("check-mermaid self-test passed");
}

async function main() {
  if (argv.includes("--self-test")) return selfTest();
  const found = [];
  for (const file of markdownFiles(DOCS_DIR)) {
    for (const block of extractMermaidBlocks(readFileSync(join(REPO_ROOT, file), "utf8"))) found.push({ file, ...block });
  }
  const results = await parseAll(found.map((b) => b.source));
  let failed = 0;
  results.forEach((parseError, i) => {
    const block = found[i];
    if (block.unclosed) {
      failed++;
      console.error(`${block.file}:${block.line}: Mermaid fence is never closed`);
    } else if (parseError !== null) {
      failed++;
      console.error(describeParseError(block, parseError));
    }
  });
  if (failed > 0) {
    console.error(`${failed} of ${found.length} Mermaid diagrams failed to parse.`);
    exit(1);
  }
  console.log(`All ${found.length} Mermaid diagrams under docs/ parse.`);
}

/**
 * Formats a parser or lexer failure as `file:line: summary`, where line is the file line of the error: Mermaid numbers
 * lines from the start of the diagram, which begins on the line after the fence. The line is read from the first
 * "Parse error on line N", "Lexical error on line N" or "Lexer error on line N" of the message's first line; a message
 * with none of them is reported at the fence line. The parser's "Expecting …" detail, when present, follows the summary.
 */
function describeParseError(block, message) {
  const lines = message.split("\n");
  const diagramLine = /(?:Parse|Lexical|Lexer) error on line (\d+)/.exec(lines[0]);
  const fileLine = diagramLine ? block.line + Number(diagramLine[1]) : block.line;
  const detail = lines.find((l) => l.startsWith("Expecting"));
  return `${block.file}:${fileLine}: ${lines[0]}${detail ? " " + detail : ""}`;
}

await main();
