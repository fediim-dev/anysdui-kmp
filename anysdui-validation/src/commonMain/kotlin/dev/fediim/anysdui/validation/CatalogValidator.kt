package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.catalog.firstExternalRef
import dev.fediim.anysdui.validation.validation.FunctionDefinition
import dev.fediim.anysdui.validation.validation.LeafAllowance
import dev.fediim.anysdui.validation.validation.ThemeSchema
import dev.fediim.anysdui.validation.validation.childReferenceFieldImpl
import dev.fediim.anysdui.validation.validation.childReferencesImpl
import dev.fediim.anysdui.validation.validation.collectThemeSpecErrors
import dev.fediim.anysdui.validation.validation.parseFunctionDefinitions
import dev.fediim.anysdui.validation.validation.resolveColorTokens
import dev.fediim.anysdui.validation.validation.resolveIconTokens
import dev.fediim.anysdui.validation.validation.resolveTypographyTokens
import dev.fediim.anysdui.validation.validation.validateBrushRefImpl
import dev.fediim.anysdui.validation.validation.validateColorRefImpl
import dev.fediim.anysdui.validation.validation.validateComponentImpl
import dev.fediim.anysdui.validation.validation.validateDimenRefImpl
import dev.fediim.anysdui.validation.validation.validateElevationRefImpl
import dev.fediim.anysdui.validation.validation.validateIconRefImpl
import dev.fediim.anysdui.validation.validation.validateShapeRefImpl
import dev.fediim.anysdui.validation.validation.validateTextStyleOverrideImpl
import dev.fediim.anysdui.validation.validation.validateThemeMotion
import dev.fediim.anysdui.validation.validation.validateThemeSpecImpl
import dev.fediim.anysdui.validation.validation.validateTreeImpl
import dev.fediim.anysdui.validation.validation.validateTypographyRefImpl
import dev.fediim.anysdui.validation.validation.valuePropertiesImpl
import kotlinx.serialization.json.*

/**
 * Validates component nodes and trees against a design system catalog schema.
 *
 * Thread-safe and stateless; emits spec-compliant [A2uiError.Validation] errors. [Invariant] Built
 * through the constructor it knows no catalog `functions`, so it accepts only the built-in
 * `formatString` and `@index` calls; build it with [fromJsonObject] or [fromJsonString] to honour
 * `functions`. [Invariant] A function the catalog declares `agentOnly` is rejected where a
 * component binds it as a call object: in a nested argument, a check, an action, an event's context
 * or message, a `clickable` op, or a property, except a `ChildList`, `Child`, `ComponentId`,
 * theme-reference or `TextStyleOverride` property. Inside a literal `formatString` template it is
 * rejected only in a `Dynamic*` property. [Invariant] On a [SurfaceHost] the `allowedCallers` of
 * its functions also bound what the agent may call and which bound calls are sent to the agent; an
 * absent `allowedCallers` is `rendererOnly`. [Invariant] Holds exactly [catalogId]: a component or
 * call whose `catalogId` (else the surface default) is any other id fails at `…/catalogId`.
 * [Invariant] `validateTree` enforces `allowedParents`/`allowedChildren` on edges inside the
 * message (`root` sits under `Surface`), and no node may be a `Surface`. [Invariant] Built with the
 * catalog's extension file (`anysdui_types.<slug>.json`) it also holds that file's
 * `$defs.ThemeSpec`, which [agentThemeSchemaErrors] checks an agent theme against; without it, or
 * with a file that has no `ThemeSpec`, that check finds nothing. [Invariant] The token sets
 * ([colorTokens], [typographyTokens], [iconTokens]) come from the first hit of: the catalog's own
 * `$defs.<ColorRef|TypographyRef|IconRef>` enum; the built-in set, only for a `urn:anysdui:` id
 * whose slug is exactly `sample-designsystem`, `compose-material3`, `compose-material` or
 * `compose-foundation` (any other id, one containing `material` or `foundation` included, gets
 * none); the same `$defs` enum of the extension file; else empty. An ill-shaped catalog
 * `$defs.<Ref>`, or one whose enum has a non-string item, gives an empty set. [Invariant] A
 * property value that reaches a leaf `$defs` definition is checked against it, within one allowance
 * per validated message (a `validateTree`, or a lone `validateComponent`): 2^16 schema units plus 8
 * per JSON node and 1 per 64 characters of key of each such value, and 2^25 regex steps for
 * `pattern`; number reads, name lookups and text compares are charged by length; a value whose
 * charge does not fit fails closed with one `invalid_value` error. [Recipe] Parse validator from
 * JSON string
 *
 * ```
 * val validator = CatalogValidator.fromJsonString(catalogJson, extensionTypesJson)
 * ```
 */
class CatalogValidator(
    val catalogId: String,
    val components: Map<String, ComponentDefinition>,
    val defs: JsonObject = JsonObject(emptyMap()),
) : SduiValidator {

    override val supportedCatalogIds: List<String> = listOf(catalogId)

    override fun canValidate(catalogId: String): Boolean = this.catalogId == catalogId

    /**
     * Set of color tokens valid for this catalog, resolved from defs, the built-in set of an exact
     * built-in catalog id, or `$defs.ColorRef` of the extension file, in that order.
     */
    val colorTokens: Set<String> by lazy { resolveColorTokens() }

    /**
     * Set of typography tokens valid for this catalog, resolved from defs, the built-in set of an
     * exact built-in catalog id, or `$defs.TypographyRef` of the extension file, in that order.
     */
    val typographyTokens: Set<String> by lazy { resolveTypographyTokens() }

    /**
     * Set of icon tokens valid for this catalog, resolved from defs, the built-in set of an exact
     * built-in catalog id, or `$defs.IconRef` of the extension file, in that order.
     */
    val iconTokens: Set<String> by lazy { resolveIconTokens() }

    internal val catalogSlug: String
        get() =
            when {
                catalogId.startsWith("urn:anysdui:") ->
                    catalogId.removePrefix("urn:anysdui:").substringBefore(":")
                catalogId.isNotEmpty() -> catalogId
                else -> ""
            }

    /**
     * The catalog's `functions`, by name.
     *
     * [Invariant] Assigned once inside [fromJsonObject], before the instance escapes, so the
     * validator stays effectively stateless; empty for a validator built through the constructor,
     * which then accepts only the built-in functions (`formatString`, `@index`).
     */
    @AnysduiInternalApi
    @kotlin.concurrent.Volatile
    var functionDefinitions: Map<String, FunctionDefinition> = emptyMap()
        private set

    /**
     * The catalog's declared `protocolVersion`, or null when it declares none, which means
     * unchecked (not the schema's 0.9 default). Assigned once inside [fromJsonObject], like
     * [functionDefinitions].
     */
    @AnysduiInternalApi
    @kotlin.concurrent.Volatile
    var protocolVersion: String? = null
        private set

    @kotlin.concurrent.Volatile
    internal var sourceExtensionTypes: JsonObject? = null
        private set

    @kotlin.concurrent.Volatile private var themeSchema: ThemeSchema? = null

    /**
     * Checks an agent [theme] against the `$defs.ThemeSpec` of the extension file this validator
     * was built with, paths below [basePath].
     *
     * [Invariant] Empty when no schema is held. Returns at most 100 errors plus one at [basePath]
     * that counts the rest; messages name the failed keyword and never a value of [theme]. Enforces
     * `type`, `enum`, `pattern`, `minimum`, `maximum` and schema-valued `additionalProperties`;
     * unknown keys are ignored (RFC-0006 MD-8). Never throws, given the host schema's `pattern`s
     * run in linear time. Runs no check of [validateThemeSpec]'s. [Anti-Pattern] A host schema with
     * nested or unbounded quantifiers (`(a+)+`): its patterns run on agent strings up to the theme
     * size limit with a backtracking engine.
     */
    @AnysduiInternalApi
    fun agentThemeSchemaErrors(
        theme: JsonObject,
        surfaceId: String,
        basePath: String,
    ): List<A2uiError.Validation> = themeSchema?.errors(theme, surfaceId, basePath) ?: emptyList()

    /**
     * One catalog component. [allowedParents] and [allowedChildren] are the catalog's composition
     * rules (null: unrestricted); `Surface` in [allowedParents] admits the node with id `root`.
     * [ownEnvelopeKeys] are the legacy bare envelope keys (`catalogId`, `metadata`,
     * `accessibility`, `checks`) the component's own schema declares as properties of its own: they
     * stay properties and are not read as the ComponentCommon envelope.
     */
    data class ComponentDefinition(
        val name: String,
        val properties: Map<String, PropertyDefinition>,
        val required: Set<String>,
        val allowedParents: List<String>? = null,
        val allowedChildren: List<String>? = null,
        val ownEnvelopeKeys: Set<String> = emptySet(),
    ) {
        internal val allowedParentSet: Set<String>? = allowedParents?.toSet()
        internal val allowedChildSet: Set<String>? = allowedChildren?.toSet()
    }

    data class PropertyDefinition(
        val name: String,
        val ref: String? = null,
        val enumValues: List<String>? = null,
        val schema: JsonObject? = null,
    ) {
        internal val enumSet: Set<String>? = enumValues?.toSet()
    }

    override fun validateComponent(
        componentJson: JsonObject,
        surfaceId: String,
        componentIndex: Int?,
        defaultCatalogId: String?,
    ): List<A2uiError.Validation> {
        val basePath = if (componentIndex != null) "/components/$componentIndex" else ""
        val canonical =
            when (val result = canonicalComponent(componentJson, defaultCatalogId, basePath)) {
                is CanonicalEnvelope.Invalid -> return listOf(result.toValidation(surfaceId))
                is CanonicalEnvelope.Ok -> result.component
            }
        return validateComponentScoped(
            canonical,
            surfaceId,
            componentIndex,
            FunctionScope(defaultCatalogId, mapOf(catalogId to this), leaf = LeafAllowance(null)),
        )
    }

    /** The key set a component of this catalog declares as its own is left bare. */
    @AnysduiInternalApi
    override fun canonicalComponent(
        component: JsonObject,
        defaultCatalogId: String?,
        basePath: String,
    ): CanonicalEnvelope =
        canonicalComponentEnvelope(
            component,
            (component["component"] as? JsonPrimitive)?.content?.let {
                components[it]?.ownEnvelopeKeys
            } ?: emptySet(),
            basePath,
        )

    /** Validates one component whose catalog and function calls resolve within [scope]. */
    internal fun validateComponentScoped(
        componentJson: JsonObject,
        surfaceId: String,
        componentIndex: Int?,
        scope: FunctionScope,
    ): List<A2uiError.Validation> =
        validateComponentImpl(componentJson, surfaceId, componentIndex, scope)

    /**
     * The LENIENT placeholder type: `Text`, else `DsText`, else the first name containing `Text`,
     * else `"Text"`.
     */
    internal val lenientPlaceholder: String
        get() =
            when {
                components.containsKey("Text") -> "Text"
                components.containsKey("DsText") -> "DsText"
                else -> components.keys.firstOrNull { it.contains("Text") } ?: "Text"
            }

    /**
     * Validates [value] against the [ColorRef] schema, resolving tokens against [colorTokens].
     *
     * Optional alpha must be in range [0.0, 1.0]. Hex colors must conform to #RRGGBB or #AARRGGBB.
     * Appends any validation failures to [errors] and returns them.
     */
    fun validateColorRef(
        value: JsonElement,
        surfaceId: String = "global",
        path: String = "",
        errors: MutableList<A2uiError.Validation> = mutableListOf(),
    ): List<A2uiError.Validation> = validateColorRefImpl(value, surfaceId, path, errors)

    /**
     * Validates [value] against the [TypographyRef] schema, resolving tokens against
     * [typographyTokens].
     *
     * Appends any validation failures to [errors] and returns them.
     */
    fun validateTypographyRef(
        value: JsonElement,
        surfaceId: String = "global",
        path: String = "",
        errors: MutableList<A2uiError.Validation> = mutableListOf(),
    ): List<A2uiError.Validation> = validateTypographyRefImpl(value, surfaceId, path, errors)

    /**
     * Validates [value] against the [IconRef] schema, resolving tokens against [iconTokens].
     *
     * Appends any validation failures to [errors] and returns them.
     */
    fun validateIconRef(
        value: JsonElement,
        surfaceId: String = "global",
        path: String = "",
        errors: MutableList<A2uiError.Validation> = mutableListOf(),
    ): List<A2uiError.Validation> = validateIconRefImpl(value, surfaceId, path, errors)

    /**
     * Validates [value] against the [DimenRef] schema (non-negative number or typed token object).
     *
     * Appends any validation failures to [errors] and returns them.
     */
    fun validateDimenRef(
        value: JsonElement,
        surfaceId: String = "global",
        path: String = "",
        errors: MutableList<A2uiError.Validation> = mutableListOf(),
    ): List<A2uiError.Validation> = validateDimenRefImpl(value, surfaceId, path, errors)

    /**
     * Validates [value] against the [ElevationRef] schema (non-negative number or typed token
     * object).
     *
     * Appends any validation failures to [errors] and returns them.
     */
    fun validateElevationRef(
        value: JsonElement,
        surfaceId: String = "global",
        path: String = "",
        errors: MutableList<A2uiError.Validation> = mutableListOf(),
    ): List<A2uiError.Validation> = validateElevationRefImpl(value, surfaceId, path, errors)

    /**
     * Validates [value] against the [ShapeRef] schema (shape token, roundedCorner, circle, or
     * rectangle).
     *
     * Appends any validation failures to [errors] and returns them.
     */
    fun validateShapeRef(
        value: JsonElement,
        surfaceId: String = "global",
        path: String = "",
        errors: MutableList<A2uiError.Validation> = mutableListOf(),
    ): List<A2uiError.Validation> = validateShapeRefImpl(value, surfaceId, path, errors)

    /**
     * Validates [value] against the [BrushRef] schema (solid, linearGradient, radialGradient,
     * sweepGradient, shader, or meshGradient).
     *
     * Gradients require at least two colors; stops must be in range [0.0, 1.0]. Appends any
     * validation failures to [errors] and returns them.
     */
    fun validateBrushRef(
        value: JsonElement,
        surfaceId: String = "global",
        path: String = "",
        errors: MutableList<A2uiError.Validation> = mutableListOf(),
    ): List<A2uiError.Validation> = validateBrushRefImpl(value, surfaceId, path, errors)

    /**
     * Validates [value] against the [TextStyleOverride] schema.
     *
     * fontWeight must be in [100, 900]; maxLines >= 1; fontSize and lineHeight > 0.0. Appends any
     * validation failures to [errors] and returns them.
     */
    fun validateTextStyleOverride(
        value: JsonElement,
        surfaceId: String = "global",
        path: String = "",
        errors: MutableList<A2uiError.Validation> = mutableListOf(),
    ): List<A2uiError.Validation> = validateTextStyleOverrideImpl(value, surfaceId, path, errors)

    override fun validateTree(
        components: List<JsonObject>,
        surfaceId: String,
        mode: ValidationMode,
        defaultCatalogId: String?,
    ): ValidationResult =
        validateTreeImpl(components, surfaceId, mode, defaultCatalogId, LeafAllowance(null))

    override fun childReferences(
        componentJson: JsonObject,
        defaultCatalogId: String?,
    ): List<String>? = childReferencesImpl(componentJson, defaultCatalogId)

    override fun childReferenceField(
        componentJson: JsonObject,
        childId: String,
        defaultCatalogId: String?,
    ): String? = childReferenceFieldImpl(componentJson, childId, defaultCatalogId)

    override fun valueProperties(
        componentJson: JsonObject,
        defaultCatalogId: String?,
    ): Set<String> = valuePropertiesImpl(componentJson, defaultCatalogId)

    companion object {
        /** Maximum number of modifier operations permitted in a single component modifier array. */
        const val MAX_MODIFIER_OPS = 32

        /**
         * The implicit root container every surface has; no catalog may define it and no node may
         * use it.
         */
        internal const val SURFACE_COMPONENT = "Surface"

        /** Set of modifier op type strings supported by this runtime catalog validator. */
        val DECLARED_MODIFIER_OPS: Set<String> =
            setOf(
                "padding",
                "fillMaxWidth",
                "fillMaxHeight",
                "fillMaxSize",
                "size",
                "background",
                "clickable",
                "weight",
                "alignHorizontally",
                "alignVertically",
                "align",
                "border",
                "clip",
                "shadow",
                "alpha",
                "sizeIn",
                "aspectRatio",
                "offset",
                "rotate",
                "scale",
                "zIndex",
                "testTag",
                "wrapContentWidth",
                "wrapContentHeight",
                "wrapContentSize",
                "graphicsLayer",
            )

        /**
         * Constructs a [CatalogValidator] from a parsed catalog [JsonObject].
         *
         * @param extensionTypes the catalog's `anysdui_types.<slug>.json`, or null. Its
         *   `$defs.ThemeSpec`, when present, is what [agentThemeSchemaErrors] checks against; its
         *   `$defs.ColorRef`, `TypographyRef` and `IconRef` enums are the token sets of a catalog
         *   that declares none of its own and matches no built-in set. A missing or malformed one
         *   gives an empty set; an enum with a non-string item counts as malformed.
         * @throws IllegalArgumentException if a `$ref` in the components, functions or `$defs`
         *   points outside the document ([firstExternalRef]; message "Unsupported external $ref",
         *   in every version, because no other catalog is followed), if the catalog defines
         *   `Surface`, the reserved implicit root container, or if the local `$ref`s of a
         *   component's schema form a cycle or a chain of more than [MAX_JSON_DEPTH] links through
         *   `$defs`, or if [root] nests arrays and objects deeper than [MAX_JSON_DEPTH]: validation
         *   walks a catalog's schemas once per level. Also if building the components reads more
         *   than [MAX_CATALOG_LOAD_ENTRIES] entries of `$defs`, or if a `$ref` it follows there (a
         *   component's, an `allOf` item's, a definition's) is longer than [MAX_REF_CHARS]
         *   characters, or if a property name or `required` name it reads there is longer than
         *   [MAX_PROPERTY_NAME_CHARS] characters. Also if any primitive under a `$ref` key anywhere
         *   in [root] is longer than [MAX_REF_CHARS] characters, followed or not: a string, a
         *   number or a bare value, as the readers take them all through `content`. It may sit in a
         *   property, a property's schema, a definition only a property reaches, a function's
         *   argument schema, or a `default`, `examples` or `const` value. The message gives the
         *   first 64 characters of the reference. Also if [extensionTypes] nests arrays and objects
         *   deeper than [MAX_JSON_DEPTH], if its `$defs` or `ThemeSpec` is not an object, or if
         *   that `ThemeSpec` uses a keyword other than `type`, `properties`,
         *   `additionalProperties`, `enum`, `minimum`, `maximum`, `pattern`, `description`, `title`
         *   and `$comment`, or gives one a value of the wrong shape or a `pattern` that does not
         *   compile.
         */
        fun fromJsonObject(
            root: JsonObject,
            extensionTypes: JsonObject? = null,
        ): CatalogValidator {
            require(!exceedsJsonDepth(root)) { DEEP_CATALOG_MESSAGE }
            require(extensionTypes == null || !exceedsJsonDepth(extensionTypes)) {
                DEEP_EXTENSION_TYPES_MESSAGE
            }
            val themeSchema = extensionTypes?.let { readThemeSchema(it) }
            val catalogId = (root["catalogId"] as? JsonPrimitive)?.content ?: ""

            val defs = (root["\$defs"] as? JsonObject) ?: JsonObject(emptyMap())
            val componentsObj = (root["components"] as? JsonObject) ?: JsonObject(emptyMap())
            require(SURFACE_COMPONENT !in componentsObj) {
                "Catalog '${echoedId(catalogId)}' defines '$SURFACE_COMPONENT', which is reserved for the surface's implicit root container"
            }

            val read = EntryCount()
            val components = componentsObj.mapValues { (name, compElem) ->
                parseComponentDefinition(name, compElem.jsonObject, defs, read)
            }
            // After the components, so the refusal naming a component still comes first for a
            // reference the build followed.
            longRefIn(root)?.let { ref ->
                throw IllegalArgumentException(
                    "Catalog '${echoedId(catalogId)}': a \$ref longer than $MAX_REF_CHARS characters, beginning '${echoedId(ref)}'"
                )
            }
            firstExternalRef(
                    JsonObject(
                        root.filterKeys {
                            it == "components" || it == "functions" || it == "\$defs"
                        }
                    )
                )
                ?.let { (ref, pointer) ->
                    throw IllegalArgumentException(
                        "Catalog '${echoedId(catalogId)}': Unsupported external \$ref '${echoedId(ref)}' at ${echoedId(pointer)}"
                    )
                }
            return CatalogValidator(catalogId, components, defs).also {
                it.functionDefinitions = parseFunctionDefinitions(root["functions"] as? JsonObject)
                it.protocolVersion =
                    (root["protocolVersion"] as? JsonPrimitive)?.takeIf { v -> v.isString }?.content
                it.themeSchema = themeSchema
                it.sourceExtensionTypes = extensionTypes
            }
        }

        private fun readThemeSchema(extensionTypes: JsonObject): ThemeSchema? {
            val defs = extensionTypes["\$defs"] ?: return null
            require(defs is JsonObject) { "Extension types: '\$defs' must be an object" }
            return defs["ThemeSpec"]?.let { ThemeSchema.parse(it) }
        }

        /**
         * Constructs a [CatalogValidator] from a raw catalog JSON string.
         *
         * Throws [kotlinx.serialization.SerializationException] if [jsonStr] cannot be parsed as
         * valid JSON.
         *
         * @param extensionTypesJson the catalog's `anysdui_types.<slug>.json` text, or null; see
         *   [fromJsonObject]'s `extensionTypes`, which also says which tokens it supplies.
         * @throws IllegalArgumentException as [fromJsonObject] does; a document nested deeper than
         *   [MAX_JSON_DEPTH] is refused before it is parsed, [extensionTypesJson] too.
         */
        fun fromJsonString(jsonStr: String, extensionTypesJson: String? = null): CatalogValidator {
            require(!exceedsJsonDepth(jsonStr)) { DEEP_CATALOG_MESSAGE }
            require(extensionTypesJson == null || !exceedsJsonDepth(extensionTypesJson)) {
                DEEP_EXTENSION_TYPES_MESSAGE
            }
            val root = Json.parseToJsonElement(jsonStr).jsonObject
            val extensionTypes = extensionTypesJson?.let { Json.parseToJsonElement(it).jsonObject }
            return fromJsonObject(root, extensionTypes)
        }

        /**
         * Most entries [fromJsonObject] reads out of `$defs` while it builds one catalog's
         * components: one per local `$ref` link followed, plus the properties, `required` names and
         * `enum` values of every definition it reads on the way. A definition is read again for
         * every component and `allOf` item that refers to it, so this bounds work and memory a
         * short document could otherwise multiply. What a component or an `allOf` item holds itself
         * is read once and is not counted. The agent SDK refuses at the same number.
         */
        internal const val MAX_CATALOG_LOAD_ENTRIES = 65_536

        /**
         * Longest `$ref` string [fromJsonObject] accepts where it follows one: a definition's own
         * `$ref` is scanned again each time the definition is read, which
         * [MAX_CATALOG_LOAD_ENTRIES] counts as one entry whatever its length.
         */
        internal const val MAX_REF_CHARS = 1_024

        /**
         * Longest property or `required` name [fromJsonObject] accepts in a definition it reads out
         * of `$defs`: a definition's names are inserted again on every re-read, and
         * [MAX_CATALOG_LOAD_ENTRIES] charges each as one entry whatever its length.
         */
        internal const val MAX_PROPERTY_NAME_CHARS = 256

        /**
         * The first primitive under a `$ref` key anywhere in [root] longer than [MAX_REF_CHARS].
         */
        private fun longRefIn(root: JsonElement): String? {
            val pending = ArrayDeque<JsonElement>()
            pending.addLast(root)
            while (pending.isNotEmpty()) {
                when (val node = pending.removeLast()) {
                    is JsonObject ->
                        for ((key, child) in node) {
                            if (key == "\$ref" && child is JsonPrimitive) {
                                if (child.content.length > MAX_REF_CHARS) return child.content
                            } else pending.addLast(child)
                        }
                    is JsonArray -> node.forEach { pending.addLast(it) }
                    else -> Unit
                }
            }
            return null
        }

        /** The entries read so far while one catalog loads. */
        private class EntryCount {
            var entries = 0
        }

        private const val DEEP_CATALOG_MESSAGE =
            "Catalog document is nested deeper than $MAX_JSON_DEPTH levels"

        private const val DEEP_EXTENSION_TYPES_MESSAGE =
            "Extension types document is nested deeper than $MAX_JSON_DEPTH levels"

        private val COMPONENT_COMMON_SCHEMA: JsonObject by lazy {
            buildJsonObject {
                put("type", "object")
                put(
                    "properties",
                    buildJsonObject {
                        put(
                            "id",
                            buildJsonObject {
                                put(
                                    "\$ref",
                                    "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/ComponentId",
                                )
                            },
                        )
                        put(
                            "@accessibility",
                            buildJsonObject {
                                put(
                                    "\$ref",
                                    "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/AccessibilityAttributes",
                                )
                            },
                        )
                    },
                )
                put(
                    "required",
                    buildJsonArray {
                        add("id")
                    },
                )
            }
        }

        private fun parseComponentDefinition(
            name: String,
            obj: JsonObject,
            defs: JsonObject,
            read: EntryCount,
        ): ComponentDefinition {
            val allOf = obj["allOf"]?.jsonArray
            val properties = mutableMapOf<String, PropertyDefinition>()
            val required = mutableSetOf<String>()

            // Called with a collection's size before it is walked, so a refused catalog costs no
            // more than the bound.
            fun count(entries: Int) {
                // Compared before it is added, so the sum cannot wrap.
                require(entries <= MAX_CATALOG_LOAD_ENTRIES - read.entries) {
                    "Catalog component '${echoedId(name)}': loading the catalog reads more than $MAX_CATALOG_LOAD_ENTRIES " +
                        "entries of \$defs (links, properties, required names and enum values, counted for every component that reaches them)"
                }
                read.entries += entries
            }

            // `chain` holds the `$defs` keys followed to reach [itemObj]: a key met again is a
            // cycle, and the chain's
            // length bounds the recursion, which the JSON depth guard cannot see (the links are
            // flat in the document).
            val componentChain = LinkedHashSet<String>()

            fun inspectSchema(itemObj: JsonObject, chain: MutableSet<String> = componentChain) {
                // Only a definition can be read more than once; what a component or an `allOf` item
                // holds itself
                // (and the built-in common schema, read with no chain) is read once and is not
                // counted.
                fun countShared(entries: Int) {
                    if (chain.isNotEmpty()) count(entries)
                }
                fun requireShortDefinitionName(entry: String, what: String) {
                    if (chain.isEmpty()) return
                    require(entry.length <= MAX_PROPERTY_NAME_CHARS) {
                        "Catalog component '${echoedId(name)}': $what in \$defs longer than $MAX_PROPERTY_NAME_CHARS characters, beginning '${echoedId(entry)}'"
                    }
                }
                val ref = itemObj["\$ref"]?.jsonPrimitive?.content
                if (ref != null) {
                    require(ref.length <= MAX_REF_CHARS) {
                        "Catalog component '${echoedId(name)}': a \$ref longer than $MAX_REF_CHARS characters, beginning '${echoedId(ref)}'"
                    }
                    if (ref.startsWith("#/\$defs/")) {
                        val defKey = ref.removePrefix("#/\$defs/")
                        val defObj = defs[defKey]?.jsonObject
                        if (defObj != null) {
                            require(defKey !in chain) {
                                "Catalog component '${echoedId(name)}': \$defs '${echoedId(defKey)}' refers to itself through \$ref"
                            }
                            require(chain.size < MAX_JSON_DEPTH) {
                                "Catalog component '${echoedId(name)}': a chain of more than $MAX_JSON_DEPTH \$ref links, at \$defs '${echoedId(defKey)}'"
                            }
                            count(1)
                            chain.add(defKey)
                            inspectSchema(defObj, chain)
                            chain.remove(defKey)
                        } else if (defKey == "ComponentCommon") {
                            inspectSchema(COMPONENT_COMMON_SCHEMA, LinkedHashSet())
                        }
                    } else if (
                        ref.contains("common_types.json#/\$defs/ComponentCommon") ||
                            ref.endsWith("/ComponentCommon")
                    ) {
                        inspectSchema(COMPONENT_COMMON_SCHEMA, LinkedHashSet())
                    } else if (
                        ref.contains("common_types.json#/\$defs/Checkable") ||
                            ref.endsWith("/Checkable") ||
                            ref.endsWith("#/\$defs/Checkable")
                    ) {
                        properties["@checks"] =
                            PropertyDefinition(
                                "@checks",
                                ref =
                                    "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/Checkable",
                            )
                    }
                }

                val props = itemObj["properties"]?.jsonObject
                if (props != null) {
                    countShared(props.size)
                    for ((propName, propVal) in props) {
                        requireShortDefinitionName(propName, "a property name")
                        val propObj = propVal.jsonObject
                        val propRef = propObj["\$ref"]?.jsonPrimitive?.content
                        val enumValues =
                            propObj["enum"]
                                ?.jsonArray
                                ?.also { countShared(it.size) }
                                ?.mapNotNull { (it as? JsonPrimitive)?.content }
                        properties[propName] =
                            PropertyDefinition(
                                propName,
                                propRef,
                                enumValues,
                                leafDefinitionSchema(propRef, propObj, defs),
                            )
                    }
                }

                val req = itemObj["required"]?.jsonArray
                if (req != null) {
                    countShared(req.size)
                    for (r in req) {
                        (r as? JsonPrimitive)?.content?.let {
                            requireShortDefinitionName(it, "a required name")
                            required.add(it)
                        }
                    }
                }
            }

            // An item's own `allOf` (a peer catalog's basic-shaped component, #1208) is read too,
            // bounded by MAX_JSON_DEPTH.
            fun inspectItem(item: JsonObject, level: Int) {
                inspectSchema(item)
                val nested = item["allOf"]?.jsonArray ?: return
                require(level < MAX_JSON_DEPTH) {
                    "Catalog component '${echoedId(name)}': allOf nested more than $MAX_JSON_DEPTH levels"
                }
                for (inner in nested) inspectItem(inner.jsonObject, level + 1)
            }

            if (allOf != null) {
                for (item in allOf) {
                    inspectItem(item.jsonObject, 1)
                }
                // The component's own properties beside `allOf`, read last so they win.
                inspectSchema(JsonObject(obj - "allOf" - "\$ref"))
            } else {
                inspectSchema(obj)
            }

            fun names(key: String): List<String>? =
                (obj[key] as? JsonArray)?.mapNotNull {
                    (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content
                }

            val ownKeys = fillOwnEnvelopeKeys(obj, properties, defs)

            return ComponentDefinition(
                name,
                properties,
                required,
                names("allowedParents"),
                names("allowedChildren"),
                ownKeys,
            )
        }

        /**
         * Validates a ThemeSpec JSON object against RFC-0002 §5.2, §5.3, and §6 security
         * invariants.
         *
         * [Invariant] Never throws; emits spec-compliant [A2uiError.Validation] errors. [Invariant]
         * Returns at most 100 errors plus one at `basePath` that counts the rest, and another 100
         * plus one at `basePath/motion` for the `motion` section (the cap is per scope), and cuts
         * every name or value of the theme echoed in a `message` or `path` to 64 characters plus
         * `…`. [Invariant] Error paths are prefixed with `basePath`, by default the `createSurface`
         * theme path (`/metadata/extensions/anysdui_theme`); pass `basePath` when validating a
         * theme from any other source.
         */
        fun validateThemeSpec(
            themeObj: JsonObject,
            surfaceId: String,
            basePath: String = THEME_SPEC_DEFAULT_PATH,
        ): List<A2uiError.Validation> =
            dev.fediim.anysdui.validation.validateThemeSpec(themeObj, surfaceId, basePath)
    }
}

/**
 * Validates [components] as [SduiValidator.validateTree] does, with the leaf `pattern` work of the
 * message also drawn from [regexBudget], a host's bucket.
 *
 * A [CatalogValidator] and a [CompositeCatalogValidator] run with the bucket; any other validator
 * runs its own 4-argument `validateTree`, without it. The leaf work of the message is capped at
 * `MAX_LEAF_PATTERN_STEPS` regex steps whatever the bucket holds.
 */
@AnysduiInternalApi
fun SduiValidator.validateTreeWithRegexBudget(
    components: List<JsonObject>,
    surfaceId: String,
    mode: ValidationMode,
    defaultCatalogId: String?,
    regexBudget: RegexStepBudget?,
): ValidationResult =
    when (this) {
        is CatalogValidator ->
            validateTreeImpl(
                components,
                surfaceId,
                mode,
                defaultCatalogId,
                LeafAllowance(regexBudget),
            )
        is CompositeCatalogValidator ->
            validateTree(
                components,
                surfaceId,
                mode,
                defaultCatalogId,
                LeafAllowance(regexBudget),
            )
        else -> validateTree(components, surfaceId, mode, defaultCatalogId)
    }

/**
 * Where a `createSurface` theme lives, relative to the message body; [validateThemeSpec]'s default
 * `basePath`.
 */
private const val THEME_SPEC_DEFAULT_PATH = "/metadata/extensions/${CreateSurface.ANYSDUI_THEME}"

/**
 * Validates a ThemeSpec JSON object against RFC-0002 §5.2, §5.3, and §6 security invariants.
 *
 * Enforces caps on token counts (<= 256 per kind), components (<= 64), modifier ops (<= 32 per
 * style block), alias hops (<= 8), circular alias detection, hex color validation, font family
 * allowlist, and state layer bounds.
 *
 * [Invariant] Never throws; emits spec-compliant [A2uiError.Validation] errors. [Invariant] Returns
 * at most 100 errors plus one at `basePath` that counts the rest, and another 100 plus one at
 * `basePath/motion` for the `motion` section (the cap is per scope), and cuts every name or value
 * of the theme echoed in a `message` or `path` to 64 characters plus `…`. [Invariant] Error paths
 * are prefixed with `basePath`, by default the `createSurface` theme path
 * (`/metadata/extensions/anysdui_theme`); pass `basePath` when validating a theme from any other
 * source.
 */
fun validateThemeSpec(
    themeObj: JsonObject,
    surfaceId: String,
    basePath: String = THEME_SPEC_DEFAULT_PATH,
): List<A2uiError.Validation> = validateThemeSpecImpl(themeObj, surfaceId, basePath)

/**
 * The verdict of [checkThemeSpec]: all [errors], the [theme] that may apply, and whether only its
 * `motion` was refused.
 *
 * [Invariant] [theme] is null when an error lies outside `/motion`; it is the checked theme minus
 * `motion` when [motionDropped]; it is the checked theme itself when [errors] is empty.
 */
@AnysduiInternalApi
class ThemeCheck(
    val errors: List<A2uiError.Validation>,
    val theme: JsonObject?,
    val motionDropped: Boolean,
)

/**
 * Validates a theme as [validateThemeSpec] does, but in two scopes (RFC-0006 MD-7): the theme
 * without `motion`, and `motion` alone. An invalid `motion` is dropped by itself, the rest of the
 * theme still applies.
 *
 * [Invariant] Never throws. [Invariant] Each scope has its own 100-error cap, so a motion flood
 * never hides the theme's errors. [Invariant] A summary error at `basePath` (more than 100 theme
 * errors) lies outside `/motion` and so drops the whole theme; the shipped schemas cannot reach it
 * with motion alone.
 */
@AnysduiInternalApi
fun checkThemeSpec(
    themeObj: JsonObject,
    surfaceId: String,
    basePath: String = THEME_SPEC_DEFAULT_PATH,
): ThemeCheck {
    val themeErrors =
        collectThemeSpecErrors(themeObj, surfaceId, basePath).withSummary(surfaceId, basePath)
    val motionErrors = validateThemeMotion(themeObj, surfaceId, basePath)
    val errors = themeErrors + motionErrors
    return when {
        themeErrors.isNotEmpty() -> ThemeCheck(errors, null, false)
        motionErrors.isNotEmpty() ->
            ThemeCheck(errors, JsonObject(themeObj.filterKeys { it != "motion" }), true)
        else -> ThemeCheck(errors, themeObj, false)
    }
}
