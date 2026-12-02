package dev.fediim.anysdui.runtime.conformance

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Whether a conformance case runs against AnySDUI, and why not when it does not. */
sealed interface Applicability {
    data object Run : Applicability

    data class Skip(val reason: String) : Applicability
}

/**
 * Decides which upstream cases apply to AnySDUI's v1.0 renderer.
 *
 * A case is skipped for one of three reasons. Rules 1 to 6 skip a case that tests a v0.8 or v0.9
 * format, which AnySDUI does not implement (RD-5 non-goal); rule 6 reads the catalog a `fixture`
 * file names. Rule 7 skips an action AnySDUI has no counterpart for ([UNSUPPORTED_ACTIONS]) and the
 * `Surface` common type. Rule 8 skips an unversioned `regex` case that expects a bare boolean,
 * which contradicts the v1.0 spec's ValidationResult (`contract/DEVIATIONS.md`). All are
 * recorded, with the tally, as assumption L1 of `.fediim/plans/326.md`, which #1205 amended.
 *
 * [Invariant] `data_model.yaml` always runs: its `v0.9` tag is catalog context only, and JSON
 * Pointer semantics do not depend on the protocol version. [Invariant] Rules are checked in the
 * order listed in [classify]; the first match gives the reason. A rule-7 skip never hides a
 * behaviour AnySDUI implements: each reason names what AnySDUI lacks.
 */
object CaseApplicability {

    private val LEGACY_VERSIONS = setOf("v0.8", "v0.9", "v0.9.1")
    private val LEGACY_FILE = Regex("""_v0_(8|9)\.yaml$""")
    private val LEGACY_NAME = Regex("""^test_v0(8|9)""")
    private val LEGACY_CATALOG_PATH = Regex("""v0_8|v0_9|v08|v09""")
    private val UNSUPPORTED_ACTIONS =
        mapOf(
            "common_types_schema" to
                "AnySDUI has no generator of schemas from its models; the serializer is hand-written",
            "agent_to_renderer_schema" to
                "AnySDUI has no generator of schemas from its models; the serializer is hand-written",
            "to_json" to
                "AnySDUI has no unbundled toJson of the published basic catalog (the typed catalog is bundled)",
            "round_trip" to "RcCatalog has fromJson and toSchema only, no toJson",
            "measure_growth" to "no timing runner (upstream lets a harness without one skip)",
        )
    private const val SURFACE_REASON =
        "AnySDUI holds no Surface object; the implicit container is never on the wire"
    private val BOOLEANS = setOf("true", "false")
    private const val BARE_BOOLEAN_REGEX_REASON =
        "bare-boolean regex result contradicts the v1.0 spec :1130 (ValidationResult); pre-1.0 semantics"
    private val ENVELOPE_KEYS =
        setOf(
            "createSurface",
            "updateComponents",
            "updateDataModel",
            "deleteSurface",
            "callFunction",
            "callRendererFunction",
            "actionResponse",
            "agentFunctionResponse",
            "beginRendering",
            "surfaceUpdate",
            "dataModelUpdate",
        )

    /** Classifies [case] as [Applicability.Run] or [Applicability.Skip] with the matching rule. */
    fun classify(case: ConformanceCase): Applicability {
        if (case.file == "data_model.yaml") return Applicability.Run
        if (LEGACY_FILE.containsMatchIn(case.file)) {
            return Applicability.Skip("suite file ${case.file} tests a v0.8/v0.9 format")
        }
        val version = declaredVersion(case.raw)
        if (version in LEGACY_VERSIONS) {
            return Applicability.Skip("declares protocolVersion $version")
        }
        if (LEGACY_NAME.containsMatchIn(case.name)) {
            return Applicability.Skip("case name marks a v0.8/v0.9 format test")
        }
        val legacyPath =
            catalogPaths(case.raw).firstOrNull { LEGACY_CATALOG_PATH.containsMatchIn(it) }
        if (legacyPath != null) {
            return Applicability.Skip("uses v0.8/v0.9 catalog $legacyPath")
        }
        val envelopeVersions = envelopeVersions(case.raw)
        if (envelopeVersions.isNotEmpty() && envelopeVersions.all { it in LEGACY_VERSIONS }) {
            return Applicability.Skip(
                "every envelope declares version ${envelopeVersions.sorted()}"
            )
        }
        val legacyFixture =
            fixtureCatalog(case.raw)?.takeIf { LEGACY_CATALOG_PATH.containsMatchIn(it) }
        if (legacyFixture != null) {
            return Applicability.Skip("fixture uses v0.8/v0.9 catalog $legacyFixture")
        }
        UNSUPPORTED_ACTIONS[case.action]?.let {
            return Applicability.Skip("action ${case.action}: $it")
        }
        if (
            case.action == "validate_common_type" &&
                (case.raw["definition"] as? JsonPrimitive)?.content == "Surface"
        ) {
            return Applicability.Skip(SURFACE_REASON)
        }
        if (
            case.action == "evaluate_function" &&
                (case.raw["function"] as? JsonPrimitive)?.content == "regex" &&
                declaredVersion(case.raw) == null &&
                (case.raw["expect"] as? JsonPrimitive)?.let {
                    !it.isString && it.content in BOOLEANS
                } == true
        ) {
            return Applicability.Skip(BARE_BOOLEAN_REGEX_REASON)
        }
        return Applicability.Run
    }

    /** The `catalog` a case's `fixture` file names, or null when it has no fixture or none. */
    private fun fixtureCatalog(raw: JsonObject): String? {
        val fixture = (raw["fixture"] as? JsonPrimitive)?.content ?: return null
        val file = ConformanceSuite.resolveUpstreamPath(fixture) ?: return null
        val document = ConformanceSuite.parseYaml(file) as? JsonObject ?: return null
        return (document["catalog"] as? JsonPrimitive)?.content
    }

    /** `version` of every object in [element] that also carries an envelope payload key. */
    private fun envelopeVersions(element: JsonElement): Set<String> =
        when (element) {
            is JsonObject -> {
                val own =
                    (element["version"] as? JsonPrimitive)?.content?.takeIf {
                        element.keys.any { it in ENVELOPE_KEYS }
                    }
                element.values
                    .flatMapTo(mutableSetOf()) { envelopeVersions(it) }
                    .apply { own?.let { add(it) } }
            }
            is JsonArray -> element.flatMapTo(mutableSetOf()) { envelopeVersions(it) }
            else -> emptySet()
        }

    /** The case's `protocolVersion`, else its inline catalog's, else null. */
    private fun declaredVersion(raw: JsonObject): String? =
        (raw["protocolVersion"] as? JsonPrimitive)?.content
            ?: ((raw["catalog"] as? JsonObject)?.get("protocolVersion") as? JsonPrimitive)?.content

    private fun catalogPaths(raw: JsonObject): List<String> = buildList {
        (raw["catalogPath"] as? JsonPrimitive)?.let { add(it.content) }
        (raw["catalogPaths"] as? JsonArray)?.forEach {
            (it as? JsonPrimitive)?.let { p -> add(p.content) }
        }
    }
}
