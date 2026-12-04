package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.catalog.BASIC_CATALOG_ID
import dev.fediim.anysdui.validation.catalog.BASIC_COMPONENTS
import dev.fediim.anysdui.validation.catalog.BASIC_FUNCTIONS
import dev.fediim.anysdui.validation.catalog.RcCatalog
import dev.fediim.anysdui.validation.catalog.RcCatalogException
import dev.fediim.anysdui.validation.catalog.RcCatalogMetadataException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * `from_json`, `validation_schema` and `derive` cases, run against the runtime's [RcCatalog] loader
 *.
 *
 * The catalog under test is the case's inline `catalog` or the vendored file at `catalogPath`.
 * Version and catalog id are resolved as upstream's runner resolves them: the case's value, else
 * the catalog's, else a version read from the catalog id, else `v0.9`. [Invariant] Only an
 * [RcCatalogException] counts as an error a case may expect: the [RcCatalogMetadataException]
 * subclass (a refused component `metadata`) is a `ValidationError`, every other one a
 * `CatalogError`; any other exception fails the case as a crash. [Invariant] Stricter than
 * upstream's runner: an expected component or function must equal the loaded schema, not merely
 * exist, and a case or `expect` key this adapter does not verify fails the case. [Invariant]
 * `components` and `functions` in `expect` are either a list of names, which must be exactly the
 * loaded set, or a map of schemas that must each equal the loaded one. [Invariant] `selfContained`
 * requires every `$ref` of [RcCatalog.validationSchema] to be a local pointer that resolves within
 * that document. [Invariant] `validComponents` and `invalidComponents` go through
 * [CatalogValidator.fromJsonObject] on the catalog document, in the validator [HeldCatalogs] builds
 * when a call names another catalog. [Invariant] `matchesBuiltinCatalog` compares the loaded
 * catalog with [BASIC_COMPONENTS] and [BASIC_FUNCTIONS]: id, version, component and function names,
 * and per component and function the property or argument names and the required ones. The typed
 * declarations carry no `returnType`, `allowedCallers` or `requiresUserActivation`, so those are
 * not compared, and `component` and `checks` are left out of a component's properties because the
 * published schema takes `checks` from `Checkable`. [Invariant] A `validation_schema` case compares
 * [RcCatalog.validationSchema] with the golden, which is the bundled, flattened shape. [Invariant]
 * A `derive` case loads its source with [RcCatalog.fromJson] outside the error expectation, passes
 * `args` to [RcCatalog.derive] (a string item keeps the source entry, a one-key object adds one)
 * and checks `expect`: `components` and `functions` name exactly the derived entries, `absentKeys`
 * are absent from [RcCatalog.toSchema] (and `$id` from [RcCatalog.schemaId]); the adapter never
 * builds the expected catalog. [Invariant] `componentMetadata` compares each named component's
 * [RcCatalog.componentMetadata] with the expected object, or null.
 */
object CatalogAdapter {

    private val CASE_KEYS =
        setOf(
            "name",
            "description",
            "action",
            "protocolVersion",
            "catalogId",
            "catalog",
            "catalogPath",
            "expect",
            "expectError",
            "expectFile",
        )
    private val DERIVE_CASE_KEYS =
        setOf(
            "name",
            "description",
            "action",
            "catalog",
            "catalogPath",
            "args",
            "expect",
            "expectError",
        )
    private val DERIVE_ARGS_KEYS = setOf("catalogId", "components", "functions", "instructions")
    private val DERIVE_EXPECT_KEYS =
        setOf(
            "catalogId",
            "protocolVersion",
            "components",
            "functions",
            "theme",
            "instructions",
            "absentKeys",
        )
    private val EXPECT_KEYS =
        setOf(
            "catalogId",
            "componentMetadata",
            "protocolVersion",
            "theme",
            "components",
            "functions",
            "selfContained",
            "matchesBuiltinCatalog",
            "validComponents",
            "invalidComponents",
        )
    private const val DEFAULT_SCHEMA_CATALOG_ID = "https://a2ui.org/catalogs/basic"

    fun run(case: ConformanceCase): CaseOutcome {
        val raw = case.raw
        val unknown = raw.keys - if (case.action == "derive") DERIVE_CASE_KEYS else CASE_KEYS
        ensure(unknown.isEmpty()) { "case keys $unknown cannot be verified" }
        return when (case.action) {
            "from_json" -> fromJson(raw)
            "derive" -> derive(raw)
            else -> validationSchema(raw)
        }
    }

    /** The error a case sees for [e]: only a refused component `metadata` is a ValidationError. */
    private fun observed(e: RcCatalogException): ObservedError =
        ObservedError(
            if (e is RcCatalogMetadataException) "ValidationError" else "CatalogError",
            null,
            e.message.orEmpty(),
        )

    /** Passes when the case expects [e]; fails otherwise. */
    private fun refused(raw: JsonObject, e: RcCatalogException): CaseOutcome {
        val observed = observed(e)
        val expectedError =
            raw["expectError"]
                ?: throw CaseFailure("unexpected error: ${observed.category}: ${observed.message}")
        ErrorExpectation.mismatch(expectedError, listOf(observed))?.let { throw CaseFailure(it) }
        return CaseOutcome.Pass("raised ${observed.category}: ${observed.message}")
    }

    private fun fromJson(raw: JsonObject): CaseOutcome {
        val document = document(raw)
        val catalog =
            try {
                RcCatalog.fromJson(document, stringOf(raw["catalogId"]), version(raw))
            } catch (e: RcCatalogException) {
                return refused(raw, e)
            }
        raw["expectError"]?.let {
            ErrorExpectation.mismatch(it, emptyList())?.let { why -> throw CaseFailure(why) }
        }

        val expect = raw["expect"]
        if (expect == null) {
            for (section in listOf("components", "functions")) {
                val loaded = if (section == "components") catalog.components else catalog.functions
                val missing = (document[section] as? JsonObject).orEmpty().keys - loaded.keys
                ensure(missing.isEmpty()) { "$section $missing were declared but not loaded" }
            }
            return CaseOutcome.Pass(
                "loaded ${catalog.components.size} component(s), ${catalog.functions.size} function(s)"
            )
        }
        ensure(expect is JsonObject) { "expect must be an object" }
        expect as JsonObject
        val unknown = expect.keys - EXPECT_KEYS
        ensure(unknown.isEmpty()) { "expect keys $unknown cannot be verified" }
        for ((key, loaded) in
            listOf(
                "catalogId" to catalog.catalogId,
                "protocolVersion" to catalog.protocolVersion,
            )) {
            val expected = expect[key] ?: continue
            ensure(stringOf(expected) == loaded) {
                "$key '$loaded', expected ${stringOf(expected)?.let { "'$it'" } ?: expected}"
            }
        }
        expect["theme"]?.let {
            ensure(JsonCompare.equal(catalog.theme, it)) { "theme ${catalog.theme}, expected $it" }
        }
        expectEntries("component", expect["components"], catalog.components)
        expectEntries("function", expect["functions"], catalog.functions)
        expectComponentMetadata(expect["componentMetadata"], catalog)
        if (flag(expect["selfContained"])) selfContained(catalog.validationSchema())
        if (flag(expect["matchesBuiltinCatalog"])) matchesBuiltinCatalog(catalog)
        validateInstances(document, catalog, expect)
        return CaseOutcome.Pass("loaded '${catalog.catalogId}' at ${catalog.protocolVersion}")
    }

    private fun expectComponentMetadata(expected: JsonElement?, catalog: RcCatalog) {
        if (expected == null) return
        ensure(expected is JsonObject) { "expect.componentMetadata must be an object" }
        for ((name, envelope) in expected as JsonObject) {
            ensure(name in catalog.components) { "component '$name' was not loaded" }
            ensure(envelope is JsonObject || envelope is JsonNull) {
                "expect.componentMetadata.$name must be an object or null"
            }
            val actual = catalog.componentMetadata(name)
            ensure(JsonCompare.equal(actual, envelope)) {
                "component '$name' metadata is $actual, expected $envelope"
            }
        }
    }

    private fun derive(raw: JsonObject): CaseOutcome {
        val document = document(raw)
        val source =
            RcCatalog.fromJson(
                document,
                null,
                stringOf(raw["protocolVersion"])
                    ?: stringOf(document["protocolVersion"])
                    ?: version(raw),
            )
        val args = raw["args"] as? JsonObject ?: throw CaseFailure("derive needs an args object")
        val unknownArgs = args.keys - DERIVE_ARGS_KEYS
        ensure(unknownArgs.isEmpty()) { "args keys $unknownArgs cannot be verified" }
        val catalogId =
            stringOf(args["catalogId"]) ?: throw CaseFailure("args.catalogId must be a string")
        val instructions =
            args["instructions"]?.let {
                stringOf(it) ?: throw CaseFailure("args.instructions must be a string")
            }
        val components = entries("components", args["components"])
        val functions = entries("functions", args["functions"])
        val derived =
            try {
                source.derive(catalogId, components, functions, instructions)
            } catch (e: RcCatalogException) {
                return refused(raw, e)
            }
        raw["expectError"]?.let {
            ErrorExpectation.mismatch(it, emptyList())?.let { why -> throw CaseFailure(why) }
        }
        val expect =
            raw["expect"] ?: throw CaseFailure("case declares neither expect nor expectError")
        ensure(expect is JsonObject) { "expect must be an object" }
        expect as JsonObject
        val unknown = expect.keys - DERIVE_EXPECT_KEYS
        ensure(unknown.isEmpty()) { "expect keys $unknown cannot be verified" }
        for ((key, loaded) in
            listOf(
                "catalogId" to derived.catalogId,
                "protocolVersion" to derived.protocolVersion,
            )) {
            val expected = expect[key] ?: continue
            ensure(stringOf(expected) == loaded) { "$key '$loaded', expected $expected" }
        }
        expect["theme"]?.let {
            ensure(JsonCompare.equal(derived.theme, it)) { "theme ${derived.theme}, expected $it" }
        }
        expect["instructions"]?.let {
            ensure(JsonCompare.equal(derived.instructions?.let(::JsonPrimitive), it)) {
                "instructions ${derived.instructions}, expected $it"
            }
        }
        for ((kind, expected, loaded) in
            listOf(
                Triple("component", expect["components"], derived.components),
                Triple("function", expect["functions"], derived.functions),
            )) {
            if (expected is JsonObject) {
                ensure(expected.keys == loaded.keys) {
                    "${kind}s ${loaded.keys.sorted()}, expected exactly ${expected.keys.sorted()}"
                }
            }
            expectEntries(kind, expected, loaded)
        }
        (expect["absentKeys"] as? JsonArray)?.let { absent ->
            val schema = derived.toSchema()
            for (item in absent) {
                val key = stringOf(item) ?: throw CaseFailure("absentKeys items must be strings")
                ensure(key !in schema) { "'$key' is in the derived schema" }
                ensure(key != "\$id" || derived.schemaId == null) {
                    "schemaId is '${derived.schemaId}', expected none"
                }
            }
        }
        return CaseOutcome.Pass("derived '${derived.catalogId}' at ${derived.protocolVersion}")
    }

    /** `args.components` or `args.functions`: a string keeps, a one-key object adds. */
    private fun entries(kind: String, element: JsonElement?): List<RcCatalog.Entry>? {
        if (element == null) return null
        val list = element as? JsonArray ?: throw CaseFailure("args.$kind must be a list")
        return list.map { item ->
            when {
                item is JsonPrimitive && item.isString -> RcCatalog.Entry.Keep(item.content)
                item is JsonObject && item.size == 1 -> {
                    val (name, schema) = item.entries.single()
                    RcCatalog.Entry.Add(
                        name,
                        schema as? JsonObject
                            ?: throw CaseFailure("args.$kind entry '$name' must be an object"),
                    )
                }
                else -> throw CaseFailure("args.$kind items are a name or a one-key map")
            }
        }
    }

    private fun expectEntries(
        kind: String,
        expected: JsonElement?,
        loaded: Map<String, JsonObject>,
    ) {
        when (expected) {
            null -> return
            is JsonArray -> {
                val names = expected.map { (it as JsonPrimitive).content }.toSet()
                ensure(names == loaded.keys) {
                    "${kind}s ${loaded.keys.sorted()}, expected exactly ${names.sorted()}"
                }
            }
            is JsonObject ->
                for ((name, schema) in expected) {
                    val actual = loaded[name] ?: throw CaseFailure("$kind '$name' was not loaded")
                    ensure(JsonCompare.equal(actual, schema)) {
                        "$kind '$name' is $actual, expected $schema"
                    }
                }
            else -> throw CaseFailure("expect.${kind}s must be a list of names or a map")
        }
    }

    /** Fails unless every `$ref` of [schema] is `#/...` and names something inside [schema]. */
    private fun selfContained(schema: JsonObject) {
        val bad = refs(schema).filter { ref -> !ref.startsWith("#") || !resolves(schema, ref) }
        ensure(bad.isEmpty()) {
            "the resolved catalog schema is not self-contained: ${bad.distinct().take(5)}"
        }
    }

    private fun refs(element: JsonElement): List<String> =
        when (element) {
            is JsonObject ->
                element.flatMap { (key, value) ->
                    if (key == "\$ref" && value is JsonPrimitive) listOf(value.content)
                    else refs(value)
                }
            is JsonArray -> element.flatMap { refs(it) }
            else -> emptyList()
        }

    private fun resolves(schema: JsonObject, ref: String): Boolean {
        var current: JsonElement = schema
        for (token in ref.removePrefix("#").split('/').filter { it.isNotEmpty() }) {
            val key = token.replace("~1", "/").replace("~0", "~")
            current =
                when (current) {
                    is JsonObject -> current[key] ?: return false
                    is JsonArray ->
                        current.getOrNull(key.toIntOrNull() ?: return false) ?: return false
                    else -> return false
                }
        }
        return true
    }

    private fun matchesBuiltinCatalog(catalog: RcCatalog) {
        ensure(catalog.catalogId == BASIC_CATALOG_ID) {
            "catalogId '${catalog.catalogId}' is not the typed basic catalog's"
        }
        ensure(catalog.protocolVersion == "1.0") {
            "the typed basic catalog exists for 1.0 only; the catalog is at ${catalog.protocolVersion}"
        }
        val typedComponents = BASIC_COMPONENTS.map { it.name }.toSet()
        ensure(catalog.components.keys == typedComponents) {
            "components ${catalog.components.keys.sorted()} differ from the typed ${typedComponents.sorted()}"
        }
        for (decl in BASIC_COMPONENTS) {
            val inline = inlineSchemas(catalog.components.getValue(decl.name))
            val declared = decl.properties.map { it.name }.toSet() - "@checks"
            val loaded = inline.flatMap { properties(it).keys }.toSet() - "component" - "@checks"
            ensure(declared == loaded) {
                "component '${decl.name}' properties ${loaded.sorted()} differ from the typed ${declared.sorted()}"
            }
            val declaredRequired = decl.properties.filter { it.required }.map { it.name }.toSet()
            val loadedRequired = inline.flatMap { required(it) }.toSet() - "component"
            ensure(declaredRequired == loadedRequired) {
                "component '${decl.name}' required ${loadedRequired.sorted()} differ from the typed ${declaredRequired.sorted()}"
            }
        }
        val typedFunctions = BASIC_FUNCTIONS.map { it.name }.toSet()
        ensure(catalog.functions.keys == typedFunctions) {
            "functions ${catalog.functions.keys.sorted()} differ from the typed ${typedFunctions.sorted()}"
        }
        for (decl in BASIC_FUNCTIONS) {
            val args =
                properties(catalog.functions.getValue(decl.name))["args"] as? JsonObject
                    ?: JsonObject(emptyMap())
            ensure(properties(args).keys == decl.args.map { it.name }.toSet()) {
                "function '${decl.name}' arguments ${properties(args).keys.sorted()} differ from the typed ${decl.args.map { it.name }.sorted()}"
            }
            ensure(
                required(args).toSet() == decl.args.filter { it.required }.map { it.name }.toSet()
            ) {
                "function '${decl.name}' required arguments ${required(args)} differ from the typed ones"
            }
        }
    }

    /** [schema] and its inline (non-`$ref`) `allOf` members. */
    private fun inlineSchemas(schema: JsonObject): List<JsonObject> =
        listOf(schema) +
            (schema["allOf"] as? JsonArray).orEmpty().mapNotNull {
                (it as? JsonObject)?.takeIf { member -> "\$ref" !in member }
            }

    private fun properties(schema: JsonObject): JsonObject =
        schema["properties"] as? JsonObject ?: JsonObject(emptyMap())

    private fun required(schema: JsonObject): List<String> =
        (schema["required"] as? JsonArray).orEmpty().map { (it as JsonPrimitive).content }

    private fun validateInstances(
        document: JsonObject,
        catalog: RcCatalog,
        expect: JsonObject,
    ) {
        val valid = expect["validComponents"]
        val invalid = expect["invalidComponents"]
        if (valid == null && invalid == null) return
        val validator =
            try {
                CatalogValidator.fromJsonObject(
                    JsonObject(document + ("catalogId" to JsonPrimitive(catalog.catalogId)))
                )
            } catch (e: Exception) {
                throw CaseFailure("catalog could not be loaded into CatalogValidator: ${e.message}")
            }
        val (holder, defaultCatalogId) =
            HeldCatalogs.around(
                validator,
                listOfNotNull(valid, invalid).flatMap { (it as? JsonArray).orEmpty() },
            )
        for ((label, instances, accepted) in
            listOf(
                Triple("validComponents", valid, true),
                Triple("invalidComponents", invalid, false),
            )) {
            val list = instances as? JsonArray ?: continue
            for ((index, instance) in list.withIndex()) {
                val errors =
                    holder.validateComponent(
                        instance as JsonObject,
                        "conformance",
                        defaultCatalogId = defaultCatalogId,
                    )
                ensure(errors.isEmpty() == accepted) {
                    if (accepted)
                        "$label[$index] was rejected: ${errors.joinToString { "${it.path}: ${it.message}" }}"
                    else "$label[$index] was accepted: $instance"
                }
            }
        }
    }

    private fun validationSchema(raw: JsonObject): CaseOutcome {
        ensure("expectError" !in raw) {
            "expectError on a validation_schema case cannot be verified"
        }
        val version = version(raw)
        val expected =
            raw["expect"]
                ?: stringOf(raw["expectFile"])?.let { ConformanceSuite.readUpstreamJson(it) }
                ?: throw CaseFailure("case declares neither expect nor expectFile")
        val document = document(raw)
        val catalogId =
            stringOf(raw["catalogId"])
                ?: stringOf(document["catalogId"])
                ?: DEFAULT_SCHEMA_CATALOG_ID
        val actual = RcCatalog.fromJson(document, catalogId, version).validationSchema()
        ensure(JsonCompare.equal(actual, expected)) {
            "the serialized catalog schema differs from the expected document"
        }
        return CaseOutcome.Pass("serialized from the case's catalog")
    }

    /** The case's inline `catalog`, else the vendored file at its `catalogPath`. */
    private fun document(raw: JsonObject): JsonObject {
        (raw["catalog"] as? JsonObject)?.let {
            return it
        }
        val path =
            stringOf(raw["catalogPath"])
                ?: throw CaseFailure("case declares neither a catalog nor a catalogPath")
        return ConformanceSuite.readUpstreamJson(path) as? JsonObject
            ?: throw CaseFailure("catalog file '$path' is not an object")
    }

    private fun flag(element: JsonElement?): Boolean =
        (element as? JsonPrimitive)?.let { !it.isString && it.content == "true" } == true

    /** The case's version, else the catalog's, else one named in the catalog id, else `v0.9`. */
    private fun version(raw: JsonObject): String {
        val catalog = raw["catalog"] as? JsonObject
        stringOf(raw["protocolVersion"])?.let {
            return it
        }
        stringOf(catalog?.get("protocolVersion"))?.let {
            return it
        }
        val id = stringOf(raw["catalogId"]) ?: stringOf(catalog?.get("catalogId")) ?: ""
        return when {
            "v08" in id || "v0_8" in id -> "v0.8"
            "v09" in id || "v0_9" in id -> "v0.9"
            "v10" in id || "v1_0" in id || "1.0" in id -> "1.0"
            else -> "v0.9"
        }
    }

    private fun stringOf(element: JsonElement?): String? =
        (element as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotEmpty() }?.content
}
