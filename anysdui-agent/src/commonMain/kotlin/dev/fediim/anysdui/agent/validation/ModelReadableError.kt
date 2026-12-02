package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.agent.sanitizePathForPrompt
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CatalogValidator
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What a [ModelReadableError] reports; decides which of its optional fields are set. */
enum class ModelErrorKind {
    /**
     * [ModelReadableError.unknownName] is the name; [ModelReadableError.allowed] the components of
     * the catalog the node resolves to. When another catalog declares the name,
     * [ModelReadableError.expected] names its `@catalogId`.
     */
    UNKNOWN_COMPONENT,

    /**
     * [ModelReadableError.unknownName] is the property; [ModelReadableError.allowed] the declared
     * ones, minus `component` and `id`.
     */
    UNKNOWN_PROPERTY,

    /** [ModelReadableError.allowed] lists the enum values. */
    INVALID_ENUM,
    MISSING_REQUIRED,

    /**
     * Any other fault; [ModelReadableError.expected] is the validator's message or a fixed
     * description of the expected shape. [ModelReadableError.allowed] lists the tokens for a
     * colour, typography or icon reference, and at a node's `@catalogId` the catalog ids that
     * resolve.
     */
    INVALID_VALUE,
}

/**
 * One validation failure written for a model to repair: where, what was expected, and for a closed
 * set the allowed values.
 *
 * [Invariant] From [classifyComponentErrors] and [AgentMessageValidator.validateReadable], [path]
 * is an RFC 6901 pointer into the refused message's body (a component fault is under
 * `/components/<index>`), and every string is sanitised for a prompt: no control or format
 * character, no line break, no `a2ui` tag; names, path segments and [allowed] values at most
 * `maxEchoedValueChars` and an ellipsis, [expected] at most 200. A cut [allowed] value is no longer
 * a value the model can write. [hint] is advice for the repair, sanitised like [expected]: a
 * closest name (`Did you mean 'Text'?`) or, for lint findings, what to write instead; null when
 * there is none. [Anti-Pattern] An instance built elsewhere carries whatever it was given;
 * [toPromptText] sanitises again.
 */
data class ModelReadableError(
    val path: String,
    val kind: ModelErrorKind,
    val expected: String,
    val allowed: List<String>? = null,
    val unknownName: String? = null,
    val hint: String? = null,
)

/**
 * Classifies [errors], which a runtime validator returned for [components] (paths
 * `/components/<index>/…`), against the node each addresses and the catalog that node resolves to:
 * its own `@catalogId`, else [defaultCatalogId].
 *
 * The paths are RFC 6901 pointers, as the validator reports them: a key's `~` is `~0` and its `/`
 * is `~1`. Each segment is decoded, checked against the node where it names a property, and escaped
 * again with the names capped; a path that cannot be resolved degrades to the deepest pointer known
 * to exist. An error whose path addresses no node of [components] is [ModelErrorKind.INVALID_VALUE]
 * at its sanitised path. [Invariant] Every error given is classified; the caller bounds their
 * number. The cost is the paths' lengths plus, once per call, the size of each closed set listed.
 *
 * @param catalogs the validators the tree was checked with; the first with a node's catalog id owns
 *   the node.
 */
fun classifyComponentErrors(
    errors: List<A2uiError.Validation>,
    components: List<JsonObject>,
    catalogs: List<CatalogValidator>,
    defaultCatalogId: String?,
    limits: AgentLimits = AgentLimits(),
): List<ModelReadableError> {
    val classifier =
        ErrorClassifier(components, catalogs, defaultCatalogId, limits.maxEchoedValueChars)
    // Segments are sanitised one by one; joined, two of them can spell a closing tag, so the
    // pointer is done again.
    return errors.map { error ->
        classifier.classify(error).let {
            it.copy(path = sanitizePathForPrompt(it.path, MAX_PATH_CHARS))
        }
    }
}

/** Most characters of an `expected` text. */
internal const val MAX_EXPECTED_CHARS = 200

/**
 * Most characters of a whole `path`: a rebuilt pointer stays under it, so sanitising one again does
 * not cut it.
 */
internal const val MAX_PATH_CHARS = 1024

/**
 * [error] with every string sanitised again and bounded as [ModelReadableError] says; [allowed] is
 * the sanitised form of its closed set, which the caller makes once for errors that list the same
 * one.
 */
internal fun sanitisedCopy(
    error: ModelReadableError,
    maxEchoedValueChars: Int,
    allowed: List<String>?,
): ModelReadableError =
    ModelReadableError(
        path = sanitizePathForPrompt(error.path, MAX_PATH_CHARS),
        kind = error.kind,
        expected = sanitizeForPrompt(error.expected, MAX_EXPECTED_CHARS),
        allowed = allowed,
        unknownName = error.unknownName?.let { sanitizeForPrompt(it, maxEchoedValueChars) },
        hint = error.hint?.let { sanitizeForPrompt(it, MAX_EXPECTED_CHARS) },
    )

/** Sanitised copies of [errors]; errors with equal `allowed` lists share one sanitised list. */
internal fun sanitisedCopies(
    errors: List<ModelReadableError>,
    maxEchoedValueChars: Int,
): List<ModelReadableError> {
    val sets = HashMap<List<String>, List<String>>()
    return errors.map { error ->
        val allowed =
            error.allowed?.let { raw ->
                sets.getOrPut(raw) { raw.map { sanitizeForPrompt(it, maxEchoedValueChars) } }
            }
        sanitisedCopy(error, maxEchoedValueChars, allowed)
    }
}

/**
 * An error that is not a fault of one node: its own path, or `/` when it has none, and what it
 * says.
 */
internal fun unclassified(error: A2uiError): ModelReadableError =
    when (error) {
        is A2uiError.Validation ->
            ModelReadableError(
                sanitizePathForPrompt(error.path, MAX_PATH_CHARS),
                ModelErrorKind.INVALID_VALUE,
                sanitizeForPrompt(error.message, MAX_EXPECTED_CHARS),
            )
        else ->
            ModelReadableError(
                "/",
                ModelErrorKind.INVALID_VALUE,
                sanitizeForPrompt("${error.code}: ${error.message}", MAX_EXPECTED_CHARS),
            )
    }

private const val COMPONENTS_PREFIX = "/components/"

/**
 * Longest path tail of several segments that is rebuilt; beyond it classification degrades to a
 * shallower pointer (CPU bound), so a rebuilt pointer stays under [MAX_PATH_CHARS].
 */
private const val MAX_WALK_CHARS = 256

private class ErrorClassifier(
    private val components: List<JsonObject>,
    private val owners: List<CatalogValidator>,
    private val defaultCatalogId: String?,
    private val maxNameChars: Int,
) {
    /** Closed sets as they are listed, sanitised once however many errors list them. */
    private val listed = HashMap<List<String?>, List<String>>()

    fun classify(error: A2uiError.Validation): ModelReadableError {
        val located =
            locate(error.path)
                ?: return invalidValue(sanitizePathForPrompt(error.path, MAX_PATH_CHARS), error)
        val (index, rest) = located
        val node = components[index]
        val base = "$COMPONENTS_PREFIX$index"
        return when (rest) {
            "id" ->
                ModelReadableError(
                    path = "$base/id",
                    kind =
                        if (node.containsKey("id")) ModelErrorKind.INVALID_VALUE
                        else ModelErrorKind.MISSING_REQUIRED,
                    expected = "a string id",
                )
            "component" -> classifyComponent(node, "$base/component")
            "catalogId",
            "@catalogId" ->
                invalidValue(
                    "$base/$rest",
                    error,
                    closed("ids") { owners.map { it.catalogId } },
                )
            else -> classifyProperty(node, base, rest, error)
        }
    }

    private fun closed(vararg key: String?, values: () -> Collection<String>): List<String> =
        listed.getOrPut(key.toList()) { values().map(::name) }

    private fun name(raw: String): String = sanitizeForPrompt(raw, maxNameChars)

    private fun text(raw: String): String = sanitizeForPrompt(raw, MAX_EXPECTED_CHARS)

    /** The catalog [node] resolves to, or null when its `catalogId` is not a held id. */
    private fun ownerOf(node: JsonObject): CatalogValidator? {
        val id =
            when (val explicit = node["@catalogId"] ?: node["catalogId"]) {
                null -> defaultCatalogId ?: return null
                else -> (explicit as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
            }
        return owners.firstOrNull { it.catalogId == id }
    }

    private fun classifyComponent(node: JsonObject, path: String): ModelReadableError {
        val element = node["component"]
        val name = (element as? JsonPrimitive)?.takeIf { it.isString }?.content
        val owner = ownerOf(node)
        val componentNames =
            if (owner == null) emptyList()
            else closed("components", owner.catalogId) { owner.components.keys }
        return when {
            element == null ->
                ModelReadableError(
                    path,
                    ModelErrorKind.MISSING_REQUIRED,
                    "a component name",
                    componentNames,
                )
            name == null ->
                ModelReadableError(
                    path,
                    ModelErrorKind.INVALID_VALUE,
                    "a component name string",
                    componentNames,
                )
            else -> {
                val other = owners.firstOrNull { it !== owner && name in it.components }
                ModelReadableError(
                    path = path,
                    kind = ModelErrorKind.UNKNOWN_COMPONENT,
                    expected =
                        if (other == null) {
                            "a component name of this catalog"
                        } else {
                            text(
                                "a component name of this catalog, or \"@catalogId\": \"${other.catalogId}\" on this node to use $name from that catalog"
                            )
                        },
                    allowed = componentNames,
                    unknownName = name(name),
                    hint =
                        suggestName(name, owner?.components?.keys.orEmpty(), true, maxNameChars)
                            ?.let { text("Did you mean '$it'?") },
                )
            }
        }
    }

    private fun classifyProperty(
        node: JsonObject,
        base: String,
        rest: String,
        error: A2uiError.Validation,
    ): ModelReadableError {
        val componentName = (node["component"] as? JsonPrimitive)?.content
        val owner = ownerOf(node)
        // Without an owning definition or a resolvable key, the node is the deepest pointer known
        // to be valid.
        val definition = owner?.components?.get(componentName) ?: return invalidValue(base, error)
        val isKey = { candidate: String -> candidate in node || candidate in definition.required }
        val key =
            unescapeSegment(rest.substringBefore('/')).takeIf(isKey)
                ?: return invalidValue(base, error)
        val propertyPath = "$base/${escapeSegment(key)}"
        if ('/' in rest) {
            // Nested fault inside the property (modifier ops, action fields, ref objects).
            return invalidValue(
                propertyPath + nestedPointer(node[key], rest.substringAfter('/')),
                error,
            )
        }
        val property = definition.properties[key]
        return when {
            key !in node ->
                ModelReadableError(
                    propertyPath,
                    ModelErrorKind.MISSING_REQUIRED,
                    "required property '${name(key)}'",
                )
            property == null ->
                ModelReadableError(
                    path = propertyPath,
                    kind = ModelErrorKind.UNKNOWN_PROPERTY,
                    expected = text("a property declared by $componentName"),
                    allowed =
                        closed("properties", owner.catalogId, componentName) {
                            definition.properties.keys.filter { it !in STRUCTURAL_KEYS }
                        },
                    unknownName = name(key),
                    hint =
                        slotHint(key, definition)
                            ?: suggestName(
                                    key,
                                    definition.properties.keys.filter {
                                        it !in STRUCTURAL_KEYS
                                    },
                                    false,
                                    maxNameChars,
                                )
                                ?.let { text("Did you mean '$it'?") },
                )
            property.enumValues != null ->
                ModelReadableError(
                    propertyPath,
                    ModelErrorKind.INVALID_ENUM,
                    "one of the allowed values",
                    closed("enum", owner.catalogId, componentName, key) {
                        property.enumValues.orEmpty()
                    },
                )
            else -> invalidValue(propertyPath, error, tokens(owner, property.ref))
        }
    }

    /**
     * For text put in a property the component lacks: the slot to hold a separate text component.
     * Only `text` and `label` have one, and only when a `child` or `content` slot holds components.
     */
    private fun slotHint(key: String, definition: CatalogValidator.ComponentDefinition): String? {
        if (key != "text" && key != "label") return null
        val slot =
            listOf("child", "content").firstOrNull {
                typeOf(definition.properties[it]?.ref) in SLOT_TYPES
            } ?: return null
        return text("create a separate text component with this text and put its id in '$slot'")
    }

    /**
     * RFC 6901 tail for [tail], a validator path below a property: each segment is decoded and
     * escaped again with [escapeSegment], so a key holding `/` or `~` is named once and exactly. A
     * tail over [MAX_WALK_CHARS] of several segments stops the pointer at the property; a long tail
     * that is one segment is named only when it is a key of [value].
     */
    private fun nestedPointer(value: JsonElement?, tail: String): String {
        if (tail.isEmpty()) return ""
        if (tail.length > MAX_WALK_CHARS) {
            if ('/' in tail) return ""
            val key = unescapeSegment(tail)
            return if (value is JsonObject && key in value) "/" + escapeSegment(key) else ""
        }
        return tail.split('/').joinToString("") { "/" + escapeSegment(unescapeSegment(it)) }
    }

    /** Splits `/components/<i>/<rest>`; null when the path does not address a node of this tree. */
    private fun locate(path: String): Pair<Int, String>? {
        if (!path.startsWith(COMPONENTS_PREFIX)) return null
        val tail = path.removePrefix(COMPONENTS_PREFIX)
        val index =
            tail.substringBefore('/').toIntOrNull()?.takeIf { it in components.indices }
                ?: return null
        val rest = tail.substringAfter('/', missingDelimiterValue = "")
        return if (rest.isEmpty()) null else index to rest
    }

    private fun tokens(owner: CatalogValidator, ref: String?): List<String>? =
        when (val type = ref?.substringAfterLast('/')) {
            "ColorRef" -> closed("tokens", owner.catalogId, type) { owner.colorTokens.sorted() }
            "TypographyRef" ->
                closed("tokens", owner.catalogId, type) { owner.typographyTokens.sorted() }
            "IconRef" -> closed("tokens", owner.catalogId, type) { owner.iconTokens.sorted() }
            else -> null
        }

    private fun invalidValue(
        path: String,
        error: A2uiError.Validation,
        allowed: List<String>? = null,
    ) = ModelReadableError(path, ModelErrorKind.INVALID_VALUE, text(error.message), allowed)

    /**
     * RFC 6901 escape of one key, capped so a huge key cannot bloat the prompt yet the pointer
     * stays well-formed.
     */
    private fun escapeSegment(key: String): String = name(key).replace("~", "~0").replace("/", "~1")

    /** The key an RFC 6901 [segment] stands for: `~1` is `/`, then `~0` is `~`. */
    private fun unescapeSegment(segment: String): String =
        segment.replace("~1", "/").replace("~0", "~")
}
