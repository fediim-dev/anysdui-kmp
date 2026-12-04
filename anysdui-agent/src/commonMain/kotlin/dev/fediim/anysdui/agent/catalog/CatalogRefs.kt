package dev.fediim.anysdui.agent.catalog

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.catalog.RcCatalog
import dev.fediim.anysdui.validation.catalog.RcCatalogException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private const val LOCAL_DEFINITION = "#/\$defs/"

/**
 * The most entries one catalog may make `CatalogValidator` visit and copy while it is built: for
 * every component and every item of its `allOf`, one per `$ref` link followed, plus the properties,
 * `required` names and `enum` values of the start and of every definition on its chain.
 */
internal const val MAX_VALIDATOR_ENTRIES = 65_536

/**
 * The longest `$ref` string `CatalogValidator` accepts where it follows one. The walk refuses the
 * same length, so the validator built from the schema the walk accepted does not refuse it for a
 * reference's length.
 */
internal const val MAX_VALIDATOR_REF_CHARS = 1_024

/**
 * The longest property or `required` name `CatalogValidator` accepts in a definition it reads out
 * of `$defs`. The walk refuses the same length in a definition it copies.
 */
internal const val MAX_VALIDATOR_PROPERTY_NAME_CHARS = 256

/** What following a definition's `$ref` chain to its end costs the validator. */
private class ChainCost(val links: Int, val entries: Long)

/**
 * Refuses a catalog schema that would make `CatalogValidator` recurse without bound or copy an
 * unbounded number of entries (RFC-0008 §10.2 row 8).
 *
 * Follows, without recursion and once per definition, the chain of `#/$defs/<key>` references from
 * every component, every item of a component's `allOf` and every definition, resolving `<key>` as
 * the runtime does: the raw remainder after the prefix. Two starts may share a definition; the
 * validator re-reads it for each, which is what [MAX_VALIDATOR_ENTRIES] counts. [Invariant] Nothing
 * but a local definition is ever resolved: a `$ref` to another document, a URL or a file is left as
 * written, and nothing is read or fetched for it (row 9).
 *
 * @param schema the document handed to `CatalogValidator.fromJsonObject`, that is
 *   `RcCatalog.toSchema()`.
 * @throws A2uiCatalogException when a chain returns to a definition already on it, has more than
 *   [maxLinks] links, when a `$ref` on a walk is longer than [MAX_VALIDATOR_REF_CHARS] characters,
 *   when a property or `required` name in a definition it copies is longer than
 *   [MAX_VALIDATOR_PROPERTY_NAME_CHARS] characters, or when the catalog as a whole is over
 *   [MAX_VALIDATOR_ENTRIES].
 */
internal fun requireBoundedRefChains(schema: JsonObject, maxLinks: Int, maxEchoedChars: Int) {
    requireNoLongRef(schema)
    val definitions = schema["\$defs"] as? JsonObject ?: JsonObject(emptyMap())
    val known = HashMap<String, ChainCost>()

    fun costFrom(start: JsonElement): ChainCost {
        val walked = ArrayList<String>()
        val onWalk = HashSet<String>()
        var tail = ChainCost(0, 0)
        var node = start as? JsonObject
        while (node != null) {
            val reference = (node["\$ref"] as? JsonPrimitive)?.content ?: break
            if (reference.length > MAX_VALIDATOR_REF_CHARS) {
                throw A2uiCatalogException(
                    "Catalog \$ref is longer than $MAX_VALIDATOR_REF_CHARS characters"
                )
            }
            if (!reference.startsWith(LOCAL_DEFINITION)) break
            val key = reference.removePrefix(LOCAL_DEFINITION)
            val memo = known[key]
            if (memo != null) {
                tail = memo
                break
            }
            if (!onWalk.add(key)) {
                throw A2uiCatalogException(
                    "Catalog \$ref chain returns to '${sanitizeEchoed(key, maxEchoedChars)}'"
                )
            }
            walked += key
            node = definitions[key] as? JsonObject
            requireShortNames(node)
        }
        for (key in walked.asReversed()) {
            tail = ChainCost(tail.links + 1, tail.entries + 1 + copiedEntries(definitions[key]))
            known[key] = tail
        }
        if (tail.links > maxLinks)
            throw A2uiCatalogException("Catalog \$ref chain is longer than $maxLinks links")
        return tail
    }

    definitions.values.forEach(::costFrom)
    var entries = 0L
    (schema["components"] as? JsonObject)?.values?.forEach { component ->
        val starts =
            listOf(component) + ((component as? JsonObject)?.get("allOf") as? JsonArray).orEmpty()
        for (start in starts) {
            entries += copiedEntries(start) + costFrom(start).entries
            if (entries > MAX_VALIDATOR_ENTRIES) {
                throw A2uiCatalogException(
                    "Catalog would make the validator copy more than $MAX_VALIDATOR_ENTRIES entries " +
                        "(links, properties, required names and enum values, counted per component)"
                )
            }
        }
    }
}

private fun requireShortNames(schema: JsonObject?) {
    val properties = schema?.get("properties") as? JsonObject
    if (properties?.keys?.any { it.length > MAX_VALIDATOR_PROPERTY_NAME_CHARS } == true) {
        throw A2uiCatalogException(
            "Catalog property name in \$defs is longer than $MAX_VALIDATOR_PROPERTY_NAME_CHARS characters"
        )
    }
    val required = schema?.get("required") as? JsonArray
    val tooLong = required?.any {
        (it as? JsonPrimitive)?.content?.length.let { n ->
            n != null && n > MAX_VALIDATOR_PROPERTY_NAME_CHARS
        }
    }
    if (tooLong == true) {
        throw A2uiCatalogException(
            "Catalog required name in \$defs is longer than $MAX_VALIDATOR_PROPERTY_NAME_CHARS characters"
        )
    }
}

/**
 * What `CatalogValidator` copies out of one schema object: its properties, their `enum` values, its
 * `required` names.
 */
private fun copiedEntries(schema: JsonElement?): Long {
    val node = schema as? JsonObject ?: return 0
    val properties = node["properties"] as? JsonObject
    var entries = (properties?.size ?: 0).toLong() + ((node["required"] as? JsonArray)?.size ?: 0)
    properties?.values?.forEach {
        entries += ((it as? JsonObject)?.get("enum") as? JsonArray)?.size ?: 0
    }
    return entries
}

/**
 * An SDK exception for a catalog the runtime refused. The runtime's message echoes one name under a
 * weaker rule than [sanitizeEchoed], so the whole message is treated as one echoed value.
 */
internal fun catalogRefusal(prefix: String, refusal: RcCatalogException, maxEchoedChars: Int) =
    A2uiCatalogException(prefix + sanitizeEchoed(refusal.message.orEmpty(), maxEchoedChars))

/**
 * The validator for [catalog], built only after [requireBoundedRefChains] has accepted its schema.
 *
 * Every SDK entry point that builds a `CatalogValidator` goes through here: a stack overflow in the
 * validator cannot be caught and mapped, so the check must come first. The schema is
 * `RcCatalog.toSchema`.
 *
 * @throws A2uiCatalogException when the chain check refuses the schema or the validator cannot be
 *   built from it.
 */
internal fun checkedValidator(catalog: RcCatalog, limits: AgentLimits): CatalogValidator {
    val schema =
        try {
            catalog.toSchema()
        } catch (refusal: RcCatalogException) {
            throw catalogRefusal("Invalid catalog: ", refusal, limits.maxEchoedValueChars)
        }
    requireBoundedRefChains(schema, limits.maxJsonDepth, limits.maxEchoedValueChars)
    return try {
        CatalogValidator.fromJsonObject(schema)
    } catch (_: Exception) {
        // The validator's own message can quote any part of the catalog, so only the id is
        // repeated.
        throw A2uiCatalogException(
            "Catalog '${sanitizeEchoed(catalog.catalogId, limits.maxEchoedValueChars)}' cannot be used for validation"
        )
    }
}

/**
 * Loads [document] with the provider semantics of the upstream agent blueprint (§3.F): [catalogId]
 * and [protocolVersion] are each a default and an assertion.
 *
 * Versions compare without a leading `v` (`v1.0` equals `1.0`); the loaded catalog keeps the
 * spelling it was given.
 *
 * @throws A2uiCatalogException when a stated value disagrees with the document's own, when nothing
 *   states an id or a version, when the document is not a valid catalog, or when
 *   [requireBoundedRefChains] refuses it.
 */
internal fun loadCatalog(
    document: JsonObject,
    catalogId: String?,
    protocolVersion: String?,
    maxLinks: Int,
    maxEchoedChars: Int,
): RcCatalog {
    requireAgreement("catalogId", catalogId, document, maxEchoedChars) { it }
    requireAgreement("protocolVersion", protocolVersion, document, maxEchoedChars) {
        it.removePrefix("v")
    }
    val catalog =
        try {
            RcCatalog.fromJson(document, catalogId, protocolVersion)
        } catch (refusal: RcCatalogException) {
            throw catalogRefusal("Invalid catalog: ", refusal, maxEchoedChars)
        }
    requireBoundedRefChains(catalog.toSchema(), maxLinks, maxEchoedChars)
    return catalog
}

private fun requireAgreement(
    key: String,
    stated: String?,
    document: JsonObject,
    maxEchoedChars: Int,
    normalize: (String) -> String,
) {
    val declared =
        when (val value = document[key]) {
            null,
            JsonNull -> null
            // Refused here: with a stated value RcCatalog.fromJson would not look at the document's
            // own.
            else ->
                (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?: throw A2uiCatalogException("'$key' must be a string")
        }
    if (
        stated.isNullOrEmpty() ||
            declared.isNullOrEmpty() ||
            normalize(stated) == normalize(declared)
    )
        return
    throw A2uiCatalogException(
        "The provider states $key '${sanitizeEchoed(stated, maxEchoedChars)}' but the document declares " +
            "'${sanitizeEchoed(declared, maxEchoedChars)}'"
    )
}

/**
 * Refuses a `$ref` value (a string, a number or a bare value) longer than [MAX_VALIDATOR_REF_CHARS]
 * anywhere in [schema], followed or not, as `CatalogValidator.fromJsonObject` does. Walks without
 * recursion.
 */
private fun requireNoLongRef(schema: JsonObject) {
    val pending = ArrayDeque<JsonElement>()
    pending.addLast(schema)
    while (pending.isNotEmpty()) {
        when (val node = pending.removeLast()) {
            is JsonObject ->
                for ((key, child) in node) {
                    if (key == "\$ref" && child is JsonPrimitive) {
                        if (child.content.length > MAX_VALIDATOR_REF_CHARS) {
                            throw A2uiCatalogException(
                                "Catalog \$ref is longer than $MAX_VALIDATOR_REF_CHARS characters"
                            )
                        }
                    } else pending.addLast(child)
                }
            is JsonArray -> node.forEach { pending.addLast(it) }
            else -> Unit
        }
    }
}
