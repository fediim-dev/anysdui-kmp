package dev.fediim.anysdui.runtime.conformance

import dev.fediim.anysdui.a2a.model.a2uiRendererCapabilities
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Runs `get_renderer_capabilities` cases against `a2uiRendererCapabilities` (A2A-01,
 * `:anysdui-a2a`).
 *
 * [Invariant] (I5) The case keys are `name`, `description`, `action`, `catalogs`, `args` and
 * `expect`; `args` holds only `includeInlineCatalogs` and `version`, and `version` must be `"1.0"`.
 * Any other key fails the case. [Invariant] The supported ids are those the runtime holds, not
 * those the case expects: a bare catalog `{catalogId, protocolVersion}` is built per `catalogs[]`
 * entry and the ids are the [CompositeCatalogValidator]'s `supportedCatalogIds`, so a set the
 * runtime refuses (mixed protocol versions) fails the case. With `includeInlineCatalogs` the case's
 * catalog bodies are passed as the inline catalogs. [Invariant] The object the builder returns is
 * compared with `expect` by [JsonCompare.equal] and is the pass's evidence.
 */
object RendererCapabilitiesAdapter {

    private val CASE_KEYS = setOf("name", "description", "action", "catalogs", "args", "expect")
    private val ARGS_KEYS = setOf("includeInlineCatalogs", "version")

    fun run(case: ConformanceCase): CaseOutcome {
        val raw = case.raw
        val unknownKeys = raw.keys - CASE_KEYS
        ensure(unknownKeys.isEmpty()) { "case keys $unknownKeys cannot be verified" }
        val args = raw["args"] as? JsonObject ?: throw CaseFailure("case declares no args")
        val unknownArgs = args.keys - ARGS_KEYS
        ensure(unknownArgs.isEmpty()) { "args $unknownArgs cannot be verified" }
        val version = (args["version"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ensure(version == "1.0") {
            "version $version is not 1.0, the only one the runtime speaks"
        }
        val includeInline =
            args["includeInlineCatalogs"]?.let {
                (it as? JsonPrimitive)
                    ?.takeUnless { p -> p.isString }
                    ?.content
                    ?.toBooleanStrictOrNull()
                    ?: throw CaseFailure("includeInlineCatalogs is no boolean")
            } ?: false
        val catalogs =
            raw["catalogs"] as? JsonArray ?: throw CaseFailure("case declares no catalogs")
        val documents = catalogs.map { entry ->
            val body = entry as? JsonObject ?: throw CaseFailure("catalogs holds a non-object")
            val id =
                (body["catalogId"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?: throw CaseFailure("a catalog declares no catalogId")
            buildJsonObject {
                put("catalogId", id)
                (body["protocolVersion"] as? JsonPrimitive)
                    ?.takeIf { it.isString }
                    ?.let {
                        put("protocolVersion", it.content)
                    }
            }
        }
        val expected = raw["expect"] as? JsonObject ?: throw CaseFailure("case declares no expect")

        val held = CompositeCatalogValidator(documents.map { CatalogValidator.fromJsonObject(it) })
        val built =
            a2uiRendererCapabilities(
                held.supportedCatalogIds,
                catalogs.map { it as JsonObject }.takeIf { includeInline },
            )
        ensure(JsonCompare.equal(built, expected)) { "built $built, expected $expected" }
        return CaseOutcome.Pass("built $built")
    }
}
