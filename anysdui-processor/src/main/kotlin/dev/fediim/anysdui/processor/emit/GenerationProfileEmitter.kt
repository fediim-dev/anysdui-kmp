package dev.fediim.anysdui.processor.emit

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

// Emit step 4d: the generation profile, a strict-subset view of the catalog (RFC-0003 §4.3, #354).

/**
 * Builds the generation profile of [catalog]: a self-contained, non-normative document an agent
 * reads to write layouts, in the strict JSON Schema subset of Claude's structured outputs and
 * strict tool use. It is served as its own artifact and is never a catalog, never advertised and
 * never used for validation (RFC-0003 §12.3).
 *
 * Allowlist. One function, [keep], owns the keywords of a schema node. Checked on 2026-10-17
 * against https://platform.claude.com/docs/en/build-with-claude/structured-outputs (section "JSON
 * Schema limitations", shared by
 * https://platform.claude.com/docs/en/agents-and-tools/tool-use/strict-tool-use): supported are the
 * basic types, `enum`, `const`, `anyOf`, `$ref` / `$defs` (no external `$ref`), `default`,
 * `required`, `additionalProperties: false`, a list of string formats and a `minItems` of 0 or 1;
 * not supported are recursive schemas, `allOf` with `$ref`, numerical, string and array
 * constraints, and any `additionalProperties` other than `false`. So this function keeps `type`,
 * `enum`, `const`, `default`, `description`, `properties`, `required`, `items`, `anyOf`, `$ref` and
 * a supported `format`; closes every object; flattens `allOf`; turns `oneOf` into `anyOf`; and
 * appends every constraint keyword to the description as the prose `Constraint: <keyword> <value>.`
 * The page does not say whether a strict schema accepts unknown keys such as `x-*` (L15): it only
 * says an unsupported feature is a 400. The profile keeps four annotation keys because the agent
 * SDK prints them from those keys (`x-example`, `x-enumDescriptions`, `x-scope`, and a function's
 * `returnType`), so a caller that sends a profile, or a part of it, as a strict schema strips them
 * first. The page also caps a request at 24 optional parameters and 16 union-typed ones, so a whole
 * profile is a reference to pick components from, not one strict schema.
 *
 * Shape. The top level holds `$schema`, `$comment`, `x-nonNormative: true`, the real `catalogId`,
 * `protocolVersion`, `instructions`, `components`, `functions` and `$defs`. A component is one
 * closed object: its own properties plus `id` (required) and `accessibility` of `ComponentCommon`,
 * and `checks` where it is checkable; `catalogId` and `metadata` are dropped. A `@Deprecated`
 * component and an `agentOnly` function are left out. `@SduiPreferred` (`x-preferred: true`, never
 * written to the profile) selects: when any component is marked, only the marked components are
 * listed; when any own property of a component is marked, that component lists its required own
 * properties and the marked ones (the injected `weight` of the a2ui-basic shape included in the
 * cut). With no mark, everything is listed. `x-usage` is folded into the description as `Usage: …`.
 * Every external reference becomes `#/$defs/<Name>`; each definition is stored once, and only if a
 * kept component or function reaches it. A function's own schema stays under `functions` and
 * `$defs/anyFunction` lists them as `#/functions/<name>`, as the catalog does.
 *
 * Recursion. `FunctionCall` reaches the functions, whose arguments are `Dynamic*` values that reach
 * `FunctionCall`. Below a function's `args`, every definition that reaches `FunctionCall` is a copy
 * `<Name>Arg` without that branch, so a call nests one level. `FunctionCommon` is dropped from
 * `FunctionCall`: every function declares its own `@call`.
 *
 * Maps. A strict schema has no open object. A property whose schema cannot be closed (a map,
 * `patternProperties`, an object without `properties`) is omitted when it is optional; when it is
 * required, or when a function, a component or a reference cannot be built, the build fails. A
 * union that has such a branch loses the branch (`DynamicValue` loses its free-form object); a
 * union with no branch left cannot be built.
 *
 * [Invariant] Keys are sorted recursively, so the output is deterministic.
 *
 * @param catalog the generated `catalog.json` document.
 * @param extensionTypes the generated `anysdui_types.<slug>.json` document; its `$id` is the file
 *   name the catalog's references use.
 * @param commonTypes the pinned A2UI `common_types.json` document.
 * @throws IllegalStateException for a required property, component or function that the strict
 *   subset cannot express, a reference of an unknown form, or a definition that is missing.
 */
internal fun buildGenerationProfile(
    catalog: JsonObject,
    extensionTypes: JsonObject,
    commonTypes: JsonObject,
): JsonObject = GenerationProfileBuilder(catalog, extensionTypes, commonTypes).build()

/**
 * A schema the strict subset cannot hold. [removed] marks one an `anyOf` drops as a branch instead
 * of failing: a `FunctionCall` cut below `args`, or an object that cannot be closed (the free-form
 * object branch of `DynamicValue`).
 */
private class Unexpressible(message: String, val removed: Boolean = false) : Exception(message)

private const val DEFS = "\$defs"
private const val REF = "\$ref"
private const val FUNCTION_CALL = "FunctionCall"
private const val COMPONENT_COMMON = "ComponentCommon"

/** `ComponentCommon` properties an agent sets; `@catalogId` and `@metadata` are not (L20). */
private val KEPT_COMMON_PROPERTIES = setOf("id", "@accessibility")

/** Constraint keywords the strict subset lacks; each becomes prose, in this order. */
private val CONSTRAINT_KEYWORDS =
    listOf(
        "pattern",
        "minimum",
        "maximum",
        "exclusiveMinimum",
        "exclusiveMaximum",
        "multipleOf",
        "minLength",
        "maxLength",
        "minItems",
        "maxItems",
        "uniqueItems",
    )

/** The string formats the structured-outputs page lists as supported. */
private val SUPPORTED_FORMATS =
    setOf(
        "date-time",
        "time",
        "date",
        "duration",
        "email",
        "hostname",
        "uri",
        "ipv4",
        "ipv6",
        "uuid",
    )

/** Annotation keys kept verbatim because the agent SDK prints them (see the KDoc above). */
private val ANNOTATION_KEYS = setOf("x-example", "x-enumDescriptions", "x-scope", "returnType")

private val COMMON_REF = buildJsonObject { put(REF, "common_types.json#/\$defs/$COMPONENT_COMMON") }

private class GenerationProfileBuilder(
    private val catalog: JsonObject,
    extensionTypes: JsonObject,
    commonTypes: JsonObject,
) {
    private val extensionId =
        extensionTypes["\$id"]?.jsonPrimitive?.content
            ?: error("the extension types file has no \$id")

    private val definitions: Map<String, JsonObject> = run {
        val common = commonTypes[DEFS]?.jsonObject ?: error("common_types.json has no \$defs")
        val extension =
            extensionTypes[DEFS]?.jsonObject ?: error("the extension types file has no \$defs")
        val shared = common.keys intersect extension.keys
        check(shared.isEmpty()) {
            "Definitions ${shared.sorted()} exist in both common_types.json and $extensionId"
        }
        // The catalog's own leaf definitions (`Weight`), next to its two roots.
        val leaves =
            catalog[DEFS]?.jsonObject.orEmpty().filterKeys {
                it != "anyComponent" && it != "anyFunction"
            }
        val clashing = leaves.keys intersect (common.keys + extension.keys)
        check(clashing.isEmpty()) {
            "Catalog definitions ${clashing.sorted()} clash with common_types.json or $extensionId"
        }
        (common + extension + leaves).mapValues { it.value.jsonObject }
    }

    /** The functions an agent may write into a tree, by name. */
    private val functions: Map<String, JsonObject> =
        catalog["functions"]
            ?.jsonObject
            .orEmpty()
            .filterValues {
                (it.jsonObject["allowedCallers"] as? JsonPrimitive)?.content != "agentOnly"
            }
            .mapValues { it.value.jsonObject }

    private val built = LinkedHashMap<String, JsonObject>()
    private val failed = HashMap<String, Unexpressible>()
    private val building = HashSet<String>()

    fun build(): JsonObject {
        val live =
            catalog["components"]?.jsonObject.orEmpty().filterValues {
                (it.jsonObject["deprecated"] as? JsonPrimitive)?.content != "true"
            }
        // Marked mode (`@SduiPreferred`) is per catalog: the marked components, else all of them.
        val components = live.filterValues { isPreferred(it) }.ifEmpty { live }
        val builtComponents = components.mapValues { (name, raw) ->
            expressed("component $name") { component(raw.jsonObject) }
        }
        val builtFunctions = functions.mapValues { (name, raw) ->
            expressed("function $name") { schema(raw, false) }
        }
        val profile = buildJsonObject {
            put("\$schema", "https://json-schema.org/draft/2020-12/schema")
            put(
                "\$comment",
                "Generation profile: a non-normative strict-subset view of the catalog for agents to read. " +
                    "It is not a catalog, is never advertised and is never used for validation.",
            )
            put("x-nonNormative", true)
            put(
                "catalogId",
                catalog["catalogId"]?.jsonPrimitive?.content
                    ?: error("the catalog has no catalogId"),
            )
            put(
                "protocolVersion",
                catalog["protocolVersion"]?.jsonPrimitive?.content
                    ?: error("the catalog has no protocolVersion"),
            )
            catalog["instructions"]?.let { put("instructions", it) }
            put("components", JsonObject(builtComponents))
            put("functions", JsonObject(builtFunctions))
            put(DEFS, JsonObject(built))
        }
        return profile.sortKeys().jsonObject
    }

    private fun <T> expressed(what: String, block: () -> T): T =
        try {
            block()
        } catch (e: Unexpressible) {
            throw IllegalStateException(
                "The $what cannot be expressed in the strict subset: ${e.message}",
                e,
            )
        }

    private fun isPreferred(schema: JsonElement): Boolean =
        (schema as? JsonObject)?.get("x-preferred") == JsonPrimitive(true)

    /**
     * [component] with its own properties cut to the required and the marked ones when at least one
     * is marked (`@SduiPreferred`, per component); else [component] as it is. Own properties are
     * those of the component and of its `allOf` parts without a `$ref`; `ComponentCommon` and
     * `Checkable` are references and stay whole.
     */
    private fun preferOwnProperties(component: JsonObject): JsonObject {
        val parts = (component["allOf"] as? JsonArray).orEmpty()
        val own =
            listOf(component) + parts.mapNotNull { (it as? JsonObject)?.takeIf { REF !in it } }
        val marked = own.any { part ->
            (part["properties"] as? JsonObject)?.values?.any(::isPreferred) == true
        }
        if (!marked) return component
        val required = own.flatMap { strings(it["required"]) }.toSet()
        fun cut(part: JsonObject): JsonObject {
            val properties = part["properties"] as? JsonObject ?: return part
            val kept = properties.filter { (name, schema) ->
                name in required || isPreferred(schema)
            }
            return JsonObject(part + ("properties" to JsonObject(kept)))
        }
        val cutParts = parts.map { if (it is JsonObject && REF !in it) cut(it) else it }
        val node = cut(component)
        return if (parts.isEmpty()) node else JsonObject(node + ("allOf" to JsonArray(cutParts)))
    }

    /** A component: the common part first, then its own parts, with `x-usage` folded in. */
    private fun component(unfiltered: JsonObject): JsonObject {
        val raw = preferOwnProperties(unfiltered)
        val usage = (raw["x-usage"] as? JsonPrimitive)?.content?.let { "Usage: $it" }
        val description =
            listOfNotNull((raw["description"] as? JsonPrimitive)?.content, usage).joinToString(" ")
        val node = LinkedHashMap<String, JsonElement>(raw)
        node.remove("x-usage")
        if (description.isNotEmpty()) node["description"] = JsonPrimitive(description)
        node["allOf"] =
            JsonArray(listOf<JsonElement>(COMMON_REF) + (raw["allOf"] as? JsonArray).orEmpty())
        return schema(JsonObject(node), false)
    }

    /**
     * [raw] as a closed strict-subset schema; [below] says it lies below a function's `args`.
     *
     * @throws Unexpressible for a schema that cannot be closed or that a reference makes so.
     */
    private fun schema(raw: JsonObject, below: Boolean): JsonObject {
        val node = flatten(raw)
        val out = LinkedHashMap<String, JsonElement>()
        for ((key, value) in node) {
            if (key in ANNOTATION_KEYS) out[key] = value else keep(key, value, node, out, below)
        }
        val union = union(node, below)
        if (union != null) out["anyOf"] = union
        val prose = CONSTRAINT_KEYWORDS.mapNotNull { keyword ->
            node[keyword]?.let { "Constraint: $keyword ${(it as? JsonPrimitive)?.content ?: it}." }
        }
        val description = listOfNotNull((node["description"] as? JsonPrimitive)?.content) + prose
        if (description.isNotEmpty())
            out["description"] = JsonPrimitive(description.joinToString(" "))
        close(node, out, union != null)
        return JsonObject(out)
    }

    /** The one place that lists the keywords a schema node keeps; everything else is dropped. */
    private fun keep(
        key: String,
        value: JsonElement,
        node: JsonObject,
        out: MutableMap<String, JsonElement>,
        below: Boolean,
    ) {
        when (key) {
            "type",
            "enum",
            "const",
            "default",
            "required" -> out[key] = value
            "format" ->
                if ((value as? JsonPrimitive)?.content in SUPPORTED_FORMATS) out[key] = value
            REF ->
                out[key] = JsonPrimitive("#/\$defs/" + define(value.jsonPrimitive.content, below))
            "items" ->
                out[key] =
                    schema(
                        value as? JsonObject ?: throw Unexpressible("items is not a schema"),
                        below,
                    )
            "properties" -> out[key] = properties(node, value.jsonObject, below)
            "patternProperties" -> throw Unexpressible("a map keyed by a pattern", removed = true)
        }
    }

    private fun union(node: JsonObject, below: Boolean): JsonArray? {
        if ("anyOf" in node && "oneOf" in node) throw Unexpressible("both anyOf and oneOf")
        val branches = (node["anyOf"] ?: node["oneOf"]) as? JsonArray ?: return null
        val kept = branches.mapNotNull { branch ->
            try {
                schema(
                    branch as? JsonObject ?: throw Unexpressible("a branch is not a schema"),
                    below,
                )
            } catch (e: Unexpressible) {
                if (e.removed) null else throw e
            }
        }
        if (kept.isEmpty()) throw Unexpressible("no branch is left")
        return JsonArray(kept)
    }

    /**
     * Closes an object: `additionalProperties: false` where it has properties, no `type` for a
     * union of objects, and a refusal for a map or an open object.
     */
    private fun close(node: JsonObject, out: MutableMap<String, JsonElement>, hasUnion: Boolean) {
        val additional = node["additionalProperties"] ?: node["unevaluatedProperties"]
        if (additional != null && additional != JsonPrimitive(false)) {
            throw Unexpressible("a map: additionalProperties is a schema or true", removed = true)
        }
        if (REF in node) return
        val isObject = node["type"]?.let { it is JsonPrimitive && it.content == "object" } == true
        if ("properties" in node) {
            out["additionalProperties"] = JsonPrimitive(false)
        } else if (isObject && hasUnion) {
            out.remove("type")
        } else if (isObject && additional == null) {
            throw Unexpressible("an object without properties is open", removed = true)
        } else if (isObject) {
            out["additionalProperties"] = JsonPrimitive(false)
        }
    }

    /** Converts each property; an optional one that cannot be expressed is omitted. */
    private fun properties(node: JsonObject, properties: JsonObject, below: Boolean): JsonObject {
        val required = strings(node["required"]).toSet()
        val isFunction = "@call" in properties
        val out = LinkedHashMap<String, JsonElement>()
        for ((name, property) in properties) {
            try {
                out[name] =
                    schema(
                        property as? JsonObject
                            ?: throw Unexpressible("property $name is not a schema"),
                        below || (isFunction && name == "args"),
                    )
            } catch (e: Unexpressible) {
                if (name in required) {
                    throw Unexpressible("required property $name: ${e.message}")
                }
            }
        }
        return JsonObject(out)
    }

    /**
     * [node] without its `allOf`: the properties and required names of every part, in order, then
     * the node's own. A part that is a reference to an object definition is inlined; one to any
     * other definition becomes the node's `$ref`.
     */
    private fun flatten(node: JsonObject): JsonObject {
        val parts = node["allOf"] as? JsonArray ?: return node
        val properties = LinkedHashMap<String, JsonElement>()
        val required = LinkedHashSet<String>()
        val merged = LinkedHashMap<String, JsonElement>()
        for (part in parts) {
            val partObject =
                part as? JsonObject ?: throw Unexpressible("an allOf part is not a schema")
            val ref = (partObject[REF] as? JsonPrimitive)?.content
            if (ref == null) {
                val flat = flatten(partObject)
                (flat["properties"] as? JsonObject)?.let { properties += it }
                required += strings(flat["required"])
                flat.forEach { (key, value) ->
                    if (key != "properties" && key != "required") merged.putIfAbsent(key, value)
                }
                continue
            }
            val name = definitionName(ref)
            if (name == "FunctionCommon") continue // every function declares its own `@call`
            val body = flatten(definition(name))
            val own = body["properties"] as? JsonObject
            if (own == null) {
                if (REF in merged) throw Unexpressible("allOf with two references")
                merged[REF] = JsonPrimitive(ref)
            } else {
                properties +=
                    if (name == COMPONENT_COMMON) own.filterKeys { it in KEPT_COMMON_PROPERTIES }
                    else own
                required += strings(body["required"])
            }
        }
        (node["properties"] as? JsonObject)?.let { properties += it }
        required += strings(node["required"])
        val result = LinkedHashMap(merged)
        node.forEach { (key, value) ->
            if (key != "allOf" && key != "properties" && key != "required") result[key] = value
        }
        if (properties.isNotEmpty()) result["properties"] = JsonObject(properties)
        if (required.isNotEmpty())
            result["required"] = JsonArray(required.map { JsonPrimitive(it) })
        return JsonObject(result)
    }

    /**
     * The name of the definition [ref] writes, in `$defs` of the profile, building it on first use.
     * Below `args` a definition that reaches `FunctionCall` is its `Arg` copy.
     */
    private fun define(ref: String, below: Boolean): String {
        val name = definitionName(ref)
        if (below && name == FUNCTION_CALL) throw Unexpressible("a call below args", removed = true)
        val output = if (below && reachesFunctionCall(name, HashSet())) name + "Arg" else name
        failed[output]?.let { throw Unexpressible(it.message.orEmpty(), it.removed) }
        if (output in built) return output
        check(building.add(output)) { "Definition $output refers to itself" }
        try {
            built[output] =
                if (name == "anyFunction") anyFunction() else schema(definition(name), below)
        } catch (e: Unexpressible) {
            failed[output] = e
            throw Unexpressible("definition $output: ${e.message}", e.removed)
        } finally {
            building.remove(output)
        }
        return output
    }

    /** `anyFunction` lists the functions an agent may write; none left is a branch cut. */
    private fun anyFunction(): JsonObject {
        if (functions.isEmpty()) throw Unexpressible("no function is left", removed = true)
        return buildJsonObject {
            put(
                "anyOf",
                JsonArray(
                    functions.keys.sorted().map { buildJsonObject { put(REF, "#/functions/$it") } }
                ),
            )
        }
    }

    private fun definition(name: String): JsonObject =
        definitions[name]
            ?: error("Definition $name is missing from common_types.json and $extensionId")

    /** The definition name of a reference: `common_types.json`, the extension file or local. */
    private fun definitionName(ref: String): String {
        val name =
            when {
                ref == "catalog.json#/\$defs/anyFunction" -> "anyFunction"
                ref.startsWith("common_types.json#/\$defs/") ->
                    ref.removePrefix("common_types.json#/\$defs/")
                ref.startsWith("$extensionId#/\$defs/") -> ref.removePrefix("$extensionId#/\$defs/")
                ref.startsWith("#/\$defs/") -> ref.removePrefix("#/\$defs/")
                else -> error("Unsupported \$ref '$ref'")
            }
        if (name.isEmpty() || '/' in name || '~' in name) error("Unsupported \$ref '$ref'")
        return name
    }

    private fun reachesFunctionCall(name: String, seen: MutableSet<String>): Boolean {
        if (name == FUNCTION_CALL) return true
        val body = definitions[name] ?: return false
        if (!seen.add(name)) return false
        return refs(body).any { reachesFunctionCall(definitionName(it), seen) }
    }

    private fun refs(node: JsonElement): List<String> =
        when (node) {
            is JsonObject ->
                node.flatMap { (key, value) ->
                    if (key == REF && value is JsonPrimitive && value.isString)
                        listOf(value.content)
                    else refs(value)
                }
            is JsonArray -> node.flatMap(::refs)
            else -> emptyList()
        }

    private fun strings(element: JsonElement?): List<String> =
        (element as? JsonArray).orEmpty().map { it.jsonPrimitive.content }
}
