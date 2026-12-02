package dev.fediim.anysdui.agent.a2a

import dev.fediim.anysdui.a2a.model.A2UI_RENDERER_CAPABILITIES_KEY
import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.processor.A2uiRendererCapabilities
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Reads the renderer's A2UI capabilities out of an A2A message's `metadata`
 * (`a2uiRendererCapabilities`), for `A2uiGenerator.createProcessor`.
 *
 * [Invariant] The metadata is untrusted. The capabilities object is bounded in depth
 * (`maxJsonDepth`) and size (`maxCapabilitiesChars`) by a walk that does not recurse, before it is
 * ever turned into text. [Anti-Pattern] Do not answer a refusal by calling `resolveCatalogs` with
 * null capabilities: that returns every registered catalog, for a client that announced none. A
 * message without capabilities did not ask for A2UI; answer it in text.
 *
 * @throws A2uiCatalogException when [metadata] is null or carries no capabilities object, when the
 *   object is nested too deep or too large, and under the conditions of
 *   [A2uiRendererCapabilities.fromJson].
 */
fun rendererCapabilitiesFromA2aMetadata(
    metadata: JsonObject?,
    limits: AgentLimits = AgentLimits(),
): A2uiRendererCapabilities {
    val capabilities =
        metadata?.get(A2UI_RENDERER_CAPABILITIES_KEY) as? JsonObject
            ?: throw A2uiCatalogException(
                "The request carries no A2UI renderer capabilities in its metadata"
            )
    requireBounded(capabilities, limits)
    return A2uiRendererCapabilities.fromJson(capabilities.toString(), limits)
}

/**
 * The first thing done with the object: `toString` of a JSON tree recurses once per level and
 * builds the whole text. Counts one per node plus the lengths of keys and primitive values, which
 * is never more than the text, so `fromJson` remains the authority on length. The text can be up to
 * six times the count (a string of control characters, each written as a six-character escape),
 * which bounds what is built before `fromJson` refuses it.
 */
private fun requireBounded(capabilities: JsonObject, limits: AgentLimits) {
    var size = 0L
    val pending = ArrayDeque<Pair<JsonElement, Int>>()
    pending.addLast(capabilities to 1)
    while (pending.isNotEmpty()) {
        val (element, depth) = pending.removeLast()
        // Containers only, as exceedsJsonDepth counts the same document as text.
        if (element !is JsonPrimitive && depth > limits.maxJsonDepth) {
            throw A2uiCatalogException(
                "Renderer capabilities in the metadata are nested deeper than ${limits.maxJsonDepth} levels"
            )
        }
        size += 1
        // Each child will count at least one, so a wide container is refused here, before its
        // children are queued.
        val children =
            when (element) {
                is JsonObject -> element.size
                is JsonArray -> element.size
                is JsonPrimitive -> 0
            }
        if (element is JsonPrimitive) size += element.content.length
        if (size + children > limits.maxCapabilitiesChars) {
            throw A2uiCatalogException(
                "Renderer capabilities in the metadata are larger than ${limits.maxCapabilitiesChars} characters"
            )
        }
        when (element) {
            is JsonObject ->
                for ((key, value) in element) {
                    size += key.length
                    pending.addLast(value to depth + 1)
                }
            is JsonArray -> for (value in element) pending.addLast(value to depth + 1)
            is JsonPrimitive -> Unit
        }
    }
}
