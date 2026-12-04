package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CallRendererFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.FunctionInvocation
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.protocol.RendererFunctionResponse
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.CallableFrom
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.RegisteredFunction
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class SurfaceHostAddCatalogTest {

    private val idA = "urn:test:alpha"
    private val idB = "urn:test:beta"
    private val allowedPolicy = ModelSourcePolicy(allowedOrigins = setOf("models.example.com"))

    private class RecordingTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()

        override fun send(message: A2uiMessage) {
            sent.add(message)
        }

        override val incoming: Flow<A2uiMessage> = emptyFlow()
    }

    private class StubRenderer(override val catalogId: String, names: Set<String>) :
        CatalogRenderer {
        override val supportedComponentNames: Set<String> = names

        @Composable override fun Render(node: ComponentNode, scope: RenderScope) = Unit
    }

    private val catalogA: CatalogValidator =
        CatalogValidator.fromJsonString(
            """
            {
              "catalogId": "$idA",
              "protocolVersion": "1.0",
              "components": {
                "Text": {
                  "type": "object",
                  "properties": {
                    "component": { "const": "Text" },
                    "text": { "type": "string" }
                  },
                  "required": ["component", "text"]
                }
              },
              "functions": {
                "pingA": {
                  "returnType": "boolean",
                  "allowedCallers": "rendererOrAgent",
                  "properties": {
                    "@call": { "const": "pingA" },
                    "args": { "type": "object", "properties": {}, "unevaluatedProperties": false }
                  },
                  "required": ["@call", "args"]
                }
              }
            }
            """
                .trimIndent()
        )

    private val catalogB: CatalogValidator =
        CatalogValidator.fromJsonString(
            """
            {
              "catalogId": "$idB",
              "protocolVersion": "1.0",
              "components": {
                "Gauge": {
                  "type": "object",
                  "properties": {
                    "component": { "const": "Gauge" },
                    "value": { "type": "number" }
                  },
                  "required": ["component", "value"]
                },
                "Model3D": {
                  "type": "object",
                  "properties": {
                    "component": { "const": "Model3D" },
                    "src": { "type": "string" }
                  },
                  "required": ["component", "src"]
                }
              },
              "functions": {
                "pingB": {
                  "returnType": "boolean",
                  "allowedCallers": "rendererOrAgent",
                  "properties": {
                    "@call": { "const": "pingB" },
                    "args": { "type": "object", "properties": {}, "unevaluatedProperties": false }
                  },
                  "required": ["@call", "args"]
                }
              }
            }
            """
                .trimIndent()
        )

    private val regA = CatalogRegistration(StubRenderer(idA, setOf("Text")), catalogA)
    private val regB = CatalogRegistration(StubRenderer(idB, setOf("Gauge", "Model3D")), catalogB)

    private fun functionRegistry(onPingB: () -> Unit = {}) =
        FunctionRegistry.default<SurfaceHost>().apply {
            register(
                RegisteredFunction(
                    name = "pingA",
                    callableFrom = CallableFrom.RENDERER_OR_AGENT,
                    returnType = "boolean",
                    handler = { _, _ -> JsonPrimitive(true) },
                )
            )
            register(
                RegisteredFunction(
                    name = "pingB",
                    callableFrom = CallableFrom.RENDERER_OR_AGENT,
                    returnType = "boolean",
                    handler = { _, _ ->
                        onPingB()
                        JsonPrimitive(true)
                    },
                )
            )
        }

    private fun hostScope() = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())

    private fun textNode(id: String) = buildJsonObject {
        put("id", id)
        put("component", "Text")
        put("text", "hi")
    }

    private fun gaugeNode(id: String, catalogId: String? = null) = buildJsonObject {
        put("id", id)
        put("component", "Gauge")
        put("value", 42)
        if (catalogId != null) put("catalogId", catalogId)
    }

    private fun modelNode(id: String, src: String) = buildJsonObject {
        put("id", id)
        put("component", "Model3D")
        put("src", src)
    }

    private fun buildHost(
        registrationBacked: Boolean,
        policy: ModelSourcePolicy? = null,
        transport: RecordingTransport = RecordingTransport(),
        onPingB: () -> Unit = {},
    ): SurfaceHost =
        if (registrationBacked) {
            SurfaceHost(
                registrations = listOf(regA),
                transport = transport,
                modelSourcePolicy = policy,
                functionRegistry = functionRegistry(onPingB),
                coroutineScope = hostScope(),
            )
        } else {
            val baseValidator: SduiValidator =
                if (policy == null) catalogA else ModelSourceGuard(catalogA, policy)
            SurfaceHost(
                transport = transport,
                validator = baseValidator,
                modelSourcePolicy = policy,
                functionRegistry = functionRegistry(onPingB),
                coroutineScope = hostScope(),
            )
        }

    private fun addB(host: SurfaceHost, registrationBacked: Boolean): A2uiError.Surface? =
        if (registrationBacked) host.addCatalog(regB) else host.addCatalog(catalogB)

    private fun addA(host: SurfaceHost, registrationBacked: Boolean): A2uiError.Surface? =
        if (registrationBacked) host.addCatalog(regA) else host.addCatalog(catalogA)

    @Test
    fun createSurfaceBeforeAndAfterAddWorksForBothPaths() {
        for (registrationBacked in listOf(false, true)) {
            val transport = RecordingTransport()
            val host = buildHost(registrationBacked, transport = transport)

            host.apply(CreateSurface("s_late", idB, components = listOf(gaugeNode("root"))))
            assertFalse("s_late" in host.surfaces)
            val err = assertIs<A2uiError.Surface>(host.emittedErrors.last())
            assertEquals(A2uiError.CATALOG_ERROR, err.code)

            assertNull(addB(host, registrationBacked))

            host.apply(CreateSurface("s_late", idB, components = listOf(gaugeNode("root"))))
            assertTrue("s_late" in host.surfaces)
            if (registrationBacked) {
                val renderer = assertNotNull(host.registeredRenderer)
                assertEquals(listOf(idA, idB), renderer.supportedCatalogIds)
                CatalogRegistration.checkPrecedence(renderer, host.validator)
            }
        }
    }

    @Test
    fun earlierSurfaceKeepsCreationSnapshotWhileLaterSurfaceAndRendererCallsUseAddedCatalog() {
        for (registrationBacked in listOf(false, true)) {
            val transport = RecordingTransport()
            var pingedB = 0
            val host = buildHost(registrationBacked, transport = transport, onPingB = { pingedB++ })

            host.apply(CreateSurface("s_early", idA, components = listOf(textNode("root"))))
            host.apply(
                CallRendererFunction(
                    "fc_before",
                    FunctionInvocation(
                        call = "pingB",
                        catalogId = idB,
                        args = JsonObject(emptyMap()),
                    ),
                )
            )
            val beforeResp = assertIs<RendererFunctionResponse>(transport.sent.last())
            val beforeFail = assertIs<FunctionResult.Failure>(beforeResp.result)
            assertEquals(A2uiError.INVALID_FUNCTION_CALL, beforeFail.code)
            assertEquals(0, pingedB)

            assertNull(addB(host, registrationBacked))

            val errorsBefore = host.emittedErrors.size
            host.apply(
                UpdateComponents(
                    "s_early",
                    listOf(textNode("root"), gaugeNode("g", catalogId = idB)),
                )
            )
            assertEquals(errorsBefore + 1, host.emittedErrors.size)
            val updateErr = assertIs<A2uiError.Validation>(host.emittedErrors.last())
            assertEquals(A2uiError.CATALOG_UNRESOLVED, updateErr.detailCode)
            assertFalse("g" in host.surfaces.getValue("s_early").components)

            val earlySurface = host.surfaces.getValue("s_early")
            assertNotNull(host.catalogFailure(earlySurface, idB))
            assertNull(host.catalogFailure(earlySurface, idA))

            host.apply(CreateSurface("s_late", idB, components = listOf(gaugeNode("root"))))
            val lateSurface = assertNotNull(host.surfaces["s_late"])
            assertNull(host.catalogFailure(lateSurface, idB))

            host.apply(
                CallRendererFunction(
                    "fc_after",
                    FunctionInvocation(
                        call = "pingB",
                        catalogId = idB,
                        args = JsonObject(emptyMap()),
                    ),
                )
            )
            val afterResp = assertIs<RendererFunctionResponse>(transport.sent.last())
            assertEquals(FunctionResult.Value(JsonPrimitive(true)), afterResp.result)
            assertEquals(1, pingedB)
        }
    }

    @Test
    fun addingAlreadyHeldCatalogIdReturnsCatalogErrorAndLeavesHostUnchanged() {
        for (registrationBacked in listOf(false, true)) {
            val transport = RecordingTransport()
            val host = buildHost(registrationBacked, transport = transport)

            val idsBefore = host.validator?.supportedCatalogIds
            val regsBefore = host.registrations
            val rendererIdsBefore = host.registeredRenderer?.supportedCatalogIds

            val dupA = assertNotNull(addA(host, registrationBacked))
            assertEquals(A2uiError.CATALOG_ERROR, dupA.code)
            assertTrue(idA in dupA.message)
            assertEquals(idsBefore, host.validator?.supportedCatalogIds)
            assertEquals(regsBefore, host.registrations)
            assertEquals(rendererIdsBefore, host.registeredRenderer?.supportedCatalogIds)
            assertTrue(host.emittedErrors.isEmpty())
            assertTrue(transport.sent.isEmpty())

            assertNull(addB(host, registrationBacked))
            val dupB = assertNotNull(addB(host, registrationBacked))
            assertEquals(A2uiError.CATALOG_ERROR, dupB.code)
            assertEquals(listOf(idA, idB), host.validator?.supportedCatalogIds)
            assertTrue(host.emittedErrors.isEmpty())
            assertTrue(transport.sent.isEmpty())
        }
    }

    @Test
    fun modelSourceGuardDecisionUpdatesAfterAddOnBothPathsAndDirectDelegate() {
        for (registrationBacked in listOf(false, true)) {
            val host = buildHost(registrationBacked, policy = allowedPolicy)
            val guard = assertIs<ModelSourceGuard>(host.validator)

            assertFalse(idB in guard.supportedCatalogIds)
            assertFalse(guard.canValidate(idB))
            assertFalse(
                guard
                    .validateTree(listOf(gaugeNode("root")), "s", ValidationMode.STRICT, idB)
                    .isValid
            )

            assertNull(addB(host, registrationBacked))

            assertEquals(listOf(idA, idB), guard.supportedCatalogIds)
            assertTrue(guard.canValidate(idB))
            assertTrue(
                guard
                    .validateTree(listOf(gaugeNode("root")), "s", ValidationMode.STRICT, idB)
                    .isValid
            )
            assertTrue(
                guard
                    .validateTree(
                        listOf(modelNode("root", "https://models.example.com/chair.glb")),
                        "s",
                        ValidationMode.STRICT,
                        idB,
                    )
                    .isValid
            )
            val rejected =
                guard.validateTree(
                    listOf(modelNode("root", "https://evil.example.org/chair.glb")),
                    "s",
                    ValidationMode.STRICT,
                    idB,
                )
            assertFalse(rejected.isValid)
            assertEquals("/components/0/src", rejected.errors.single().path)
        }

        // Direct ModelSourceGuard over a mutable SduiValidator delegate reflects added catalogs.
        var currentDelegate: SduiValidator = catalogA
        val dynamicDelegate =
            object : SduiValidator by currentDelegate {
                override val supportedCatalogIds: List<String>
                    get() = currentDelegate.supportedCatalogIds
            }
        val standalone = ModelSourceGuard(dynamicDelegate, allowedPolicy)
        assertEquals(listOf(idA), standalone.supportedCatalogIds)
        currentDelegate = catalogB
        assertEquals(listOf(idB), standalone.supportedCatalogIds)
    }

    @Test
    fun refusalGuardsAndNullInitialValidatorSnapshotWorkAsSpecified() {
        val regHost = buildHost(registrationBacked = true)
        assertFailsWith<IllegalStateException> { regHost.addCatalog(catalogB) }
        assertEquals(listOf(idA), regHost.validator?.supportedCatalogIds)

        val valHost = buildHost(registrationBacked = false)
        assertFailsWith<IllegalStateException> { valHost.addCatalog(regB) }
        assertEquals(listOf(idA), valHost.validator?.supportedCatalogIds)

        val blankCatalog = CatalogValidator("   ", emptyMap())
        assertFailsWith<IllegalArgumentException> { valHost.addCatalog(blankCatalog) }
        assertEquals(listOf(idA), valHost.validator?.supportedCatalogIds)

        // Surface created when validator is null keeps an unvalidated snapshot across later
        // addCatalog.
        val openHost = SurfaceHost(validator = null, coroutineScope = hostScope())
        assertFailsWith<IllegalArgumentException> { openHost.addCatalog(blankCatalog) }
        assertNull(openHost.validator)
        val customNode = buildJsonObject {
            put("id", "root")
            put("component", "CustomThing")
        }
        openHost.apply(CreateSurface("s_before", "custom", components = listOf(customNode)))
        assertTrue("s_before" in openHost.surfaces)

        assertNull(openHost.addCatalog(catalogA))

        openHost.apply(UpdateComponents("s_before", listOf(customNode)))
        assertTrue(openHost.emittedErrors.isEmpty())

        openHost.apply(CreateSurface("s_after", idA, components = listOf(customNode)))
        assertFalse("s_after" in openHost.surfaces)
        assertFalse(openHost.emittedErrors.isEmpty())
    }

    @Test
    fun observedPairStaysConsistentAcrossOlderComposeSnapshotsAndGlobalPublication() {
        val host = SurfaceHost(registrations = listOf(regA), coroutineScope = hostScope())
        val older = Snapshot.takeSnapshot()
        try {
            assertNull(host.addCatalog(regB))
            older.enter {
                val (renderer, snapshotValidator) = assertNotNull(host.catalogs.observedPair())
                CatalogRegistration.checkPrecedence(renderer, snapshotValidator)
                assertEquals(listOf(idA), renderer.supportedCatalogIds)
                assertEquals(listOf(idA), snapshotValidator?.supportedCatalogIds)
            }
        } finally {
            older.dispose()
        }

        val (liveRenderer, liveSnapValidator) = assertNotNull(host.catalogs.observedPair())
        CatalogRegistration.checkPrecedence(liveRenderer, liveSnapValidator)
        assertEquals(listOf(idA, idB), liveRenderer.supportedCatalogIds)

        val hostInMutableSnapshot =
            SurfaceHost(registrations = listOf(regA), coroutineScope = hostScope())
        val discarded = Snapshot.takeMutableSnapshot()
        try {
            discarded.enter { assertNull(hostInMutableSnapshot.addCatalog(regB)) }
        } finally {
            discarded.dispose()
        }
        assertEquals(
            listOf(idA, idB),
            hostInMutableSnapshot.registeredRenderer?.supportedCatalogIds,
        )
        assertEquals(listOf(idA, idB), hostInMutableSnapshot.validator?.supportedCatalogIds)
    }

    @Test
    fun deleteSurfaceClearsSnapshotAndUnsupportedCustomValidatorThrows() {
        for (registrationBacked in listOf(false, true)) {
            val host = buildHost(registrationBacked)
            host.apply(CreateSurface("s_reuse", idA, components = listOf(textNode("root"))))
            assertTrue("s_reuse" in host.surfaces)
            assertNull(addB(host, registrationBacked))

            host.apply(UpdateComponents("s_reuse", listOf(textNode("root"), gaugeNode("g1"))))
            assertFalse(host.emittedErrors.isEmpty())

            host.apply(DeleteSurface("s_reuse"))
            assertFalse("s_reuse" in host.surfaces)

            val errorsBefore = host.emittedErrors.size
            host.apply(
                CreateSurface(
                    "s_reuse",
                    idB,
                    components = listOf(gaugeNode("root")),
                )
            )
            assertTrue("s_reuse" in host.surfaces)
            assertEquals(errorsBefore, host.emittedErrors.size)
        }

        val customHost =
            SurfaceHost(
                validator = object : SduiValidator by catalogA {},
                coroutineScope = hostScope(),
            )
        assertFailsWith<IllegalStateException> { customHost.addCatalog(catalogB) }
    }
}
