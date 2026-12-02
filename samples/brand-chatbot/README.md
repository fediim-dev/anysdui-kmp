# Brand Design-System Chatbot Sample

A complete, standalone sample demonstrating how to integrate AnySDUI (`1.0.0-alpha04`) with an existing design system, host an AI agent with `anysdui-agent`, and render dynamic A2UI v1.0 screens in a Jetpack Compose chat application.

Read the full walkthrough in [Design-System Chatbot Tutorial](../../docs/tutorials/design-system-chatbot.md).

## Modules

| Module | Role |
|---|---|
| [`acme-designsystem`](./acme-designsystem) | Simulated third-party/binary Android design system with zero AnySDUI annotations. |
| [`acme-sdui-android`](./acme-sdui-android) | Android wrapper catalog exposing `acme-designsystem` components to KSP (`urn:acme:brand:1.0.0`). |
| [`acme-sdui-kmp`](./acme-sdui-kmp) | Equivalent Kotlin Multiplatform design system annotated directly for JVM/desktop rendering and UI tests. |
| [`chat-wire`](./chat-wire) | Minimal JSON chat envelope shared between agent and app. |
| [`chat-agent`](./chat-agent) | Standalone Ktor WebSocket server powered by `anysdui-agent`, serving `/chat` (scripted offline model by default; optional Claude via `ANTHROPIC_API_KEY`). |
| [`chat-app`](./chat-app) | Jetpack Compose Android chat client rendering `SduiSurface` bubbles inside `AcmeTheme`. |

## Dependency Resolution Modes

- **Repository composite build (default):** Resolves AnySDUI modules from the local checkout via `includeBuild("../..")`.
- **Published Maven artifacts (`-PanysduiUseMaven=true`):** Skips `includeBuild("../..")` and resolves `dev.fediim:anysdui-*:1.0.0-alpha04` from `mavenCentral()` (with `mavenLocal()` enabled for locally staged `dev.fediim` artifacts). Zero GitHub PATs required.

## Running & Verifying

Export `ANDROID_HOME` (or set `sdk.dir` in `samples/brand-chatbot/local.properties`), then run from the repository root (`-p samples/brand-chatbot`) or inside `samples/brand-chatbot`:

```bash
# 1. Validate Gradle configuration (Maven Central mode)
./gradlew -p samples/brand-chatbot help -PanysduiUseMaven=true --no-daemon

# 2. Run agent conversation, catalog parity, render, and tutorial snippet tests
./gradlew -p samples/brand-chatbot :chat-agent:test

# 3. Start the chat agent server on ws://localhost:8090/chat (runs in scripted mode unless ANTHROPIC_API_KEY is exported)
./gradlew -p samples/brand-chatbot :chat-agent:run

# 4. Build or install the Android chat app (default variant: android; pass -Pacme.variant=kmp for the KMP catalog)
./gradlew -p samples/brand-chatbot :chat-app:assembleDebug
./gradlew -p samples/brand-chatbot :chat-app:assembleDebug -Pacme.variant=kmp
```

Add `-PanysduiUseMaven=true` to any command above to test against published `1.0.0-alpha04` Maven artifacts instead of the repository composite build.
