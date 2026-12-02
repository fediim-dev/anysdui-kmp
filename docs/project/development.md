# Development & Architecture

Working on the open-source AnySDUI SDK itself: the 25-module repository layout, test and verification targets, CI and governance gates, and documentation site. To consume published releases in your own app, see [Installation](../get-started/install.md).

## Repository Layout

The open-source SDK (`fediim-dev/anysdui-kmp`) contains **25 modules** (21 published, 4 unpublished) organized into core protocol/runtime, KSP compiler, Compose catalogs, agent tooling, and standalone samples:

### Core, Compiler & Transports

*   [`/anysdui-annotations`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-annotations): Lightweight KMP annotations (`@SduiComponent`, `@SduiCatalog`, `@SduiTheme`, `@SduiExample`, `@SduiUsage`) compiled with zero Compose or runtime dependencies. Published as `dev.fediim:anysdui-annotations`.
*   [`/anysdui-protocol`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-protocol): Wire models (`A2uiMessage`), JSON codec (`A2uiJson`), `DataModel`, and JSON Pointer resolution. Published as `dev.fediim:anysdui-protocol`.
*   [`/anysdui-validation`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-validation): Catalog schema model, `CatalogValidator`, `STRICT` mode rules, and expression evaluator (zero Compose or Ktor deps). Published as `dev.fediim:anysdui-validation`.
*   [`/anysdui-runtime`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-runtime): Core KMP engine (`SurfaceHost`, `SduiSurface`, `CatalogRenderer`, `ThemeSpec`, `ActionInterceptor`). Published as `dev.fediim:anysdui-runtime`.
*   [`/anysdui-processor`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-processor): KSP code generator emitting `<Slug>Renderer`, `catalog.json`, `anysdui_types.<slug>.json`, and `catalog.bundle.json`. Published as `dev.fediim:anysdui-processor`.
*   [`/anysdui-transport-ktor`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-transport-ktor): Ktor WebSocket transport (`WebSocketTransport`), frame limits, and circuit-breaker backoff. Published as `dev.fediim:anysdui-transport-ktor`.
*   [`/anysdui-a2a`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-a2a): A2A v0.3 / v1.0 JSON-RPC + SSE client transport and models. Published as `dev.fediim:anysdui-a2a`.
*   [`/anysdui-agent`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-agent): Kotlin Agent SDK ([RFC-0008](../rfc/0008-kotlin-agent-sdk.md)) for catalog negotiation, prompts, streaming Direct JSON parsing, and validation. Published as `dev.fediim:anysdui-agent`.
*   [`/anysdui-compose-testing`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-compose-testing): Headless Compose UI test harness (`SduiTestController`, `SduiTestSurface`). Published as `dev.fediim:anysdui-compose-testing`.
*   [`/anysdui-bom`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-bom): POM bill of materials aligning versions across all 20 published library modules. Published as `dev.fediim:anysdui-bom`.

### Official Compose Catalogs & Renderers

*   [`/anysdui-compose-foundation`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-compose-foundation): Core Foundation layouts, typography, shapes, and modifiers (`dev.fediim:anysdui-compose-foundation`).
*   [`/anysdui-compose-material`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-compose-material): Material 2 catalog (`dev.fediim:anysdui-compose-material`).
*   [`/anysdui-compose-material3`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-compose-material3): Material 3 Expressive catalog (`dev.fediim:anysdui-compose-material3`).
*   [`/anysdui-compose-basic`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-compose-basic): Upstream A2UI v1.0 basic catalog (`dev.fediim:anysdui-compose-basic`).
*   [`/anysdui-compose-charts`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-compose-charts): Data visualization charts catalog (`dev.fediim:anysdui-compose-charts`).
*   [`/anysdui-compose-cupertino`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-compose-cupertino): iOS-styled Cupertino catalog (`dev.fediim:anysdui-compose-cupertino`).
*   [`/anysdui-compose-markdown`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-compose-markdown): GFM Markdown & code highlighting catalog (`dev.fediim:anysdui-compose-markdown`).
*   [`/anysdui-compose-mcp`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-compose-mcp): A2UI v1.0 MCP UI widget catalog & data functions (`dev.fediim:anysdui-compose-mcp`).
*   [`/anysdui-compose-media`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-compose-media): Native Media3 audio/video extensions (`dev.fediim:anysdui-compose-media`).
*   [`/anysdui-compose-3d`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-compose-3d): Interactive glTF/GLB 3D viewer catalog (`dev.fediim:anysdui-compose-3d`).
*   [`/anysdui-compose-xr`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-compose-xr): Android XR spatial panel & orbiter catalog (`dev.fediim:anysdui-compose-xr`).

### Companion Source Modules (Unpublished)

*   [`/anysdui-theme-import`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-theme-import): CLI & library converting W3C DTCG and AGenUI design tokens into `ThemeSpec`.
*   [`/anysdui-agent-a2a`](https://github.com/fediim-dev/anysdui-kmp/tree/main/anysdui-agent-a2a): A2A capability & response-part adapter bridging `anysdui-agent` and `anysdui-a2a`.
*   [`/sample-designsystem`](https://github.com/fediim-dev/anysdui-kmp/tree/main/sample-designsystem): Reference annotated KMP design-system showcase catalog.
*   [`/dokka-ai-doc-markers`](https://github.com/fediim-dev/anysdui-kmp/tree/main/dokka-ai-doc-markers): Build-only Dokka plugin that hides the ai-doc tag markers in the API reference.

### Contracts & Samples

*   [`/samples/brand-chatbot`](https://github.com/fediim-dev/anysdui-kmp/tree/main/samples/brand-chatbot): End-to-end sample wrapping a binary design system, hosting an `anysdui-agent` server, and rendering A2UI surfaces in Compose.
*   [`/samples/adk-a2ui-agent`](https://github.com/fediim-dev/anysdui-kmp/tree/main/samples/adk-a2ui-agent): Scripted Google ADK agent serving A2UI v1.0 parts over A2A 0.3 (`a2ui-agent-sdk` 0.10.0).
*   [`/contract`](https://github.com/fediim-dev/anysdui-kmp/tree/main/contract): Upstream A2UI specs (`contract/a2ui/`), generated catalog JSONs (`contract/catalogs/`), agent skills (`contract/skills/`), A2A fixtures (`contract/fixtures/a2a/`), and smoke builds (`contract/publishing-smoke/`, `contract/android-smoke/`).

> **AnySDUI Studio & Companion Apps:** The visual Studio editor, collaborative room backend (`anysdui-server`), client apps, and Figma plugin live in the commercial Studio distribution rather than the public open-source SDK repository. Try the **Live Hosted BYOK Studio Demo** at **[studio.anysdui.dev](https://studio.anysdui.dev)** or see [Self-Hosted Studio Pro](https://anysdui.dev/pricing.html).

---

## Testing & Verification Architecture

| Command | Scope | Speed |
| :--- | :--- | :--- |
| `make test-ci` | Core library unit tests, KSP processor tests, protocol/validation suites, and catalog checks (no emulator required) | ~2-4 min |
| `make docs-check` | `mkdocs build --strict`, Mermaid diagram syntax validation and absolute repo link resolution | ~10 sec |
| `make verify` | Full SDK verification (`test-ci`, code formatting, docs check, contract verification) | ~5 min |
| `./gradlew -p samples/brand-chatbot :chat-agent:test` | Chatbot sample agent, catalog parity, Compose render, and tutorial snippet tests | ~30 sec |

---

## Coding Standards & Governance

All contributions must conform to the architectural rules documented in [`CONSTRAINTS.md`](https://github.com/fediim-dev/anysdui-kmp/blob/main/CONSTRAINTS.md):

1.  **Zero Reflection (C5)**: Schema emission and runtime rendering operate purely through compile-time KSP generation (`CodeFirstCatalog` only for matching upstream Material 3/basic schemas).
2.  **Unidirectional Reactive Data Model (C4)**: State mutates through canonical RFC 6901 JSON Pointer patches and derives recomposition safely.
3.  **STRICT Untrusted Ingress (C6)**: Incoming UI trees, bindings, and actions are validated against active catalogs in `ValidationMode.STRICT`.
4.  **Strict Packaging & `api` Scope Discipline (C7)**: Publicly exposed module types must come from `api` dependencies; sample modules and unpublished companions never declare publication tasks.

Formatting and ABI compatibility:
*   Run `ktfmt --kotlinlang-style` before pushing `.kt` or `.kts` changes.
*   Keep API changes checked against `.api` binary compatibility baselines across all 20 published code modules (`make abi-check` / `updateKotlinAbi`).

---

## Continuous Integration & Governance Gates

GitHub Actions builds, tests and publishes this repository with the workflows below.

*   **Build & Tests (`build.yml`)**: Runs on pushes to `main`, pull requests to `main` and manual dispatch, as two jobs. In job `Build & Conformance Tests` (JDK 21) it checks workflow hardening (`make workflow-check`), guards against publication tasks, checks that the committed agent skills match the catalogs (`make catalog-skills-check`), checks the generation-profile prompt sizes (`make prompt-size-check`), builds the MkDocs site in strict mode and parses every Mermaid diagram (`make docs-check`), runs the JVM unit tests and the basic and MCP catalogs' JS and Wasm browser suites, compiles the Android target of every published module, verifies ABI dump coverage (`tools/verify-publication.sh --check-abi-dumps`) and binary compatibility (`make abi-check`), runs the A2UI and upstream v1.0 conformance suites, and compiles the JS and Wasm targets. In job `iOS Compile` (macOS) it compiles the iosArm64 and iosSimulatorArm64 targets of every published module.
*   **A2UI Upstream Drift (`a2ui-drift.yml`)**: Weekly, compares the pinned A2UI v1.0 with upstream `main` and opens or updates an `A2UI upstream drift` issue when watched paths change.
*   **Docs Pages (`docs-pages.yml`)**: Publishes the MkDocs site to GitHub Pages from `main`, with the Dokka API reference added under `/api/`.
*   **Release Publishing (`publish-release.yml`)**: Validates strict macOS ABI dump coverage and `checkKotlinAbi -PabiValidationKeepUnsupportedTargets=false` and publishes a release tag (`v*`) across supported platforms to Maven Central (`mavenCentral()`). It runs only when dispatched on the tag (`gh workflow run publish-release.yml --ref v<VERSION_NAME>`); pushing the tag alone does not publish.

## Documentation Site (MkDocs)

AnySDUI includes a rich, multi-page documentation site built using **MkDocs** and the **Material** theme.

*   **[Feature Guides](../guides/index.md)**: Numbered install, use, and test steps for each feature, from consuming the libraries to the conformance suites.
*   **[Roadmap](../roadmap.md)**: Architecture pillars, shipped milestones, and upcoming open-source & Studio tracks.
*   **[Contributing to the docs](contributing-docs.md)**: Writing guides, verifying strict MkDocs builds, and running Mermaid checks.

### Running the Doc Site Locally
1.  Ensure you have Python 3 installed.
2.  Install MkDocs and the Material design theme:
    ```bash
    make docs-install
    # or: pip install --require-hashes --only-binary :all: -r tools/docs-check/requirements.txt
    ```
3.  Launch the local documentation server:
    ```bash
    make docs-serve
    # or: mkdocs serve
    ```
4.  Open [http://localhost:8000](http://localhost:8000) in your browser.

To generate a static build of the website, run `make docs-build` (or `mkdocs build`). The outputs will reside in `/site`. The Kotlin API reference is generated separately with `./gradlew :dokkaGenerate`, which writes it to `build/dokka/html`.

To check the docs the way CI does, install the locked Node tooling and Playwright's Chromium once with `make docs-tooling-install`, then run `make docs-check`. It builds the site with `mkdocs build --strict`, which fails on a broken link or anchor and on a page missing from the nav, and parses every Mermaid diagram under `docs/` with Mermaid's own parser (`tools/check-mermaid.mjs`, whose dependencies are locked in `tools/docs-check/`).
