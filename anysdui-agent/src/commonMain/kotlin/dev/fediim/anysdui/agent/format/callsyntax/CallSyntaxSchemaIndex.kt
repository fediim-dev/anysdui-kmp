package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.checkedValidator
import dev.fediim.anysdui.agent.compile.CatalogSchemaIndex
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.agent.ontology.OntologyReasoner
import dev.fediim.anysdui.agent.validation.STRUCTURAL_KEYS
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.agent.validation.typeOf
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.catalog.ComponentOntology
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * Schema, `$defs`, and ontology index driving schema-driven positional lowering, slot selection,
 * token coercion, and pre-normalization validation across arbitrary KSP and custom catalogs.
 */
internal class CallSyntaxSchemaIndex(
    val catalogs: List<RcCatalog>,
    baseComposites: CompositeRegistry = CompositeRegistry.EMPTY,
    val limits: AgentLimits = AgentLimits(),
    ontologyOverlays: List<OntologyOverlay> = emptyList(),
    val referencedDocuments: Map<String, JsonObject> = emptyMap(),
) {
    val mergedOverlay: OntologyOverlay =
        ontologyOverlays.fold(OntologyOverlay.EMPTY) { acc, item -> acc.merge(item, limits) }

    val compositeRegistry: CompositeRegistry =
        mergedOverlay.toCompositeRegistry(baseComposites, limits)

    val validators: List<CatalogValidator> = catalogs.map { checkedValidator(it, limits) }
    val validatorsById: Map<String, CatalogValidator> = validators.associateBy { it.catalogId }
    val catalogsById: Map<String, RcCatalog> = catalogs.associateBy { it.catalogId }
    val defaultCatalogId: String? = catalogs.firstOrNull()?.catalogId
    val reasoner: OntologyReasoner =
        OntologyReasoner.fromValidators(validators, limits, mergedOverlay)
    val baseIndex: CatalogSchemaIndex =
        CatalogSchemaIndex(validatorsById, defaultCatalogId, reasoner, limits)

    private val paramOrderCache = HashMap<Pair<String, String>, List<String>>()
    private val displayCache = HashMap<String, Pair<String, String>?>()
    private val verticalContainerCache = HashMap<String, String?>()

    fun resolveCatalogId(componentName: String?, preferredCatalogId: String?): String? =
        baseIndex.resolveComponentCatalog(emptyObj, componentName, preferredCatalogId)

    fun definitionOf(
        catalogId: String?,
        componentName: String,
    ): CatalogValidator.ComponentDefinition? = baseIndex.definitionOf(catalogId, componentName)

    fun ontologyOf(catalogId: String?, componentName: String): ComponentOntology =
        reasoner.ontologyOf(componentName, catalogId)

    fun isPreferred(catalogId: String?, componentName: String): Boolean {
        val raw =
            catalogId?.let { catalogsById[it]?.components?.get(componentName) } ?: return false
        return (raw["x-preferred"] as? JsonPrimitive)?.booleanOrNull == true
    }

    /**
     * Ordered parameter list for positional arguments and decompilation: declared ontology
     * `paramOrder` first (with any remaining schema properties appended deterministically), falling
     * back on unannotated catalogs to `required` schema properties (excluding structural keys &
     * `modifier`) followed by remaining optional properties (excluding structural keys &
     * `modifier`).
     */
    fun orderedParams(catalogId: String?, componentName: String): List<String> {
        val cid = catalogId ?: return emptyList()
        return paramOrderCache.getOrPut(cid to componentName) {
            val def = definitionOf(cid, componentName) ?: return@getOrPut emptyList()
            val excluded = STRUCTURAL_KEYS + "modifier"
            val ontology = ontologyOf(cid, componentName)
            val validProps = def.properties.keys
            val out = ArrayList<String>(validProps.size)
            val seen = HashSet<String>(validProps.size)
            for (param in ontology.paramOrder) {
                if (param in validProps && param !in excluded && seen.add(param)) {
                    out.add(param)
                }
            }
            for (req in def.required) {
                if (req in validProps && req !in excluded && seen.add(req)) {
                    out.add(req)
                }
            }
            for (prop in validProps) {
                if (prop !in excluded && seen.add(prop)) {
                    out.add(prop)
                }
            }
            out
        }
    }

    fun childSlotsOf(catalogId: String?, componentName: String): List<Pair<String, String>> {
        val def = definitionOf(catalogId, componentName) ?: return emptyList()
        val order = orderedParams(catalogId, componentName)
        val orderedKeys = LinkedHashSet<String>(order.size + def.properties.size)
        orderedKeys.addAll(order)
        orderedKeys.addAll(def.properties.keys)
        val out = ArrayList<Pair<String, String>>()
        for (prop in orderedKeys) {
            val kind = baseIndex.slotKindOf(catalogId, componentName, prop) ?: continue
            out.add(prop to kind)
        }
        return out
    }

    /**
     * Picks the unfilled child slot that receives a trailing `{ ... }` body block. Named slot
     * arguments (such as `trigger = { ... }` on `Modal`) are bound before calling this helper;
     * among remaining unfilled child slots, canonical body names (`children`, `content`, `child`,
     * `body`, `items`) take priority ahead of auxiliary/trigger slots.
     */
    fun trailingBodySlot(
        catalogId: String?,
        componentName: String,
        alreadyBoundProps: Set<String>,
    ): Pair<String, String>? {
        val unfilled =
            childSlotsOf(catalogId, componentName).filter { (prop, _) ->
                prop !in alreadyBoundProps
            }
        if (unfilled.isEmpty()) return null
        val requiredSet = definitionOf(catalogId, componentName)?.required.orEmpty()
        val requiredUnfilled = unfilled.filter { (prop, _) -> prop in requiredSet }
        val pool = requiredUnfilled.ifEmpty { unfilled }
        for (preferredName in BODY_SLOT_PRIORITY) {
            pool
                .firstOrNull { (prop, _) -> prop == preferredName }
                ?.let {
                    return it
                }
        }
        return pool.first()
    }

    fun defaultVerticalContainer(catalogId: String?): String? {
        val cid = catalogId ?: return null
        return verticalContainerCache.getOrPut(cid) {
            fun hasChildList(name: String): Boolean =
                childSlotsOf(cid, name).any { it.second == "ChildList" }

            val withVertical =
                reasoner
                    .resolveRole(
                        role = "container",
                        catalogId = cid,
                        requiredTraits = setOf("vertical_container", "has_children"),
                    )
                    .filter(::hasChildList)
            val candidates = withVertical.ifEmpty {
                reasoner
                    .resolveRole("container", cid, requiredTraits = setOf("has_children"))
                    .filter { "horizontal_container" !in ontologyOf(cid, it).traits }
                    .filter(::hasChildList)
            }
            candidates.firstOrNull { isPreferred(cid, it) }
                ?: candidates.firstOrNull()
                ?: reasoner.resolveRole("container", cid).firstOrNull(::hasChildList)
        }
    }

    /**
     * Selects the catalog's display component (ontology `role == "display"` whose schema defines a
     * string/`DynamicString` primary or required property) without hardcoding `"Text"` or assuming
     * a specific trait like `"plain_text"`.
     */
    fun displayComponent(catalogId: String?): Pair<String, String>? {
        val cid = catalogId ?: return null
        return displayCache.getOrPut(cid) {
            val displayCandidates = reasoner.resolveRole("display", cid)
            val scored = displayCandidates.mapNotNull { name ->
                val stringProp = primaryStringProp(cid, name) ?: return@mapNotNull null
                val pref = if (isPreferred(cid, name)) 0 else 1
                val reqCount =
                    definitionOf(cid, name)?.required?.count { it !in STRUCTURAL_KEYS } ?: 99
                Triple(name, stringProp, pref * 100 + reqCount)
            }
            val best = scored.minByOrNull { it.third } ?: return@getOrPut null
            best.first to best.second
        }
    }

    fun primaryStringProp(catalogId: String?, componentName: String): String? {
        val def = definitionOf(catalogId, componentName) ?: return null
        val ordered = orderedParams(catalogId, componentName)
        for (prop in ordered) {
            if (isStringLikeProperty(catalogId, def.properties[prop])) return prop
        }
        return null
    }

    fun resolveRef(
        catalogId: String?,
        ref: String?,
        ownerDoc: JsonObject? = null,
    ): JsonObject? = resolveRefWithDoc(catalogId, ref, ownerDoc)?.first

    fun resolveRefWithDoc(
        catalogId: String?,
        ref: String?,
        ownerDoc: JsonObject? = null,
    ): Pair<JsonObject, JsonObject?>? {
        if (ref == null) return null
        var currentRef: String? = ref
        var currentCatalogId = catalogId
        var currentDoc: JsonObject? = ownerDoc
        val visited = HashSet<String>()
        for (step in 0 until limits.maxJsonDepth) {
            val r = currentRef ?: return null
            if (!visited.add("${currentCatalogId.orEmpty()}::$r")) return null
            val (target, nextDoc, nextCat) =
                resolveSingleRef(currentCatalogId, currentDoc, r) ?: return null
            currentDoc = nextDoc
            currentCatalogId = nextCat
            val nested = stringOf(target["\$ref"]) ?: return target to currentDoc
            currentRef = nested
        }
        return null
    }

    private fun resolveSingleRef(
        catalogId: String?,
        ownerDoc: JsonObject?,
        ref: String,
    ): Triple<JsonObject, JsonObject?, String?>? {
        val defsPrefix = "#/\$defs/"
        if (ref.startsWith(defsPrefix)) {
            val key = ref.removePrefix(defsPrefix)
            if (ownerDoc != null) {
                val defs = ownerDoc["\$defs"] as? JsonObject
                (defs?.get(key) as? JsonObject)?.let {
                    return Triple(it, ownerDoc, catalogId)
                }
            }
            val cat = catalogId?.let { catalogsById[it] } ?: return null
            val target = cat.definitions[key] as? JsonObject ?: return null
            return Triple(target, null, catalogId)
        }
        val hashIdx = ref.indexOf("#/\$defs/")
        if (hashIdx > 0) {
            val docName = ref.substring(0, hashIdx)
            val key = ref.substring(hashIdx + defsPrefix.length)
            val doc = referencedDocuments[docName] ?: return null
            val defs = doc["\$defs"] as? JsonObject ?: return null
            val target = defs[key] as? JsonObject ?: return null
            return Triple(target, doc, null)
        }
        return null
    }

    fun unwrapPropertySchema(
        catalogId: String?,
        propDef: CatalogValidator.PropertyDefinition?,
    ): JsonObject? = unwrapPropertySchemaWithDoc(catalogId, propDef)?.first

    fun unwrapPropertySchemaWithDoc(
        catalogId: String?,
        propDef: CatalogValidator.PropertyDefinition?,
    ): Pair<JsonObject, JsonObject?>? {
        if (propDef == null) return null
        propDef.ref?.let { ref ->
            resolveRefWithDoc(catalogId, ref)?.let {
                return it
            }
        }
        return propDef.schema?.let { it to null }
    }

    fun isStringLikeProperty(
        catalogId: String?,
        propDef: CatalogValidator.PropertyDefinition?,
    ): Boolean {
        val ref = propDef?.ref
        if (ref != null && typeOf(ref) in STRING_REF_TYPES) return true
        val schema = unwrapPropertySchema(catalogId, propDef) ?: return false
        if (stringOf(schema["type"]) == "string") return true
        val branches =
            (schema["oneOf"] as? JsonArray ?: schema["anyOf"] as? JsonArray) ?: return false
        return branches.any { el ->
            val obj = el as? JsonObject ?: return@any false
            stringOf(obj["type"]) == "string"
        }
    }

    /**
     * Resolves enum / `$defs` typed token wrapper (`{"type": {"const": tag}, "value": ...}`) for a
     * scalar literal ([rawString] or identifier [identParts]) against [schema]. Returns `null` when
     * the value fits no typed wrapper or contradicts a closed `enum`.
     */
    fun matchTokenOrEnum(
        catalogId: String?,
        schema: JsonObject?,
        identParts: List<String>?,
        rawString: String?,
        ownerDoc: JsonObject? = null,
    ): TokenMatch {
        if (schema == null) return TokenMatch.Direct
        val resolvedPair =
            stringOf(schema["\$ref"])?.let { resolveRefWithDoc(catalogId, it, ownerDoc) }
                ?: (schema to ownerDoc)
        val candidatesWithDocs =
            collectBranchesWithDocs(catalogId, resolvedPair.first, resolvedPair.second)
        val candidates = candidatesWithDocs.map { it.first }

        val rawCandidate = identParts?.last() ?: rawString ?: return TokenMatch.Direct
        // 1. Direct string enum branch check
        val hasPlainString = candidates.any { stringOf(it["type"]) == "string" && "enum" !in it }
        val enumValues =
            candidates
                .flatMap { (it["enum"] as? JsonArray).orEmpty().mapNotNull { e -> stringOf(e) } }
                .distinct()

        // 2. Typed token object `{type: {const: tag}, value: ...}`
        val tokenBranches = candidatesWithDocs.mapNotNull { (branch, branchDoc) ->
            val props = branch["properties"] as? JsonObject ?: return@mapNotNull null
            val typeConst =
                stringOf((props["type"] as? JsonObject)?.get("const")) ?: return@mapNotNull null
            val valSchema = props["value"] as? JsonObject ?: return@mapNotNull null
            Triple(typeConst, valSchema, branchDoc)
        }

        if (tokenBranches.isNotEmpty()) {
            for ((tag, valSchema, branchDoc) in tokenBranches) {
                val matchedVal =
                    matchTokenInnerValue(
                        catalogId = catalogId,
                        valSchema = valSchema,
                        candidate = rawCandidate,
                        isIdent = identParts != null,
                        ownerDoc = branchDoc,
                    )
                if (matchedVal != null) {
                    return TokenMatch.Coerced(
                        JsonObject(mapOf("type" to JsonPrimitive(tag), "value" to matchedVal))
                    )
                }
            }
            if (!hasPlainString && enumValues.isEmpty()) {
                return TokenMatch.Rejected
            }
        }

        if (enumValues.isNotEmpty()) {
            val matched = findCaseInsensitiveMatch(enumValues, rawCandidate)
            if (matched != null) return TokenMatch.Coerced(JsonPrimitive(matched))
            if (identParts != null && !hasPlainString) return TokenMatch.Rejected
            if (rawString != null && !hasPlainString) return TokenMatch.Rejected
        }

        return TokenMatch.Direct
    }

    private fun matchTokenInnerValue(
        catalogId: String?,
        valSchema: JsonObject,
        candidate: String,
        isIdent: Boolean,
        ownerDoc: JsonObject? = null,
    ): JsonElement? {
        val branches = collectBranches(catalogId, valSchema, ownerDoc)
        val enums =
            branches
                .flatMap { (it["enum"] as? JsonArray).orEmpty().mapNotNull { e -> stringOf(e) } }
                .distinct()
        if (enums.isNotEmpty()) {
            findCaseInsensitiveMatch(enums, candidate)?.let {
                return JsonPrimitive(it)
            }
        }
        val patterns = branches.mapNotNull { stringOf(it["pattern"]) }
        for (pattern in patterns) {
            if (Regex(pattern).matches(candidate)) return JsonPrimitive(candidate)
        }
        if (enums.isEmpty() && patterns.isEmpty()) {
            val resolvedInner =
                stringOf(valSchema["\$ref"])?.let { resolveRef(catalogId, it, ownerDoc) }
                    ?: valSchema
            val typeStr = stringOf(resolvedInner["type"])
            if (typeStr == "string" && (!isIdent || candidate.isNotEmpty())) {
                val lowered = candidate.replaceFirstChar { it.lowercaseChar() }
                return JsonPrimitive(if (isIdent) lowered else candidate)
            }
        }
        return null
    }

    fun collectBranches(
        catalogId: String?,
        schema: JsonObject,
        ownerDoc: JsonObject? = null,
    ): List<JsonObject> = collectBranchesWithDocs(catalogId, schema, ownerDoc).map { it.first }

    fun collectBranchesWithDocs(
        catalogId: String?,
        schema: JsonObject,
        ownerDoc: JsonObject? = null,
    ): List<Pair<JsonObject, JsonObject?>> {
        val out = ArrayList<Pair<JsonObject, JsonObject?>>(4)
        val queue = ArrayDeque<Pair<JsonObject, JsonObject?>>(4)
        val seen = HashSet<JsonObject>()
        queue.addLast(schema to ownerDoc)
        while (queue.isNotEmpty() && out.size < 64) {
            val (cur, curDoc) = queue.removeFirst()
            if (!seen.add(cur)) continue
            val ref = stringOf(cur["\$ref"])
            if (ref != null) {
                resolveRefWithDoc(catalogId, ref, curDoc)?.let { queue.addLast(it) }
                continue
            }
            val oneOf = cur["oneOf"] as? JsonArray
            val anyOf = cur["anyOf"] as? JsonArray
            val hasSchemaBody = "properties" in cur || "enum" in cur || "const" in cur
            if (hasSchemaBody || (oneOf == null && anyOf == null)) {
                out.add(cur to curDoc)
                continue
            }
            if (oneOf != null) {
                for (el in oneOf) (el as? JsonObject)?.let { queue.addLast(it to curDoc) }
            }
            if (anyOf != null) {
                for (el in anyOf) (el as? JsonObject)?.let { queue.addLast(it to curDoc) }
            }
        }
        return out
    }

    private fun findCaseInsensitiveMatch(options: List<String>, candidate: String): String? {
        options
            .firstOrNull { it == candidate }
            ?.let {
                return it
            }
        val camel = candidate.replaceFirstChar { it.lowercaseChar() }
        options
            .firstOrNull { it == camel }
            ?.let {
                return it
            }
        return options.firstOrNull { it.equals(candidate, ignoreCase = true) }
    }

    sealed interface TokenMatch {
        data object Direct : TokenMatch

        data class Coerced(val element: JsonElement) : TokenMatch

        data object Rejected : TokenMatch
    }

    private val emptyObj = JsonObject(emptyMap())

    companion object {
        private val BODY_SLOT_PRIORITY = listOf("children", "content", "child", "body", "items")
        private val STRING_REF_TYPES = setOf("DynamicString", "String")
    }
}
