package dev.fediim.anysdui.runtime.conformance

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.SurfaceState
import dev.fediim.anysdui.runtime.undecodableFrameError
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationConfig
import dev.fediim.anysdui.validation.ValidationMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Runs `process_messages` and `validate` cases: decodes each envelope with the protocol serializer
 * and applies it to a [SurfaceHost] in [ValidationMode.STRICT] (C6).
 *
 * [Invariant] A `validate` case always has a validator: its named catalog(s), else the basic
 * catalog, as in upstream's Python and Dart harnesses. A `process_messages` case is validated only
 * with `strictMode: true`, as in upstream's Python harness (assumption
 * `a2ui-harness-deviations-326`), and then like a `validate` case: its named catalog(s), else the
 * basic catalog (ledger `#375/L10`). Without it, a case that names catalogs still has them held, by
 * [CatalogResolutionOnly], because upstream resolves catalogs whether or not strictMode is on.
 * [Invariant] A validator also holds catalogs under the ids the case's messages use
 * ([hostValidator]), because the runtime resolves components by `catalogId` (ledger
 * `mig04-harness-catalog-registration-334`). [Invariant] One host serves every step of a case, so
 * state carries across steps. [Invariant] A `validationConfig` (case or step) is parsed to a
 * [ValidationConfig]; each step's messages are applied under the step's, else the case's, and a
 * case with any gets the full validator. A key outside the schema's four flags, a non-boolean
 * value, or `allowMissingRoot`/`allowUnknownElements` set to `true` fails the case. [Invariant] A
 * case or step key the harness does not know fails the case. [Invariant] A step with an error
 * expectation must raise a matching error; a step without one must raise none. A refused decode
 * counts as a raised error, as it does upstream. [Invariant] Surface expectations the host cannot
 * answer fail the case (see [SurfaceExpectations]).
 */
object MessageScenarioAdapter {

    private const val BASIC_CATALOG = "catalogs/basic/v1/catalog.json"
    private val CASE_KEYS =
        setOf(
            "name",
            "description",
            "action",
            "protocolVersion",
            "catalog",
            "catalogs",
            "catalogPath",
            "catalogPaths",
            "strictMode",
            "messages",
            "payload",
            "steps",
            "expect",
            "expectError",
            "expect_error",
            "validationConfig",
        )
    private val STEP_KEYS =
        setOf(
            "addCatalogPaths",
            "messages",
            "payload",
            "expect",
            "expectError",
            "expect_error",
            "validationConfig",
        )
    private val VERIFIABLE_FLAGS = setOf("allowOrphanComponents", "allowDanglingReferences")
    private val UNVERIFIABLE_FLAGS = setOf("allowMissingRoot", "allowUnknownElements")

    fun run(case: ConformanceCase): CaseOutcome {
        val raw = case.raw
        val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
        try {
            val unknownKeys = raw.keys - CASE_KEYS
            ensure(unknownKeys.isEmpty()) { "case keys $unknownKeys cannot be verified" }
            val strictMode = (raw["strictMode"] as? JsonPrimitive)?.content
            val strict = strictMode == "true"
            val caseConfig = parseValidationConfig(raw["validationConfig"], "case")
            val steps = (raw["steps"] as? JsonArray)?.map { it.jsonObject }
            // A config or addCatalogPaths case gets the full validator without resolution-only
            // wrapping or createSurface aliasing.
            val hasConfig =
                caseConfig != null || steps.orEmpty().any { it["validationConfig"] != null }
            val hasAddCatalog = steps.orEmpty().any { it["addCatalogPaths"] != null }
            val validator =
                when {
                    case.action == "validate" || strict || hasConfig ->
                        hostValidator(
                            raw,
                            fallbackToBasic = true,
                            aliasCreateIds = !namesCatalogError(raw) && !hasAddCatalog,
                        )
                    hasAddCatalog -> buildValidator(raw)
                    else ->
                        hostValidator(
                                raw,
                                fallbackToBasic = false,
                                aliasCreateIds = !namesCatalogError(raw),
                            )
                            ?.let(::CatalogResolutionOnly)
                }
            val host =
                SurfaceHost(
                    transport = RecordingTransport(),
                    validator = validator,
                    // An explicit `strictMode: false` is a LENIENT host.
                    validationMode =
                        if (strictMode == "false") ValidationMode.LENIENT
                        else ValidationMode.STRICT,
                    coroutineScope = scope,
                )
            val caseError = raw["expectError"] ?: raw["expect_error"]
            val evidence = mutableListOf<String>()
            for ((index, step) in (steps ?: listOf(raw)).withIndex()) {
                val label = if (steps == null) "case" else "step $index"
                if (steps != null) {
                    val unknownStepKeys = step.keys - STEP_KEYS
                    ensure(unknownStepKeys.isEmpty()) {
                        "$label: keys $unknownStepKeys cannot be verified"
                    }
                }
                val stepConfig =
                    if (steps != null) parseValidationConfig(step["validationConfig"], label)
                    else null
                val addCatalogPaths = step["addCatalogPaths"]
                val observed = mutableListOf<ObservedError>()
                if (addCatalogPaths != null) {
                    observed.addAll(applyAddCatalogPaths(host, addCatalogPaths, label))
                }
                val messages =
                    if (
                        addCatalogPaths != null &&
                            step["messages"] == null &&
                            step["payload"] == null
                    ) {
                        emptyList()
                    } else {
                        messagesOf(step, label)
                    }
                if (messages.isNotEmpty()) {
                    observed.addAll(applyAll(host, messages, stepConfig ?: caseConfig))
                }
                val expectedError = step["expectError"] ?: step["expect_error"] ?: caseError
                if (expectedError != null) {
                    ErrorExpectation.mismatch(expectedError, observed)?.let {
                        throw CaseFailure("$label: $it")
                    }
                    evidence.add(
                        "$label raised ${observed.joinToString { "${it.category}: ${it.message}" }}"
                    )
                } else {
                    ensure(observed.isEmpty()) {
                        "$label: unexpected error(s): ${observed.joinToString { "${it.category}(${it.code}): ${it.message}" }}"
                    }
                }
                if (steps != null) {
                    (step["expect"] as? JsonObject)?.let {
                        SurfaceExpectations.check(host, it, label)
                    }
                }
            }
            (raw["expect"] as? JsonObject)?.let { SurfaceExpectations.check(host, it, "case") }
            return CaseOutcome.Pass(evidence.joinToString("; "))
        } finally {
            scope.cancel()
        }
    }

    /**
     * The `validationConfig` object, or null when [element] is null. Fails the case naming the key
     * when it holds a key outside the schema's four flags, a value that is not a boolean, or
     * `allowMissingRoot`/`allowUnknownElements` set to `true`, which the host cannot verify
     * (`false` is what STRICT already does).
     */
    private fun parseValidationConfig(element: JsonElement?, label: String): ValidationConfig? {
        if (element == null) return null
        val config =
            element as? JsonObject ?: throw CaseFailure("$label: validationConfig is not an object")
        for ((key, value) in config) {
            ensure(key in VERIFIABLE_FLAGS || key in UNVERIFIABLE_FLAGS) {
                "$label: validationConfig key '$key' cannot be verified"
            }
            val flag = (value as? JsonPrimitive)?.takeIf { !it.isString }?.content
            ensure(flag == "true" || flag == "false") {
                "$label: validationConfig '$key' is not a boolean"
            }
            ensure(key !in UNVERIFIABLE_FLAGS || flag == "false") {
                "$label: validationConfig '$key: true' cannot be verified"
            }
        }
        fun flag(key: String) = (config[key] as? JsonPrimitive)?.content == "true"
        return ValidationConfig(flag("allowOrphanComponents"), flag("allowDanglingReferences"))
    }

    /**
     * Applies [messages] in order, each under [validationConfig] when it is given, and returns
     * every error raised while doing so.
     */
    internal fun applyAll(
        host: SurfaceHost,
        messages: List<JsonElement>,
        validationConfig: ValidationConfig? = null,
    ): List<ObservedError> {
        // Read from the transport, which receives every error: `emittedErrors` keeps only the
        // newest 256.
        val sent = (host.transport as RecordingTransport).sent
        val before = sent.size
        val observed = mutableListOf<ObservedError>()
        for ((index, message) in messages.withIndex()) {
            val decoded =
                try {
                    A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, message)
                } catch (e: Exception) {
                    observed.add(
                        ObservedError.decode(
                            e,
                            index,
                            undecodableFrameError(message.toString(), e),
                        )
                    )
                    continue
                }
            if (validationConfig == null) host.apply(decoded)
            else host.apply(decoded, validationConfig)
        }
        sent.drop(before).filterIsInstance<A2uiError>().mapTo(observed) { ObservedError.of(it) }
        return observed
    }

    /**
     * A step's envelopes, from `messages` or `payload`, as a bare list or a `{messages: [...]}`
     * wrapper.
     */
    internal fun messagesOf(step: JsonObject, label: String): List<JsonElement> {
        val raw =
            step["messages"] ?: step["payload"] ?: throw CaseFailure("$label declares no messages")
        val list = if (raw is JsonObject) raw["messages"] else raw
        return (list as? JsonArray) ?: throw CaseFailure("$label: messages is not a list")
    }

    /**
     * The validator for the case's catalog(s), or null when the case names no catalog schema.
     *
     * Sources: `catalogPath`/`catalogPaths` (vendored files); a `catalog` or `catalogs[]` entry's
     * `catalogSchema` (inline or a path, the key upstream's harness reads), else the entry itself
     * when it declares `components` or a `catalogId` (a catalog with no components).
     */
    fun buildValidator(raw: JsonObject): SduiValidator? {
        val documents = catalogDocuments(raw)
        if (documents.isEmpty()) return null
        return validatorOf(documents)
    }

    /**
     * The case's host validator: [buildValidator]'s catalogs (else the basic catalog when
     * [fallbackToBasic]), plus aliases under the ids the case uses, or null when there is no
     * catalog.
     *
     * R1: the vendored basic catalog is also held as `basic`. R2: a case with exactly one catalog
     * document (the basic fallback when none is named), whose error expectations name no
     * `CatalogError` ([aliasCreateIds]), also holds it under every `createSurface.catalogId` no
     * document declares (upstream's harnesses register the catalog under the id the messages use).
     * An alias is a copy of the document with `catalogId` replaced; a document's own id always wins
     * over an alias.
     */
    fun hostValidator(
        raw: JsonObject,
        fallbackToBasic: Boolean,
        aliasCreateIds: Boolean = true,
    ): SduiValidator? {
        val named = catalogDocuments(raw)
        val documents = named.ifEmpty {
            if (fallbackToBasic) listOf(basicDocument()) else return null
        }
        val held = LinkedHashMap<String, JsonObject>()
        for (document in documents) held.putIfAbsent(catalogIdOf(document), document)
        held.putIfAbsent(BASIC_ALIAS, withCatalogId(basicDocument(), BASIC_ALIAS))
        if (aliasCreateIds && documents.size == 1) {
            for (id in createSurfaceCatalogIds(raw)) held.putIfAbsent(
                id,
                withCatalogId(documents.single(), id),
            )
        }
        return validatorOf(held.values.toList())
    }

    private const val BASIC_ALIAS = "basic"

    /** Whether an error expectation of the case or one of its steps names a `CatalogError`. */
    private fun namesCatalogError(raw: JsonObject): Boolean {
        fun names(holder: JsonObject): Boolean =
            ((holder["expectError"] ?: holder["expect_error"]) as? JsonObject)
                ?.get("category")
                ?.let { (it as? JsonPrimitive)?.content } == "CatalogError"
        return names(raw) ||
            (raw["steps"] as? JsonArray).orEmpty().any { (it as? JsonObject)?.let(::names) == true }
    }

    private fun basicDocument(): JsonObject =
        ConformanceSuite.readUpstreamJson(BASIC_CATALOG).jsonObject

    private fun catalogIdOf(document: JsonObject): String =
        (document["catalogId"] as? JsonPrimitive)?.content ?: ""

    private fun withCatalogId(document: JsonObject, catalogId: String): JsonObject =
        JsonObject(document + ("catalogId" to JsonPrimitive(catalogId)))

    /** Every `createSurface.catalogId` string anywhere in the case, in document order. */
    private fun createSurfaceCatalogIds(element: JsonElement): List<String> =
        when (element) {
            is JsonObject ->
                element.flatMap { (key, value) ->
                    val own =
                        if (key == "createSurface")
                            listOfNotNull(
                                ((value as? JsonObject)?.get("catalogId") as? JsonPrimitive)
                                    ?.content
                            )
                        else emptyList()
                    own + createSurfaceCatalogIds(value)
                }
            is JsonArray -> element.flatMap { createSurfaceCatalogIds(it) }
            else -> emptyList()
        }.distinct()

    private fun validatorOf(documents: List<JsonObject>): SduiValidator {
        val validators =
            try {
                documents.map { CatalogValidator.fromJsonObject(it) }
            } catch (e: Exception) {
                throw CaseFailure("catalog could not be loaded into CatalogValidator: ${e.message}")
            }
        return validators.singleOrNull() ?: CompositeCatalogValidator(validators)
    }

    /** The case's catalog documents, from the sources [buildValidator] lists. */
    private fun catalogDocuments(raw: JsonObject): List<JsonObject> {
        val documents = mutableListOf<JsonObject>()
        (raw["catalogPath"] as? JsonPrimitive)?.let {
            documents.add(ConformanceSuite.readUpstreamJson(it.content).jsonObject)
        }
        (raw["catalogPaths"] as? JsonArray)?.forEach {
            documents.add(
                ConformanceSuite.readUpstreamJson((it as JsonPrimitive).content).jsonObject
            )
        }
        val entries =
            listOfNotNull(raw["catalog"] as? JsonObject) +
                (raw["catalogs"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        for (entry in entries) {
            when (val schema = entry["catalogSchema"] ?: entry["catalog_schema"]) {
                is JsonPrimitive ->
                    documents.add(ConformanceSuite.readUpstreamJson(schema.content).jsonObject)
                is JsonObject -> documents.add(schema)
                else -> if ("components" in entry || "catalogId" in entry) documents.add(entry)
            }
        }
        return documents
    }
}

/**
 * Checks an upstream `expect: {surfaces: {...}}` block against a [SurfaceHost].
 *
 * Mirrors upstream's renderer harness: `exists`, `catalogId`, `sendDataModel`, `dataModel` (whole
 * root), `components` (an exhaustive list of flattened component properties) and `validationResult`
 * (`{id: result}`: the component's first failing check as `{valid, code?, message?, severity}`, or
 * `{valid: true}`; keys compare exactly, so an expectation that omits a present `code` fails).
 * `isValid`, `validationErrors` and `validationResults` (each `{id: …}`, entries compared exactly
 * with [ValidationProjection]; a failing result always carries `severity`). `metadata` is compared
 * whole with the encoded [SurfaceState.metadata]; a component entry's `@metadata` with the encoded
 * [SurfaceState.componentMetadata] (null when it has none).
 *
 * [Invariant] Any other key fails the case: the host has no observable state for it.
 */
object SurfaceExpectations {

    private val SUPPORTED_SURFACE_KEYS =
        setOf(
            "exists",
            "catalogId",
            "sendDataModel",
            "dataModel",
            "components",
            "validationResult",
            "isValid",
            "validationErrors",
            "validationResults",
            "metadata",
        )

    fun check(host: SurfaceHost, expect: JsonObject, label: String) {
        val unsupported = expect.keys - "surfaces"
        ensure(unsupported.isEmpty()) { "$label: expectation keys $unsupported cannot be verified" }
        val surfaces = expect["surfaces"] ?: return
        ensure(surfaces is JsonObject) {
            "$label: surfaces expectation is not an object: $surfaces"
        }
        surfaces as JsonObject
        for ((surfaceId, element) in surfaces) {
            val expected = element.jsonObject
            val surface = host.surfaces[surfaceId]
            val where = "$label: surface '$surfaceId'"
            if ((expected["exists"] as? JsonPrimitive)?.content == "false") {
                ensure(surface == null) { "$where should not exist" }
                continue
            }
            ensure(surface != null) { "$where does not exist" }
            surface!!
            val unknown = expected.keys - SUPPORTED_SURFACE_KEYS
            ensure(unknown.isEmpty()) { "$where: expectation keys $unknown cannot be verified" }
            expected["catalogId"]?.let {
                ensure(surface.catalogId == (it as JsonPrimitive).content) {
                    "$where catalogId is '${surface.catalogId}', expected $it"
                }
            }
            expected["sendDataModel"]?.let {
                ensure(surface.sendDataModel.toString() == (it as JsonPrimitive).content) {
                    "$where sendDataModel is ${surface.sendDataModel}, expected $it"
                }
            }
            expected["metadata"]?.let {
                val observed = surface.metadata?.let(::encodeMetadata)
                ensure(JsonCompare.equal(observed, it)) {
                    "$where metadata is $observed, expected $it"
                }
            }
            expected["dataModel"]?.let {
                ensure(JsonCompare.equal(surface.dataModel.root, it)) {
                    "$where dataModel is ${surface.dataModel.root}, expected $it"
                }
            }
            when (val components = expected["components"]) {
                null -> Unit
                is JsonArray -> checkComponentList(surface, components, where)
                is JsonObject -> checkResolvedComponents(surface, components, where)
                else -> throw CaseFailure("$where: unsupported components expectation $components")
            }
            checkValidationKeys(surface, expected, where)
            val validationResults = expected["validationResult"]
            ensure(validationResults == null || validationResults is JsonObject) {
                "$where: unsupported validationResult expectation $validationResults"
            }
            (validationResults as? JsonObject)?.forEach { (id, expectedResult) ->
                ensure(expectedResult is JsonObject) {
                    "$where component '$id' validationResult expectation is not an object: $expectedResult"
                }
                val node =
                    surface.components[id]
                        ?: throw CaseFailure("$where component '$id' does not exist")
                val failed = RenderScope(surface, NoRenderer).checkResults(node).firstOrNull()
                val observed = buildJsonObject {
                    put("valid", failed == null)
                    if (failed != null) {
                        failed.code?.let { put("code", it) }
                        failed.message?.let { put("message", it) }
                        failed.severity?.let { put("severity", it.name.lowercase()) }
                    }
                }
                ensure(JsonCompare.equal(observed, expectedResult)) {
                    "$where component '$id' validationResult is $observed, expected $expectedResult"
                }
            }
        }
    }

    /**
     * The keys `isValid`, `validationErrors` and `validationResults`: each is `{id: expected}`, and
     * each expected value is compared exactly with [ValidationProjection]'s.
     */
    private fun checkValidationKeys(surface: SurfaceState, expected: JsonObject, where: String) {
        for (key in listOf("isValid", "validationErrors", "validationResults")) {
            val byId = expected[key] ?: continue
            ensure(byId is JsonObject) { "$where: $key expectation is not an object: $byId" }
            for ((id, want) in byId as JsonObject) {
                val node =
                    surface.components[id]
                        ?: throw CaseFailure("$where component '$id' does not exist ($key)")
                val results = RenderScope(surface, NoRenderer).checkResults(node)
                val observed = ValidationProjection.read(key, results)
                ensure(JsonCompare.equal(observed, want)) {
                    "$where component '$id' $key is $observed, expected $want"
                }
            }
        }
    }

    private fun encodeMetadata(metadata: A2uiMetadata): JsonElement =
        A2uiJson.encodeToJsonElement(A2uiMetadata.serializer(), metadata)

    /**
     * List form: the exhaustive set of components with their properties as upstream's renderer
     * harness checks them: bindings (`@path`) and calls (`@call`) raw, unresolved, and any other
     * object as [RenderScope.resolveValue] returns it, which unescapes `@@` keys.
     */
    private fun checkComponentList(surface: SurfaceState, list: JsonArray, where: String) {
        val expectedIds = list.map { (it.jsonObject["id"] as JsonPrimitive).content }.toSet()
        ensure(surface.components.keys.toSet() == expectedIds) {
            "$where component ids are ${surface.components.keys.sorted()}, expected ${expectedIds.sorted()}"
        }
        for (entry in list.map { it.jsonObject }) {
            val id = (entry["id"] as JsonPrimitive).content
            val node = surface.components.getValue(id)
            for ((key, value) in entry) {
                when (key) {
                    "id" -> Unit
                    "component" ->
                        ensure(node.component == (value as JsonPrimitive).content) {
                            "$where component '$id' type is ${node.component}, expected $value"
                        }
                    "@metadata" -> {
                        val observed = surface.componentMetadata(id)?.let(::encodeMetadata)
                        ensure(JsonCompare.equal(observed, value)) {
                            "$where component '$id'.metadata is $observed, expected $value"
                        }
                    }
                    else -> {
                        val prop = node.props[key]
                        val observed =
                            if (prop is JsonObject && "@path" !in prop && "@call" !in prop)
                                RenderScope(surface, NoRenderer).resolveValue(prop)
                            else prop
                        ensure(JsonCompare.equal(observed, value)) {
                            "$where component '$id'.$key is $observed, expected $value"
                        }
                    }
                }
            }
        }
    }

    /**
     * Map form (`{id: {prop: value}}`): the named components' properties after value resolution
     * (bindings, `formatString`, functions), resolved through [RenderScope.resolveValue]. Not
     * exhaustive: only the listed ids and properties are checked.
     *
     * [Invariant] An id absent from the surface is resolved as upstream's per-item template id
     * `<templateComponentId>_<index>` ([templateItem]); anything else absent fails the case.
     * [Invariant] Values compare with [resolvedEqual], which is strict except that a string
     * expectation also matches a number or boolean with the same canonical text.
     */
    private fun checkResolvedComponents(
        surface: SurfaceState,
        components: JsonObject,
        where: String,
    ) {
        val rootScope = RenderScope(surface, NoRenderer)
        for ((id, element) in components) {
            val (node, scope) =
                surface.components[id]?.let { it to rootScope }
                    ?: templateItem(surface, id)
                    ?: throw CaseFailure("$where component '$id' does not exist")
            for ((key, value) in element.jsonObject) {
                if (key == "component") {
                    ensure(node.component == (value as JsonPrimitive).content) {
                        "$where component '$id' type is ${node.component}, expected $value"
                    }
                    continue
                }
                val resolved = scope.resolveValue(node.props[key])
                ensure(resolvedEqual(resolved, value)) {
                    "$where component '$id'.$key resolves to $resolved, expected $value"
                }
            }
        }
    }

    /**
     * Resolves upstream's per-item id `<base>_<n>` for a component rendered from a `ChildList`
     * template.
     *
     * Finds a component whose `children` is a template `{componentId, path}` and whose template
     * subtree contains `<base>`, and returns that node with a scope indexed at `n` under `path/n`,
     * as `RenderScope.RenderChildren` renders it. Harness-only: the runtime keeps template ids
     * unsuffixed (ledger `fn01-harness-template-ids`).
     */
    private fun templateItem(surface: SurfaceState, id: String): Pair<ComponentNode, RenderScope>? {
        val match = Regex("^(.+)_(\\d+)$").matchEntire(id) ?: return null
        val base = match.groupValues[1]
        val index = match.groupValues[2].toInt()
        val node = surface.components[base] ?: return null
        for (owner in surface.components.values) {
            val template = owner.props["children"] as? JsonObject ?: continue
            val templateId = (template["componentId"] as? JsonPrimitive)?.content ?: continue
            val path = (template["path"] as? JsonPrimitive)?.content ?: continue
            if (base == templateId || base in descendants(surface, templateId)) {
                return node to RenderScope(surface, NoRenderer).withIndex(index, "$path/$index")
            }
        }
        return null
    }

    private fun descendants(surface: SurfaceState, rootId: String): Set<String> {
        val seen = mutableSetOf<String>()
        val queue = ArrayDeque(listOf(rootId))
        while (queue.isNotEmpty()) {
            val node = surface.components[queue.removeFirst()] ?: continue
            for (key in listOf("children", "child")) {
                when (val ref = node.props[key]) {
                    is JsonArray ->
                        ref.mapNotNull { (it as? JsonPrimitive)?.content }
                            .forEach { if (seen.add(it)) queue.add(it) }
                    is JsonPrimitive ->
                        if (ref.isString && seen.add(ref.content)) queue.add(ref.content)
                    else -> Unit
                }
            }
        }
        return seen
    }

    /**
     * [JsonCompare.equal], except that a string expectation also matches a number or boolean whose
     * canonical JSON text equals it: upstream expects `Text.text` as `"0"` for `@index` (a number)
     * yet as `false` for `and` (ledger `fn01-harness-scalar-string`). Used only for resolved
     * values.
     */
    private fun resolvedEqual(resolved: JsonElement?, expected: JsonElement): Boolean {
        if (JsonCompare.equal(resolved, expected)) return true
        if (expected !is JsonPrimitive || !expected.isString) return false
        if (
            resolved !is JsonPrimitive ||
                resolved.isString ||
                resolved is kotlinx.serialization.json.JsonNull
        )
            return false
        val canonical =
            resolved.content.toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString()
                ?: resolved.content
        return canonical == expected.content
    }

    /** Renderer stand-in: value resolution never renders. */
    internal object NoRenderer : CatalogRenderer {
        override val catalogId: String = "conformance"
        override val supportedComponentNames: Set<String> = emptySet()

        @Composable override fun Render(node: ComponentNode, scope: RenderScope) = Unit
    }
}
