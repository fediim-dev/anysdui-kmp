package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.validation.pointerSegment
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The result of [canonicalComponentEnvelope]. */
@AnysduiInternalApi
sealed interface CanonicalEnvelope {
    /** [component] carries its envelope keys only in their `@` form. */
    @AnysduiInternalApi data class Ok(val component: JsonObject) : CanonicalEnvelope

    /** The component carries both forms of one key; [path] points at the bare key. */
    @AnysduiInternalApi
    data class Invalid(val message: String, val path: String) : CanonicalEnvelope
}

/** The bare envelope key to its `@` key (A2UI v1.0 ComponentCommon and Checkable). */
private val ENVELOPE_KEYS: Map<String, String> =
    mapOf(
        "catalogId" to "@catalogId",
        "metadata" to "@metadata",
        "accessibility" to "@accessibility",
        "checks" to "@checks",
    )

/**
 * Moves the legacy bare envelope keys (`catalogId`, `metadata`, `accessibility`, `checks`) of
 * [component] to their `@` keys, so every later reader sees only the `@` form. A bare key in
 * [ownBareKeys] is a property the component's catalog declares itself and stays as it is.
 *
 * [Invariant] A bare key counted as envelope beside its `@` key is [CanonicalEnvelope.Invalid] at
 * `<basePath>/<bare key>`, even when either value is null (upstream). A null bare `catalogId` moves
 * as null. Idempotent. Values, including function calls, are never read or changed: only the
 * top-level keys of the component move. This is the single place the transition rules live.
 */
@AnysduiInternalApi
fun canonicalComponentEnvelope(
    component: JsonObject,
    ownBareKeys: Set<String>,
    basePath: String,
): CanonicalEnvelope {
    var moves = false
    for ((bare, at) in ENVELOPE_KEYS) {
        if (bare !in component || bare in ownBareKeys) continue
        if (at in component) {
            return CanonicalEnvelope.Invalid(
                "Component carries both '$bare' and '$at'; use '$at' only",
                "$basePath/${pointerSegment(bare)}",
            )
        }
        moves = true
    }
    if (!moves) return CanonicalEnvelope.Ok(component)
    val moved = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>(component.size)
    for ((key, value) in component) {
        val at = ENVELOPE_KEYS[key]
        moved[if (at != null && key !in ownBareKeys) at else key] = value
    }
    return CanonicalEnvelope.Ok(JsonObject(moved))
}

/**
 * The catalog id [this] component names: its string `@catalogId`, else its string bare `catalogId`,
 * else null. A non-string value of either key reads as absent for that key.
 */
@AnysduiInternalApi
fun JsonObject.componentCatalogId(): String? =
    (this["@catalogId"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?: (this["catalogId"] as? JsonPrimitive)?.takeIf { it.isString }?.content

/**
 * True when [this] component carries `@catalogId` or the bare `catalogId`, whatever the value.
 * Stampers skip such a component so that no output carries both forms, which canonicalisation
 * refuses ([canonicalComponentEnvelope]).
 */
@AnysduiInternalApi
fun JsonObject.hasComponentCatalogId(): Boolean = "@catalogId" in this || "catalogId" in this

/**
 * [components] canonicalised by [SduiValidator.canonicalComponent] at `/components/<index>`: the
 * canonical list (a component with a both-forms fault stays as sent) and the faults by index.
 */
internal fun SduiValidator.canonicalComponents(
    components: List<JsonObject>,
    defaultCatalogId: String?,
): Pair<List<JsonObject>, Map<Int, CanonicalEnvelope.Invalid>> {
    val faults = LinkedHashMap<Int, CanonicalEnvelope.Invalid>()
    val canonical = components.mapIndexed { index, component ->
        when (val result = canonicalComponent(component, defaultCatalogId, "/components/$index")) {
            is CanonicalEnvelope.Ok -> result.component
            is CanonicalEnvelope.Invalid -> {
                faults[index] = result
                component
            }
        }
    }
    return canonical to faults
}

/** This fault as the validation error `validateComponent` reports for [surfaceId]. */
internal fun CanonicalEnvelope.Invalid.toValidation(surfaceId: String): A2uiError.Validation =
    A2uiError.Validation(
        message = message,
        surfaceId = surfaceId,
        path = path,
        detailCode = A2uiError.INVALID_VALUE,
    )
