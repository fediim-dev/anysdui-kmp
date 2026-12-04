package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.MAX_ECHOED_ID_LENGTH
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationConfig
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.ValidationResult
import dev.fediim.anysdui.validation.isComponentIdentifier
import dev.fediim.anysdui.validation.strictGraphErrors
import dev.fediim.anysdui.validation.strictMessageErrors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Which host runs which ingress integrity rule, and that a rejected message changes nothing.
 */
class SurfaceHostIntegrityTest {

    private val catalogId = "urn:test:integrity"
    private val common = "https://a2ui.org/specification/v1_0/common_types.json#/\$defs"

    private val validator =
        CatalogValidator.fromJsonString(
            """{ "catalogId": "$catalogId", "components": {
            "Column": { "type": "object", "properties": { "children": { "${'$'}ref": "$common/ChildList" } } },
            "Card": { "type": "object", "properties": { "child": { "${'$'}ref": "$common/Child" } } },
            "Tabs": { "type": "object", "properties": { "tabs": { "type": "array" } } },
            "Text": { "type": "object", "properties": { "text": { "type": "string" } } },
            "Blob": { "type": "object", "properties": { "data": {} } },
            "Legacy": { "type": "object", "properties": { "children": { "type": "array" } } }
        } }"""
        )

    private fun strictHost(fallbackRoot: Boolean = false) =
        SurfaceHost(
            validator = validator,
            validationMode = ValidationMode.STRICT,
            allowFallbackToFirstComponentAsRoot = fallbackRoot,
        )

    private fun node(
        id: String,
        component: String,
        build: JsonObjectBuilder.() -> Unit = {},
    ): JsonObject = buildJsonObject {
        put("id", id)
        put("component", component)
        build()
    }

    private fun column(id: String, vararg children: String) =
        node(id, "Column") { putJsonArray("children") { children.forEach { add(it) } } }

    private fun card(id: String, child: String) = node(id, "Card") { put("child", child) }

    private fun text(id: String, text: String = "t") = node(id, "Text") { put("text", text) }

    private fun deepBlob(id: String): JsonObject {
        var value: JsonElement = JsonPrimitive("leaf")
        repeat(SurfaceHost.MAX_NESTING_DEPTH) { value = buildJsonObject { put("k", value) } }
        return node(id, "Blob") { put("data", value) }
    }

    private fun longChain(length: Int = SurfaceHost.MAX_NESTING_DEPTH + 2): List<JsonObject> {
        return (0 until length).map { i ->
            val id = if (i == 0) "root" else "c$i"
            if (i == length - 1) text(id) else card(id, "c${i + 1}")
        }
    }

    /** A surface `s1` holding `root → [title]`, with data model `{"a": 1}`. */
    private fun SurfaceHost.withSurface(): SurfaceHost = apply {
        apply(
            CreateSurface(
                "s1",
                catalogId,
                components = listOf(column("root", "title"), text("title")),
                dataModel = buildJsonObject { put("a", 1) },
            )
        )
        assertNotNull(surfaces["s1"], "fixture surface must be created: $emittedErrors")
        assertEquals(emptyList(), emittedErrors.toList())
    }

    private fun SurfaceHost.codes() = emittedErrors.map { it.code }

    /**
     * Asserts [update] is refused with exactly [code] and leaves the fixture surface as
     * [withSurface] built it.
     */
    private fun assertRejected(host: SurfaceHost, code: String, vararg update: JsonObject) {
        host.apply(UpdateComponents("s1", update.toList()))
        assertEquals(listOf(code), host.codes())
        val surface = assertNotNull(host.surfaces["s1"])
        assertEquals(setOf("root", "title"), surface.components.keys.toSet())
        assertEquals("Column", surface.components.getValue("root").component)
        assertEquals("Text", surface.components.getValue("title").component)
        assertEquals(buildJsonObject { put("a", 1) }, surface.dataModel.root)
    }

    // --- Every host ---

    private fun everyHost() =
        listOf(
            SurfaceHost(validationMode = ValidationMode.STRICT),
            SurfaceHost(validationMode = ValidationMode.LENIENT),
        )

    @Test
    fun anUpdateToAnUnknownOrDeletedSurfaceIsReportedOnEveryHost() {
        for (host in everyHost()) {
            host.apply(UpdateComponents("never", listOf(text("root"))))
            host.apply(UpdateDataModel("never", "/a", JsonPrimitive(1)))
            host.apply(CreateSurface("gone"))
            host.apply(DeleteSurface("gone"))
            host.apply(UpdateComponents("gone", listOf(text("root"))))
            host.apply(UpdateDataModel("gone", "/a", JsonPrimitive(1)))

            assertEquals(
                List(4) { SurfaceHost.SURFACE_NOT_FOUND },
                host.codes(),
                "${host.validationMode}",
            )
            assertTrue(host.emittedErrors.all { it is A2uiError.Surface })
            assertTrue(host.surfaces.isEmpty())
        }
    }

    @Test
    fun deletingAnUnknownSurfaceReportsNothing() {
        for (host in everyHost()) {
            host.apply(DeleteSurface("never"))
            assertEquals(emptyList(), host.codes())
        }
    }

    @Test
    fun aChainOfFiftyOneComponentsIsAcceptedByAStrictHostWithAValidator() {
        val host = strictHost()
        host.apply(
            CreateSurface(
                "chain",
                catalogId,
                components = longChain(SurfaceHost.MAX_NESTING_DEPTH + 1),
            )
        )
        assertEquals(emptyList(), host.codes())
        assertNotNull(host.surfaces["chain"])
    }

    @Test
    fun aMessagePastTheDepthLimitIsRejectedOnEveryHost() {
        for (host in everyHost()) {
            host.apply(CreateSurface("deep", components = listOf(deepBlob("root"))))
            host.apply(CreateSurface("chain", components = longChain()))
            assertEquals(
                List(2) { A2uiError.RECURSION_LIMIT_EXCEEDED },
                host.codes(),
                "${host.validationMode}",
            )
            assertTrue(host.surfaces.isEmpty())

            host.apply(CreateSurface("s1", components = listOf(card("root", "c1"), text("c1"))))
            host.apply(UpdateComponents("s1", longChain().drop(1)))
            assertEquals(List(3) { A2uiError.RECURSION_LIMIT_EXCEEDED }, host.codes())
            assertEquals(
                "Text",
                host.surfaces.getValue("s1").components.getValue("c1").component,
                "the update must not be applied",
            )
        }
    }

    // --- STRICT with a validator ---

    @Test
    fun duplicateIdsAreRejected() {
        assertRejected(
            strictHost().withSurface(),
            A2uiError.DUPLICATE_COMPONENT_ID,
            text("title", "one"),
            text("title", "two"),
        )
    }

    @Test
    fun aNonIdentifierIdIsRejectedAsAValidationErrorAtItsPath() {
        val host = strictHost().withSurface()
        assertRejected(
            host,
            A2uiError.VALIDATION_FAILED,
            column("root", "title", "a-b"),
            text("a-b"),
        )
        val error = host.emittedErrors.single() as A2uiError.Validation
        assertEquals("/components/1/id" to A2uiError.INVALID_VALUE, error.path to error.detailCode)
    }

    @Test
    fun aMalformedPointerIsRejectedAndLeavesTheDataModel() {
        val host = strictHost().withSurface()
        host.apply(UpdateDataModel("s1", "a", JsonPrimitive(2)))
        val error = host.emittedErrors.single() as A2uiError.Validation
        assertEquals(
            Triple(A2uiError.VALIDATION_FAILED, "/path", A2uiError.INVALID_VALUE),
            Triple(error.code, error.path, error.detailCode),
        )
        assertEquals(buildJsonObject { put("a", 1) }, host.surfaces.getValue("s1").dataModel.root)

        host.apply(UpdateDataModel("s1", "/a", JsonPrimitive(2)))
        assertEquals(buildJsonObject { put("a", 2) }, host.surfaces.getValue("s1").dataModel.root)
    }

    @Test
    fun eachGraphRuleRejectsWithItsCode() {
        assertRejected(
            strictHost().withSurface(),
            A2uiError.SELF_REFERENCE,
            column("title", "title"),
        )
        assertRejected(
            strictHost().withSurface(),
            A2uiError.DANGLING_REFERENCE,
            column("root", "title", "missing"),
        )
        assertRejected(strictHost().withSurface(), A2uiError.ORPHANED_COMPONENT, text("stray"))
    }

    @Test
    fun aCycleThroughAnExistingComponentIsRejectedAndRolledBack() {
        assertRejected(
            strictHost().withSurface(),
            A2uiError.CIRCULAR_REFERENCE,
            column("title", "c2"),
            column("c2", "title"),
        )
    }

    @Test
    fun aCreateSurfaceWithABrokenGraphCreatesNothing() {
        val host = strictHost()
        host.apply(
            CreateSurface("s1", catalogId, components = listOf(text("root"), text("orphan")))
        )
        assertEquals(listOf(A2uiError.ORPHANED_COMPONENT), host.codes())
        assertNull(host.surfaces["s1"])
    }

    @Test
    fun anUpdateReplacingOnlyALeafIsAccepted() {
        val host = strictHost().withSurface()
        host.apply(UpdateComponents("s1", listOf(text("title", "new"))))
        assertEquals(emptyList(), host.codes())
        assertEquals(
            JsonPrimitive("new"),
            host.surfaces.getValue("s1").components.getValue("title").props["text"],
        )
    }

    @Test
    fun anUpdateThatDetachesComponentsIsAcceptedAndKeepsThem() {
        // The shape of contract/fixtures/a2a/adk-0.3-a2ui-1.0/02-action.sse.jsonl: turn 2 shrinks
        // root.children.
        val host = strictHost()
        host.apply(
            CreateSurface(
                "s1",
                catalogId,
                components =
                    listOf(
                        column("root", "title", "email", "submit"),
                        text("title"),
                        text("email"),
                        text("submit"),
                    ),
            )
        )
        host.apply(UpdateComponents("s1", listOf(column("root", "title"), text("title", "Thanks"))))

        assertEquals(emptyList(), host.codes())
        val surface = host.surfaces.getValue("s1")
        assertEquals(setOf("root", "title", "email", "submit"), surface.components.keys.toSet())
        assertEquals(JsonPrimitive("Thanks"), surface.components.getValue("title").props["text"])
    }

    @Test
    fun reachabilityStartsAtTheFallbackRoot() {
        val host = strictHost(fallbackRoot = true)
        host.apply(
            CreateSurface(
                "s1",
                catalogId,
                components = listOf(card("card_1", "name"), text("name")),
            )
        )
        assertEquals(emptyList(), host.codes())
        assertNotNull(host.surfaces["s1"])

        host.apply(
            CreateSurface(
                "s2",
                catalogId,
                components = listOf(card("card_1", "name"), text("name"), text("stray")),
            )
        )
        assertEquals(listOf(A2uiError.ORPHANED_COMPONENT), host.codes())
        assertNull(host.surfaces["s2"])
    }

    @Test
    fun anUpdateOnAFallbackRootedSurfaceIsJudgedFromThatRoot() {
        // The A2A sample's host: STRICT, validating, first component as the root.
        val host = strictHost(fallbackRoot = true)
        host.apply(
            CreateSurface(
                "s1",
                catalogId,
                components = listOf(card("card_1", "name"), text("name")),
            )
        )
        host.apply(UpdateComponents("s1", listOf(text("name", "new"))))
        assertEquals(emptyList(), host.codes())
        assertEquals(
            JsonPrimitive("new"),
            host.surfaces.getValue("s1").components.getValue("name").props["text"],
        )

        host.apply(UpdateComponents("s1", listOf(text("stray"))))
        assertEquals(listOf(A2uiError.ORPHANED_COMPONENT), host.codes())
        assertEquals(setOf("card_1", "name"), host.surfaces.getValue("s1").components.keys.toSet())
    }

    @Test
    fun theFirstUpdateOfAnEmptySurfaceSetsTheFallbackRoot() {
        val host = strictHost(fallbackRoot = true)
        host.apply(CreateSurface("s1", catalogId))
        host.apply(
            UpdateComponents("s1", listOf(card("card_1", "name"), text("name"), text("stray")))
        )
        assertEquals(listOf(A2uiError.ORPHANED_COMPONENT), host.codes())
        assertTrue(host.surfaces.getValue("s1").components.isEmpty())

        host.apply(UpdateComponents("s1", listOf(card("card_1", "name"), text("name"))))
        assertEquals(
            listOf(A2uiError.ORPHANED_COMPONENT),
            host.codes(),
            "the complete tree adds no error",
        )
        assertEquals("card_1", host.surfaces.getValue("s1").rootComponentId)
    }

    // --- STRICT without a validator, or with one that knows no child slot ---

    @Test
    fun aStrictHostWithNoValidatorRunsNoGraphRule() {
        val host = SurfaceHost(validationMode = ValidationMode.STRICT)
        host.apply(
            CreateSurface("s1", components = listOf(column("root", "missing"), text("orphan")))
        )
        assertEquals(emptyList(), host.codes())
        assertEquals(setOf("root", "orphan"), host.surfaces.getValue("s1").components.keys.toSet())

        host.apply(UpdateComponents("s1", listOf(text("orphan", "one"), text("orphan", "two"))))
        host.apply(UpdateComponents("s1", listOf(text("a-b"))))
        host.apply(UpdateDataModel("s1", "a", JsonPrimitive(1)))
        assertEquals(
            listOf(
                A2uiError.DUPLICATE_COMPONENT_ID,
                A2uiError.VALIDATION_FAILED,
                A2uiError.VALIDATION_FAILED,
            ),
            host.codes(),
        )
        assertEquals(setOf("root", "orphan"), host.surfaces.getValue("s1").components.keys.toSet())
        assertEquals(
            JsonPrimitive("t"),
            host.surfaces.getValue("s1").components.getValue("orphan").props["text"],
        )
    }

    @Test
    fun aStrictHostWhoseValidatorKnowsNoSlotsStillRejectsOrphans() {
        val guard =
            ModelSourceGuard(
                delegate = null,
                policy = ModelSourcePolicy(allowedOrigins = setOf("models.example.com")),
            )
        val host = SurfaceHost(validator = guard, validationMode = ValidationMode.STRICT)
        host.apply(CreateSurface("dangling", components = listOf(column("root", "missing"))))
        assertEquals(emptyList(), host.codes())

        host.apply(CreateSurface("orphan", components = listOf(text("root"), text("orphan"))))
        assertEquals(listOf(A2uiError.ORPHANED_COMPONENT), host.codes())
        assertNull(host.surfaces["orphan"])
    }

    // --- LENIENT ---

    @Test
    fun aLenientHostAppliesWhatStrictRejectsAndReportsOnlyDuplicates() {
        val host =
            SurfaceHost(validator = validator, validationMode = ValidationMode.LENIENT)
                .withSurface()
        host.apply(
            UpdateComponents(
                "s1",
                listOf(column("root", "title", "missing"), text("orphan"), text("a-b")),
            )
        )
        host.apply(UpdateDataModel("s1", "a", JsonPrimitive(2)))
        assertEquals(emptyList(), host.codes())
        val surface = host.surfaces.getValue("s1")
        assertEquals(setOf("root", "title", "orphan", "a-b"), surface.components.keys.toSet())
        assertEquals(buildJsonObject { put("a", 2) }, surface.dataModel.root)

        host.apply(UpdateComponents("s1", listOf(text("title", "one"), text("title", "two"))))
        assertEquals(listOf(A2uiError.DUPLICATE_COMPONENT_ID), host.codes())
        assertEquals(
            JsonPrimitive("two"),
            surface.components.getValue("title").props["text"],
            "the last duplicate wins",
        )
    }

    // --- Bounds ---

    @Test
    fun hostMessagesCutTheIdsAndPathsTheyEcho() {
        val long = "x".repeat(300)
        val cut = "x".repeat(MAX_ECHOED_ID_LENGTH) + "…"
        val host = SurfaceHost(validationMode = ValidationMode.STRICT)
        host.apply(UpdateComponents(long, listOf(text("root"))))
        host.apply(UpdateDataModel("s1", long, JsonPrimitive(1)))
        host.apply(CreateSurface(long, components = listOf(text("a"))))
        host.apply(CreateSurface(long))
        host.apply(UpdateComponents(long, listOf(text("a"))))
        for (error in host.emittedErrors) assertTrue(
            cut in error.message && long !in error.message,
            error.message,
        )
        assertEquals(
            listOf(
                SurfaceHost.SURFACE_NOT_FOUND,
                A2uiError.VALIDATION_FAILED,
                A2uiError.VALIDATION_FAILED,
                A2uiError.VALIDATION_FAILED,
            ),
            host.codes(),
        )
        assertTrue(host.emittedErrors.takeLast(2).all { "Missing root component" in it.message })
    }

    /**
     * #476: an agent write that would pad a list past the bound is refused before anything is
     * allocated.
     */
    @Test
    fun anUpdateDataModelThatWouldGrowAListPastTheBoundIsRefused() {
        for (mode in listOf(ValidationMode.STRICT, ValidationMode.LENIENT)) {
            val host = SurfaceHost(validationMode = mode)
            host.apply(
                CreateSurface("s", dataModel = buildJsonObject { putJsonArray("items") { add(1) } })
            )
            val before = host.surfaces.getValue("s").dataModel.root

            // No index is above 10 000, so the growth takes ten lists.
            host.apply(UpdateDataModel("s", "/items" + "/10000".repeat(10), JsonPrimitive("x")))
            host.apply(UpdateDataModel("s", "/fresh" + "/10000".repeat(10), JsonPrimitive("x")))

            assertEquals(2, host.emittedErrors.size, "$mode: ${host.emittedErrors}")
            for (error in host.emittedErrors) {
                error as A2uiError.Validation
                assertEquals(
                    Triple(A2uiError.VALIDATION_FAILED, "/path", A2uiError.DATA_WRITE_REJECTED),
                    Triple(error.code, error.path, error.detailCode),
                )
                assertTrue("list items" in error.message, error.message)
            }
            assertSame(before, host.surfaces.getValue("s").dataModel.root, "$mode")
        }
    }

    /** #1205 review 1: many bad extension keys give a capped list and one overflow notice. */
    @Test
    fun aCreateSurfaceWithManyBadExtensionKeysReportsAtMostAHundredAndAnOverflowNotice() {
        val host = SurfaceHost(validationMode = ValidationMode.STRICT)
        host.apply(
            CreateSurface(
                "s",
                metadata =
                    A2uiMetadata(
                        extensions = buildJsonObject { repeat(5_000) { put("@bad$it", 1) } }
                    ),
            )
        )
        val errors = host.emittedErrors.filterIsInstance<A2uiError.Validation>()
        assertEquals(101, errors.size)
        assertEquals("/metadata/extensions", errors.last().path)
        assertTrue("4900 more are not listed" in errors.last().message, errors.last().message)
        assertTrue(host.surfaces.isEmpty())
    }

    /** #1205: a `createSurface` extension key must be a UAX #31 identifier, not led by `@`. */
    @Test
    fun aCreateSurfaceExtensionKeyThatIsNoIdentifierIsReported() {
        fun create(key: String) =
            CreateSurface(
                "s",
                metadata = A2uiMetadata(extensions = buildJsonObject { put(key, 1) }),
            )
        for (key in listOf("a2ui:experimental", "@vendor", "a-b")) {
            val strict = SurfaceHost(validationMode = ValidationMode.STRICT)
            strict.apply(create(key))
            assertTrue(strict.surfaces.isEmpty(), key)
            assertEquals(
                "/metadata/extensions/$key",
                (strict.emittedErrors.single() as A2uiError.Validation).path,
            )

            val lenient = SurfaceHost(validationMode = ValidationMode.LENIENT)
            lenient.apply(create(key))
            assertEquals(setOf("s"), lenient.surfaces.keys, key)
            assertEquals(1, lenient.emittedErrors.size, key)
        }
        val ok = SurfaceHost(validationMode = ValidationMode.STRICT)
        ok.apply(create("vendor_flag"))
        assertEquals(setOf("s"), ok.surfaces.keys)
        assertTrue(ok.emittedErrors.isEmpty())
    }

    /**
     * #374: a write the data model refuses is reported, in every validation mode, and never thrown.
     */
    @Test
    fun aRefusedDataWriteIsReportedAndLeavesTheDataModel() {
        val sentByHost = mutableMapOf<SurfaceHost, ActionDispatcherTest.FakeTransport>()
        fun host(strict: Boolean): SurfaceHost {
            val transport = ActionDispatcherTest.FakeTransport()
            val host =
                if (strict) {
                    SurfaceHost(
                        transport = transport,
                        validator = validator,
                        validationMode = ValidationMode.STRICT,
                    )
                } else {
                    SurfaceHost(
                        validationMode = ValidationMode.LENIENT,
                        limits = SurfaceHostLimits(),
                        transport = transport,
                    )
                }
            sentByHost[host] = transport
            host.apply(
                CreateSurface(
                    "s1",
                    catalogId,
                    components = listOf(column("root", "title"), text("title")),
                    dataModel = buildJsonObject { put("a", 1) },
                )
            )
            assertNotNull(
                host.surfaces["s1"],
                "fixture surface must be created: ${host.emittedErrors}",
            )
            return host
        }
        for (host in listOf(host(strict = true), host(strict = false))) {
            val sent = sentByHost.getValue(host).sentMessages
            host.apply(UpdateDataModel("s1", "/a/b", JsonPrimitive(2)))
            val error = host.emittedErrors.single() as A2uiError.Validation
            assertEquals(
                Triple(A2uiError.VALIDATION_FAILED, "/path", A2uiError.DATA_WRITE_REJECTED),
                Triple(error.code, error.path, error.detailCode),
            )
            assertTrue("Cannot set path" in error.message, error.message)
            assertEquals(listOf<Any>(error), sent.toList())
            assertEquals(
                buildJsonObject { put("a", 1) },
                host.surfaces.getValue("s1").dataModel.root,
            )

            host.apply(UpdateDataModel("s1", "/a/b", JsonNull))
            assertEquals(
                2,
                host.emittedErrors.size,
                "a null through a primitive is refused like any write",
            )

            host.apply(UpdateDataModel("s1", "/a", JsonPrimitive(2)))
            assertEquals(
                buildJsonObject { put("a", 2) },
                host.surfaces.getValue("s1").dataModel.root,
            )
            assertEquals(2, host.emittedErrors.size)
        }
    }

    @Test
    fun aSurfaceWithNoHostDropsARefusedDataWrite() {
        val state = SurfaceState("s1", catalogId)
        state.dataModel["/a"] = JsonPrimitive(1)
        state.apply(UpdateDataModel("s1", "/a/b", JsonPrimitive(2)))
        assertEquals(buildJsonObject { put("a", 1) }, state.dataModel.root)
    }

    // --- The rules as functions, for a sender that checks before it sends ---

    @Test
    fun theStrictFunctionsReportWhatTheStrictHostEmits() {
        val root = listOf(column("root", "title"), text("title"))
        val batches =
            listOf(
                listOf(text("title", "one"), text("title", "two")),
                listOf(column("root", "title", "a-b"), text("a-b")),
                listOf(text("stray")),
                listOf(column("root", "title", "gone")),
            )
        for (batch in batches) {
            val host = strictHost(fallbackRoot = true).withSurface()
            host.apply(UpdateComponents("s1", batch))

            val byId = (root + batch).associateBy { (it["id"] as JsonPrimitive).content }
            val ids = batch.map { (it["id"] as JsonPrimitive).content }.toSet()
            val predicted =
                strictMessageErrors(batch, "s1").ifEmpty {
                    strictGraphErrors(validator, byId, ids, "root", "s1", catalogId)
                }

            assertTrue(predicted.isNotEmpty(), batch.toString())
            assertEquals(host.emittedErrors.toList(), predicted, batch.toString())
        }
        assertEquals(
            emptyList(),
            strictMessageErrors(root, "s1") +
                strictGraphErrors(
                    validator,
                    root.associateBy { (it["id"] as JsonPrimitive).content },
                    setOf("root", "title"),
                    "root",
                    "s1",
                    catalogId,
                ),
        )
        assertTrue(
            isComponentIdentifier("_a1") &&
                !isComponentIdentifier("1a") &&
                !isComponentIdentifier("a-b") &&
                !isComponentIdentifier("")
        )
    }

    /** #1574: the spec wire codes are written at encode; the host keeps the fine codes. */
    @Test
    fun theWireCarriesTheSpecCodesWhileEmittedErrorsKeepTheFineOnes() {
        fun wireCode(error: A2uiError): String? =
            (Json.parseToJsonElement(A2uiJson.encodeToString(A2uiMessageSerializer, error))
                    .jsonObject["error"]
                    as? JsonObject)
                ?.get("code")
                ?.jsonPrimitive
                ?.content

        val host = SurfaceHost(validationMode = ValidationMode.LENIENT)
        host.apply(UpdateDataModel("never", "/a", JsonPrimitive(1)))
        host.apply(
            CreateSurface("s", dataModel = buildJsonObject { putJsonArray("items") { add(1) } })
        )
        host.apply(UpdateDataModel("s", "/items" + "/10000".repeat(10), JsonPrimitive("x")))
        host.apply(
            UpdateDataModel("s", "/a".repeat(50), JsonObject(mapOf("k" to JsonPrimitive(1))))
        )

        val errors = host.emittedErrors.toList()
        assertEquals(SurfaceHost.SURFACE_NOT_FOUND, errors[0].code)
        assertEquals(A2uiError.VALIDATION_FAILED, errors[1].code)
        assertEquals(A2uiError.DATA_WRITE_REJECTED, (errors[1] as A2uiError.Validation).detailCode)
        assertEquals(A2uiError.INTEGRITY_ERROR, wireCode(errors[0]))
        assertEquals(A2uiError.DATA_ERROR, wireCode(errors[1]))
        assertEquals(A2uiError.INVALID_VALUE, (errors[2] as A2uiError.Validation).detailCode)
        assertEquals(A2uiError.VALIDATION_FAILED, wireCode(errors[2]))
    }

    // --- #1579: the component `metadata` rule --------------------------------------------------

    private fun withMetadata(id: String, metadata: JsonElement?) =
        node(id, "Text") {
            put("text", "t")
            if (metadata != null) put("metadata", metadata)
        }

    private fun extensionsOf(vararg entries: Pair<String, JsonElement>) = buildJsonObject {
        put("extensions", JsonObject(mapOf(*entries)))
    }

    private fun metadataErrors(host: SurfaceHost) =
        host.emittedErrors.filterIsInstance<A2uiError.Validation>()

    @Test
    fun aBadComponentMetadataKeyDropsTheMessageInStrictAndKeepsTheEarlierMetadata() {
        val host = SurfaceHost(validationMode = ValidationMode.STRICT)
        val good = extensionsOf("com_example_trace" to JsonPrimitive("t1"))
        host.apply(CreateSurface("s", components = listOf(withMetadata("root", good))))
        assertEquals(emptyList(), host.emittedErrors.toList())
        val state = host.surfaces.getValue("s")

        host.apply(
            UpdateComponents(
                "s",
                listOf(withMetadata("root", extensionsOf("com-example-trace" to JsonPrimitive(1)))),
            )
        )

        assertEquals(
            listOf("/components/0/@metadata/extensions/com-example-trace"),
            metadataErrors(host).map { it.path },
        )
        assertEquals(A2uiError.VALIDATION_FAILED, host.emittedErrors.single().code)
        assertEquals(
            A2uiMetadata(good["extensions"] as JsonObject),
            state.componentMetadata("root"),
        )

        val created = SurfaceHost(validationMode = ValidationMode.STRICT)
        created.apply(
            CreateSurface(
                "s",
                components = listOf(withMetadata("root", extensionsOf("@x" to JsonPrimitive(1)))),
            )
        )
        assertTrue(created.surfaces.isEmpty())
        assertEquals(1, created.emittedErrors.size)
    }

    @Test
    fun lenientReportsAFaultyComponentMetadataAndAppliesTheComponentWithout() {
        val host = SurfaceHost(validationMode = ValidationMode.LENIENT)
        host.apply(CreateSurface("s", components = listOf(withMetadata("root", null))))
        host.apply(
            UpdateComponents(
                "s",
                listOf(withMetadata("root", extensionsOf("com-bad" to JsonPrimitive(1)))),
            )
        )
        val state = host.surfaces.getValue("s")
        assertEquals(1, host.emittedErrors.size)
        assertNull(state.componentMetadata("root"))
        assertEquals(JsonPrimitive("t"), state.components.getValue("root")["text"])

        val created = SurfaceHost(validationMode = ValidationMode.LENIENT)
        created.apply(
            CreateSurface(
                "s",
                components = listOf(withMetadata("root", extensionsOf("@x" to JsonPrimitive(1)))),
            )
        )
        assertEquals(1, created.emittedErrors.size)
        assertNull(created.surfaces.getValue("s").componentMetadata("root"))
    }

    @Test
    fun eachKindOfComponentMetadataFaultGivesOneError() {
        val faults =
            mapOf(
                "a number" to JsonPrimitive(5),
                "an unknown property" to buildJsonObject { put("owner", "me") },
                "extensions not an object" to buildJsonObject { put("extensions", 1) },
                "17 entries" to
                    buildJsonObject {
                        put(
                            "extensions",
                            JsonObject((0..16).associate { "k$it" to JsonPrimitive(it) }),
                        )
                    },
                "17 entries with a bad key" to
                    buildJsonObject {
                        put(
                            "extensions",
                            JsonObject(
                                (0..15).associate { "k$it" to JsonPrimitive(it) } +
                                    ("bad-key" to JsonPrimitive(1))
                            ),
                        )
                    },
                "an oversized entry" to
                    extensionsOf(
                        "big" to JsonPrimitive("a".repeat(MAX_SURFACE_EXTENSION_CHARS + 1))
                    ),
            )
        for ((name, metadata) in faults) {
            val host = SurfaceHost(validationMode = ValidationMode.STRICT)
            host.apply(CreateSurface("s", components = listOf(withMetadata("root", metadata))))
            assertEquals(1, host.emittedErrors.size, "$name: ${host.emittedErrors}")
            assertTrue(host.surfaces.isEmpty(), name)
        }
        val host = SurfaceHost(validationMode = ValidationMode.STRICT)
        host.apply(
            CreateSurface(
                "s",
                components =
                    listOf(withMetadata("root", faults.getValue("17 entries with a bad key"))),
            )
        )
        assertEquals("/components/0/@metadata/extensions", metadataErrors(host).single().path)
    }

    @Test
    fun twoFaultyComponentsGiveOneErrorAndAHugeKeyIsEchoedWithinTheCap() {
        val bad = extensionsOf("a".repeat(100_000) + "-" to JsonPrimitive(1))
        for (mode in ValidationMode.entries) {
            val host = SurfaceHost(validationMode = mode)
            host.apply(
                CreateSurface(
                    "s",
                    components = listOf(withMetadata("root", bad), withMetadata("other", bad)),
                )
            )
            val error = metadataErrors(host).single()
            assertTrue(error.message.length < 1_000, "$mode: ${error.message.length}")
            assertTrue(error.path.length <= 1_100, "$mode: ${error.path.length}")
        }
    }

    @Test
    fun aStrictHostWithAValidatorReportsAComponentMetadataFaultOnce() {
        val host = strictHost()
        host.apply(
            CreateSurface(
                "s",
                catalogId,
                components =
                    listOf(withMetadata("root", extensionsOf("com-bad" to JsonPrimitive(1)))),
            )
        )
        assertEquals(1, host.emittedErrors.size, "${host.emittedErrors}")
        assertTrue(host.surfaces.isEmpty())
    }

    // --- Per-call ValidationConfig ---

    private fun lenientHost() =
        SurfaceHost(
            validationMode = ValidationMode.LENIENT,
            limits = SurfaceHostLimits(),
            validator = validator,
        )

    @Test
    fun aConfigJudgesReachabilityOverTheWholeSurface() {
        val host = strictHost().withSurface()
        host.apply(UpdateComponents("s1", listOf(column("root"))), ValidationConfig())
        assertEquals(listOf(A2uiError.ORPHANED_COMPONENT), host.codes())
        assertEquals(
            "Component 'title' is not reachable from 'root'",
            host.emittedErrors.single().message,
        )
        assertEquals(setOf("root", "title"), host.surfaces.getValue("s1").components.keys.toSet())
        assertEquals(
            column("root", "title")["children"],
            host.surfaces.getValue("s1").components.getValue("root").props["children"],
        )

        host.apply(
            UpdateComponents("s1", listOf(column("root"))),
            ValidationConfig(allowOrphanComponents = true),
        )
        assertEquals(1, host.emittedErrors.size)
        assertEquals(setOf("root", "title"), host.surfaces.getValue("s1").components.keys.toSet())
        assertEquals(
            column("root")["children"],
            host.surfaces.getValue("s1").components.getValue("root").props["children"],
        )
    }

    @Test
    fun aConfigMakesALenientHostStrictForThatCallOnly() {
        val host = lenientHost()
        val message = CreateSurface("s1", catalogId, components = listOf(text("root"), text("o")))
        host.apply(message, ValidationConfig())
        assertEquals(listOf(A2uiError.ORPHANED_COMPONENT), host.codes())
        assertNull(host.surfaces["s1"])

        host.apply(message)
        assertNotNull(host.surfaces["s1"])
    }

    @Test
    fun aConfigRelaxesAStrictHostForThatCallOnly() {
        val host = strictHost()
        val message = CreateSurface("s1", catalogId, components = listOf(text("root"), text("o")))
        host.apply(message, ValidationConfig(allowOrphanComponents = true))
        assertEquals(emptyList(), host.codes())
        assertNotNull(host.surfaces["s1"])

        host.apply(DeleteSurface("s1"))
        host.apply(message)
        assertEquals(listOf(A2uiError.ORPHANED_COMPONENT), host.codes())
        assertNull(host.surfaces["s1"])
    }

    @Test
    fun eachDanglingAndOrphanFlagRelaxesOnlyItsOwnRule() {
        val dangling = CreateSurface("s1", catalogId, components = listOf(column("root", "gone")))
        val lenient = lenientHost()
        lenient.apply(dangling, ValidationConfig(allowOrphanComponents = true))
        assertEquals(listOf(A2uiError.DANGLING_REFERENCE), lenient.codes())
        assertNull(lenient.surfaces["s1"])

        val strict = strictHost()
        strict.apply(dangling, ValidationConfig(allowDanglingReferences = true))
        assertEquals(emptyList(), strict.codes())
        assertNotNull(strict.surfaces["s1"])
    }

    @Test
    fun anOpenTurnDoesNotDeferADanglingChildUnderAConfig() {
        val host = strictHost()
        host.beginTurn()
        host.apply(
            CreateSurface("s1", catalogId, components = listOf(column("root", "gone"))),
            ValidationConfig(),
        )
        assertEquals(listOf(A2uiError.DANGLING_REFERENCE), host.codes())
        assertNull(host.surfaces["s1"])
    }

    @Test
    fun aConfigDropsAnUndeclaredPropertyOnALenientHost() {
        val message =
            CreateSurface(
                "s1",
                catalogId,
                components = listOf(node("root", "Text") { put("bogus", 1) }),
            )
        val lenient = lenientHost()
        lenient.apply(message)
        assertNotNull(lenient.surfaces["s1"])

        val configured = lenientHost()
        configured.apply(message, ValidationConfig())
        assertTrue(configured.emittedErrors.isNotEmpty())
        assertNull(configured.surfaces["s1"])
    }

    @Test
    fun aConfigDoesNotOutliveAThrowingApply() {
        var throwOnce = true
        val throwing =
            object : SduiValidator by validator {
                override fun validateTree(
                    components: List<JsonObject>,
                    surfaceId: String,
                    mode: ValidationMode,
                    defaultCatalogId: String?,
                ): ValidationResult {
                    if (throwOnce) {
                        throwOnce = false
                        error("boom")
                    }
                    return validator.validateTree(components, surfaceId, mode, defaultCatalogId)
                }
            }
        val host =
            SurfaceHost(
                validationMode = ValidationMode.LENIENT,
                limits = SurfaceHostLimits(),
                validator = throwing,
            )
        val message = CreateSurface("s1", catalogId, components = listOf(text("root"), text("o")))
        var thrown = false
        try {
            host.apply(message, ValidationConfig())
        } catch (e: IllegalStateException) {
            thrown = true
        }
        assertTrue(thrown)
        host.apply(message)
        assertNotNull(host.surfaces["s1"])
        assertEquals(emptyList(), host.codes())
    }

    // --- #1682: the `@` envelope keys on ingress ---------------------------------------------

    private fun metadataIn(key: String, extensions: JsonObject) =
        node("root", "Text") {
            put("text", "t")
            put(key, extensions)
        }

    @Test
    fun componentMetadataFromEitherFormIsStoredReplacedAndAbsentWhenOmitted() {
        val first = extensionsOf("com_example_a" to JsonPrimitive(1))
        val second = extensionsOf("com_example_b" to JsonPrimitive(2))
        val host = SurfaceHost(validationMode = ValidationMode.STRICT)

        host.apply(CreateSurface("s", components = listOf(metadataIn("@metadata", first))))
        val state = host.surfaces.getValue("s")
        assertEquals(
            A2uiMetadata(first["extensions"] as JsonObject),
            state.componentMetadata("root"),
        )
        assertEquals(null, state.components.getValue("root")["@metadata"])

        host.apply(UpdateComponents("s", listOf(metadataIn("metadata", second))))
        assertEquals(
            A2uiMetadata(second["extensions"] as JsonObject),
            state.componentMetadata("root"),
        )
        assertEquals(null, state.components.getValue("root")["metadata"])

        host.apply(UpdateComponents("s", listOf(withMetadata("root", null))))
        assertNull(state.componentMetadata("root"))
        assertEquals(emptyList(), host.emittedErrors.toList())
    }

    @Test
    fun aComponentWithBothMetadataFormsRejectsTheUpdateInStrict() {
        val host = SurfaceHost(validationMode = ValidationMode.STRICT)
        val meta = extensionsOf("com_example_a" to JsonPrimitive(1))
        host.apply(CreateSurface("s", components = listOf(metadataIn("@metadata", meta))))
        val state = host.surfaces.getValue("s")

        host.apply(
            UpdateComponents(
                "s",
                listOf(
                    node("root", "Text") {
                        put("text", "changed")
                        put("metadata", meta)
                        put("@metadata", meta)
                    }
                ),
            )
        )

        val error = host.emittedErrors.single() as A2uiError.Validation
        assertEquals("/components/0/metadata", error.path)
        assertEquals(A2uiError.INVALID_VALUE, error.detailCode)
        assertEquals(JsonPrimitive("t"), state.components.getValue("root")["text"])
    }

    @Test
    fun aComponentWithTwoBothFormsConflictsKeepsOnlyAtKeysInLenient() {
        val host = SurfaceHost(validationMode = ValidationMode.LENIENT)
        val meta = extensionsOf("com_example_a" to JsonPrimitive(1))
        val label = buildJsonObject { put("label", "kept") }
        host.apply(
            CreateSurface(
                "s",
                components =
                    listOf(
                        node("root", "Text") {
                            put("text", "t")
                            put("metadata", meta)
                            put("@metadata", meta)
                            put("accessibility", buildJsonObject { put("label", "bare") })
                            put("@accessibility", label)
                        }
                    ),
            )
        )

        assertEquals(1, host.emittedErrors.size)
        val stored = host.surfaces.getValue("s").components.getValue("root")
        assertNull(stored["metadata"])
        assertNull(stored["accessibility"])
        assertEquals(label, stored["@accessibility"])
        assertEquals(
            A2uiMetadata(meta["extensions"] as JsonObject),
            host.surfaces.getValue("s").componentMetadata("root"),
        )
    }

    @Test
    fun aBareMetadataTheComponentDeclaresStaysAProperty() {
        val declaring =
            CatalogValidator.fromJsonString(
                """{ "catalogId": "urn:test:own-metadata", "components": {
                "Note": { "type": "object", "properties": { "metadata": { "type": "string" } } } } }"""
            )
        val host = SurfaceHost(validator = declaring, validationMode = ValidationMode.STRICT)
        host.apply(
            CreateSurface(
                "s",
                catalogId = "urn:test:own-metadata",
                components = listOf(node("root", "Note") { put("metadata", "plain") }),
            )
        )
        val state = host.surfaces.getValue("s")
        assertEquals(emptyList(), host.emittedErrors.toList())
        assertNull(state.componentMetadata("root"))
        assertEquals(JsonPrimitive("plain"), state.components.getValue("root")["metadata"])
    }
}
