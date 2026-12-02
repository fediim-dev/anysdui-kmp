package dev.fediim.anysdui.agent.processor

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.catalog.catalogRefusal
import dev.fediim.anysdui.agent.catalog.checkedValidator
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.validation.catalog.RcCatalog
import dev.fediim.anysdui.validation.catalog.RcCatalogException
import dev.fediim.anysdui.validation.catalog.publishedCommonTypes
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Negotiates the catalogs active for one renderer: the registered catalogs it names and, when
 * accepted, the catalogs it sent inline.
 *
 * - No capabilities at all activates every registered catalog, in registration order; with none
 *   registered that is an empty list.
 * - Otherwise the result is in the renderer's order: registered catalogs it names (each once,
 *   unknown ids ignored), then accepted inline catalogs. An empty result is refused, because the
 *   session would have nothing to render.
 * - Registered catalogs are the transformed ones; inline catalogs carry no transformers.
 *   [Invariant] Every catalog returned has passed the `$ref` chain check and a `CatalogValidator`
 *   has been built from it once, so a later validator build cannot fail or overflow the stack.
 *   [Invariant] Inline catalogs are bounded and shape-checked even when [acceptsInlineCatalogs] is
 *   false: a malformed one, or one holding a local `$ref` that resolves neither inside itself nor
 *   to a common-types definition, is refused in both modes. The registered catalogs are not
 *   modified.
 * - An accepted inline catalog whose id is already active (a registered catalog the renderer named,
 *   or an earlier inline catalog) is dropped; one whose id is a registered catalog the renderer did
 *   not name is refused.
 *
 * @param rendererCapabilities null only when the request carried no capabilities object.
 * @param acceptsInlineCatalogs True lets the renderer add catalogs of its own. Their `instructions`
 *   and every `description` in them then reach the system prompt, so turn it on only for renderers
 *   trusted to write there.
 * @throws A2uiCatalogException for two registered catalogs with one id, an inline catalog over a
 *   limit, malformed, holding an unresolvable local `$ref` or taking the id of a registered catalog
 *   the renderer did not name, an empty result or an active catalog a validator cannot be built
 *   from.
 */
fun resolveCatalogs(
    catalogs: List<CatalogConfig>,
    rendererCapabilities: A2uiRendererCapabilities?,
    acceptsInlineCatalogs: Boolean = false,
    limits: AgentLimits = AgentLimits(),
): List<RcCatalog> {
    val registered = LinkedHashMap<String, RcCatalog>()
    for (config in catalogs) {
        val catalog = config.transformedCatalog
        if (registered.put(catalog.catalogId, catalog) != null) {
            throw A2uiCatalogException(
                "Catalog '${shown(catalog.catalogId, limits)}' is registered twice"
            )
        }
    }
    val active =
        if (rendererCapabilities == null) {
            registered.values.toList()
        } else {
            val inline = loadInlineCatalogs(rendererCapabilities.inlineCatalogs, limits)
            val named = LinkedHashMap<String, RcCatalog>()
            for (id in rendererCapabilities.supportedCatalogIds) registered[id]?.let {
                named.getOrPut(id) { it }
            }
            if (acceptsInlineCatalogs) {
                for (catalog in inline) {
                    if (catalog.catalogId in named) continue
                    if (catalog.catalogId in registered) {
                        throw A2uiCatalogException(
                            "Inline catalog '${shown(catalog.catalogId, limits)}' reuses the id of another catalog"
                        )
                    }
                    named[catalog.catalogId] = catalog
                }
            }
            if (named.isEmpty())
                throw A2uiCatalogException("The renderer and the agent have no catalog in common")
            named.values.toList()
        }
    active.forEach { checkedValidator(it, limits) }
    return active
}

private fun shown(text: String, limits: AgentLimits): String =
    sanitizeEchoed(text, limits.maxEchoedValueChars)

private fun loadInlineCatalogs(documents: List<JsonObject>, limits: AgentLimits): List<RcCatalog> {
    if (documents.size > limits.maxInlineCatalogs) {
        throw A2uiCatalogException(
            "The renderer sent more than ${limits.maxInlineCatalogs} inline catalogs"
        )
    }
    return documents.map { document ->
        requireBounded(document, limits)
        val catalog =
            try {
                // The version is forced: a document that declares a 0.x version would switch the
                // identifier checks off.
                RcCatalog.fromJson(document, catalogIdOverride = null, protocolVersion = "1.0")
            } catch (refusal: RcCatalogException) {
                throw catalogRefusal(
                    "Invalid inline catalog: ",
                    refusal,
                    limits.maxEchoedValueChars,
                )
            }
        requireLocalRefsResolve(catalog.catalogId, document, limits)
        catalog
    }
}

/**
 * Refuses an inline [document] holding a local `$ref` (a string starting with `#`) that does not
 * resolve: `#` always does, `#/...` when its RFC 6901 pointer reaches a JSON object in [document]
 * or is `#/$defs/<name>` for a definition of the published common types. Subtrees under `const`,
 * `default`, `enum` and `examples` are data and skipped. Iterative.
 */
private fun requireLocalRefsResolve(id: String, document: JsonObject, limits: AgentLimits) {
    val commonTypes = (publishedCommonTypes["\$defs"] as? JsonObject)?.keys.orEmpty()
    val pending = ArrayDeque<JsonElement>()
    pending.addLast(document)
    while (pending.isNotEmpty()) {
        when (val element = pending.removeLast()) {
            is JsonObject ->
                for ((key, value) in element) {
                    if (key in DATA_KEYS) continue
                    val ref = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                    if (key == "\$ref" && ref != null && ref.startsWith("#")) {
                        if (!resolvesLocally(ref, document, commonTypes)) {
                            throw A2uiCatalogException(
                                "Inline catalog '${shown(id, limits)}' contains an unresolvable " +
                                    "local \$ref '${shown(ref, limits)}'"
                            )
                        }
                    } else {
                        pending.addLast(value)
                    }
                }
            is JsonArray -> for (value in element) pending.addLast(value)
            is JsonPrimitive -> Unit
        }
    }
}

private val DATA_KEYS = setOf("const", "default", "enum", "examples")
private val INVALID_ESCAPE = Regex("~(?![01])")
private val ARRAY_INDEX = Regex("0|[1-9][0-9]*")

private fun resolvesLocally(ref: String, document: JsonObject, commonTypes: Set<String>): Boolean {
    if (ref == "#") return true
    if (!ref.startsWith("#/")) return false
    val tokens = ref.substring(2).split("/")
    var current: JsonElement = document
    for (raw in tokens) {
        if (INVALID_ESCAPE.containsMatchIn(raw)) return false
        val token = raw.replace("~1", "/").replace("~0", "~")
        current =
            when (current) {
                is JsonObject -> current[token]
                is JsonArray ->
                    token
                        .takeIf { ARRAY_INDEX.matches(it) }
                        ?.toIntOrNull()
                        ?.let { current.getOrNull(it) }
                else -> null
            } ?: return resolvesToCommonType(tokens, commonTypes)
    }
    return current is JsonObject || resolvesToCommonType(tokens, commonTypes)
}

private fun resolvesToCommonType(tokens: List<String>, commonTypes: Set<String>): Boolean =
    tokens.size == 2 && tokens[0] == "\$defs" && tokens[1] in commonTypes

/**
 * Refuses a decoded inline catalog nested deeper than `maxJsonDepth` or larger than
 * `maxCapabilitiesChars`, counted as one per node plus the lengths of its keys and primitive
 * values.
 *
 * Iterative, and the first thing done with the object: `equals`, `hashCode` and `toString` of a
 * deep JSON tree recurse once per level.
 */
private fun requireBounded(document: JsonObject, limits: AgentLimits) {
    var size = 0L
    val pending = ArrayDeque<Pair<JsonElement, Int>>()
    pending.addLast(document to 1)
    while (pending.isNotEmpty()) {
        val (element, depth) = pending.removeLast()
        // Containers only, as exceedsJsonDepth counts the same document as text.
        if (element !is JsonPrimitive && depth > limits.maxJsonDepth) {
            throw A2uiCatalogException(
                "An inline catalog is nested deeper than ${limits.maxJsonDepth} levels"
            )
        }
        size += 1
        when (element) {
            is JsonObject ->
                for ((key, value) in element) {
                    size += key.length
                    pending.addLast(value to depth + 1)
                }
            is JsonArray -> for (value in element) pending.addLast(value to depth + 1)
            is JsonPrimitive -> size += element.content.length
        }
        if (size > limits.maxCapabilitiesChars) {
            throw A2uiCatalogException(
                "An inline catalog is larger than ${limits.maxCapabilitiesChars} characters"
            )
        }
    }
}
