---
description: Choose how an agent drives AnySDUI surfaces in your stack, install the modules it needs and run it safely.
---

# Integrating agents with your infrastructure

An agent is the program that decides what UI to show: it calls a model, gets A2UI v1.0 messages back, and sends them to a renderer (an app with a `SurfaceHost`). AnySDUI gives you the renderer side, a Kotlin SDK for the agent side, and the catalogs that both sides share. This page says which pieces fit the infrastructure you already have. The code for each piece is in the guides it links to.

## How the pieces fit

```mermaid
sequenceDiagram
    participant R as Renderer (SurfaceHost)
    participant A as Your agent (anysdui-agent)
    participant M as Model
    R->>A: capabilities: the catalog ids it can draw
    A->>A: createProcessor (one session per renderer)
    A->>M: system prompt + promptSnippet, user turn
    M-->>A: text with <a2ui-json> blocks
    A->>A: parseResponse: parse and validate
    A-->>R: text parts and checked A2UI messages
    R->>R: validate again (STRICT) and draw
    R->>A: action (a tap, a form submit)
    A->>M: the action as the next user turn
```

1. **One catalog, both sides.** The renderer is built with a catalog (`catalog.json`, generated from your annotated components or shipped in `contract/catalogs/`). The agent registers the same document. Use the `catalog.bundle.json` when the catalog has its own `@SduiTheme` tokens.
2. **Capabilities.** When a renderer connects it says which catalog ids it supports. The agent creates one `A2uiRequestProcessor` per renderer session from that list.
3. **Prompt.** The processor's `promptSnippet` tells the model how to write UI for exactly those catalogs. It goes into your system prompt.
4. **Response.** The processor parses the model's reply and checks each A2UI message with the renderer's own validators. A refused reply throws, with a repair text you can send back to the model.
5. **Delivery.** The agent sends the checked messages to the renderer over a transport: AnySDUI's WebSocket binding, A2A, or your own envelope.
6. **Events.** A user's tap comes back as an A2UI `action`; the agent turns it into the next user turn.

The SDK owns steps 2 to 4. It calls no model and opens no connection, so it fits next to whatever model client and server you already run.

## Pick your path

| What you have | What to use | Guide |
|---|---|---|
| A Kotlin or JVM backend (Ktor, Spring Boot, Micronaut, Vert.x) that calls a model | `anysdui-agent` in your service, your model client, your transport | [Kotlin Agent SDK](index.md) |
| Compose apps on `SurfaceHost` with `WebSocketTransport`, and you want a model to drive them | `anysdui-agent` behind AnySDUI's WebSocket binding | [Behind AnySDUI's WebSocket binding](index.md#behind-anysduis-websocket-binding) |
| A chat product with its own wire format | `anysdui-agent`; the capabilities and the A2UI messages ride your envelope | [Design-system chatbot tutorial](../tutorials/design-system-chatbot.md) |
| A Kotlin agent that must speak A2A | `anysdui-agent` + `anysdui-agent-a2a`, under your A2A server | [Over A2A](index.md#over-a2a) |
| An A2A agent in another language (Python ADK, TypeScript, Go) | Render it with `anysdui-a2a`'s client; the agent writes A2UI v1.0 for the AnySDUI catalogs | [Render an agent](../get-started/how-it-works.md#3a-anysdui-a2a), [ADK sample](https://github.com/fediim-dev/anysdui-kmp/tree/main/samples/adk-a2ui-agent) |
| An agent framework that loads skills (ADK, Gemini CLI, Claude Code) | The generated `SKILL.md` files of `contract/skills/` | Agent skills |
| No agent yet: you want a ready Studio/demo server to try against | The **[Live Hosted BYOK Studio Demo](https://studio.anysdui.dev)** or **Self-Hosted Studio Pro** (`anysdui-server`) | Server scenarios, AI helper, Serving A2A 1.0 |
| A coding agent that should add AnySDUI to another project | The hand-written `integrating-anysdui` skill | Integration skill |

When the agent is not written in Kotlin, the renderer is still the line of defence: run its `SurfaceHost` with `ValidationMode.STRICT`, and lint sample payloads in your CI with `./gradlew :anysdui-agent:lintA2ui` ([Canonicalizing before validation](index.md#canonicalizing-before-validation)). An agent can read the catalog, its bundle, its generation profile and its skill from a **Self-Hosted Studio Pro** `/catalogs/*` endpoint (catalog endpoints), or from `contract/catalogs/` at the version the renderer was built with.

## Install

Every module below is a Kotlin Multiplatform library under the group `dev.fediim` (`1.0.0-alpha04` on Maven Central, zero GitHub PATs required).

| Module | Side | Maven Central | Brings |
|---|---|---|---|
| `anysdui-agent` | agent | yes | `anysdui-protocol`, `anysdui-validation`, kotlinx-serialization-json; no Compose, no Ktor |
| `anysdui-agent-a2a` | agent | companion (source) | `anysdui-agent`, `anysdui-a2a` (and with it the Ktor client and `anysdui-runtime`) |
| `anysdui-a2a` | renderer | yes | the A2A wire model and client, the Ktor client |
| `anysdui-transport-ktor` | renderer | yes | `WebSocketTransport` on the Ktor client |
| `anysdui-runtime` and a catalog module | renderer | yes | `SurfaceHost`, Compose |

1. **Published modules (`1.0.0-alpha04`).** Add `mavenCentral()` to your repositories, then align dependencies with the BOM (`platform("dev.fediim:anysdui-bom:1.0.0-alpha04")`) plus `implementation("dev.fediim:anysdui-agent")`. *(Optional)* Unreleased `-SNAPSHOT` CI builds are available from GitHub Packages (requires a `read:packages` token) or via `./gradlew publishToMavenLocal`; see [Publishing & Consuming the Libraries](../guides/release/publishing.md).
2. **`anysdui-agent-a2a` (companion source module).** It is open source in this repository and not published to Maven Central (RFC-0008 AD-11). Build it from source with a composite build: `includeBuild("<path to anysdui-kmp>")` in your `settings.gradle.kts`, with a `dependencySubstitution` that maps `dev.fediim:anysdui-agent-a2a` to `project(":anysdui-agent-a2a")`. The [brand-chatbot sample's settings](https://github.com/fediim-dev/anysdui-kmp/blob/main/samples/brand-chatbot/settings.gradle.kts) demonstrates composite substitution alongside published `mavenCentral()` resolution (`-PanysduiUseMaven=true`).
3. **Catalogs.** Ship the renderer's catalog document with the agent, as a resource or a file it reads at start. Update both sides together: a component the agent's copy has and the renderer's lacks is refused by the renderer.
4. **Skills.** Copy `contract/skills/a2ui-core` and the `a2ui-<slug>` folder of each catalog into the agent framework's skills directory (Loading a skill).

## Run it in production

The SDK and the samples are a first line, not a deployment. Before an agent faces real users:

- **Authenticate callers and key sessions by them.** Keep one processor per renderer session, keyed by the authenticated caller together with the session or A2A context id, and bound or expire them. A processor must never serve two sessions ([Scope and threading](index.md#scope-and-threading)).
- **Bound everything you read.** Set a frame or body size limit on your server before the first message is read, and pass one `AgentLimits` instance to every SDK entry point that reads untrusted text.
- **Validate on both sides.** Send only parts the processor returned, never a raw parser's output. Run the renderer with `ValidationMode.STRICT` (`SurfaceHost`'s default is `STRICT`).
- **Keep inline catalogs off** (`acceptsInlineCatalogs = false`, the default) unless you trust every renderer that can reach the agent: an inline catalog writes into your system prompt.
- **Treat model output as user content.** Escape `TextPart`s, and store exception messages and repair texts as user content: they quote the model, which can repeat what a user wrote.
- **Bound repairs and spend.** The SDK never retries. Allow a fixed number of repair turns, then answer in text. Rate-limit callers and cap model spend per caller and per day, as the AnySDUI server does with `AI_DAILY_BUDGET_USD`.
- **Alert on `VALIDATOR_FAULT`.** That refusal is a fault of the service, not of the model: deduplicate the alert and do not retry the same output.
- **Keep keys out of code.** Read provider keys from the environment or a secrets manager; never log them or put them in a prompt.
- **Observe each turn.** Log the session, the model, token counts, the validation result and how many repair turns ran. The AnySDUI server's AI pipeline traces turns to Arize Phoenix (AI helper) as one example.

## Test the integration

1. **Agent, offline.** Replace the model with a canned reply. Assert that `parseResponse` returns the parts you expect, and that a reply naming an unknown component throws `A2uiValidationException`. The [chatbot tutorial](../tutorials/design-system-chatbot.md#10-run-and-test) runs a whole scripted conversation this way.
2. **Payloads.** Lint stored or golden payloads against the catalog bundles with `./gradlew :anysdui-agent:lintA2ui --args="payload.json <bundle.json>..."`.
3. **Renderer.** Draw the agent's messages on a real surface with `anysdui-compose-testing` ([Testing catalog components](../guides/catalog/testing.md#testing-catalog-components)).
4. **A2A.** Point [a2a-inspector](https://github.com/a2aproject/a2a-inspector) or [a2a-tck](https://github.com/a2aproject/a2a-tck) at an A2A agent (conformance tools).
5. **This repository's own suites.** `./gradlew :anysdui-agent:jvmTest` and `./gradlew :anysdui-agent-a2a:jvmTest` compile and run every Kotlin block of the SDK guide and upstream's agent conformance cases.
