# AnySDUI Documentation

**Server-Driven UI (SDUI) for Kotlin Multiplatform & Agentic Workflows.**

AnySDUI bridges native Compose Multiplatform design systems and dynamic, server- or agent-controlled layouts across **6 targets** (`Android`, `JVM`, `iosArm64`, `iosSimulatorArm64`, `JS`, `WasmJs`). By leveraging compile-time Kotlin Symbol Processing (KSP), AnySDUI scans your `@Composable` components, emits a versioned **A2UI v1.0** catalog schema, and generates a type-safe runtime renderer.

Published artifacts (`1.0.0-alpha04`) resolve directly from **Maven Central** under `Apache-2.0` — zero GitHub PATs required.

<div class="grid cards" markdown>

-   :material-rocket-launch:{ .lg .middle } **Getting Started**

    ---

    Add `dev.fediim:anysdui-bom:1.0.0-alpha04` from `mavenCentral()`, annotate a composable, and run the standalone samples.

    [:octicons-arrow-right-24: Get Started](get-started/index.md)

-   :material-chat-processing:{ .lg .middle } **Design-System Chatbot Tutorial**

    ---

    Wrap an existing design system, serve an `anysdui-agent` server, and render dynamic UI in Compose.

    [:octicons-arrow-right-24: Design-System Chatbot](tutorials/design-system-chatbot.md)

-   :material-book-open-variant:{ .lg .middle } **Developer Guides**

    ---

    Build catalogs, migrate tokens with `anysdui-theme-import`, integrate custom catalogs, and write Compose UI tests.

    [:octicons-arrow-right-24: Browse Guides](guides/index.md)

-   :material-robot:{ .lg .middle } **Kotlin Agent SDK**

    ---

    Prompt, stream, parse, and validate A2UI v1.0 payloads in your own agent or A2A server with `anysdui-agent`.

    [:octicons-arrow-right-24: Agent SDK](agent-sdk/index.md) · [Integrating Agents](agent-sdk/integration.md)

-   :material-creation:{ .lg .middle } **Hosted BYOK Studio Demo**

    ---

    Design screens visually with AI (bring your own API key), test catalogs, and preview surfaces in the browser — or deploy **Self-Hosted Studio Pro** in your VPC.

    [:octicons-arrow-right-24: Launch Studio Demo](https://studio.anysdui.dev) · [Pricing & Pro](https://anysdui.dev/pricing.html)

-   :material-code-json:{ .lg .middle } **Protocol & Conformance**

    ---

    Wire format, A2UI v1.0 conformance coverage, catalog validation (`STRICT` mode), and transport limits.

    [:octicons-arrow-right-24: Protocol Reference](reference/protocol/index.md)

</div>

## Key Features

-   **Type-Safe KSP Generation**: Eliminates manual string-to-widget maps and runtime reflection (`CatalogRenderer`, `catalog.json`, `catalog.bundle.json`).
-   **11 Official Compose Catalogs**: Foundation, Material, Material 3, Basic, Charts, Cupertino, Markdown, MCP (`anysdui-compose-mcp`), Media (Media3), 3D, and XR.
-   **Reactive Data Binding**: Implements RFC 6901 JSON Pointer (`DataModel`) bindings with fine-grained recomposition.
-   **`STRICT` Untrusted Ingress Validation**: Validates every tree, action, and binding before broadcast or rendering (`anysdui-validation`).
-   **Agent & A2A Native**: First-class Kotlin Agent SDK (`anysdui-agent`), A2A v0.3 / v1.0 client (`anysdui-a2a`), and companion adapter (`anysdui-agent-a2a`).

## Architecture Overview

AnySDUI separates compile-time catalog generation, protocol validation, Compose runtime rendering, and agent orchestration cleanly across 25 open-source modules. See [How It Works](get-started/how-it-works.md) for the full module diagram.

## Commercial Studio & Enterprise Offerings

While the 25-module AnySDUI SDK is open source under Apache 2.0, teams looking for hosted visual editing, team room collaboration, enterprise SSO/VPC deployment, or hands-on integration delivery can use:

- **[Live Hosted BYOK Studio Demo](https://studio.anysdui.dev)** — instant browser workspace using your own model key.
- **[Studio Cloud & Self-Hosted Studio Pro](https://anysdui.dev/pricing.html)** — Docker distribution (`anysdui-server`, `anysdui-web`, Figma plugin) and *Design-System-to-AI-Catalog* / *Agent-to-Mobile* integration sprints.
