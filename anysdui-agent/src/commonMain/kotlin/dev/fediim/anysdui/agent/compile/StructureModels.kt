package dev.fediim.anysdui.agent.compile

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.ontology.OntologyReasoner
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.agent.validation.MAX_EXPECTED_CHARS
import dev.fediim.anysdui.agent.validation.ModelErrorKind
import dev.fediim.anysdui.agent.validation.ModelReadableError
import dev.fediim.anysdui.agent.validation.SLOT_TYPES
import dev.fediim.anysdui.agent.validation.STRUCTURAL_KEYS
import dev.fediim.anysdui.agent.validation.sanitisedCopies
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.agent.validation.typeOf
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.CatalogValidator
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Compilation mode for [StructureCompiler.compile].
 *
 * reversible · confirm at the tag gate
 */
enum class StructureCompileMode {
    /**
     * Compiles a full surface tree into `CreateSurface`, `UpdateComponents`, and `UpdateDataModel`.
     */
    CREATE,

    /**
     * Compiles an incremental patch (`upsert`, `deleteIds`, data updates) against `baseMessages`.
     */
    EDIT,
}

/**
 * Options controlling [StructureCompiler.compile].
 *
 * [Invariant] In [StructureCompileMode.EDIT], [baseMessages] supplies the held surface state used
 * to validate `(base - deleteIds + upsert)` and compute incremental data updates.
 *
 * reversible · confirm at the tag gate
 */
data class StructureCompileOptions(
    val mode: StructureCompileMode = StructureCompileMode.CREATE,
    val surfaceId: String? = null,
    val catalogId: String? = null,
    val preserveExplicitIds: Boolean = true,
    val baseMessages: List<A2uiMessage> = emptyList(),
)

/**
 * Canonical A2UI wire output and lowered initial/merged data model produced by [StructureCompiler].
 *
 * reversible · confirm at the tag gate
 */
data class StructureCompileResult(
    val messages: List<A2uiMessage>,
    val dataModel: JsonObject,
    val synthesizedIds: Map<String, String>,
)

/**
 * Cause-free refusal raised when Structure IR compilation or `STRICT` validation fails.
 *
 * [Invariant] [cause] is always null and every field in [errors] is sanitized against prompt
 * injection and bounded by `AgentLimits.maxEchoedValueChars`.
 *
 * reversible · confirm at the tag gate
 */
class StructureCompileException(errors: List<ModelReadableError>) :
    RuntimeException(buildCompileErrorMessage(errors)) {
    val errors: List<ModelReadableError> =
        sanitisedCopies(errors, AgentLimits().maxEchoedValueChars)

    init {
        require(this.errors.isNotEmpty()) {
            "StructureCompileException requires at least one error"
        }
    }
}

private fun buildCompileErrorMessage(errors: List<ModelReadableError>): String {
    val first = errors.firstOrNull() ?: return "Structure compilation failed"
    return sanitizeForPrompt(
        "Structure compilation failed at ${first.path}: ${first.expected}",
        MAX_EXPECTED_CHARS,
    )
}

internal fun compileError(
    path: String,
    expected: String,
    limits: AgentLimits,
    kind: ModelErrorKind = ModelErrorKind.INVALID_VALUE,
    unknownName: String? = null,
    hint: String? = null,
): Nothing {
    val error =
        ModelReadableError(
            path = path,
            kind = kind,
            expected = sanitizeForPrompt(expected, MAX_EXPECTED_CHARS),
            unknownName = unknownName?.let { sanitizeForPrompt(it, limits.maxEchoedValueChars) },
            hint = hint?.let { sanitizeForPrompt(it, MAX_EXPECTED_CHARS) },
        )
    throw StructureCompileException(sanitisedCopies(listOf(error), limits.maxEchoedValueChars))
}

internal class CatalogSchemaIndex(
    val validatorsById: Map<String, CatalogValidator>,
    val defaultCatalogId: String?,
    val reasoner: OntologyReasoner,
    private val limits: AgentLimits,
) {
    private val nestedArraySlotsCache = HashMap<Pair<String, String>, Map<String, Set<String>>>()
    private val actionPropCache = HashMap<Pair<String, String>, String>()
    private val valuePropCache = HashMap<Pair<String, String>, String>()

    fun resolveComponentCatalog(
        node: JsonObject,
        componentName: String?,
        surfaceCatalogId: String?,
    ): String? {
        val explicit = stringOf(node["@catalogId"]) ?: stringOf(node["catalogId"])
        if (explicit != null) return explicit
        val fallback = surfaceCatalogId ?: defaultCatalogId
        if (componentName == null) return fallback
        if (fallback != null && componentName in validatorsById[fallback]?.components.orEmpty()) {
            return fallback
        }
        val matches = validatorsById.values.filter { componentName in it.components }
        return if (matches.size == 1) matches.single().catalogId else fallback
    }

    fun definitionOf(
        catalogId: String?,
        componentName: String,
    ): CatalogValidator.ComponentDefinition? = catalogId?.let {
        validatorsById[it]?.components?.get(componentName)
    }

    enum class WeightTarget {
        TOP_LEVEL_PROP,
        MODIFIER_OP,
        NONE,
    }

    fun weightApplicationTarget(catalogId: String?, componentName: String): WeightTarget {
        val def = definitionOf(catalogId, componentName) ?: return WeightTarget.NONE
        val ontology = reasoner.ontologyOf(componentName, catalogId)
        if ("weight" in def.properties) {
            val reqScopes = ontology.propertyRequiredScopes["weight"]
            if (reqScopes == null || "RowScope" in reqScopes) return WeightTarget.TOP_LEVEL_PROP
        }
        if ("modifier" in def.properties) {
            val modScopes = catalogId?.let { validatorsById[it]?.modifierRequiredScopes }.orEmpty()
            val weightScopes = modScopes["weight"]
            if (weightScopes == null || "RowScope" in weightScopes) return WeightTarget.MODIFIER_OP
        }
        return WeightTarget.NONE
    }

    fun slotKindOf(catalogId: String?, componentName: String, propName: String): String? {
        if (propName in STRUCTURAL_KEYS) return null
        val ref = definitionOf(catalogId, componentName)?.properties?.get(propName)?.ref
        val kind = typeOf(ref)
        return if (kind in SLOT_TYPES) kind else null
    }

    fun nestedArraySlotKeys(
        catalogId: String?,
        componentName: String,
    ): Map<String, Set<String>> {
        if (catalogId == null) return emptyMap()
        return nestedArraySlotsCache.getOrPut(catalogId to componentName) {
            val def = definitionOf(catalogId, componentName) ?: return@getOrPut emptyMap()
            val out = LinkedHashMap<String, Set<String>>()
            for ((propName, propDef) in def.properties) {
                val items = (propDef.schema?.get("items") as? JsonObject) ?: continue
                val itemProps = (items["properties"] as? JsonObject) ?: continue
                val slotFields = LinkedHashSet<String>()
                for ((fieldName, fieldVal) in itemProps) {
                    val fieldObj = fieldVal as? JsonObject ?: continue
                    if (typeOf(stringOf(fieldObj["\$ref"])) in SLOT_TYPES) {
                        slotFields += fieldName
                    }
                }
                if (slotFields.isNotEmpty()) out[propName] = slotFields
            }
            out
        }
    }

    fun actionPropertyOf(catalogId: String?, componentName: String): String {
        if (catalogId == null) return "action"
        return actionPropCache.getOrPut(catalogId to componentName) {
            val props =
                definitionOf(catalogId, componentName)?.properties ?: return@getOrPut "action"
            props.entries.firstOrNull { (_, p) -> typeOf(p.ref) == "Action" }?.key
                ?: props.keys.firstOrNull { it in ACTION_PROP_CANDIDATES }
                ?: "action"
        }
    }

    fun valuePropertyOf(catalogId: String?, componentName: String): String {
        if (catalogId == null) return "value"
        return valuePropCache.getOrPut(catalogId to componentName) {
            val props =
                definitionOf(catalogId, componentName)?.properties ?: return@getOrPut "value"
            for (candidate in VALUE_PROP_CANDIDATES) {
                if (candidate in props) return@getOrPut candidate
            }
            "value"
        }
    }

    fun resolveRoleComponent(
        role: String,
        catalogId: String?,
        pointer: String,
        node: JsonObject,
    ): String {
        val targetCatalog = catalogId ?: defaultCatalogId
        val primary =
            if (targetCatalog != null) {
                pickCandidate(reasoner.resolveRole(role, targetCatalog), targetCatalog, node)
            } else null
        if (primary != null) return primary
        for (catId in validatorsById.keys) {
            val match = pickCandidate(reasoner.resolveRole(role, catId), catId, node)
            if (match != null) return match
        }
        val safeRole = sanitizeEchoed(role, limits.maxEchoedValueChars)
        compileError(
            pointer,
            "unknown \$role '$safeRole'",
            limits,
            ModelErrorKind.INVALID_VALUE,
            unknownName = role,
        )
    }

    private fun pickCandidate(
        candidates: List<String>,
        catalogId: String,
        node: JsonObject,
    ): String? {
        if (candidates.isEmpty()) return null
        val nodeProps =
            node.keys.filter {
                !it.startsWith('$') && !it.startsWith('@') && it != "id" && it != "catalogId"
            }
        if (nodeProps.isEmpty()) return candidates.first()
        return candidates.firstOrNull { name ->
            val props = definitionOf(catalogId, name)?.properties ?: return@firstOrNull false
            nodeProps.all { it in props }
        } ?: candidates.first()
    }

    private companion object {
        val ACTION_PROP_CANDIDATES = listOf("action", "onClick")
        val VALUE_PROP_CANDIDATES = listOf("value", "values", "checked", "selected")
    }
}

internal fun normalizeActionProp(value: JsonElement): JsonElement {
    if (value is JsonPrimitive && value.isString) {
        return JsonObject(mapOf("event" to JsonObject(mapOf("name" to value))))
    }
    if (value !is JsonObject) return value
    if ("event" in value || "functionCall" in value) return value
    val name = stringOf(value["name"]) ?: return value
    val eventOut = LinkedHashMap<String, JsonElement>()
    eventOut["name"] = JsonPrimitive(name)
    val contextObj = lowerEventContext(value)
    if (contextObj != null) eventOut["context"] = contextObj
    value["userMessage"]?.let { eventOut["userMessage"] = it }
    return JsonObject(mapOf("event" to JsonObject(eventOut)))
}

internal fun lowerEventContext(eventObj: JsonObject): JsonObject? {
    val entries = eventObj["contextEntries"] as? JsonArray
    if (entries != null) {
        val out = LinkedHashMap<String, JsonElement>(entries.size)
        for (item in entries) {
            val entry = item as? JsonObject ?: continue
            val key = stringOf(entry["key"]) ?: continue
            val v =
                stringOf(entry["path"])?.let { JsonObject(mapOf("@path" to JsonPrimitive(it))) }
                    ?: entry["stringValue"]
                    ?: entry["numberValue"]
                    ?: entry["booleanValue"]
                    ?: JsonNull
            out[key] = v
        }
        return JsonObject(out)
    }
    val rawCtx = eventObj["context"] as? JsonObject ?: return null
    val out = LinkedHashMap<String, JsonElement>(rawCtx.size)
    for ((k, v) in rawCtx) {
        out[k] =
            if (v is JsonObject && "\$bind" in v) {
                val p = stringOf(v["\$bind"])
                if (p != null) JsonObject(mapOf("@path" to JsonPrimitive(p))) else v
            } else {
                v
            }
    }
    return JsonObject(out)
}

internal fun isValidPointer(path: String): Boolean {
    if (!path.startsWith('/')) return false
    for (i in path.indices) {
        if (path[i] == '~') {
            val next = path.getOrNull(i + 1)
            if (next != '0' && next != '1') return false
        }
    }
    return true
}

internal fun unescapePointer(seg: String): String = seg.replace("~1", "/").replace("~0", "~")

internal fun escapePointer(seg: String): String = seg.replace("~", "~0").replace("/", "~1")

internal fun flattenLeafPointers(root: JsonObject): List<Pair<String, JsonElement>> {
    val out = ArrayList<Pair<String, JsonElement>>()
    val stack = ArrayDeque<Pair<String, JsonObject>>()
    stack.addLast("" to root)
    while (stack.isNotEmpty()) {
        val (prefix, obj) = stack.removeLast()
        if (obj.isEmpty() && prefix.isNotEmpty()) {
            out += prefix to obj
            continue
        }
        val entries = obj.entries.toList()
        for (i in entries.indices.reversed()) {
            val (k, v) = entries[i]
            val ptr = "$prefix/${escapePointer(k)}"
            if (v is JsonObject && v.isNotEmpty()) {
                stack.addLast(ptr to v)
            } else {
                out += ptr to v
            }
        }
    }
    return out
}

internal fun toMutableMap(obj: JsonObject): LinkedHashMap<String, Any?> {
    val root = LinkedHashMap<String, Any?>(obj.size)
    val stack = ArrayDeque<Pair<JsonObject, LinkedHashMap<String, Any?>>>()
    stack.addLast(obj to root)
    while (stack.isNotEmpty()) {
        val (src, dst) = stack.removeLast()
        for ((k, v) in src) {
            if (v is JsonObject) {
                val child = LinkedHashMap<String, Any?>(v.size)
                dst[k] = child
                stack.addLast(v to child)
            } else {
                dst[k] = v
            }
        }
    }
    return root
}

internal fun mergeObjectInto(dst: LinkedHashMap<String, Any?>, src: JsonObject) {
    val stack = ArrayDeque<Pair<JsonObject, LinkedHashMap<String, Any?>>>()
    stack.addLast(src to dst)
    while (stack.isNotEmpty()) {
        val (s, d) = stack.removeLast()
        for ((k, v) in s) {
            if (v is JsonObject) {
                val existing = d[k]
                @Suppress("UNCHECKED_CAST")
                val child =
                    if (existing is LinkedHashMap<*, *>) existing as LinkedHashMap<String, Any?>
                    else LinkedHashMap<String, Any?>(v.size).also { d[k] = it }
                stack.addLast(v to child)
            } else {
                d[k] = v
            }
        }
    }
}

internal fun freezeOrKeepMutable(value: JsonElement): Any =
    if (value is JsonObject) toMutableMap(value) else value

internal fun freezeMap(root: LinkedHashMap<String, Any?>): JsonObject {
    val frames = ArrayDeque<Pair<LinkedHashMap<String, Any?>, Boolean>>()
    val built = HashMap<LinkedHashMap<String, Any?>, JsonObject>()
    frames.addLast(root to false)
    while (frames.isNotEmpty()) {
        val (map, ready) = frames.removeLast()
        if (ready) {
            val out = LinkedHashMap<String, JsonElement>(map.size)
            for ((k, v) in map) {
                @Suppress("UNCHECKED_CAST")
                out[k] =
                    when (v) {
                        is JsonElement -> v
                        is LinkedHashMap<*, *> -> built.getValue(v as LinkedHashMap<String, Any?>)
                        else -> JsonNull
                    }
            }
            built[map] = JsonObject(out)
        } else {
            frames.addLast(map to true)
            for (v in map.values) {
                if (v is LinkedHashMap<*, *>) {
                    @Suppress("UNCHECKED_CAST")
                    frames.addLast((v as LinkedHashMap<String, Any?>) to false)
                }
            }
        }
    }
    return built.getValue(root)
}

internal fun applyDataModelMessages(
    base: JsonObject,
    updates: List<UpdateDataModel>,
    limits: AgentLimits,
): JsonObject {
    val root = toMutableMap(base)
    for (u in updates) {
        if (!isValidPointer(u.path)) continue
        if (u.path == "/") {
            if (u.value is JsonObject) {
                root.clear()
                mergeObjectInto(root, u.value as JsonObject)
            }
            continue
        }
        val segments = u.path.removePrefix("/").split('/').map(::unescapePointer)
        if (segments.size > limits.maxJsonDepth) continue
        var current = root
        for (i in 0 until segments.lastIndex) {
            val seg = segments[i]
            val next = current[seg]
            @Suppress("UNCHECKED_CAST")
            current =
                if (next is LinkedHashMap<*, *>) next as LinkedHashMap<String, Any?>
                else LinkedHashMap<String, Any?>().also { current[seg] = it }
        }
        if (u.value is JsonNull) current.remove(segments.last())
        else current[segments.last()] = freezeOrKeepMutable(u.value)
    }
    return freezeMap(root)
}
