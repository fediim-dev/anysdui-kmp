package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.protocol.A2uiError.Companion.CATALOG_UNRESOLVED
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.runtime.SduiTransport
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.ValidationResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Transport that records every outbound message and never delivers inbound ones. */
class RecordingTransport : SduiTransport {
    val sent = mutableListOf<A2uiMessage>()

    override fun send(message: A2uiMessage) {
        sent.add(message)
    }

    override val incoming: Flow<A2uiMessage> = emptyFlow()
}

/** Applies a step's `addCatalogPaths` documents to [host] and returns any raised errors. */
internal fun applyAddCatalogPaths(
    host: SurfaceHost,
    element: JsonElement,
    label: String,
): List<ObservedError> {
    val paths = element as? JsonArray ?: throw CaseFailure("$label: addCatalogPaths is not a list")
    val observed = mutableListOf<ObservedError>()
    for ((index, item) in paths.withIndex()) {
        val path =
            (item as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: throw CaseFailure("$label: addCatalogPaths[$index] is not a string")
        val doc = ConformanceSuite.readUpstreamJson(path).jsonObject
        val validator =
            try {
                CatalogValidator.fromJsonObject(doc)
            } catch (e: Exception) {
                throw CaseFailure(
                    "$label: addCatalogPaths[$index] could not be loaded: ${e.message}"
                )
            }
        host.addCatalog(validator)?.let { observed.add(ObservedError.of(it)) }
    }
    return observed
}

/**
 * A validator for a non-`strictMode` case: holds [real]'s catalogs, reports only the errors where a
 * component or call names a catalog that does not resolve or is not a string, accepts the rest (so
 * an undeclared function is still forwarded) and lists no child references (so no graph check).
 */
internal class CatalogResolutionOnly(private val real: SduiValidator) : SduiValidator by real {
    override fun validateTree(
        components: List<JsonObject>,
        surfaceId: String,
        mode: ValidationMode,
        defaultCatalogId: String?,
    ): ValidationResult {
        val errors =
            real
                .validateTree(components, surfaceId, ValidationMode.STRICT, defaultCatalogId)
                .errors
                .filter { it.detailCode == CATALOG_UNRESOLVED || "catalogId must be" in it.message }
        return ValidationResult(errors.isEmpty(), components, errors)
    }

    override fun childReferences(
        componentJson: JsonObject,
        defaultCatalogId: String?,
    ): List<String>? = null
}
