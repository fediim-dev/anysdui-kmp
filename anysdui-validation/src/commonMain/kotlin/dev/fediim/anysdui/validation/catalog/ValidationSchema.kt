package dev.fediim.anysdui.validation.catalog

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The self-contained schema payloads validate against, as upstream's `Catalog.validation_schema`
 * builds it from [catalog]'s [RcCatalog.toSchema].
 *
 * Pure. Every `$ref` into `common_types.json` or `catalog.json` is local. Each component is one
 * object schema: its `allOf` mixins (`ComponentCommon`, `Checkable`, local `$defs` mixins) are
 * merged into `properties` and `required`, `id` and `component` are the envelope, and a member that
 * is not a mixin stays in `allOf`. A `$ref` that lacks a description gets the one of its target.
 * The common types the schema references, transitively, are copied into `$defs`. The document's
 * `protocolVersion` is emitted bare (`v1.0` is `1.0`). A function call's `args` closes with
 * `unevaluatedProperties`.
 *
 * [Invariant] Not applied, as the catalogs in scope do not need them: inlining of `$ref`s to a
 * catalog's own `$defs` other than mixins; the open `theme` marker; the call shape that versions
 * before v1.0 give a function.
 */
internal fun validationSchemaOf(catalog: RcCatalog): JsonObject {
    val v1 = !catalog.protocolVersion.removePrefix("v").startsWith("0.")
    val base = localizeRefs(catalog.toSchema()) as JsonObject
    val seeds = definitionRefs(base) - MIXIN_DEFS
    val schema = LinkedHashMap<String, JsonElement>(base)
    var defs = base[DEFS] as? JsonObject ?: JsonObject(emptyMap())
    (base["components"] as? JsonObject)?.let { components ->
        val used = HashSet<String>()
        val visited = HashSet<String>()
        schema["components"] =
            JsonObject(
                components.mapValues { (name, entry) ->
                    if (entry is JsonObject) flatten(name, entry, defs, visited, used, v1)
                    else entry
                }
            )
        defs = withoutUnreachableMixins(defs, used, JsonObject(schema))
    }
    schema[DEFS] = defs
    for (key in listOf("components", "functions", DEFS)) {
        schema[key]?.let { schema[key] = describeReferences(it) }
    }
    (schema["functions"] as? JsonObject)?.let { schema["functions"] = closeFunctionArgs(it) }

    val bundled = LinkedHashMap<String, JsonElement>(schema[DEFS] as JsonObject)
    val chosen = commonDefsFor(seeds + definitionRefs(JsonObject(schema)), bundled.keys)
    for (name in chosen.keys.sorted()) bundled[name] = chosen.getValue(name)
    if (bundled.isEmpty()) schema.remove(DEFS) else schema[DEFS] = JsonObject(bundled)
    catalog.declaredProtocolVersion?.let {
        schema["protocolVersion"] = JsonPrimitive(it.trim().replace(LEADING_V, ""))
    }
    return JsonObject(schema)
}

private const val DEFS = "\$defs"
private const val REF = "\$ref"
private val MIXIN_DEFS = setOf("ComponentCommon", "Checkable")
private val UNION_DEFS = setOf("anyComponent", "anyFunction")
private val ENVELOPE_KEYS = setOf("id", "component", "@catalogId")
private val MERGED_KEYS =
    setOf(
        "type",
        "description",
        "allOf",
        "properties",
        "required",
        "unevaluatedProperties",
        "additionalProperties",
        "allowedParents",
        "allowedChildren",
    )
private val LEADING_V = Regex("^[vV](?=\\d)")

/** [node] with every `$ref` into `common_types.json` or `catalog.json` made a local pointer. */
private fun localizeRefs(node: JsonElement): JsonElement =
    when (node) {
        is JsonObject ->
            JsonObject(
                node.mapValues { (key, value) ->
                    val ref = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                    if (key == REF && ref != null) JsonPrimitive(localRef(ref))
                    else localizeRefs(value)
                }
            )
        is JsonArray -> JsonArray(node.map { localizeRefs(it) })
        else -> node
    }

private fun localRef(ref: String): String {
    if (ref.startsWith("#") || "#/\$defs/" !in ref) return ref
    val document = ref.substringBefore('#')
    val local = document.substringAfterLast('/') in setOf("common_types.json", "catalog.json")
    return if (local) "#" + ref.substringAfter('#') else ref
}

/** The names of the `#/$defs/<name>` targets referenced anywhere in [node]. */
private fun definitionRefs(node: JsonElement): Set<String> {
    val names = LinkedHashSet<String>()
    fun walk(element: JsonElement) {
        when (element) {
            is JsonObject ->
                element.forEach { (key, value) ->
                    val ref = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                    if (key == REF && ref != null && ref.startsWith("#/\$defs/"))
                        names += ref.removePrefix("#/\$defs/").substringBefore('/')
                    else walk(value)
                }
            is JsonArray -> element.forEach(::walk)
            else -> {}
        }
    }
    walk(node)
    return names
}

private class Pieces {
    val mixins = mutableListOf<JsonObject>()
    val local = mutableListOf<JsonObject>()
    val commonInline = mutableListOf<JsonObject>()
    val specificInline = mutableListOf<JsonObject>()
}

/** Sorts the sub-schemas of [schema]'s `allOf` into mixins, local mixins and inline members. */
private fun collect(
    schema: JsonObject,
    localDefs: JsonObject,
    visited: MutableSet<String>,
    used: MutableSet<String>,
    unmerged: MutableList<JsonElement>,
): Pieces {
    val out = Pieces()
    for (sub in (schema["allOf"] as? JsonArray).orEmpty()) {
        if (sub !is JsonObject) continue
        val ref = (sub[REF] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (ref == null) {
            val nested = collect(sub, localDefs, visited, used, unmerged)
            out.mixins += nested.mixins
            out.local += nested.local
            out.commonInline += nested.commonInline
            out.specificInline += nested.specificInline
            val extra = sub.filterKeys { it !in MERGED_KEYS }
            if (extra.isNotEmpty()) unmerged += JsonObject(extra)
            continue
        }
        val name =
            if ("#/\$defs/" in ref) ref.substringAfterLast("#/\$defs/").substringBefore('/')
            else null
        if (name != null && name !in MIXIN_DEFS && name in localDefs) {
            used += name
            val target = localDefs[name] as? JsonObject
            if (visited.add(ref) && target != null) {
                val nested = collect(target, localDefs, visited, used, unmerged)
                out.mixins += nested.mixins
                out.local += nested.local + nested.commonInline + nested.specificInline
            }
            continue
        }
        val mixin = name?.let { publishedCommonDefs[it] } as? JsonObject
        val properties = mixin?.get("properties") as? JsonObject
        if (properties != null) {
            val piece = linkedMapOf<String, JsonElement>("properties" to properties)
            (mixin["required"] as? JsonArray)?.let { piece["required"] = it }
            out.mixins += JsonObject(piece)
        } else {
            unmerged += sub
        }
    }
    if ("properties" in schema || "required" in schema || "description" in schema) {
        val isSpecific = (schema["properties"] as? JsonObject)?.containsKey("component") == true
        (if (isSpecific) out.specificInline else out.commonInline) += schema
    }
    return out
}

/** One component as a single object schema; see [validationSchemaOf]. */
private fun flatten(
    name: String,
    schema: JsonObject,
    localDefs: JsonObject,
    visited: MutableSet<String>,
    used: MutableSet<String>,
    v1: Boolean,
): JsonObject {
    val unmerged = mutableListOf<JsonElement>()
    val pieces = collect(schema, localDefs, visited, used, unmerged)
    var description: String? = null
    var componentConst = name
    val raw = LinkedHashMap<String, JsonElement>()
    val required = mutableSetOf<String>()
    for (piece in pieces.mixins + pieces.local + pieces.commonInline + pieces.specificInline) {
        stringOf(piece["description"])?.takeIf { it.isNotEmpty() }?.let { description = it }
        val properties = piece["properties"] as? JsonObject
        if (properties != null) {
            stringOf((properties["component"] as? JsonObject)?.get("const"))?.let {
                componentConst = it
            }
            for ((key, value) in properties) if (key !in ENVELOPE_KEYS) raw[key] = value
        }
        (piece["required"] as? JsonArray)?.forEach {
            stringOf(it)?.takeIf { entry -> entry !in ENVELOPE_KEYS }?.let(required::add)
        }
    }
    val ordered = LinkedHashMap<String, JsonElement>()
    for (group in listOf(pieces.specificInline, pieces.local, pieces.commonInline, pieces.mixins)) {
        for (piece in group) {
            for (key in (piece["properties"] as? JsonObject).orEmpty().keys) {
                raw[key]?.let { if (key !in ordered) ordered[key] = it }
            }
        }
    }
    for ((key, value) in raw) if (key !in ordered) ordered[key] = value

    val flat = LinkedHashMap<String, JsonElement>()
    flat["type"] = JsonPrimitive("object")
    for ((key, value) in schema) if (key !in MERGED_KEYS) flat[key] = value
    description?.let { flat["description"] = JsonPrimitive(it) }
    flat["properties"] =
        JsonObject(
            linkedMapOf<String, JsonElement>(
                "id" to JsonObject(mapOf(REF to JsonPrimitive("#/\$defs/ComponentId")))
            ) +
                ordered +
                ("component" to JsonObject(mapOf("const" to JsonPrimitive(componentConst))))
        )
    flat["required"] =
        JsonArray((listOf("id") + required.sorted() + "component").map { JsonPrimitive(it) })
    if (unmerged.isNotEmpty()) flat["allOf"] = JsonArray(unmerged)
    val closure =
        (schema["unevaluatedProperties"] ?: schema["additionalProperties"])?.takeIf {
            it !is JsonNull
        } ?: if (v1) null else JsonPrimitive(false)
    closure?.let { flat["unevaluatedProperties"] = it }
    for (key in listOf("allowedParents", "allowedChildren")) {
        (schema[key] as? JsonArray)?.takeIf { it.isNotEmpty() }?.let { flat[key] = it }
    }
    return JsonObject(flat)
}

private fun stringOf(element: JsonElement?): String? =
    (element as? JsonPrimitive)?.takeIf { it.isString }?.content

/** [defs] without the mixins of [used] that nothing in [schema] references any more. */
private fun withoutUnreachableMixins(
    defs: JsonObject,
    used: Set<String>,
    schema: JsonObject,
): JsonObject {
    if (used.isEmpty()) return defs
    val roots = listOf(schema["components"], schema["functions"], defs["theme"])
    val reachable = HashSet<String>()
    val queue = ArrayDeque(roots.filterNotNull().flatMap { definitionRefs(it) })
    while (queue.isNotEmpty()) {
        val name = queue.removeFirst()
        val target = defs[name]
        if (target != null && reachable.add(name)) queue += definitionRefs(target)
    }
    val dropped = used.filter { it !in reachable && it !in UNION_DEFS && it != "theme" }.toSet()
    return JsonObject(defs - dropped)
}

/** [node] where a local `$ref` without a description takes the description of its common type. */
private fun describeReferences(node: JsonElement): JsonElement =
    when (node) {
        is JsonObject -> {
            val entries = LinkedHashMap<String, JsonElement>()
            for ((key, value) in node) entries[key] = describeReferences(value)
            val ref = stringOf(node[REF])
            if (ref != null && ref.startsWith("#/\$defs/") && "description" !in node) {
                val target = publishedCommonDefs[ref.removePrefix("#/\$defs/").substringBefore('/')]
                stringOf((target as? JsonObject)?.get("description"))?.let {
                    entries["description"] = JsonPrimitive(it)
                }
            }
            JsonObject(entries)
        }
        is JsonArray -> JsonArray(node.map { describeReferences(it) })
        else -> node
    }

/** [functions] with each call's object `args` closed by `unevaluatedProperties`. */
private fun closeFunctionArgs(functions: JsonObject): JsonObject =
    JsonObject(
        functions.mapValues { (_, entry) ->
            val properties = (entry as? JsonObject)?.get("properties") as? JsonObject
            val args = properties?.get("args") as? JsonObject
            if (
                entry !is JsonObject ||
                    properties == null ||
                    ("call" !in properties && "@call" !in properties) ||
                    args == null ||
                    stringOf(args["type"]) != "object" ||
                    REF in args
            ) {
                entry
            } else {
                val additional = args["additionalProperties"]?.takeIf { it !is JsonNull }
                val closed = LinkedHashMap<String, JsonElement>(args - "additionalProperties")
                if ("unevaluatedProperties" !in closed)
                    closed["unevaluatedProperties"] = additional ?: JsonPrimitive(false)
                JsonObject(
                    entry +
                        ("properties" to JsonObject(properties + ("args" to JsonObject(closed))))
                )
            }
        }
    )

/**
 * The common types that [seeds] name and those they reference, transitively, except names in [own];
 * a union that is not declared is the empty union.
 */
private fun commonDefsFor(seeds: Set<String>, own: Set<String>): Map<String, JsonElement> {
    val localized = localizeRefs(publishedCommonDefs) as JsonObject
    val chosen = LinkedHashMap<String, JsonElement>()
    val queue = ArrayDeque(seeds.sorted())
    while (queue.isNotEmpty()) {
        val name = queue.removeFirst()
        if (name in own || name in chosen) continue
        val definition =
            when {
                name in localized -> localized.getValue(name)
                name in UNION_DEFS -> JsonObject(mapOf("not" to JsonObject(emptyMap())))
                else -> continue
            }
        chosen[name] = definition
        queue += definitionRefs(definition).sorted()
    }
    return chosen
}
