package dev.fediim.anysdui.agent.composite

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.validation.MAX_JSON_DEPTH
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Property kinds declared by a composite definition: RFC-0012 (`TEXT`, `BOOLEAN`, `VARIANT`,
 * `INSTANCE_SWAP`, `SLOT`) and additive agent extensions (`NUMBER`, `ACTION`, `DATA_PATH`).
 */
enum class CompositePropertyType {
    TEXT,
    BOOLEAN,
    VARIANT,
    INSTANCE_SWAP,
    SLOT,
    NUMBER,
    ACTION,
    DATA_PATH;

    /** True when the property carries a scalar or object value substituted via `$prop`. */
    val isValueType: Boolean
        get() = this != INSTANCE_SWAP && this != SLOT

    /** True when the property names child component ids spliced via `$slot`. */
    val isSlotType: Boolean
        get() = this == INSTANCE_SWAP || this == SLOT

    companion object {
        /** The five property types permitted by strict RFC-0012 playground pushes. */
        val RFC_0012: Set<CompositePropertyType> =
            setOf(TEXT, BOOLEAN, VARIANT, INSTANCE_SWAP, SLOT)
    }
}

/** Hard resource limits enforced during composite validation and expansion. */
enum class CompositeLimitKind {
    MAX_COMPOSITES,
    MAX_COMPOSITE_BYTES,
    MAX_COMPOSITE_DEPTH,
    MAX_COMPONENTS,
    MAX_PAYLOAD_BYTES,
}

/**
 * Bounds applied to composite definition parsing, graph validation, and iterative expansion.
 *
 * [Invariant] Every field is positive and [maxJsonDepth] is at most [MAX_JSON_DEPTH].
 *
 * @throws IllegalArgumentException naming the field when a bound is non-positive or [maxJsonDepth]
 *   exceeds [MAX_JSON_DEPTH].
 */
data class CompositeLimits(
    val maxCompositeDepth: Int = 4,
    val maxComposites: Int = 100,
    val maxCompositeBytes: Int = 65_536,
    val maxComponents: Int = 200,
    val maxPayloadBytes: Int = 262_144,
    val maxIdChars: Int = 128,
    val maxEchoedChars: Int = 128,
    val maxJsonDepth: Int = MAX_JSON_DEPTH,
) {
    init {
        val fields =
            listOf(
                "maxCompositeDepth" to maxCompositeDepth,
                "maxComposites" to maxComposites,
                "maxCompositeBytes" to maxCompositeBytes,
                "maxComponents" to maxComponents,
                "maxPayloadBytes" to maxPayloadBytes,
                "maxIdChars" to maxIdChars,
                "maxEchoedChars" to maxEchoedChars,
                "maxJsonDepth" to maxJsonDepth,
            )
        for ((name, value) in fields) {
            require(value > 0) { "$name must be positive, got $value" }
        }
        require(maxJsonDepth <= MAX_JSON_DEPTH) {
            "maxJsonDepth must be at most $MAX_JSON_DEPTH, got $maxJsonDepth"
        }
    }

    companion object {
        /** Derives composite bounds from an [AgentLimits] instance. */
        fun fromAgentLimits(
            limits: AgentLimits = AgentLimits(),
            maxCompositeDepth: Int = 4,
            maxComposites: Int = 100,
            maxCompositeBytes: Int = 65_536,
            maxIdChars: Int = 128,
        ): CompositeLimits =
            CompositeLimits(
                maxCompositeDepth = maxCompositeDepth,
                maxComposites = maxComposites,
                maxCompositeBytes = maxCompositeBytes,
                maxComponents = limits.maxComponentsPerSurface,
                maxPayloadBytes = limits.maxBlockChars,
                maxIdChars = maxIdChars,
                maxEchoedChars = limits.maxEchoedValueChars,
                maxJsonDepth = limits.maxJsonDepth,
            )
    }
}

/** Optional semantic metadata describing a composite's role and behavioural traits. */
data class CompositeOntology(
    val role: String? = null,
    val traits: List<String> = emptyList(),
)

/** Declared input property or child slot of a [CompositeDefinition]. */
data class CompositeProperty(
    val name: String,
    val type: CompositePropertyType,
    val default: JsonElement? = null,
    val variantOptions: List<String>? = null,
    val description: String? = null,
)

/**
 * Validated composite definition with normalized flat [body] nodes and resolved [rootId].
 *
 * [Invariant] Either parsed from an RFC-0012 `body` array or normalized from a nested Structure IR
 * `root` tree; [body] is non-empty and its root node id equals [rootId].
 */
data class CompositeDefinition(
    val name: String,
    val properties: Map<String, CompositeProperty>,
    val body: List<JsonObject>,
    val rootId: String,
    val description: String? = null,
    val ontology: CompositeOntology? = null,
)

/** Structured refusal produced when composite validation or expansion fails. */
data class CompositeError(
    val message: String,
    val limit: CompositeLimitKind? = null,
    val compositeName: String? = null,
    val instanceId: String? = null,
)

/** Raised when static composite JSON or directory loading fails validation or bounds checks. */
class CompositeLoadException(message: String) : IllegalArgumentException(message)

internal const val PROP_MARKER = "\$prop"
internal const val SLOT_MARKER = "\$slot"
internal const val COMPOSITE_KEY = "composite"
internal const val DOLLAR_COMPOSITE_KEY = "\$composite"

private val EVENT_KEYS = setOf("name", "userMessage", "context")
private val FUNCTION_CALL_KEYS = setOf("@call", "args", "catalogId")

internal fun stringOrNull(e: JsonElement?): String? =
    (e as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun bytesOf(e: JsonElement): Int = e.toString().encodeToByteArray().size

internal fun echo(text: String, maxChars: Int): String = sanitizeEchoed(text, maxChars)

internal fun markerOf(o: JsonObject): Pair<String, String?>? {
    val key = o.keys.firstOrNull { it == PROP_MARKER || it == SLOT_MARKER } ?: return null
    return if (o.size == 1) key to stringOrNull(o[key]) else key to null
}

/** Iterative JSON nesting guard matching [dev.fediim.anysdui.validation.exceedsJsonDepth]. */
internal fun nestedDeeperThan(root: JsonElement, maxDepth: Int): Boolean {
    if (root is JsonPrimitive) return false
    val stack = ArrayDeque<Pair<JsonElement, Int>>()
    stack.addLast(root to 1)
    while (stack.isNotEmpty()) {
        val (element, level) = stack.removeLast()
        if (level > maxDepth) return true
        when (element) {
            is JsonObject ->
                element.values.forEach { if (it !is JsonPrimitive) stack.addLast(it to level + 1) }
            is JsonArray ->
                element.forEach { if (it !is JsonPrimitive) stack.addLast(it to level + 1) }
            else -> Unit
        }
    }
    return false
}

internal fun isValidPropertyValue(
    type: CompositePropertyType,
    value: JsonElement,
    variantOptions: List<String>?,
): Boolean =
    when (type) {
        CompositePropertyType.TEXT -> value is JsonPrimitive && value.isString
        CompositePropertyType.BOOLEAN ->
            value is JsonPrimitive && !value.isString && value.content in setOf("true", "false")
        CompositePropertyType.VARIANT -> stringOrNull(value) in variantOptions.orEmpty()
        CompositePropertyType.NUMBER ->
            value is JsonPrimitive &&
                !value.isString &&
                value.content.toDoubleOrNull()?.isFinite() == true
        CompositePropertyType.DATA_PATH -> stringOrNull(value)?.let(::isValidDataPath) == true
        CompositePropertyType.ACTION -> isValidAction(value)
        CompositePropertyType.INSTANCE_SWAP,
        CompositePropertyType.SLOT -> false
    }

private fun isValidDataPath(path: String): Boolean {
    if (!path.startsWith('/')) return false
    return path.indices.none {
        path[it] == '~' && path.getOrNull(it + 1).let { n -> n != '0' && n != '1' }
    }
}

private fun isValidAction(value: JsonElement): Boolean {
    if (value is JsonPrimitive) return value.isString && value.content.isNotBlank()
    if (value !is JsonObject || value.size != 1) return false
    return when {
        "event" in value -> isValidEventObject(value.getValue("event"))
        "functionCall" in value -> isValidFunctionCall(value.getValue("functionCall"))
        else -> false
    }
}

private fun isValidEventObject(element: JsonElement): Boolean {
    if (element !is JsonObject || !EVENT_KEYS.containsAll(element.keys)) return false
    if (stringOrNull(element["name"])?.isNotBlank() != true) return false
    if ("context" in element && element["context"] !is JsonObject) return false
    val msg = element["userMessage"]
    return msg == null || isValidDynamicString(msg)
}

private fun isValidDynamicString(element: JsonElement): Boolean =
    when (element) {
        is JsonPrimitive -> element.isString
        is JsonObject ->
            (element.size == 1 && stringOrNull(element["@path"]) != null) ||
                isValidFunctionCall(element)
        else -> false
    }

private fun isValidFunctionCall(element: JsonElement): Boolean {
    if (element !is JsonObject || !FUNCTION_CALL_KEYS.containsAll(element.keys)) return false
    if (stringOrNull(element["@call"])?.isNotBlank() != true) return false
    if ("args" in element && element["args"] !is JsonObject) return false
    return "catalogId" !in element || stringOrNull(element["catalogId"])?.isNotBlank() == true
}
