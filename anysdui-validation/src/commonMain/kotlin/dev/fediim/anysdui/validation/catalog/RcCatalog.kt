package dev.fediim.anysdui.validation.catalog

import dev.fediim.anysdui.validation.ExpressionEvaluator
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.validation.FunctionDefinition
import dev.fediim.anysdui.validation.validation.parseFunctionDefinitions
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The refusal [RcCatalog.fromJson] and [RcCatalog.derive] raise; its message echoes at most one
 * name, cut and made safe to log. [RcCatalogMetadataException] is the subclass for component
 * metadata.
 */
open class RcCatalogException(message: String) : IllegalArgumentException(message)

/** A refused component-metadata envelope: a non-object `metadata` or `extensions`, or a bad key. */
class RcCatalogMetadataException(message: String) : RcCatalogException(message)

/**
 * A v1.0 catalog definition document as loaded: its identity plus the raw schema of every component
 * and function.
 *
 * Immutable. The agent SDK builds its validators from [toSchema] (RFC-0008 §4.5); the renderer's
 * message ingress does not use this class. A caller that feeds it agent input owns the size limit,
 * because [fromJson] takes an already-parsed document. [Invariant] An instance built through the
 * constructor has skipped every check [fromJson] makes (identifier rules, JSON types); only
 * [fromJson] output is safe for a document from an untrusted source. [Invariant] [toSchema] follows
 * upstream's `Catalog.catalog_schema` up to its reference rewriting: external `$ref`s stay as
 * written and no shared type definitions are injected. [Invariant] [fromJson] keeps only the
 * entries a document's own `$defs.anyComponent`/`anyFunction` union lists (every entry when the
 * document has no such union), as upstream does, and it does not inline local `$ref`s. [Invariant]
 * [fromJson] follows no `$ref`. It reads fixed levels (document, section, entry, property keys)
 * and, from v1.0 on, walks `components`, `functions` and `$defs` once, iteratively
 * ([firstExternalRef]), so its work is linear in the document. [Invariant] [schemaId] is the
 * document's `$id` (null when absent or not a string). [Invariant] A [derive]d catalog is as safe
 * as [fromJson] output when its source is. [Invariant] [fromJson] refuses, from v1.0 on, a `$ref`
 * that points outside the document ([firstExternalRef]); a catalog never links to another one.
 */
class RcCatalog(
    val catalogId: String,
    val protocolVersion: String,
    val components: Map<String, JsonObject>,
    val functions: Map<String, JsonObject>,
    val theme: JsonObject,
    val definitions: JsonObject,
    val instructions: String?,
    val declaredProtocolVersion: String? = null,
    val schemaId: String? = null,
    val metadata: JsonObject? = null,
) {
    private val componentOntologies: Map<String, ComponentOntology> =
        parseComponentOntologies(components, definitions)

    /** One component or function of a [derive]d catalog. */
    sealed interface Entry {
        val name: String

        /** The source entry [name], unchanged. */
        data class Keep(override val name: String) : Entry

        /** [schema] as the entry [name], replacing a same-named source entry. */
        data class Add(override val name: String, val schema: JsonObject) : Entry
    }

    /** The loaded component [name]'s `metadata` object, or null when it has none. */
    fun componentMetadata(name: String): JsonObject? =
        components[name]?.get("metadata") as? JsonObject

    /**
     * Parsed [ComponentOntology] for [componentName], or [ComponentOntology.EMPTY] when absent or
     * unknown.
     *
     * Reads the ontology parsed once when this catalog was constructed (`anysdui_ontology`,
     * `allowedParents`, `allowedChildren`, `x-scope`, `x-requiresScope`).
     *
     * reversible · confirm at the tag gate
     */
    fun ontologyOf(componentName: String): ComponentOntology =
        componentOntologies[componentName] ?: ComponentOntology.EMPTY

    /**
     * A catalog of [catalogId] holding the entries [components] and [functions] list, in list
     * order.
     *
     * A null list keeps every source entry in order. [Entry.Keep] takes the source entry;
     * [Entry.Add] puts its schema, replacing a same-named entry, after the checks [fromJson] makes
     * when the source is v1.0 or later. [protocolVersion], [declaredProtocolVersion], [theme],
     * [definitions] and [metadata] are kept; [schemaId] is null and [instructions] is the argument.
     *
     * @throws RcCatalogException for an empty [catalogId], an unknown kept name, or an added entry
     *   [fromJson] would refuse.
     */
    fun derive(
        catalogId: String,
        components: List<Entry>? = null,
        functions: List<Entry>? = null,
        instructions: String? = null,
    ): RcCatalog {
        if (catalogId.isEmpty())
            throw RcCatalogException("catalog_id must be provided or exist in catalog schema.")
        val checked = !protocolVersion.removePrefix("v").startsWith("0.")
        return RcCatalog(
            catalogId,
            protocolVersion,
            pick("component", this.components, components) { name, entry ->
                if (checked) {
                    checkComponent(name, entry)
                    refuseExternalRef(entry)
                }
            },
            pick("function", this.functions, functions) { name, entry ->
                if (checked) {
                    checkFunction(name, entry)
                    refuseExternalRef(entry)
                }
            },
            theme,
            definitions,
            instructions,
            declaredProtocolVersion,
            null,
            metadata,
        )
    }

    /**
     * Return type, callers and activation flag of [name] as `CatalogValidator` reads them, or null
     * if undeclared.
     */
    internal fun functionMetadata(name: String): FunctionDefinition? =
        functions[name]?.let { parseFunctionDefinitions(JsonObject(mapOf(name to it)))[name] }

    /**
     * The self-contained schema payloads validate against: [toSchema] with its component envelopes
     * flattened, its `common_types.json` references local and the common types it uses copied into
     * `$defs`, and [declaredProtocolVersion] as the bare `protocolVersion`.
     *
     * Follows upstream's `Catalog.validation_schema` for v1.0 catalogs; see [validationSchemaOf]
     * for what it leaves out.
     */
    fun validationSchema(): JsonObject = validationSchemaOf(this)

    /**
     * The catalog schema document: `$schema`, [declaredProtocolVersion] as written, `catalogId`,
     * then `instructions`, `components`, `functions` and `$defs` only when not empty.
     *
     * `$defs` is [definitions] without `anyComponent`/`anyFunction`, [theme] when not empty, the
     * `$defs` an entry carried (where the name is free and is not `theme` or a union's), and both
     * unions regenerated from the entries in their order. An entry's own `component` constant is
     * kept as upstream keeps it.
     */
    fun toSchema(): JsonObject {
        val definitions =
            LinkedHashMap<String, JsonElement>(this.definitions.filterKeys { it !in GENERATED })
        if (theme.isNotEmpty()) definitions["theme"] = theme
        for (entry in components.values + functions.values) {
            (entry[DEFS] as? JsonObject)?.forEach { (name, definition) ->
                if (name !in definitions && name !in GENERATED && name != "theme")
                    definitions[name] = definition
            }
        }

        val schema = LinkedHashMap<String, JsonElement>()
        schema["\$schema"] = JsonPrimitive("https://json-schema.org/draft/2020-12/schema")
        declaredProtocolVersion?.let { schema["protocolVersion"] = JsonPrimitive(it) }
        schema["catalogId"] = JsonPrimitive(catalogId)
        if (!instructions.isNullOrEmpty()) schema["instructions"] = JsonPrimitive(instructions)
        if (components.isNotEmpty()) {
            schema["components"] =
                JsonObject(components.mapValues { (name, entry) -> componentSchema(name, entry) })
            definitions["anyComponent"] =
                JsonObject(
                    mapOf(
                        "oneOf" to references("components", components.keys.toList()),
                        "discriminator" to
                            JsonObject(mapOf("propertyName" to JsonPrimitive(COMPONENT))),
                    )
                )
        }
        if (functions.isNotEmpty()) {
            schema["functions"] =
                JsonObject(functions.mapValues { (_, entry) -> JsonObject(entry - DEFS) })
            definitions["anyFunction"] =
                JsonObject(mapOf("oneOf" to references("functions", functions.keys.toList())))
        }
        if (definitions.isNotEmpty()) schema[DEFS] = JsonObject(definitions)
        return JsonObject(schema)
    }

    companion object {
        /**
         * Loads [document]; [catalogIdOverride] and [protocolVersion] win over the document's own
         * values.
         *
         * From v1.0 on (any version not starting with `0.`, an unknown one included) every
         * component, property, function and argument name must be a UAX #31 identifier
         * ([isUax31Identifier]).
         *
         * A caller on an ingress passes the negotiated [protocolVersion]: a document that declares
         * a 0.x version itself switches the identifier check off.
         *
         * From v1.0 on, a `$ref` in the components, functions or `$defs` must stay inside the
         * document, or name `common_types.json` or `anysdui_types.<slug>.json`
         * ([firstExternalRef]).
         *
         * @throws RcCatalogException when no catalog id or no version is given anywhere; when
         *   `catalogId`, `protocolVersion`, `instructions`, `theme`, `$defs`, a section, an entry,
         *   a component's `properties` or the catalog-level `metadata` has the wrong JSON type;
         *   when a name is not an identifier; when a function sets `requiresUserActivation` and
         *   declares `allowedCallers` other than `rendererOnly` (from v1.0 on, on every declared
         *   function); when a component's `metadata`, its `extensions`, or an extension key is
         *   invalid ([RcCatalogMetadataException]); or when a `$ref` is external. Nothing else is
         *   thrown, and every refusal is an [RcCatalogException].
         */
        fun fromJson(
            document: JsonObject,
            catalogIdOverride: String? = null,
            protocolVersion: String? = null,
        ): RcCatalog {
            val catalogId =
                catalogIdOverride.orEmpty().ifEmpty { string(document, "catalogId").orEmpty() }
            if (catalogId.isEmpty())
                throw RcCatalogException("catalog_id must be provided or exist in catalog schema.")
            val version =
                protocolVersion.orEmpty().ifEmpty { string(document, "protocolVersion").orEmpty() }
            if (version.isEmpty()) throw RcCatalogException("protocol_version must be provided.")

            val unions = section(document, DEFS, "the catalog")
            val components =
                listedBy(unions, "anyComponent", "components", entries(document, "components"))
            val functions =
                listedBy(unions, "anyFunction", "functions", entries(document, "functions"))
            val checked = !version.removePrefix("v").startsWith("0.")
            if (checked) {
                for ((name, entry) in components) checkComponent(name, entry)
                for ((name, entry) in functions) checkFunction(name, entry)
                for ((name, entry) in entries(document, "functions")) {
                    if (name !in functions) checkActivation(name, entry)
                }
            } else {
                for ((name, entry) in components) section(
                    entry,
                    "properties",
                    "component '${safe(name)}'",
                )
            }

            if (checked) {
                val owned = JsonObject(document.filterKeys { it in REF_SECTIONS })
                firstExternalRef(owned)?.let { (ref, pointer) ->
                    throw RcCatalogException(
                        "Unsupported external \$ref '${safe(ref)}' at ${safe(pointer)}"
                    )
                }
            }

            val definitions = section(document, DEFS, "the catalog") ?: JsonObject(emptyMap())
            val theme =
                section(document, "theme", "the catalog")?.takeIf { it.isNotEmpty() }
                    ?: section(definitions, "theme", "\$defs")
                    ?: JsonObject(emptyMap())
            return RcCatalog(
                catalogId,
                version,
                components,
                functions,
                theme,
                definitions,
                string(document, "instructions"),
                (document["protocolVersion"] as? JsonPrimitive)?.takeIf { it.isString }?.content,
                (document["\$id"] as? JsonPrimitive)?.takeIf { it.isString }?.content,
                section(document, "metadata", "the catalog"),
            )
        }

        private val GENERATED = setOf("anyComponent", "anyFunction")
        private const val DEFS = "\$defs"
        private const val COMPONENT = "component"
        private val REF_SECTIONS = setOf("components", "functions", DEFS)
        private const val MAX_ECHO = 64

        /**
         * [name] cut to [MAX_ECHO] units for a message: control and bidi characters become U+FFFD
         * through [ExpressionEvaluator.sanitize], and every surrogate unit becomes `?`.
         */
        private fun safe(name: String): String =
            ExpressionEvaluator.sanitize(name, MAX_ECHO)
                .map { if (it.isSurrogate()) '?' else it }
                .joinToString("")

        private fun checkComponent(name: String, entry: JsonObject) {
            requireIdentifier("component", name)
            section(entry, "properties", "component '${safe(name)}'")?.keys?.forEach {
                if (it.startsWith("@") && it !in ENVELOPE_PROPERTY_NAMES)
                    throw RcCatalogException("Invalid UAX #31 property identifier: '${safe(it)}'")
                requireIdentifier("property", it)
            }
            checkMetadata(name, entry)
        }

        private fun checkMetadata(name: String, entry: JsonObject) {
            val where = "component '${echoedId(name)}'"
            val envelope =
                when (val value = entry["metadata"]) {
                    null,
                    JsonNull -> return
                    is JsonObject -> value
                    else ->
                        throw RcCatalogMetadataException("'metadata' of $where must be an object")
                }
            val extensions =
                when (val value = envelope["extensions"]) {
                    null,
                    JsonNull -> return
                    is JsonObject -> value
                    else ->
                        throw RcCatalogMetadataException(
                            "'metadata.extensions' of $where must be an object"
                        )
                }
            for (key in extensions.keys) {
                if (key.startsWith("@") || !isUax31Identifier(key))
                    throw RcCatalogMetadataException(
                        "Extension key '${echoedId(key)}' of $where must be a UAX #31 identifier"
                    )
            }
        }

        private fun checkFunction(name: String, entry: JsonObject) {
            if (name.startsWith("@"))
                throw RcCatalogException(
                    "Function name '${safe(name)}' is reserved: names starting with '@' " +
                        "belong to protocol system functions"
                )
            requireIdentifier("function", name)
            val declared = entry["properties"] as? JsonObject
            (declared ?: entry["parameters"] as? JsonObject)?.keys?.forEach {
                requireIdentifier("argument", it)
            }
            ((declared?.get("args") as? JsonObject)?.get("properties") as? JsonObject)
                ?.keys
                ?.forEach { requireIdentifier("argument", it) }
            checkActivation(name, entry)
        }

        private fun checkActivation(name: String, entry: JsonObject) {
            if (entry["requiresUserActivation"] != JsonPrimitive(true)) return
            val callers = entry["allowedCallers"] ?: return
            if (callers != JsonPrimitive("rendererOnly"))
                throw RcCatalogException(
                    "Function '${echoedId(name)}' sets requiresUserActivation, which only a " +
                        "rendererOnly function may set"
                )
        }

        private fun refuseExternalRef(schema: JsonObject) {
            firstExternalRef(schema)?.let { (ref, pointer) ->
                throw RcCatalogException(
                    "Unsupported external \$ref '${safe(ref)}' at ${safe(pointer)}"
                )
            }
        }

        private fun pick(
            kind: String,
            source: Map<String, JsonObject>,
            list: List<Entry>?,
            check: (String, JsonObject) -> Unit,
        ): Map<String, JsonObject> {
            if (list == null) return source
            val picked = LinkedHashMap<String, JsonObject>()
            for (item in list) {
                when (item) {
                    is Entry.Keep ->
                        picked[item.name] =
                            source[item.name]
                                ?: throw RcCatalogException(
                                    "Unknown $kind '${echoedId(item.name)}' in the source catalog"
                                )
                    is Entry.Add -> {
                        check(item.name, item.schema)
                        picked[item.name] = item.schema
                    }
                }
            }
            return picked
        }

        /**
         * The `@` envelope mixin keys a flattened schema declares as properties
         * (https://github.com/a2ui-project/a2ui/pull/4558).
         */
        private val ENVELOPE_PROPERTY_NAMES =
            setOf("@catalogId", "@metadata", "@accessibility", "@checks")

        private fun requireIdentifier(kind: String, name: String) {
            if (!isUax31Identifier(name))
                throw RcCatalogException("Invalid UAX #31 $kind identifier: '${safe(name)}'")
        }

        /** The string at [key], null when absent or JSON null. */
        private fun string(holder: JsonObject, key: String): String? =
            when (val value = holder[key]) {
                null,
                JsonNull -> null
                is JsonPrimitive ->
                    if (value.isString) value.content
                    else throw RcCatalogException("'$key' must be a string")
                else -> throw RcCatalogException("'$key' must be a string")
            }

        /** The object at [key] of [holder], null when absent or JSON null. */
        private fun section(holder: JsonObject, key: String, owner: String): JsonObject? =
            when (val value = holder[key]) {
                null,
                JsonNull -> null
                is JsonObject -> value
                else -> throw RcCatalogException("'$key' of $owner must be an object")
            }

        /**
         * [all] cut to the entries the union [union] of [definitions] lists as `#/[section]/name`
         * references; [all] itself when there is no `oneOf` list.
         */
        private fun listedBy(
            definitions: JsonObject?,
            union: String,
            section: String,
            all: Map<String, JsonObject>,
        ): Map<String, JsonObject> {
            val listed = ((definitions?.get(union) as? JsonObject)?.get("oneOf") as? JsonArray)
            if (listed == null) return all
            val prefix = "#/" + section + "/"
            val names = listed.mapNotNull {
                ((it as? JsonObject)?.get("\$ref") as? JsonPrimitive)
                    ?.takeIf { ref -> ref.isString && ref.content.startsWith(prefix) }
                    ?.content
                    ?.removePrefix(prefix)
            }
            return all.filterKeys { it in names }
        }

        private fun entries(document: JsonObject, key: String): Map<String, JsonObject> =
            section(document, key, "the catalog").orEmpty().mapValues { (name, entry) ->
                entry as? JsonObject
                    ?: throw RcCatalogException("'${safe(name)}' in '$key' must be an object")
            }

        /**
         * One entry as upstream serializes it: `component` constant and requirement,
         * `unevaluatedProperties`.
         */
        private fun componentSchema(name: String, entry: JsonObject): JsonObject {
            val schema = LinkedHashMap<String, JsonElement>(entry - DEFS)
            val properties = entry["properties"] as? JsonObject
            if (properties != null && COMPONENT in properties) {
                val constant =
                    (properties[COMPONENT] as? JsonObject)?.get("const") ?: JsonPrimitive(name)
                schema["properties"] =
                    JsonObject(properties + (COMPONENT to JsonObject(mapOf("const" to constant))))
                val required = (entry["required"] as? JsonArray).orEmpty()
                val constantName = JsonPrimitive(COMPONENT)
                schema["required"] =
                    JsonArray(if (constantName in required) required else required + constantName)
            }
            if ("unevaluatedProperties" !in schema)
                schema.remove("additionalProperties")?.let { schema["unevaluatedProperties"] = it }
            return JsonObject(schema)
        }
    }
}
