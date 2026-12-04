package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CatalogResolution
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.resolveCatalog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * A catalog resolver with [resolveCatalog]'s signature; tests substitute one to exercise the A.4
 * check.
 */
internal typealias CatalogResolver =
    (JsonElement?, String?, Collection<String>, String, String) -> CatalogResolution

/**
 * Runs `select_catalog` cases against the runtime's catalog resolution (RFC-0004 A.4).
 *
 * Builds a bare catalog document `{catalogId, protocolVersion}` per `surface.supportedCatalogIds`
 * (the version from `args.catalogs[id]`, else the case's `catalog.protocolVersion`) and constructs
 * the [CompositeCatalogValidator]; a refusal is the case's `CatalogError`, and so is each listed
 * catalog the composite holds out for declaring another protocol version. Every component and the
 * `functionCall` is then resolved; a failure is the runtime's own message. [Invariant] Each
 * successful resolution must equal the item's own `catalogId`, else the surface default, or the
 * case fails; every resolution is recorded in the evidence. [Invariant] `expectSelected` is
 * compared with the last resolution: the `functionCall` when present, else the last component in
 * map order. Any unknown case, `args` or `surface` key fails the case.
 */
object SelectCatalogAdapter {

    private val CASE_KEYS =
        setOf("name", "description", "action", "catalog", "args", "expectSelected", "expectError")
    private val ARGS_KEYS = setOf("surface", "components", "functionCall", "catalogs")
    private val SURFACE_KEYS = setOf("id", "defaultCatalogId", "supportedCatalogIds")

    internal fun run(
        case: ConformanceCase,
        resolve: CatalogResolver = ::resolveCatalog,
    ): CaseOutcome {
        val raw = case.raw
        val unknownKeys = raw.keys - CASE_KEYS
        ensure(unknownKeys.isEmpty()) { "case keys $unknownKeys cannot be verified" }
        val args = raw["args"] as? JsonObject ?: throw CaseFailure("case declares no args")
        val unknownArgs = args.keys - ARGS_KEYS
        ensure(unknownArgs.isEmpty()) { "args $unknownArgs cannot be verified" }
        val surface =
            args["surface"] as? JsonObject ?: throw CaseFailure("args declares no surface")
        val unknownSurface = surface.keys - SURFACE_KEYS
        ensure(unknownSurface.isEmpty()) { "surface keys $unknownSurface cannot be verified" }
        val surfaceId = stringOf(surface["id"]) ?: throw CaseFailure("surface declares no id")
        val surfaceDefault = stringOf(surface["defaultCatalogId"])
        val supported =
            (surface["supportedCatalogIds"] as? JsonArray)?.map {
                stringOf(it) ?: throw CaseFailure("supportedCatalogIds holds a non-string")
            } ?: throw CaseFailure("surface declares no supportedCatalogIds")
        val caseVersion = stringOf((raw["catalog"] as? JsonObject)?.get("protocolVersion"))
        val versions = args["catalogs"] as? JsonObject

        val observed = mutableListOf<ObservedError>()
        val resolutions = mutableListOf<String>()
        var selected: String? = null
        try {
            val documents = supported.map { id ->
                val version =
                    stringOf((versions?.get(id) as? JsonObject)?.get("protocolVersion"))
                        ?: caseVersion
                buildJsonObject {
                    put("catalogId", id)
                    version?.let { put("protocolVersion", it) }
                }
            }
            val composite =
                CompositeCatalogValidator(documents.map { CatalogValidator.fromJsonObject(it) })
            // A surface that lists a catalog of another version is refused: the composite holds
            // such a catalog out, and says so.
            for (id in supported) {
                composite.versionMismatchError(id, surfaceId)?.let {
                    observed += ObservedError.of(it)
                }
            }
            val held = composite.supportedCatalogIds
            val items =
                (args["components"] as? JsonObject).orEmpty().map { (id, body) ->
                    Triple(
                        id,
                        "Component '$id'",
                        (body as? JsonObject)?.let { it["@catalogId"] ?: it["catalogId"] },
                    )
                } +
                    listOfNotNull(
                        (args["functionCall"] as? JsonObject)?.let { call ->
                            Triple(
                                "functionCall",
                                "Function call '${stringOf(call["@call"])}'",
                                call["catalogId"],
                            )
                        }
                    )
            for ((label, subject, explicit) in items) {
                when (
                    val resolution = resolve(explicit, surfaceDefault, held, surfaceId, subject)
                ) {
                    is CatalogResolution.Unresolved ->
                        observed +=
                            ObservedError.of(
                                A2uiError.Validation(
                                    resolution.message,
                                    surfaceId,
                                    "/components/$label${resolution.pathSuffix}",
                                    detailCode = resolution.detailCode,
                                )
                            )
                    is CatalogResolution.Resolved -> {
                        val expected = stringOf(explicit) ?: surfaceDefault
                        ensure(resolution.catalogId == expected) {
                            "$label resolved to '${resolution.catalogId}', but RFC-0004 A.4 selects '$expected'"
                        }
                        resolutions += "$label\u2192${resolution.catalogId}"
                        selected = resolution.catalogId
                    }
                }
            }
        } catch (e: IllegalArgumentException) {
            observed += ObservedError("CatalogError", null, e.message ?: "catalog set refused")
        }

        val evidence = resolutions.joinToString(", ")
        val expectedError = raw["expectError"]
        if (expectedError != null) {
            ErrorExpectation.mismatch(expectedError, observed)?.let { throw CaseFailure(it) }
            return CaseOutcome.Pass(
                listOf(
                        "raised ${observed.joinToString { "${it.category}: ${it.message}" }}",
                        evidence,
                    )
                    .filter { it.isNotEmpty() }
                    .joinToString("; ")
            )
        }
        ensure(observed.isEmpty()) {
            "unexpected error(s): ${observed.joinToString { "${it.category}: ${it.message}" }}"
        }
        val expectSelected =
            stringOf(raw["expectSelected"])
                ?: throw CaseFailure("case declares neither expectSelected nor expectError")
        ensure(selected == expectSelected) {
            "selected '$selected', expected '$expectSelected' ($evidence)"
        }
        return CaseOutcome.Pass(evidence)
    }

    private fun stringOf(element: JsonElement?): String? =
        (element as? JsonPrimitive)?.takeIf { it.isString }?.content
}
