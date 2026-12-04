package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CanonicalEnvelope
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.canonicalComponentEnvelope
import kotlinx.serialization.json.JsonObject

/**
 * [components] after both ingress rules, in order: [canonicalIngress], then
 * [checkComponentMetadata]. Null when the message must be dropped.
 */
internal fun ingressComponents(
    components: List<JsonObject>,
    surfaceId: String,
    mode: ValidationMode,
    catalogId: String?,
    validator: SduiValidator?,
    emitError: (A2uiError) -> Unit,
): List<JsonObject>? {
    val canonical =
        canonicalIngress(validator, emitError, components, surfaceId, mode, catalogId)
            ?: return null
    return checkComponentMetadata(emitError, canonical, surfaceId, mode)
}

/**
 * [components] with the legacy bare envelope keys moved to their `@` keys, through the validator's
 * [SduiValidator.canonicalComponent] (every bare key, with no validator).
 *
 * A component that carries both forms of one key raises its `ValidationError` once. STRICT returns
 * null (drop the message); LENIENT drops the bare key of every conflict, keeps the `@` forms and
 * moves the remaining bare keys, so the stored component carries `@` keys only.
 */
internal fun canonicalIngress(
    validator: SduiValidator?,
    emitError: (A2uiError) -> Unit,
    components: List<JsonObject>,
    surfaceId: String,
    mode: ValidationMode,
    catalogId: String?,
): List<JsonObject>? {
    var result: MutableList<JsonObject>? = null
    for ((index, component) in components.withIndex()) {
        val path = "/components/$index"
        fun canonical(c: JsonObject) =
            validator?.canonicalComponent(c, catalogId, path)
                ?: canonicalComponentEnvelope(c, emptySet(), path)
        var envelope = canonical(component)
        if (envelope is CanonicalEnvelope.Invalid) {
            emitError(
                A2uiError.Validation(
                    message = envelope.message,
                    surfaceId = surfaceId,
                    path = envelope.path,
                    detailCode = A2uiError.INVALID_VALUE,
                )
            )
            if (mode == ValidationMode.STRICT) return null
        }
        var stripped = component
        // Each pass removes one bare key, so the loop ends.
        while (envelope is CanonicalEnvelope.Invalid) {
            stripped = JsonObject(stripped - envelope.path.substringAfterLast('/'))
            envelope = canonical(stripped)
        }
        val replacement = (envelope as CanonicalEnvelope.Ok).component
        if (replacement !== component) {
            (result ?: components.toMutableList().also { result = it })[index] = replacement
        }
    }
    return result ?: components
}

/**
 * Emits the first fault in the `@metadata` of [components] (see [componentMetadataFault]) and
 * returns the components to go on with, or null when the message must be dropped.
 *
 * [Invariant] At most one error per message, whatever the number of faulty components. STRICT drops
 * the message at the first fault; LENIENT goes on with each faulty component stripped of its
 * `@metadata`, so no later rule repeats the error.
 */
internal fun checkComponentMetadata(
    emitError: (A2uiError) -> Unit,
    components: List<JsonObject>,
    surfaceId: String,
    mode: ValidationMode,
): List<JsonObject>? {
    var reported = false
    var stripped: MutableList<JsonObject>? = null
    for ((index, component) in components.withIndex()) {
        val metadata = component["@metadata"] ?: continue
        val fault =
            componentMetadataFault(metadata, surfaceId, "/components/$index/@metadata") ?: continue
        if (!reported) {
            emitError(fault)
            reported = true
        }
        if (mode == ValidationMode.STRICT) return null
        val copy = stripped ?: components.toMutableList().also { stripped = it }
        copy[index] = JsonObject(component - "@metadata")
    }
    return stripped ?: components
}
