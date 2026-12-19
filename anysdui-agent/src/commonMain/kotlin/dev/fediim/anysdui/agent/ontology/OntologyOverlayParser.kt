package dev.fediim.anysdui.agent.ontology

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.composite.CompositeCheckResult
import dev.fediim.anysdui.agent.composite.CompositeDefinition
import dev.fediim.anysdui.agent.composite.CompositeLimits
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.validation.exceedsJsonDepth
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

private val OVERLAY_ENVELOPE_KEYS =
    setOf("version", "catalogId", "overrides", "catalogs", "archetypes")
private val OVERRIDE_KEYS =
    setOf("role", "traits", "addTraits", "removeTraits", "valueType", "paramOrder", "priority")
private val NON_UI_LITERAL_KEYS =
    setOf("@metadata", "@accessibility", "@checks", "\$event", "action", "event", "functionCall")

internal fun parseOverlayJson(raw: String, limits: AgentLimits): OntologyOverlay {
    val maxEcho = limits.maxEchoedValueChars
    if (raw.length > limits.maxCatalogFileChars) {
        throw OntologyLoadException(
            "Ontology overlay exceeds ${limits.maxCatalogFileChars} characters"
        )
    }
    if (exceedsJsonDepth(raw, limits.maxJsonDepth)) {
        throw OntologyLoadException(
            "Ontology overlay is nested deeper than ${limits.maxJsonDepth} levels"
        )
    }
    val parsed =
        try {
            Json.parseToJsonElement(raw)
        } catch (_: SerializationException) {
            throw OntologyLoadException("Ontology overlay is not valid JSON")
        } catch (_: IllegalArgumentException) {
            throw OntologyLoadException("Ontology overlay is not valid JSON")
        }
    if (parsed !is JsonObject) {
        throw OntologyLoadException("Ontology overlay must hold a JSON object")
    }
    parsed.keys
        .firstOrNull { it !in OVERLAY_ENVELOPE_KEYS }
        ?.let {
            throw OntologyLoadException(
                "Ontology overlay has unsupported key '${sanitizeEchoed(it, maxEcho)}'"
            )
        }
    val version = (parsed["version"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
    if (version != OntologyOverlay.SUPPORTED_VERSION.toLong()) {
        throw OntologyLoadException(
            "Ontology overlay version must be ${OntologyOverlay.SUPPORTED_VERSION}"
        )
    }

    val topCatalogId =
        if ("catalogId" in parsed) {
            strOf(parsed["catalogId"])?.takeIf { it.isNotBlank() }
                ?: throw OntologyLoadException(
                    "Ontology overlay catalogId must be a non-blank string"
                )
        } else null

    val catalogMap = LinkedHashMap<String, CatalogOverlay>()
    if ("overrides" in parsed && parsed["overrides"] !is JsonNull) {
        val rawOverrides =
            parsed["overrides"] as? JsonObject
                ?: throw OntologyLoadException("Ontology overlay 'overrides' must be a JSON object")
        val key = topCatalogId ?: OntologyOverlay.WILDCARD_CATALOG_KEY
        catalogMap[key] = CatalogOverlay(topCatalogId, parseOverridesMap(rawOverrides, maxEcho))
    }
    if ("catalogs" in parsed && parsed["catalogs"] !is JsonNull) {
        val rawCatalogs =
            parsed["catalogs"] as? JsonObject
                ?: throw OntologyLoadException("Ontology overlay 'catalogs' must be a JSON object")
        for ((catId, catElem) in rawCatalogs) {
            if (catId.isBlank()) {
                throw OntologyLoadException("Ontology overlay catalog key must not be blank")
            }
            val catObj =
                catElem as? JsonObject
                    ?: throw OntologyLoadException(
                        "Catalog overlay '${sanitizeEchoed(catId, maxEcho)}' must be a JSON object"
                    )
            val overridesElem = catObj["overrides"]
            val parsedOverrides =
                if (overridesElem != null && overridesElem !is JsonNull) {
                    val obj =
                        overridesElem as? JsonObject
                            ?: throw OntologyLoadException(
                                "Catalog overlay '${sanitizeEchoed(catId, maxEcho)}' overrides must be an object"
                            )
                    parseOverridesMap(obj, maxEcho)
                } else emptyMap()
            val prev = catalogMap[catId]
            catalogMap[catId] =
                if (prev == null) CatalogOverlay(catId, parsedOverrides)
                else {
                    val merged = LinkedHashMap<String, ComponentOverride>(prev.overrides)
                    for ((k, v) in parsedOverrides) {
                        val earlier = merged[k]
                        merged[k] = if (earlier != null) v.mergeOver(earlier) else v
                    }
                    CatalogOverlay(catId, merged)
                }
        }
    }

    val maxTotalOverrides = limits.maxComponentsPerSurface * 4
    if (catalogMap.values.sumOf { it.overrides.size } > maxTotalOverrides) {
        throw OntologyLoadException(
            "Ontology overlay exceeds $maxTotalOverrides component overrides"
        )
    }

    val archetypes = parseArchetypes(parsed["archetypes"], limits)
    return OntologyOverlay(OntologyOverlay.SUPPORTED_VERSION, catalogMap, archetypes)
}

private fun parseOverridesMap(obj: JsonObject, maxEcho: Int): Map<String, ComponentOverride> {
    val out = LinkedHashMap<String, ComponentOverride>(obj.size)
    for ((compName, valElem) in obj) {
        if (compName.isBlank()) {
            throw OntologyLoadException("Override component name must not be blank")
        }
        val entry =
            valElem as? JsonObject
                ?: throw OntologyLoadException(
                    "Override for '${sanitizeEchoed(compName, maxEcho)}' must be a JSON object"
                )
        entry.keys
            .firstOrNull { it !in OVERRIDE_KEYS }
            ?.let {
                throw OntologyLoadException(
                    "Override '${sanitizeEchoed(compName, maxEcho)}' has unsupported key '${sanitizeEchoed(it, maxEcho)}'"
                )
            }
        val role =
            if ("role" in entry && entry["role"] !is JsonNull) {
                val r = strOf(entry["role"])
                if (r == null || r !in VALID_OVERLAY_ROLES) {
                    throw OntologyLoadException(
                        "Override '${sanitizeEchoed(compName, maxEcho)}' has invalid role"
                    )
                }
                r
            } else null
        val valueType =
            if ("valueType" in entry && entry["valueType"] !is JsonNull) {
                val vt = strOf(entry["valueType"])
                if (vt == null || vt !in VALID_OVERLAY_VALUE_TYPES) {
                    throw OntologyLoadException(
                        "Override '${sanitizeEchoed(compName, maxEcho)}' has invalid valueType"
                    )
                }
                vt
            } else null
        val traits = parseStringArray(entry["traits"], "traits", compName, maxEcho)?.toSet()
        val addTraits =
            parseStringArray(entry["addTraits"], "addTraits", compName, maxEcho)?.toSet().orEmpty()
        val removeTraits =
            parseStringArray(entry["removeTraits"], "removeTraits", compName, maxEcho)
                ?.toSet()
                .orEmpty()
        val paramOrder = parseStringArray(entry["paramOrder"], "paramOrder", compName, maxEcho)
        val priority =
            if ("priority" in entry && entry["priority"] !is JsonNull) {
                val p = entry["priority"] as? JsonPrimitive
                val iv =
                    if (p != null && !p.isString && p.booleanOrNull == null) p.intOrNull else null
                iv
                    ?: throw OntologyLoadException(
                        "Override '${sanitizeEchoed(compName, maxEcho)}' priority must be an integer"
                    )
            } else null
        out[compName] =
            ComponentOverride(
                role,
                traits,
                addTraits,
                removeTraits,
                valueType,
                paramOrder,
                priority,
            )
    }
    return out
}

private fun parseStringArray(
    elem: JsonElement?,
    field: String,
    compName: String,
    maxEcho: Int,
): List<String>? {
    if (elem == null || elem is JsonNull) return null
    val arr =
        elem as? JsonArray
            ?: throw OntologyLoadException(
                "Override '${sanitizeEchoed(compName, maxEcho)}' $field must be an array of strings"
            )
    return arr.map { item ->
        strOf(item)?.takeIf { it.isNotEmpty() }
            ?: throw OntologyLoadException(
                "Override '${sanitizeEchoed(compName, maxEcho)}' $field entries must be non-empty strings"
            )
    }
}

private fun parseArchetypes(
    rawElem: JsonElement?,
    limits: AgentLimits,
): Map<String, CompositeDefinition> {
    if (rawElem == null || rawElem is JsonNull) return emptyMap()
    val maxEcho = limits.maxEchoedValueChars
    val compLimits = CompositeLimits.fromAgentLimits(limits)
    val rawDefs =
        when (rawElem) {
            is JsonObject ->
                rawElem.entries.map { (name, bodyElem) ->
                    val bodyObj =
                        bodyElem as? JsonObject
                            ?: throw OntologyLoadException(
                                "Archetype '${sanitizeEchoed(name, maxEcho)}' must be a JSON object"
                            )
                    val withName = LinkedHashMap<String, JsonElement>(bodyObj.size + 1)
                    withName["name"] = JsonPrimitive(name)
                    for ((k, v) in bodyObj) withName[k] = v
                    rewriteArchetypeKeys(JsonObject(withName), maxEcho)
                }
            is JsonArray ->
                rawElem.map { item ->
                    val obj =
                        item as? JsonObject
                            ?: throw OntologyLoadException("Archetype entries must be JSON objects")
                    rewriteArchetypeKeys(obj, maxEcho)
                }
            else ->
                throw OntologyLoadException(
                    "Ontology overlay 'archetypes' must be an object or array"
                )
        }
    if (rawDefs.isEmpty()) return emptyMap()
    if (rawDefs.size > compLimits.maxComposites) {
        throw OntologyLoadException(
            "Too many archetypes in ontology overlay (at most ${compLimits.maxComposites})"
        )
    }

    val ownNames = LinkedHashSet<String>(rawDefs.size)
    val stubNames = LinkedHashSet<String>()
    for (def in rawDefs) {
        strOf(def["name"])?.takeIf { it.isNotBlank() }?.let { ownNames.add(it) }
    }
    for (def in rawDefs) collectCompositeRefs(def, stubNames)
    stubNames.removeAll(ownNames)

    val combined = ArrayList<JsonObject>(rawDefs.size + stubNames.size)
    combined.addAll(rawDefs)
    for (extName in stubNames) {
        combined.add(
            JsonObject(
                mapOf(
                    "name" to JsonPrimitive(extName),
                    "body" to
                        JsonArray(
                            listOf(
                                JsonObject(
                                    mapOf(
                                        "id" to JsonPrimitive("root"),
                                        "component" to JsonPrimitive("Text"),
                                        "text" to JsonPrimitive("stub"),
                                    )
                                )
                            )
                        ),
                )
            )
        )
    }

    val checkLimits =
        if (stubNames.isEmpty()) compLimits
        else
            CompositeLimits(
                maxCompositeDepth = compLimits.maxCompositeDepth,
                maxComposites = maxOf(compLimits.maxComposites, combined.size),
                maxCompositeBytes = compLimits.maxCompositeBytes,
                maxComponents = compLimits.maxComponents,
                maxPayloadBytes = compLimits.maxPayloadBytes,
                maxIdChars = compLimits.maxIdChars,
                maxEchoedChars = compLimits.maxEchoedChars,
                maxJsonDepth = compLimits.maxJsonDepth,
            )
    val checked = CompositeRegistry.validate(combined, checkLimits)
    if (checked is CompositeCheckResult.Failed) {
        throw OntologyLoadException(checked.errors.first().message)
    }
    val ok = checked as CompositeCheckResult.Ok
    val out = LinkedHashMap<String, CompositeDefinition>(ownNames.size)
    for (name in ownNames) {
        ok.registry.definitions[name]?.let { out[name] = it }
    }
    return out
}

internal fun rewriteArchetypeKeys(defObj: JsonObject, maxEcho: Int): JsonObject =
    transformJsonIteratively(defObj) { obj ->
        val hasDollarArch = "\$archetype" in obj
        val hasPlainArch = "archetype" in obj
        if (!hasDollarArch && !hasPlainArch) return@transformJsonIteratively obj
        if (hasDollarArch && hasPlainArch) {
            throw OntologyLoadException(
                "Archetype node cannot declare both archetype and \$archetype"
            )
        }
        if ("component" in obj || "composite" in obj || "\$composite" in obj) {
            throw OntologyLoadException(
                "Archetype node '${sanitizeEchoed(strOf(obj["\$archetype"] ?: obj["archetype"]).orEmpty(), maxEcho)}' cannot also declare component or composite"
            )
        }
        val rebuilt = LinkedHashMap<String, JsonElement>(obj.size)
        for ((k, v) in obj) {
            when (k) {
                "\$archetype" -> rebuilt["\$composite"] = v
                "archetype" -> rebuilt["composite"] = v
                else -> rebuilt[k] = v
            }
        }
        JsonObject(rebuilt)
    }
        as JsonObject

private fun transformJsonIteratively(
    root: JsonElement,
    onObject: (JsonObject) -> JsonObject,
): JsonElement {
    class Frame(
        val src: JsonElement,
        val skip: Boolean,
        var expanded: Boolean = false,
        var out: JsonElement? = null,
    ) {
        val children = ArrayList<Pair<String?, Int>>()
    }
    val frames = ArrayList<Frame>(32)
    frames.add(Frame(root, skip = false))
    val stack = ArrayDeque<Int>()
    stack.addLast(0)
    while (stack.isNotEmpty()) {
        val idx = stack.removeLast()
        val f = frames[idx]
        if (!f.expanded) {
            f.expanded = true
            stack.addLast(idx)
            when (val src = f.src) {
                is JsonObject -> {
                    val isInst =
                        "composite" in src ||
                            "\$composite" in src ||
                            "archetype" in src ||
                            "\$archetype" in src
                    for ((k, v) in src) {
                        if (v is JsonPrimitive) continue
                        val childSkip =
                            f.skip || k in NON_UI_LITERAL_KEYS || (isInst && k == "props")
                        val cIdx = frames.size
                        frames.add(Frame(v, skip = childSkip))
                        f.children.add(k to cIdx)
                    }
                }
                is JsonArray -> {
                    for (item in src) {
                        if (item is JsonPrimitive) {
                            f.children.add(null to -1)
                        } else {
                            val cIdx = frames.size
                            frames.add(Frame(item, skip = f.skip))
                            f.children.add(null to cIdx)
                        }
                    }
                }
                else -> Unit
            }
            for (i in f.children.indices.reversed()) {
                val cIdx = f.children[i].second
                if (cIdx >= 0) stack.addLast(cIdx)
            }
        } else {
            f.out =
                when (val src = f.src) {
                    is JsonObject -> {
                        val map = LinkedHashMap<String, JsonElement>(src.size)
                        val childMap = f.children.associate { (k, cIdx) -> k to frames[cIdx].out }
                        for ((k, v) in src) map[k] = childMap[k] ?: v
                        val raw = JsonObject(map)
                        if (f.skip) raw else onObject(raw)
                    }
                    is JsonArray -> {
                        var pos = 0
                        JsonArray(
                            src.map { item ->
                                val cIdx = f.children.getOrNull(pos++)?.second ?: -1
                                if (cIdx >= 0) frames[cIdx].out ?: item else item
                            }
                        )
                    }
                    else -> src
                }
        }
    }
    return frames[0].out ?: root
}

private fun collectCompositeRefs(root: JsonObject, out: MutableSet<String>) {
    val stack = ArrayDeque<JsonElement>()
    stack.addLast(root)
    while (stack.isNotEmpty()) {
        when (val el = stack.removeLast()) {
            is JsonObject -> {
                strOf(el["\$composite"] ?: el["composite"])
                    ?.takeIf { it.isNotBlank() }
                    ?.let {
                        out.add(it)
                    }
                for (v in el.values) if (v !is JsonPrimitive) stack.addLast(v)
            }
            is JsonArray -> for (v in el) if (v !is JsonPrimitive) stack.addLast(v)
            else -> Unit
        }
    }
}

internal fun definitionToJsonObject(def: CompositeDefinition): JsonObject {
    val orderedBody =
        buildList(def.body.size) {
            def.body.firstOrNull { strOf(it["id"]) == def.rootId }?.let(::add)
            for (node in def.body) {
                if (strOf(node["id"]) != def.rootId) add(node)
            }
        }
    val map = LinkedHashMap<String, JsonElement>(6)
    map["name"] = JsonPrimitive(def.name)
    if (def.description != null) map["description"] = JsonPrimitive(def.description)
    if (def.ontology != null) {
        val ont = LinkedHashMap<String, JsonElement>(2)
        def.ontology.role?.let { ont["role"] = JsonPrimitive(it) }
        if (def.ontology.traits.isNotEmpty()) {
            ont["traits"] = JsonArray(def.ontology.traits.map(::JsonPrimitive))
        }
        map["ontology"] = JsonObject(ont)
    }
    if (def.properties.isNotEmpty()) {
        map["properties"] =
            JsonArray(
                def.properties.values.map { p ->
                    val pm = LinkedHashMap<String, JsonElement>(5)
                    pm["name"] = JsonPrimitive(p.name)
                    pm["type"] = JsonPrimitive(p.type.name)
                    p.default?.let { pm["default"] = it }
                    p.variantOptions?.let { opts ->
                        pm["variantOptions"] = JsonArray(opts.map(::JsonPrimitive))
                    }
                    p.description?.let { pm["description"] = JsonPrimitive(it) }
                    JsonObject(pm)
                }
            )
    }
    map["body"] = JsonArray(orderedBody)
    return JsonObject(map)
}

private fun strOf(el: JsonElement?): String? =
    (el as? JsonPrimitive)?.takeIf { it.isString }?.content
