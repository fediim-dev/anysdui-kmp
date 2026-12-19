package dev.fediim.anysdui.agent.compile

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.checkedValidator
import dev.fediim.anysdui.agent.composite.CompositeRegistry
import dev.fediim.anysdui.agent.format.tsx.TsxAstParser
import dev.fediim.anysdui.agent.format.tsx.TsxElement
import dev.fediim.anysdui.agent.format.tsx.TsxExprChild
import dev.fediim.anysdui.agent.format.tsx.TsxFragment
import dev.fediim.anysdui.agent.format.tsx.TsxNode
import dev.fediim.anysdui.agent.format.tsx.TsxText
import dev.fediim.anysdui.agent.format.tsx.TsxValue
import dev.fediim.anysdui.agent.format.tsx.flattenTsxNodes
import dev.fediim.anysdui.agent.format.tsx.lowerTsxStaticValue
import dev.fediim.anysdui.agent.ontology.OntologyOverlay
import dev.fediim.anysdui.agent.ontology.OntologyReasoner
import dev.fediim.anysdui.agent.validation.ModelErrorKind
import dev.fediim.anysdui.agent.validation.SLOT_TYPES
import dev.fediim.anysdui.agent.validation.typeOf
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Pure-Kotlin, zero-JS-eval compiler lowering static declarative TSX into Nested Structure IR and
 * `STRICT`-validated A2UI v1.0 wire messages.
 *
 * [Invariant] Traversal is strictly iterative (zero recursion) and shares a cached
 * [StructureCompiler] across calls for sub-2 ms p95 latency on 100-node surfaces. All rejections
 * throw a cause-free [StructureCompileException] with sanitized diagnostics.
 */
class TsxToIrCompiler(
    catalogs: List<RcCatalog>,
    private val compositeRegistry: CompositeRegistry = CompositeRegistry.EMPTY,
    private val limits: AgentLimits = AgentLimits(),
    ontologyOverlay: OntologyOverlay = OntologyOverlay.EMPTY,
) {
    /** 3-arg compatibility constructor without an overlay. reversible · confirm at the tag gate */
    constructor(
        catalogs: List<RcCatalog>,
        compositeRegistry: CompositeRegistry = CompositeRegistry.EMPTY,
        limits: AgentLimits = AgentLimits(),
    ) : this(catalogs, compositeRegistry, limits, OntologyOverlay.EMPTY)

    private val structureCompiler =
        StructureCompiler(catalogs, compositeRegistry, limits, ontologyOverlay)
    private val schemaIndex: CatalogSchemaIndex
    private val astParser = TsxAstParser(limits)
    private val slotPairCache = HashMap<String?, HashMap<String, Pair<String?, String?>>>()
    private val catalogLookupCache = HashMap<String?, HashMap<String, String?>>()
    private val emptyObj = JsonObject(emptyMap())

    init {
        val catalogList = catalogs.toList()
        val validators = catalogList.map { checkedValidator(it, limits) }
        schemaIndex =
            CatalogSchemaIndex(
                validatorsById = validators.associateBy { it.catalogId },
                defaultCatalogId = catalogList.first().catalogId,
                reasoner = OntologyReasoner.fromValidators(validators, limits, ontologyOverlay),
                limits = limits,
            )
    }

    /**
     * Parses and lowers static [tsx] into a Nested Structure IR [JsonObject] without running wire
     * emission, resolving `const` bindings, fragments, `Child`/`ChildList` slots, and `.map(...)`
     * templates.
     *
     * @throws StructureCompileException when TSX syntax, JS-exclusion guards, limits, or slot rules
     *   fail.
     */
    private var activeStaticBudget = IntArray(1)

    fun toStructureIr(
        tsx: String,
        options: StructureCompileOptions = StructureCompileOptions(),
    ): JsonObject {
        activeStaticBudget = IntArray(1)
        val doc = astParser.parse(tsx)
        val rootNode = unwrapSingleRoot(doc.root)
        return when (rootNode.tag) {
            "Surface" -> lowerSurface(rootNode, options)
            "Edit" -> lowerEdit(rootNode, options)
            else -> lowerBareComponent(rootNode, options)
        }
    }

    /**
     * Lowers [tsx] into Structure IR and compiles it via the cached [StructureCompiler] under
     * [options], returning `STRICT`-validated A2UI wire messages.
     *
     * @throws StructureCompileException when TSX lowering or `STRICT` compilation fails.
     */
    fun compile(
        tsx: String,
        options: StructureCompileOptions = StructureCompileOptions(),
    ): StructureCompileResult {
        val ir = toStructureIr(tsx, options)
        val effectiveOptions =
            if (ir.containsKey("upsert") && options.mode != StructureCompileMode.EDIT) {
                options.copy(mode = StructureCompileMode.EDIT)
            } else {
                options
            }
        return structureCompiler.compileInternal(ir, effectiveOptions, skipBoundsCheck = true)
    }

    private fun unwrapSingleRoot(node: TsxNode): TsxElement =
        when (node) {
            is TsxElement -> node
            is TsxFragment -> {
                val elems = flattenTsxNodes(node.children).filterIsInstance<TsxElement>()
                if (elems.size != 1) {
                    compileError("/", "root TSX fragment must contain exactly one element", limits)
                }
                elems.single()
            }
            else -> compileError("/", "TSX root must be a JSX element", limits)
        }

    private fun lowerSurface(surface: TsxElement, options: StructureCompileOptions): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(4)
        val surfaceId =
            options.surfaceId
                ?: (surface.attrs["surfaceId"] as? TsxValue.Str)?.value
                ?: compileError(
                    "/surfaceId",
                    "Surface requires a string surfaceId",
                    limits,
                    ModelErrorKind.MISSING_REQUIRED,
                )
        val catalogId =
            options.catalogId
                ?: (surface.attrs["catalogId"] as? TsxValue.Str)?.value
                ?: schemaIndex.defaultCatalogId
        out["surfaceId"] = JsonPrimitive(surfaceId)
        if (catalogId != null) out["catalogId"] = JsonPrimitive(catalogId)
        surface.attrs["dataModel"]?.let { out["dataModel"] = lowerStaticValue(it) }

        val children = flattenTsxNodes(surface.children)
        val rootElems = children.filterIsInstance<TsxElement>()
        if (rootElems.size != 1 || children.size != 1) {
            compileError("/root", "<Surface> must wrap exactly one root component element", limits)
        }
        out["root"] = lowerElementIterative(rootElems.single(), catalogId)
        return JsonObject(out)
    }

    private fun lowerEdit(edit: TsxElement, options: StructureCompileOptions): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(4)
        val surfaceId =
            options.surfaceId
                ?: (edit.attrs["surfaceId"] as? TsxValue.Str)?.value
                ?: compileError(
                    "/surfaceId",
                    "Edit requires a string surfaceId",
                    limits,
                    ModelErrorKind.MISSING_REQUIRED,
                )
        out["surfaceId"] = JsonPrimitive(surfaceId)
        val surfaceCatalog = options.catalogId ?: schemaIndex.defaultCatalogId
        edit.attrs["deleteIds"]?.let { out["deleteIds"] = lowerStaticValue(it) }
        edit.attrs["dataModel"]?.let { out["dataModel"] = lowerStaticValue(it) }

        val children = flattenTsxNodes(edit.children)
        if (children.any { it !is TsxElement }) {
            compileError("/upsert", "<Edit> children must be component elements", limits)
        }
        val upserts =
            children.filterIsInstance<TsxElement>().map {
                lowerElementIterative(it, surfaceCatalog)
            }
        out["upsert"] = JsonArray(upserts)
        return JsonObject(out)
    }

    private fun lowerBareComponent(elem: TsxElement, options: StructureCompileOptions): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(4)
        options.surfaceId?.let { out["surfaceId"] = JsonPrimitive(it) }
        options.catalogId?.let { out["catalogId"] = JsonPrimitive(it) }
        val lowered = lowerElementIterative(elem, options.catalogId ?: schemaIndex.defaultCatalogId)
        if (options.mode == StructureCompileMode.EDIT) {
            out["upsert"] = JsonArray(listOf(lowered))
        } else {
            out["root"] = lowered
        }
        return JsonObject(out)
    }

    private class LowerFrame(
        val elem: TsxElement,
        val catalogId: String?,
        var expanded: Boolean = false,
    )

    private fun lowerElementIterative(rootElem: TsxElement, surfaceCatalogId: String?): JsonObject {
        val stack = ArrayDeque<LowerFrame>(16)
        val results = HashMap<TsxElement, JsonObject>(32)
        var componentCount = 0
        stack.addLast(LowerFrame(rootElem, resolveElementCatalog(rootElem, surfaceCatalogId)))

        while (stack.isNotEmpty()) {
            val frame = stack.last()
            val elem = frame.elem
            if (!frame.expanded) {
                frame.expanded = true
                if (++componentCount > limits.maxComponentsPerSurface) {
                    compileError(
                        "/",
                        "TSX component count exceeds maxComponentsPerSurface (${limits.maxComponentsPerSurface})",
                        limits,
                    )
                }
                val kids = flattenTsxNodes(elem.children)
                for (i in kids.indices) {
                    when (val child = kids[i]) {
                        is TsxElement ->
                            stack.addLast(
                                LowerFrame(child, resolveElementCatalog(child, frame.catalogId))
                            )
                        is TsxExprChild -> {
                            val tpl = child.value as? TsxValue.MapTemplate
                            if (tpl != null)
                                stack.addLast(
                                    LowerFrame(
                                        tpl.body,
                                        resolveElementCatalog(tpl.body, frame.catalogId),
                                    )
                                )
                        }
                        else -> Unit
                    }
                }
            } else {
                stack.removeLast()
                results[elem] = assembleElementNode(elem, frame.catalogId, results)
            }
        }
        return results.getValue(rootElem)
    }

    private fun resolveElementCatalog(elem: TsxElement, fallbackCatalogId: String?): String? {
        val explicit =
            (elem.attrs["catalogId"] as? TsxValue.Str)?.value
                ?: (elem.attrs["@catalogId"] as? TsxValue.Str)?.value
        if (explicit != null) return explicit
        if (elem.tag == "Role" || elem.tag in compositeRegistry.definitions)
            return fallbackCatalogId
        val byTag = catalogLookupCache.getOrPut(fallbackCatalogId) { HashMap() }
        if (elem.tag in byTag) return byTag[elem.tag]
        return schemaIndex.resolveComponentCatalog(emptyObj, elem.tag, fallbackCatalogId).also {
            byTag[elem.tag] = it
        }
    }

    private fun assembleElementNode(
        elem: TsxElement,
        effectiveCatalog: String?,
        childResults: Map<TsxElement, JsonObject>,
    ): JsonObject {
        val compositeAttr = (elem.attrs["\$composite"] as? TsxValue.Str)?.value
        val compositeName = compositeAttr ?: elem.tag.takeIf { it in compositeRegistry.definitions }
        if (compositeName != null) return assembleCompositeNode(elem, compositeName, childResults)

        val isRole = elem.tag == "Role"
        val out = LinkedHashMap<String, JsonElement>(elem.attrs.size + 4)

        val resolvedCompName =
            if (isRole) {
                val roleStr =
                    (elem.attrs["\$role"] as? TsxValue.Str)?.value
                        ?: compileError("/", "<Role> requires string \$role attribute", limits)
                out["\$role"] = JsonPrimitive(roleStr)
                schemaIndex.resolveRoleComponent(roleStr, effectiveCatalog, "/", emptyObj)
            } else {
                out["component"] = JsonPrimitive(elem.tag)
                elem.tag
            }

        val def = schemaIndex.definitionOf(effectiveCatalog, resolvedCompName)
        val defProps = def?.properties.orEmpty()

        for ((k, v) in elem.attrs) {
            if (isRole && k == "\$role") continue
            val outKey =
                when (k) {
                    "accessibility" ->
                        if ("accessibility" in defProps) "accessibility" else "@accessibility"
                    "checks" -> if ("checks" in defProps) "checks" else "@checks"
                    else -> k
                }
            out[outKey] = if (v is TsxValue.Str) JsonPrimitive(v.value) else lowerStaticValue(v)
        }

        applyChildrenToNode(elem, out, def, resolvedCompName, effectiveCatalog, childResults)
        return JsonObject(out)
    }

    private fun assembleCompositeNode(
        elem: TsxElement,
        compositeName: String,
        childResults: Map<TsxElement, JsonObject>,
    ): JsonObject {
        val out = LinkedHashMap<String, JsonElement>(4)
        out["\$composite"] = JsonPrimitive(compositeName)
        val props = LinkedHashMap<String, JsonElement>()
        for ((k, v) in elem.attrs) {
            if (k == "\$composite") continue
            if (k == "id") out["id"] = lowerStaticValue(v) else props[k] = lowerStaticValue(v)
        }
        if (props.isNotEmpty()) out["props"] = JsonObject(props)

        val children = flattenTsxNodes(elem.children)
        if (children.isNotEmpty()) {
            val childObjs = children.map { node ->
                when (node) {
                    is TsxElement -> childResults.getValue(node)
                    else -> compileError("/", "composite JSX children must be elements", limits)
                }
            }
            val slotName =
                compositeRegistry.definitions[compositeName]
                    ?.properties
                    ?.values
                    ?.firstOrNull { it.type.isSlotType }
                    ?.name ?: "children"
            out["slots"] = JsonObject(mapOf(slotName to JsonArray(childObjs)))
        }
        return JsonObject(out)
    }

    private fun applyChildrenToNode(
        elem: TsxElement,
        out: LinkedHashMap<String, JsonElement>,
        def: CatalogValidator.ComponentDefinition?,
        compName: String,
        catalogId: String?,
        childResults: Map<TsxElement, JsonObject>,
    ) {
        val flat = flattenTsxNodes(elem.children)
        if (flat.isEmpty()) return

        val mapExpr = flat.singleOrNull() as? TsxExprChild
        if (mapExpr != null && mapExpr.value is TsxValue.MapTemplate) {
            val tpl = mapExpr.value
            val listSlot =
                findSlotProperty(def, catalogId, compName, preferList = true)
                    ?: compileError(
                        "/",
                        "component '$compName' has no ChildList slot for .map(...)",
                        limits,
                    )
            val tplNode = childResults.getValue(tpl.body)
            out[listSlot.first] =
                JsonObject(mapOf("path" to JsonPrimitive(tpl.path), "template" to tplNode))
            return
        }

        val childElements = flat.filterIsInstance<TsxElement>()
        if (childElements.isEmpty()) {
            val valueEl =
                when (val single = flat.singleOrNull()) {
                    is TsxText -> JsonPrimitive(single.text)
                    is TsxExprChild -> lowerStaticValue(single.value)
                    else ->
                        JsonPrimitive(
                            flat.joinToString(" ") {
                                (it as? TsxText)?.text
                                    ?: compileError("/", "unsupported mixed JSX text child", limits)
                            }
                        )
                }
            val textProp =
                when {
                    def == null -> "text"
                    "text" in def.properties && "text" !in out -> "text"
                    "label" in def.properties &&
                        findSlotProperty(def, catalogId, compName, preferList = false) == null &&
                        "label" !in out -> "label"
                    else ->
                        compileError(
                            "/",
                            "component '$compName' does not accept plain JSX text children",
                            limits,
                        )
                }
            out[textProp] = valueEl
            return
        }

        if (flat.size != childElements.size) {
            compileError(
                "/",
                "component '$compName' cannot mix plain text and element children",
                limits,
            )
        }
        val loweredKids = childElements.map { childResults.getValue(it) }
        val slot = findSlotProperty(def, catalogId, compName, preferList = loweredKids.size > 1)
        if (slot == null) {
            if (def == null) {
                out["children"] = JsonArray(loweredKids)
                return
            }
            compileError("/", "component '$compName' accepts no JSX child elements", limits)
        }
        val (slotName, slotKind) = slot
        if (slotKind == "ChildList") {
            out[slotName] = JsonArray(loweredKids)
        } else {
            if (loweredKids.size != 1) {
                compileError(
                    "/",
                    "Child slot '$slotName' on '$compName' expects a single child element",
                    limits,
                )
            }
            out[slotName] = loweredKids.single()
        }
    }

    private fun findSlotProperty(
        def: CatalogValidator.ComponentDefinition?,
        catalogId: String?,
        compName: String,
        preferList: Boolean,
    ): Pair<String, String>? {
        if (def == null) return null
        val byComp = slotPairCache.getOrPut(catalogId) { HashMap() }
        val (singleSlot, listSlot) =
            byComp.getOrPut(compName) {
                var s: String? = null
                var l: String? = null
                for ((propName, propDef) in def.properties) {
                    if (
                        propName == "id" ||
                            propName == "component" ||
                            propName.startsWith("@") ||
                            propName.startsWith("$")
                    )
                        continue
                    val kind =
                        typeOf(propDef.ref) ?: schemaIndex.slotKindOf(catalogId, compName, propName)
                    if (kind !in SLOT_TYPES) continue
                    if (kind == "ChildList" && l == null) l = propName
                    else if ((kind == "Child" || kind == "ComponentId") && s == null) s = propName
                }
                s to l
            }
        return if (preferList) {
            listSlot?.let { it to "ChildList" } ?: singleSlot?.let { it to "Child" }
        } else {
            singleSlot?.let { it to "Child" } ?: listSlot?.let { it to "ChildList" }
        }
    }

    private fun lowerStaticValue(rootValue: TsxValue): JsonElement =
        lowerTsxStaticValue(rootValue, limits, activeStaticBudget)
}
