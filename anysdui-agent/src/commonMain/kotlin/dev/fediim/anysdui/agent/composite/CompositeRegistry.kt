package dev.fediim.anysdui.agent.composite

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.composite.CompositePropertyType.ACTION
import dev.fediim.anysdui.agent.composite.CompositePropertyType.BOOLEAN
import dev.fediim.anysdui.agent.composite.CompositePropertyType.DATA_PATH
import dev.fediim.anysdui.agent.composite.CompositePropertyType.INSTANCE_SWAP
import dev.fediim.anysdui.agent.composite.CompositePropertyType.NUMBER
import dev.fediim.anysdui.agent.composite.CompositePropertyType.SLOT
import dev.fediim.anysdui.agent.composite.CompositePropertyType.TEXT
import dev.fediim.anysdui.agent.composite.CompositePropertyType.VARIANT
import dev.fediim.anysdui.validation.exceedsJsonDepth
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Outcome of validating composite definitions and their reference DAG. */
sealed interface CompositeCheckResult {
    /** Total reference edges visited during graph validation (proves linear traversal). */
    val edgesFollowed: Int

    /** Definitions passed all structural, marker, cycle, and bound checks. */
    class Ok(val registry: CompositeRegistry, override val edgesFollowed: Int) :
        CompositeCheckResult

    /** Definitions failed validation with one or more [errors]. */
    class Failed(val errors: List<CompositeError>, override val edgesFollowed: Int) :
        CompositeCheckResult
}

private val ENVELOPE_KEYS = setOf("version", "catalogId", "composites")
private val ONTOLOGY_KEYS = setOf("role", "traits")

private class Walk(val name: String) {
    var next = 0
    var height = 1
}

private class InvalidDef(val phrase: String) : RuntimeException()

/**
 * Immutable, validated registry of composite definitions keyed by composite name.
 *
 * [Invariant] Every definition in [definitions] is cycle-free, within [CompositeLimits], and
 * normalized to a flat [CompositeDefinition.body] with resolved [CompositeDefinition.rootId].
 */
class CompositeRegistry internal constructor(val definitions: Map<String, CompositeDefinition>) {

    override fun equals(other: Any?): Boolean =
        other is CompositeRegistry && definitions == other.definitions

    override fun hashCode(): Int = definitions.hashCode()

    companion object {
        /** Empty composite registry containing zero definitions. */
        val EMPTY: CompositeRegistry = CompositeRegistry(emptyMap())

        /** Wraps pre-validated [definitions] into a [CompositeRegistry] without re-validating. */
        fun fromDefinitions(definitions: Iterable<CompositeDefinition>): CompositeRegistry {
            val map = LinkedHashMap<String, CompositeDefinition>()
            for (def in definitions) map[def.name] = def
            return if (map.isEmpty()) EMPTY else CompositeRegistry(map)
        }

        /**
         * Validates raw [definitions] against [limits], [allowedPropertyTypes], and [strictRfc0012]
         * mode, normalizing nested IR `root` templates and checking reference cycles iteratively.
         */
        fun validate(
            definitions: List<JsonObject>,
            limits: CompositeLimits = CompositeLimits(),
            allowedPropertyTypes: Set<CompositePropertyType> =
                CompositePropertyType.entries.toSet(),
            strictRfc0012: Boolean = false,
        ): CompositeCheckResult {
            val max = limits.maxEchoedChars
            if (definitions.size > limits.maxComposites) {
                val excess = stringOrNull(definitions[limits.maxComposites]["name"]).orEmpty()
                return fail(
                    "too many composites (at most ${limits.maxComposites}): ${echo(excess, max)}",
                    CompositeLimitKind.MAX_COMPOSITES,
                    excess,
                )
            }
            for (c in definitions) {
                if (nestedDeeperThan(c, limits.maxJsonDepth)) {
                    val n = stringOrNull(c["name"]).orEmpty()
                    return fail(
                        "composite ${echo(n, max)} is nested deeper than ${limits.maxJsonDepth} levels",
                        name = n.takeIf { it.isNotEmpty() },
                    )
                }
                if (bytesOf(c) > limits.maxCompositeBytes) {
                    val n = stringOrNull(c["name"]).orEmpty()
                    return fail(
                        "composite ${echo(n, max)} is larger than ${limits.maxCompositeBytes} bytes",
                        CompositeLimitKind.MAX_COMPOSITE_BYTES,
                        n,
                    )
                }
            }
            val parsed = LinkedHashMap<String, CompositeDefinition>()
            val refs = HashMap<String, List<String>>()
            for (c in definitions) {
                val n =
                    stringOrNull(c["name"])?.takeIf { it.isNotBlank() }
                        ?: return fail("a composite has no name")
                if (n in parsed)
                    return fail("composite ${echo(n, max)} is declared twice", name = n)
                try {
                    val def = parseDef(c, n, limits, allowedPropertyTypes, strictRfc0012)
                    parsed[n] = def
                    refs[n] = def.body.mapNotNull { stringOrNull(it[COMPOSITE_KEY]) }
                } catch (e: InvalidDef) {
                    return fail("composite ${echo(n, max)}: ${e.phrase}", name = n)
                }
            }
            for ((n, out) in refs) {
                val unk = out.firstOrNull { it !in parsed } ?: continue
                return fail(
                    "composite ${echo(n, max)} uses an unknown composite ${echo(unk, max)}",
                    name = n,
                )
            }
            return walkGraph(parsed, refs, limits.maxCompositeDepth, max)
        }

        /**
         * Parses and validates a versioned static `.composites.json` envelope string.
         *
         * @throws CompositeLoadException with a sanitized message and no cause if bounds, JSON
         *   syntax, envelope version, or composite validation fails.
         */
        fun fromJsonString(
            json: String,
            limits: CompositeLimits = CompositeLimits(),
            maxChars: Int = AgentLimits().maxCatalogFileChars,
        ): CompositeRegistry =
            when (val checked = validate(parseEnvelope(json, limits, maxChars), limits)) {
                is CompositeCheckResult.Ok -> checked.registry
                is CompositeCheckResult.Failed ->
                    throw CompositeLoadException(checked.errors.first().message)
            }

        internal fun parseEnvelope(
            json: String,
            limits: CompositeLimits,
            maxChars: Int,
        ): List<JsonObject> {
            if (json.length > maxChars)
                throw CompositeLoadException("Composites JSON exceeds $maxChars characters")
            if (exceedsJsonDepth(json, limits.maxJsonDepth)) {
                throw CompositeLoadException(
                    "Composites JSON is nested deeper than ${limits.maxJsonDepth} levels"
                )
            }
            val parsed =
                try {
                    Json.parseToJsonElement(json)
                } catch (_: SerializationException) {
                    throw CompositeLoadException("Composites JSON is not valid JSON")
                } catch (_: IllegalArgumentException) {
                    throw CompositeLoadException("Composites JSON is not valid JSON")
                }
            if (parsed !is JsonObject)
                throw CompositeLoadException("Composites JSON must hold a JSON object")
            parsed.keys
                .firstOrNull { it !in ENVELOPE_KEYS }
                ?.let {
                    throw CompositeLoadException(
                        "Composites JSON has unsupported key '${echo(it, limits.maxEchoedChars)}'"
                    )
                }
            val ver = (parsed["version"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
            if (ver != 1L) throw CompositeLoadException("Composites JSON version must be 1")
            if ("catalogId" in parsed && stringOrNull(parsed["catalogId"])?.isNotBlank() != true) {
                throw CompositeLoadException("Composites JSON catalogId must be a non-blank string")
            }
            val raw =
                parsed["composites"] as? JsonArray
                    ?: throw CompositeLoadException("Composites JSON composites must be an array")
            return raw.map {
                (it as? JsonObject)
                    ?: throw CompositeLoadException(
                        "Composites JSON composites entries must be JSON objects"
                    )
            }
        }
    }
}

private fun fail(
    msg: String,
    limit: CompositeLimitKind? = null,
    name: String? = null,
    edges: Int = 0,
): CompositeCheckResult.Failed =
    CompositeCheckResult.Failed(listOf(CompositeError(msg, limit, name)), edges)

private fun bad(phrase: String): Nothing = throw InvalidDef(phrase)

private fun parseDef(
    c: JsonObject,
    name: String,
    limits: CompositeLimits,
    allowed: Set<CompositePropertyType>,
    strict: Boolean,
): CompositeDefinition {
    val max = limits.maxEchoedChars
    val desc =
        c["description"]
            ?.takeIf { it !is JsonNull }
            ?.let { stringOrNull(it) ?: bad("description must be a string") }
    val ont =
        c["ontology"]
            ?.takeIf { it !is JsonNull }
            ?.let {
                parseOntology(it) ?: bad("ontology must be an object with optional role and traits")
            }
    val props = parseProps(c["properties"], allowed, max)
    val hasBody = "body" in c && c["body"] !is JsonNull
    val hasRoot = "root" in c && c["root"] !is JsonNull
    if (hasBody == hasRoot)
        bad(
            if (hasBody) "cannot specify both body and root" else "must specify either body or root"
        )

    val (body, rootId) =
        if (hasRoot) {
            if (strict) bad("root template is not allowed in strict RFC-0012 mode")
            val rootObj = c["root"] as? JsonObject ?: bad("root must be a JSON object")
            when (val norm = CompositeIrNormalizer.normalize(rootObj, max)) {
                is IrNormalizeResult.Error -> bad(norm.phrase)
                is IrNormalizeResult.Normalized -> norm.body to norm.rootId
            }
        } else {
            parseFlatBody(c["body"], strict, max)
        }
    validateMarkers(body, props, allowed, max)
    return CompositeDefinition(name, props, body, rootId, desc, ont)
}

private fun parseProps(
    elem: JsonElement?,
    allowed: Set<CompositePropertyType>,
    max: Int,
): Map<String, CompositeProperty> {
    val props = LinkedHashMap<String, CompositeProperty>()
    if (elem == null || elem is JsonNull) return props
    val arr = elem as? JsonArray ?: bad("properties must be an array")
    for (item in arr) {
        val p = item as? JsonObject ?: bad("a property must be an object")
        val pn = stringOrNull(p["name"])?.takeIf { it.isNotBlank() }
        val ts = stringOrNull(p["type"])
        if (pn == null || ts == null) bad("a property needs a non-blank name and a type")
        if (pn in props) bad("property ${echo(pn, max)} is declared twice")
        val type = CompositePropertyType.entries.firstOrNull { it.name == ts }
        if (type == null || type !in allowed)
            bad("property ${echo(pn, max)} has unsupported type ${echo(ts, max)}")
        val pDesc =
            p["description"]
                ?.takeIf { it !is JsonNull }
                ?.let {
                    stringOrNull(it)
                        ?: bad("property ${echo(pn, max)} has a non-string description")
                }
        props[pn] =
            parsePropDefault(p, pn, type, pDesc)
                ?: bad("property ${echo(pn, max)} has a default of the wrong type")
    }
    return props
}

private fun parseFlatBody(
    elem: JsonElement?,
    strict: Boolean,
    max: Int,
): Pair<List<JsonObject>, String> {
    val raw = elem as? JsonArray ?: bad("body must be an array")
    if (raw.isEmpty()) bad("the body is empty")
    val out = ArrayList<JsonObject>(raw.size)
    val ids = HashSet<String>()
    var firstId: String? = null
    for (item in raw) {
        val node = item as? JsonObject ?: bad("body elements must be objects")
        val id =
            stringOrNull(node["id"])?.takeIf { it.isNotBlank() }
                ?: bad("a body node needs a non-blank string id")
        if (firstId == null) firstId = id
        if (!ids.add(id)) bad("body id ${echo(id, max)} is used twice")
        if (COMPOSITE_KEY in node && stringOrNull(node[COMPOSITE_KEY]) == null)
            bad("body node ${echo(id, max)} names its composite with a non-string")
        if (strict && DOLLAR_COMPOSITE_KEY in node)
            bad("body node ${echo(id, max)} uses \$composite in strict RFC-0012 mode")
        if (!strict && DOLLAR_COMPOSITE_KEY in node) {
            if (COMPOSITE_KEY in node)
                bad("body node ${echo(id, max)} cannot declare both composite and \$composite")
            if (stringOrNull(node[DOLLAR_COMPOSITE_KEY]) == null)
                bad("body node ${echo(id, max)} names its composite with a non-string")
            out.add(
                JsonObject(
                    node.mapKeys { (k, _) -> if (k == DOLLAR_COMPOSITE_KEY) COMPOSITE_KEY else k }
                )
            )
        } else {
            out.add(node)
        }
    }
    return out to (if ("root" in ids) "root" else firstId!!)
}

private fun parseOntology(elem: JsonElement): CompositeOntology? {
    if (elem !is JsonObject || !ONTOLOGY_KEYS.containsAll(elem.keys)) return null
    val role = elem["role"]?.takeIf { it !is JsonNull }?.let { stringOrNull(it) ?: return null }
    val traits =
        elem["traits"]
            ?.takeIf { it !is JsonNull }
            ?.let { t -> (t as? JsonArray)?.map { stringOrNull(it) ?: return null } ?: return null }
            ?: emptyList()
    return CompositeOntology(role, traits)
}

private fun parsePropDefault(
    p: JsonObject,
    name: String,
    type: CompositePropertyType,
    desc: String?,
): CompositeProperty? {
    val def = p["default"]
    return when (type) {
        TEXT,
        BOOLEAN ->
            if (def != null && isValidPropertyValue(type, def, null))
                CompositeProperty(name, type, def, null, desc)
            else null
        VARIANT -> {
            val raw = (p["variantOptions"] as? JsonArray)?.takeIf { it.isNotEmpty() } ?: return null
            val opts = raw.map { stringOrNull(it) ?: return null }
            if (def != null && isValidPropertyValue(type, def, opts))
                CompositeProperty(name, type, def, opts, desc)
            else null
        }
        NUMBER,
        DATA_PATH,
        ACTION ->
            if (def == null || isValidPropertyValue(type, def, null))
                CompositeProperty(name, type, def, null, desc)
            else null
        INSTANCE_SWAP,
        SLOT -> CompositeProperty(name, type, null, null, desc)
    }
}

private fun validateMarkers(
    body: List<JsonObject>,
    props: Map<String, CompositeProperty>,
    allowed: Set<CompositePropertyType>,
    max: Int,
) {
    val slotUses = HashMap<String, Int>()
    val rfc = allowed == CompositePropertyType.RFC_0012
    val stack = ArrayDeque<JsonElement>()
    for (node in body) {
        stack.addLast(node)
        while (stack.isNotEmpty()) {
            when (val e = stack.removeLast()) {
                is JsonObject -> {
                    val m = markerOf(e)
                    if (m == null) {
                        e.values.forEach(stack::addLast)
                        continue
                    }
                    val (kind, marked) = m
                    val prop = marked?.let { props[it] }
                    when {
                        marked == null -> bad("a marker must be one key holding a name")
                        kind == PROP_MARKER && (prop == null || !prop.type.isValueType) ->
                            bad(
                                if (rfc)
                                    "\$prop ${echo(marked, max)} is not a TEXT, BOOLEAN or VARIANT property"
                                else "\$prop ${echo(marked, max)} is not a declared value property"
                            )
                        kind == SLOT_MARKER && (prop == null || !prop.type.isSlotType) ->
                            bad(
                                "\$slot ${echo(marked, max)} is not an INSTANCE_SWAP or SLOT property"
                            )
                        kind == SLOT_MARKER -> {
                            val cnt = (slotUses[marked] ?: 0) + 1
                            slotUses[marked] = cnt
                            if (cnt > 1) bad("\$slot ${echo(marked, max)} is used more than once")
                        }
                    }
                }
                is JsonArray -> e.forEach(stack::addLast)
                is JsonPrimitive -> Unit
            }
        }
    }
}

private fun walkGraph(
    defs: Map<String, CompositeDefinition>,
    refs: Map<String, List<String>>,
    maxDepth: Int,
    max: Int,
): CompositeCheckResult {
    val grey = HashSet<String>()
    val heights = HashMap<String, Int>()
    var edges = 0
    fun tooDeep(n: String) =
        fail(
            "composite ${echo(n, max)} nests deeper than $maxDepth levels",
            CompositeLimitKind.MAX_COMPOSITE_DEPTH,
            n,
            edges,
        )

    for (start in defs.keys) {
        if (start in heights) continue
        val stack = ArrayDeque<Walk>()
        stack.addLast(Walk(start))
        grey += start
        while (stack.isNotEmpty()) {
            val w = stack.last()
            val out = refs.getValue(w.name)
            if (w.next < out.size) {
                val child = out[w.next++]
                edges++
                val known = heights[child]
                when {
                    known != null -> w.height = maxOf(w.height, known + 1)
                    child in grey ->
                        return fail(
                            "composite ${echo(child, max)} uses itself, directly or not",
                            name = child,
                            edges = edges,
                        )
                    else -> {
                        grey += child
                        stack.addLast(Walk(child))
                    }
                }
                if (w.height > maxDepth) return tooDeep(w.name)
            } else {
                heights[w.name] = w.height
                grey -= w.name
                stack.removeLast()
                val parent = stack.lastOrNull() ?: continue
                parent.height = maxOf(parent.height, w.height + 1)
                if (parent.height > maxDepth) return tooDeep(parent.name)
            }
        }
    }
    return CompositeCheckResult.Ok(CompositeRegistry(defs), edges)
}
