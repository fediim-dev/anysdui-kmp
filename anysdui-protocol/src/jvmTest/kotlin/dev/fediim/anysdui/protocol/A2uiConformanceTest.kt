package dev.fediim.anysdui.protocol

import dev.fediim.anysdui.contract.A2uiSchemas
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Checks this project's wire artifacts against the vendored A2UI v1.0 schemas in `contract/a2ui/`.
 *
 * Every `.json` file at the top level of `contract/fixtures/` is validated automatically — adding a
 * file there is enough to put it under test. Subfolders (such as the `a2a/` spike recordings) are
 * not scanned. Artifacts known to diverge from the spec are recorded in [KNOWN_GAPS] with the issue
 * that closes them; the manifest is self-maintaining, because a gap that stops reproducing fails
 * [recordedGapsStillReproduceTheirViolation] and forces its own removal.
 */
class A2uiConformanceTest {

    /**
     * A wire artifact that does not satisfy the spec today.
     *
     * [issue] closes it; [violation] is a distinctive substring of the failure, so a gap that
     * changes shape is reported rather than silently accepted.
     */
    private data class KnownGap(val issue: Int, val violation: String)

    private companion object {

        /**
         * Fixtures that are not A2UI envelopes at all, with the reason each is exempt.
         *
         * [Anti-Pattern] Never add a file here to make a failure go away — this list is only for
         * documents that are genuinely not wire messages.
         */
        val NON_ENVELOPE_FIXTURES = emptyMap<String, String>()

        /** Artifacts known to diverge from A2UI v1.0, each pinned to the issue that fixes it. */
        val KNOWN_GAPS = emptyMap<String, KnownGap>()
    }

    /** Validates one fixture, flattening a JSON array of messages into per-message results. */
    private fun violationsFor(file: File): List<String> {
        val text = file.readText()
        val trimmed = text.trimStart()
        return if (trimmed.startsWith("[")) {
            // A fixture may script a sequence of messages; each is validated on its own.
            splitTopLevelArray(text).flatMapIndexed { index, message ->
                A2uiSchemas.validateEnvelope(message).map { "[$index] $it" }
            }
        } else {
            A2uiSchemas.validateEnvelope(text)
        }
    }

    private fun splitTopLevelArray(text: String): List<String> {
        val array =
            com.networknt.schema.serialization.JsonMapperFactory.getInstance().readTree(text)
        return (0 until array.size()).map { array.get(it).toString() }
    }

    private fun fixtures(): List<File> =
        A2uiSchemas.fixturesDir.listFiles { f -> f.extension == "json" }?.sortedBy { it.name }
            ?: fail("No fixtures found at ${A2uiSchemas.fixturesDir.absolutePath}")

    @Test
    fun everyFixtureIsEitherConformantOrARecordedGap() {
        val unexpected = mutableListOf<String>()

        for (file in fixtures()) {
            if (file.name in NON_ENVELOPE_FIXTURES) continue
            if (file.name in KNOWN_GAPS) continue

            val violations = violationsFor(file)
            if (violations.isNotEmpty()) {
                unexpected += "${file.name}:\n" + violations.joinToString("\n") { "    - $it" }
            }
        }

        if (unexpected.isNotEmpty()) {
            fail(
                "These fixtures violate A2UI v1.0 and are not recorded as known gaps.\n" +
                    "Either fix the fixture or add it to KNOWN_GAPS with the issue that will:\n\n" +
                    unexpected.joinToString("\n\n")
            )
        }
    }

    @Test
    fun recordedGapsStillReproduceTheirViolation() {
        val stale = mutableListOf<String>()

        for ((name, gap) in KNOWN_GAPS) {
            val file = File(A2uiSchemas.fixturesDir, name)
            assertTrue(file.isFile, "KNOWN_GAPS references a missing fixture: $name")

            val violations = violationsFor(file)
            when {
                violations.isEmpty() ->
                    stale += "$name now conforms — remove it from KNOWN_GAPS (issue #${gap.issue})"

                violations.none { gap.violation in it } ->
                    stale +=
                        "$name still fails but no longer mentions '${gap.violation}' " +
                            "(issue #${gap.issue}); actual:\n" +
                            violations.joinToString("\n") { "    - $it" }
            }
        }

        if (stale.isNotEmpty()) {
            fail("The known-gap manifest is out of date:\n\n" + stale.joinToString("\n\n"))
        }
    }

    @Test
    fun nonEnvelopeFixturesAreReportedAsSuch() {
        for ((name, reason) in NON_ENVELOPE_FIXTURES) {
            val file = File(A2uiSchemas.fixturesDir, name)
            assertTrue(file.isFile, "NON_ENVELOPE_FIXTURES references a missing fixture: $name")

            val violations = A2uiSchemas.validateEnvelope(file.readText())
            assertTrue(
                violations.any { "not an A2UI envelope" in it },
                "$name is exempt because it is $reason, but the harness now treats it as an " +
                    "envelope — re-check whether the exemption is still true. Got: $violations",
            )
        }
    }

    @Test
    fun generatedCatalogValidatesCleanlyAgainstCatalogDefinition() {
        val catalog =
            File(A2uiSchemas.repoRoot, "contract/catalogs/sample-designsystem-catalog.json")
        assertTrue(catalog.isFile, "Catalog not found at ${catalog.absolutePath}")

        val violations = A2uiSchemas.validateCatalog(catalog.readText())
        assertEquals(
            emptyList(),
            violations,
            "The generated catalog must validate cleanly against catalog_definition.json. Got violations:\n" +
                violations.joinToString("\n") { "    - $it" },
        )
    }

    @Test
    fun compose3dCatalogValidatesCleanlyAgainstCatalogDefinition() {
        val catalog = File(A2uiSchemas.repoRoot, "contract/catalogs/compose-3d-catalog.json")
        assertTrue(catalog.isFile, "Catalog not found at ${catalog.absolutePath}")

        val violations = A2uiSchemas.validateCatalog(catalog.readText())
        assertEquals(
            emptyList(),
            violations,
            "The generated 3D catalog must validate cleanly against catalog_definition.json. Got violations:\n" +
                violations.joinToString("\n") { "    - $it" },
        )
    }

    @Test
    fun composeMaterial3CatalogValidatesCleanlyAgainstCatalogDefinition() {
        val catalog = File(A2uiSchemas.repoRoot, "contract/catalogs/compose-material3-catalog.json")
        assertTrue(catalog.isFile, "Catalog not found at ${catalog.absolutePath}")

        val violations = A2uiSchemas.validateCatalog(catalog.readText())
        assertEquals(
            emptyList(),
            violations,
            "The generated Material 3 catalog must validate cleanly against catalog_definition.json. Got violations:\n" +
                violations.joinToString("\n") { "    - $it" },
        )
    }

    @Test
    fun composeMaterialCatalogValidatesCleanlyAgainstCatalogDefinition() {
        val catalog = File(A2uiSchemas.repoRoot, "contract/catalogs/compose-material-catalog.json")
        assertTrue(catalog.isFile, "Catalog not found at ${catalog.absolutePath}")

        val violations = A2uiSchemas.validateCatalog(catalog.readText())
        assertEquals(
            emptyList(),
            violations,
            "The generated Material 2 catalog must validate cleanly against catalog_definition.json. Got violations:\n" +
                violations.joinToString("\n") { "    - $it" },
        )
    }

    @Test
    fun composeFoundationCatalogValidatesCleanlyAgainstCatalogDefinition() {
        val catalog =
            File(A2uiSchemas.repoRoot, "contract/catalogs/compose-foundation-catalog.json")
        assertTrue(catalog.isFile, "Catalog not found at ${catalog.absolutePath}")

        val violations = A2uiSchemas.validateCatalog(catalog.readText())
        assertEquals(
            emptyList(),
            violations,
            "The generated Foundation catalog must validate cleanly against catalog_definition.json. Got violations:\n" +
                violations.joinToString("\n") { "    - $it" },
        )
    }

    /**
     * Positive control: upstream's own basic catalog must validate clean.
     *
     * Without this, a harness that rejected everything would look like a passing conformance suite.
     */
    @Test
    fun upstreamBasicCatalogValidatesCleanly() {
        val basic = File(A2uiSchemas.specDir, "basic_catalog.json")
        val violations = A2uiSchemas.validateCatalog(basic.readText())
        assertEquals(
            emptyList(),
            violations,
            "The vendored upstream basic catalog must validate against catalog_definition.json. " +
                "Violations here mean the harness is wrong, not the catalog.",
        )
    }

    /**
     * Positive control: a hand-written, spec-verbatim envelope must validate clean in each
     * direction.
     */
    @Test
    fun specExamplesValidateCleanly() {
        val createSurface =
            """
            {"version":"1.0","createSurface":{
              "surfaceId":"user_profile_card",
              "catalogId":"https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json",
              "sendDataModel":true}}
            """
                .trimIndent()
        assertEquals(emptyList(), A2uiSchemas.validateEnvelope(createSurface))

        val updateDataModel =
            """
            {"version":"1.0","updateDataModel":{
              "surfaceId":"surface_123","path":"/user/firstName","value":"Alice"}}
            """
                .trimIndent()
        assertEquals(emptyList(), A2uiSchemas.validateEnvelope(updateDataModel))

        val action =
            """
            {"version":"1.0","action":{
              "name":"submit_form","surfaceId":"s1","sourceComponentId":"btn",
              "timestamp":"2026-07-27T00:00:00Z","context":{},"userMessage":"Submitted the form"}}
            """
                .trimIndent()
        assertEquals(emptyList(), A2uiSchemas.validateEnvelope(action))

        val callRendererFunction =
            """
            {"version":"1.0","callRendererFunction":{"functionCallId":"call-101",
              "callFunction":{"@call":"playMedia","catalogId":"media_catalog","args":{"mediaId":"video-789","autoplay":true}}}}
            """
                .trimIndent()
        assertEquals(emptyList(), A2uiSchemas.validateEnvelope(callRendererFunction))

        val rendererFunctionResponse =
            """
            {"version":"1.0","rendererFunctionResponse":{"functionCallId":"call-102",
              "error":{"code":"INVALID_FUNCTION_CALL","message":"Function not found: unknownFunc"}}}
            """
                .trimIndent()
        assertEquals(emptyList(), A2uiSchemas.validateEnvelope(rendererFunctionResponse))

        val callAgentFunction =
            """
            {"version":"1.0","callAgentFunction":{"surfaceId":"main_surface","functionCallId":"agent-call-55",
              "callFunction":{"@call":"queryInventory","catalogId":"store_catalog","args":{"sku":"ITEM-404"}}}}
            """
                .trimIndent()
        assertEquals(emptyList(), A2uiSchemas.validateEnvelope(callAgentFunction))

        val agentFunctionResponse =
            """
            {"version":"1.0","agentFunctionResponse":{"functionCallId":"agent-call-55","value":{"inStock":12}}}
            """
                .trimIndent()
        assertEquals(emptyList(), A2uiSchemas.validateEnvelope(agentFunctionResponse))
    }

    /**
     * Positive control for the catalog stub: component properties and an `@index` call must be
     * accepted.
     *
     * A stub that evaluated nothing would let the v1.0 schema's `unevaluatedProperties: false`
     * reject both, and the suite would then prove only that the harness rejects everything.
     */
    @Test
    fun permissiveCatalogStubEvaluatesComponentPropertiesAndIndexCalls() {
        val componentWithProperties =
            """
            {"version":"1.0","updateComponents":{"surfaceId":"s1","components":[
              {"id":"root","component":"Column","children":["title"],"accessibility":{"label":"Card"}},
              {"id":"title","component":"Text","text":{"@path":"/user/name"},"variant":"h2"}]}}
            """
                .trimIndent()
        assertEquals(emptyList(), A2uiSchemas.validateEnvelope(componentWithProperties))

        val indexCall =
            """
            {"version":"1.0","callAgentFunction":{"surfaceId":"s1","functionCallId":"fc_1",
              "callFunction":{"@call":"@index","args":{"offset":1}}}}
            """
                .trimIndent()
        assertEquals(emptyList(), A2uiSchemas.validateEnvelope(indexCall))
    }

    /**
     * Negative control: the July-draft envelopes MIG-03 removed must fail the v1.0 schemas
     * themselves.
     *
     * Validated against each direction's schema directly, so the failure is a schema violation
     * naming the removed key, not merely `validateEnvelope` declining to route an unknown key.
     */
    @Test
    fun removedJulyEnvelopesFailTheRcSchema() {
        val actionResponse =
            """{"version":"1.0","actionId":"act_1","actionResponse":{"value":{"success":true}}}"""
        val callFunction =
            """{"version":"1.0","functionCallId":"fc_1","callFunction":{"@call":"openUrl","args":{"url":"https://example.com"}}}"""

        fun violations(schema: com.networknt.schema.Schema, json: String) =
            schema.validate(json, com.networknt.schema.InputFormat.JSON).map {
                "${it.instanceLocation}: ${it.message}"
            }

        for ((json, removedKey) in
            listOf(actionResponse to "actionResponse", callFunction to "callFunction")) {
            // agent → renderer: every message branch is closed, so the removed key itself is named.
            val agentSide = violations(A2uiSchemas.agentToRenderer, json)
            assertTrue(
                agentSide.any { removedKey in it && "not defined" in it },
                "$removedKey must be rejected by name, got: $agentSide",
            )

            // renderer → agent: the envelope matches none of the four message kinds.
            val rendererSide = violations(A2uiSchemas.rendererToAgent, json)
            assertTrue(
                rendererSide.any { "one and only one schema" in it },
                "$removedKey must match no message kind, got: $rendererSide",
            )

            val routed = A2uiSchemas.validateEnvelope(json)
            assertTrue(routed.any { "not an A2UI envelope" in it }, "Got: $routed")
        }
    }

    /**
     * Negative control for MIG-06: the v1.0 `createSurface` is closed, so the removed
     * `surfaceProperties` key fails the agent → renderer schema by name.
     */
    @Test
    fun createSurfaceWithSurfacePropertiesFailsTheRcSchema() {
        val json =
            """{"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"urn:x","surfaceProperties":{"theme":{"mode":"dark"}}}}"""
        val violations =
            A2uiSchemas.agentToRenderer.validate(json, com.networknt.schema.InputFormat.JSON).map {
                "${it.instanceLocation}: ${it.message}"
            }
        assertTrue(
            violations.any { "surfaceProperties" in it && "not defined" in it },
            "surfaceProperties must be rejected by name, got: $violations",
        )
    }

    @Test
    fun encodedCompositionErrorValidatesAgainstRendererToAgent() {
        val error =
            A2uiError.Validation(
                "Component 'c' (Text) cannot be placed under parent 'root' (Row).",
                "s1",
                "/components/1",
                A2uiError.UNALLOWED_PARENT,
            )
        val encoded = A2uiPrettyJson.encodeToString(A2uiMessageSerializer, error)
        val violations =
            A2uiSchemas.rendererToAgent
                .validate(encoded, com.networknt.schema.InputFormat.JSON)
                .map { "${it.instanceLocation}: ${it.message}" }
        assertEquals(
            emptyList(),
            violations,
            "UNALLOWED_PARENT must satisfy the v1.0 schema's Validation Failed Error branch",
        )
    }

    @Test
    fun checkableChecksEnvelopeValidatesCleanlyAgainstA2uiSchema() {
        val file = File(A2uiSchemas.fixturesDir, "checkable-checks.json")
        assertTrue(file.isFile, "checkable-checks.json fixture must exist")
        val violations = A2uiSchemas.validateEnvelope(file.readText())
        assertEquals(
            emptyList(),
            violations,
            "Checkable.checks createSurface message must validate cleanly against A2UI v1.0 schemas. Got:\n" +
                violations.joinToString("\n") { "    - $it" },
        )
    }
}
