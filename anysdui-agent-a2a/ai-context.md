# Module Context: anysdui-agent-a2a
A2A packaging for the agent SDK.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
fun dev.fediim.anysdui.agent.a2a.rendererCapabilitiesFromA2aMetadata — Reads the renderer's A2UI capabilities out of an A2A message's `metadata` (`a2uiRendererCapabilities`), for `A2uiGenerator.createProcessor`. (anysdui-agent-a2a/src/commonMain/kotlin/dev/fediim/anysdui/agent/a2a/A2aCapabilities.kt:26-37)
fun dev.fediim.anysdui.agent.a2a.toA2aPartsV03 — As [toA2aPartsV10] for A2A 0.3, where a data part holds one object: an A2UI block becomes one data part per message. (anysdui-agent-a2a/src/commonMain/kotlin/dev/fediim/anysdui/agent/a2a/A2aParts.kt:40-46)
fun dev.fediim.anysdui.agent.a2a.toA2aPartsV10 — The parts of an A2A 1.0 message for what `A2uiRequestProcessor.parseResponse` or one `A2uiResponseStream` call returned, in order: text as a text part, each A2UI block as one data part holding its messages. (anysdui-agent-a2a/src/commonMain/kotlin/dev/fediim/anysdui/agent/a2a/A2aParts.kt:24-30)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.agent.a2a

import dev.fediim.anysdui.a2a.model.PartV03
import dev.fediim.anysdui.a2a.model.PartV10
import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.processor.A2uiRendererCapabilities
import kotlinx.serialization.json.JsonObject

/**
 * (`maxJsonDepth`) and size (`maxCapabilitiesChars`) by a walk that does not recurse, before it is
 *  ever turned into text. [Anti-Pattern] Do not answer a refusal by calling `resolveCatalogs` with
 *  null capabilities: that returns every registered catalog, for a client that announced none. A
 *  message without capabilities did not ask for A2UI; answer it in text.
 * 
 *  @throws A2uiCatalogException when [metadata] is null or carries no capabilities object, when the
 *    object is nested too deep or too large, and under the conditions of
 *    [A2uiRendererCapabilities.fromJson].
 */
// [Invariant] The metadata is untrusted. The capabilities object is bounded in depth
fun rendererCapabilitiesFromA2aMetadata(metadata: JsonObject?, limits: AgentLimits): A2uiRendererCapabilities

/**
 * Text is the model's, unescaped; pass parts from the processor or its stream only.
 * 
 *  @throws IllegalArgumentException for an A2UI part with `isFinal = false`; nothing is converted
 *    then.
 */
fun List<ResponsePart>.toA2aPartsV03(): List<PartV03>

/**
 * An A2UI part with no message (an empty block) is left out. Text is the model's, unescaped.
 *  unvalidated. For a stream, send what each `accept` call returned even when a later call throws,
 *  or drop the processor: the surfaces of the parts already returned are remembered.
 * 
 *  @throws IllegalArgumentException for an A2UI part with `isFinal = false`, which only a raw
 *    `Parser` returns; nothing is converted then.
 */
fun List<ResponsePart>.toA2aPartsV10(): List<PartV10>

```

## L3 — Guardrails
- [Anti-Pattern]: Pass parts from the processor or its stream only: a raw `Parser`'s parts are
unvalidated. For a stream, send what each `accept` call returned even when a later call throws,
or drop the processor: the surfaces of the parts already returned are remembered.

## L3 — Design Tokens
None.

## L3 — Recipes
None.
