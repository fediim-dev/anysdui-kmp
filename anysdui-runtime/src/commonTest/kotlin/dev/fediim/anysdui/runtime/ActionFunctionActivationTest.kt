package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.CallRendererFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.FunctionInvocation
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.protocol.RendererFunctionResponse
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.RegisteredFunction
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #520: a user-activated action runs a local function such as `openUrl`; nothing else does.
 * `openUrl` shows the destination host and hands the URL off only when the user confirms.
 */
class ActionFunctionActivationTest {

    private class RecordingTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()
        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) {
            sent.add(message)
        }
    }

    private val catalogId = "urn:test:activation:1.0.0"

    private fun declared(name: String, extra: String = "") =
        """"$name": { "returnType": "void"$extra, "properties": { "@call": { "const": "$name" }, "args": { "type": "object" } } }"""

    private val catalog =
        CatalogValidator.fromJsonString(
            """{ "catalogId": "$catalogId", "components": { "Label": { "type": "object", "properties": {}, "required": [] } }, "functions": { ${
            listOf(
                declared("openUrl", """, "requiresUserActivation": true"""),
                declared("track", """, "requiresUserActivation": true"""),
                declared("quoted", """, "requiresUserActivation": "true""""),
                declared("ping"),
                declared("gated", """, "allowedCallers": "rendererOrAgent", "requiresUserActivation": true"""),
                declared("secret", """, "allowedCallers": "agentOnly""""),
                declared("hidden", """, "allowedCallers": "agentOnly""""),
            ).joinToString(", ")
        } } }"""
        )

    private val renderer =
        object : CatalogRenderer {
            override val catalogId: String = this@ActionFunctionActivationTest.catalogId
            override val supportedComponentNames: Set<String> = setOf("Label")

            override fun canRender(componentName: String): Boolean = true

            @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
        }

    private val coroutineScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val transport = RecordingTransport()
    private val opened = mutableListOf<String>()
    private val pinged = mutableListOf<JsonObject>()
    private val diagnostics = mutableListOf<String>()
    private val originalHandler = SduiDiagnostics.handler

    private fun registry(urlOpener: ((String) -> Unit)? = { opened += it }) =
        FunctionRegistry.default<SurfaceHost>(urlOpener).apply {
            register(
                RegisteredFunction(
                    "ping",
                    handler = { args, _ ->
                        pinged += args
                        JsonPrimitive(true)
                    },
                )
            )
            register(RegisteredFunction("gated", handler = { _, _ -> JsonPrimitive(true) }))
            // Registered for the renderer and the agent; the held catalog narrows it to the agent.
            register(
                RegisteredFunction(
                    "hidden",
                    handler = { args, _ ->
                        pinged += args
                        JsonPrimitive(true)
                    },
                )
            )
            register(
                RegisteredFunction(
                    "needsGesture",
                    requiresUserActivation = true,
                    handler = { _, _ -> JsonPrimitive(true) },
                )
            )
            register(
                RegisteredFunction(
                    "leaky",
                    handler = { _, _ ->
                        throw RuntimeException("token=abc123 /Users/x " + "y".repeat(100))
                    },
                )
            )
            register(
                RegisteredFunction(
                    "loud",
                    handler = { _, _ ->
                        throw IllegalStateException("line one\nline two " + "x".repeat(200))
                    },
                )
            )
        }

    /** A host with function metadata, like the A2A sample's. */
    private val withCatalog =
        SurfaceHost(
            transport = transport,
            validator = catalog,
            functionRegistry = registry(),
            coroutineScope = coroutineScope,
        )

    /**
     * A host with no function metadata: the shipped app's shape (a null-delegate
     * [ModelSourceGuard]).
     */
    private val withoutMetadata =
        SurfaceHost(
            transport = transport,
            validator =
                ModelSourceGuard(
                    delegate = null,
                    policy = ModelSourcePolicy(),
                    declaredCatalogIds = listOf(catalogId),
                ),
            functionRegistry = registry(),
            coroutineScope = coroutineScope,
        )

    init {
        SduiDiagnostics.handler = { diagnostics.add(it) }
    }

    @AfterTest
    fun tearDown() {
        SduiDiagnostics.handler = originalHandler
        coroutineScope.cancel()
    }

    private fun scope(host: SurfaceHost): RenderScope {
        host.apply(CreateSurface("main", catalogId))
        host.apply(UpdateDataModel("main", "/link", JsonPrimitive("https://example.com/x")))
        return RenderScope(
            assertNotNull(host.surfaces["main"], "the surface should exist: ${host.emittedErrors}"),
            renderer,
        )
    }

    private fun call(
        name: String,
        vararg args: Pair<String, JsonElement>,
        catalogId: String? = null,
    ) = buildJsonObject {
        put("@call", name)
        put("args", JsonObject(args.toMap()))
        if (catalogId != null) put("catalogId", catalogId)
    }

    private fun button(call: JsonObject) =
        ComponentNode(
            "b",
            "Label",
            JsonObject(mapOf("onClick" to buildJsonObject { put("functionCall", call) })),
        )

    private fun openUrl(url: JsonElement) = button(call("openUrl", "url" to url))

    private fun RenderScope.click(node: ComponentNode) =
        action(node, "onClick", userActivated = true).invoke()

    private fun calls() = transport.sent.filterIsInstance<CallAgentFunction>()

    @Test
    fun aClickOnAnOpenUrlActionShowsTheHostAndOpensOnceOnConfirmation() {
        for (host in listOf(withCatalog, withoutMetadata)) {
            opened.clear()
            val scope = scope(host)

            scope.click(openUrl(JsonPrimitive("https://example.com/x")))

            assertTrue(opened.isEmpty(), "the click alone opens nothing")
            val offer = assertNotNull(scope.state.pendingUrlHandOff, "got $diagnostics")
            assertEquals("example.com", offer.host)
            assertTrue(offer.message.isNotBlank() && "example.com" in offer.message)

            scope.state.settleUrlHandOff(offer, confirmed = true)
            assertEquals(listOf("https://example.com/x"), opened)
            assertNull(scope.state.pendingUrlHandOff)

            scope.state.settleUrlHandOff(offer, confirmed = true)
            assertEquals(1, opened.size, "a settled offer opens nothing more")
        }
        assertTrue(diagnostics.isEmpty(), "got $diagnostics")
    }

    @Test
    fun aBoundUrlResolvesAndCancelOpensNothing() {
        val scope = scope(withCatalog)

        scope.click(openUrl(buildJsonObject { put("@path", "/link") }))
        val first = assertNotNull(scope.state.pendingUrlHandOff)
        scope.state.settleUrlHandOff(first, confirmed = false)
        assertTrue(opened.isEmpty())
        assertNull(scope.state.pendingUrlHandOff)

        scope.click(openUrl(buildJsonObject { put("@path", "/link") }))
        scope.state.settleUrlHandOff(assertNotNull(scope.state.pendingUrlHandOff), confirmed = true)
        assertEquals(listOf("https://example.com/x"), opened)
    }

    @Test
    fun anActionThatIsNotAUserActivationOpensNothingAndResolvesNothing() {
        for (host in listOf(withCatalog, withoutMetadata)) {
            diagnostics.clear()
            val scope = scope(host)
            // Routable on the host with metadata: resolving it would send a `callAgentFunction`.
            val nested = "q" to call("quoted")

            scope
                .action(
                    ComponentNode(
                        "m",
                        "Label",
                        JsonObject(
                            mapOf(
                                "onLoadError" to
                                    buildJsonObject {
                                        put(
                                            "functionCall",
                                            call(
                                                "openUrl",
                                                "url" to JsonPrimitive("https://example.com/x"),
                                                nested,
                                            ),
                                        )
                                    }
                            )
                        ),
                    ),
                    "onLoadError",
                )
                .invoke()

            assertNull(scope.state.pendingUrlHandOff)
            assertTrue(opened.isEmpty())
            assertEquals(1, diagnostics.size, "got $diagnostics")
            assertTrue("user activation" in diagnostics.single(), "got $diagnostics")
            assertTrue(calls().isEmpty() && pinged.isEmpty(), "no argument is resolved")
        }
    }

    @Test
    fun urlsThatAreNotPlainHttpOpenNothing() {
        val scope = scope(withCatalog)
        val bad: List<JsonElement> =
            listOf(
                    "javascript:alert(1)",
                    "file:///etc/passwd",
                    "data:text/html,x",
                    "mailto:a@example.com",
                    "tel:+123",
                    "/relative",
                    "example.com",
                    "//example.com",
                    "https://good.example@evil.example/",
                )
                .map { JsonPrimitive(it) } + JsonPrimitive(42)

        for (url in bad) {
            diagnostics.clear()
            scope.click(openUrl(url))
            assertNull(scope.state.pendingUrlHandOff, "$url")
            assertEquals(1, diagnostics.size, "$url: $diagnostics")
            for (part in
                listOf(
                    "alert",
                    "passwd",
                    "text/html",
                    "a@example",
                    "+123",
                    "relative",
                    "example.com",
                    "evil",
                    "42",
                )) {
                assertFalse(
                    part in diagnostics.single(),
                    "the diagnostic echoes the URL: ${diagnostics.single()}",
                )
            }
        }
        diagnostics.clear()
        scope.click(button(call("openUrl")))
        assertEquals(1, diagnostics.size, "a missing url: $diagnostics")
        assertNull(scope.state.pendingUrlHandOff)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun withoutAUrlOpenerNothingIsShownOrOpened() {
        val host =
            SurfaceHost(
                transport = transport,
                validator = catalog,
                functionRegistry = registry(urlOpener = null),
                coroutineScope = coroutineScope,
            )
        val scope = scope(host)

        scope.click(openUrl(JsonPrimitive("https://example.com/x")))

        assertNull(scope.state.pendingUrlHandOff)
        assertEquals(1, diagnostics.size, "got $diagnostics")
        assertTrue("urlOpener" in diagnostics.single(), "got $diagnostics")
    }

    @Test
    fun aPendingHandOffIsNotReplacedAndDoesNotOutliveItsSurface() {
        val scope = scope(withCatalog)
        scope.click(openUrl(JsonPrimitive("https://first.example/")))
        val first = assertNotNull(scope.state.pendingUrlHandOff)

        scope.click(openUrl(JsonPrimitive("https://second.example/")))
        assertEquals("first.example", scope.state.pendingUrlHandOff?.host)
        assertEquals(1, diagnostics.size, "the second is refused once: $diagnostics")

        // A host refuses a second createSurface for a live id; a state driven directly is reset by
        // one.
        scope.state.apply(CreateSurface("main", catalogId))
        assertNull(scope.state.pendingUrlHandOff, "createSurface clears it")
        scope.state.settleUrlHandOff(first, confirmed = true)
        assertTrue(opened.isEmpty(), "a stale offer opens nothing")

        scope.click(openUrl(JsonPrimitive("https://third.example/")))
        val third = assertNotNull(scope.state.pendingUrlHandOff)
        val state = scope.state
        withCatalog.apply(DeleteSurface("main"))
        assertNull(state.pendingUrlHandOff, "deleteSurface clears it")
        state.settleUrlHandOff(third, confirmed = true)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun theOpenUrlHandlerCalledWithoutAnActivationThrowsAndOpensNothing() {
        val handler = assertNotNull(withCatalog.functionRegistry.get("openUrl")).handler
        var result: Result<JsonElement>? = null
        coroutineScope.launch {
            result = runCatching {
                handler.invoke(buildJsonObject { put("url", "https://example.com") }, withCatalog)
            }
        }

        assertIs<IllegalStateException>(
            assertNotNull(result, "the handler does not suspend").exceptionOrNull()
        )
        assertTrue(opened.isEmpty())
    }

    /**
     * #961: the handler asks its host for the activation last, so a bad argument or a missing
     * opener is reported first.
     */
    @Test
    fun theOpenUrlHandlerCalledWithoutAnActivationReportsABadArgumentOrAMissingOpenerFirst() {
        fun failure(host: SurfaceHost, url: JsonElement): Throwable? {
            val handler = assertNotNull(host.functionRegistry.get("openUrl")).handler
            var result: Result<JsonElement>? = null
            coroutineScope.launch {
                result = runCatching { handler.invoke(buildJsonObject { put("url", url) }, host) }
            }
            return assertNotNull(result, "the handler does not suspend").exceptionOrNull()
        }

        assertEquals(
            "openUrl needs a string 'url'",
            assertIs<IllegalArgumentException>(failure(withCatalog, JsonPrimitive(7))).message,
        )

        val noOpener =
            SurfaceHost(
                transport = transport,
                validator = catalog,
                functionRegistry = registry(urlOpener = null),
                coroutineScope = coroutineScope,
            )
        assertEquals(
            "the host has no urlOpener",
            assertIs<IllegalStateException>(failure(noOpener, JsonPrimitive("https://example.com")))
                .message,
        )

        assertEquals(
            "openUrl runs only from a user-activated action",
            assertIs<IllegalStateException>(
                    failure(withCatalog, JsonPrimitive("https://example.com"))
                )
                .message,
        )
        assertTrue(opened.isEmpty())
    }

    @Test
    fun aLocalFunctionRunsOnlyFromAUserActivatedAction() {
        val scope = scope(withCatalog)
        val ping = button(call("ping", "to" to buildJsonObject { put("@path", "/link") }))

        scope.action(ping, "onClick").invoke()
        assertTrue(pinged.isEmpty(), "not a user activation")
        assertEquals(1, diagnostics.size, "got $diagnostics")

        scope.click(ping)
        assertEquals(listOf(buildJsonObject { put("to", "https://example.com/x") }), pinged)
        assertEquals(1, diagnostics.size, "got $diagnostics")
    }

    @Test
    fun anAgentOnlyOrUndeclaredFunctionNeverRunsFromAClick() {
        val scope = scope(withCatalog)

        scope.click(button(call("setThemeMode", "mode" to JsonPrimitive("dark"))))
        assertNull(scope.state.modeOverride)
        scope.click(button(call("secret")))
        // Registered, but the held catalog does not declare it.
        scope.click(button(call("loud")))
        assertEquals(3, diagnostics.size, "got $diagnostics")
        assertTrue(diagnostics.none { "line one" in it }, "loud did not run: $diagnostics")
        assertTrue(calls().isEmpty())

        // Registered for the renderer, declared `agentOnly` by the held catalog: the catalog
        // narrows the registry.
        scope.click(button(call("hidden")))
        assertEquals(4, diagnostics.size, "got $diagnostics")

        // The catalog an action names cannot switch the check off: an id the host does not hold
        // runs nothing,
        // whether the held catalog declares the function (ping), narrows it (hidden) or omits it
        // (loud).
        val bound = "v" to call("quoted")
        for (name in listOf("ping", "hidden", "loud")) scope.click(
            button(call(name, bound, catalogId = "urn:not:held"))
        )
        assertEquals(7, diagnostics.size, "got $diagnostics")
        assertTrue(diagnostics.none { "line one" in it }, "loud did not run: $diagnostics")
        assertTrue(pinged.isEmpty(), "got $pinged")
        assertTrue(calls().isEmpty(), "no argument is resolved")
        scope.click(
            button(
                call(
                    "openUrl",
                    "url" to JsonPrimitive("https://example.com/x"),
                    catalogId = "urn:not:held",
                )
            )
        )
        assertNull(scope.state.pendingUrlHandOff)
        assertEquals(8, diagnostics.size, "got $diagnostics")

        // Without function metadata the registry alone decides.
        val bare = scope(withoutMetadata)
        bare.click(button(call("setThemeMode", "mode" to JsonPrimitive("dark"))))
        assertNull(bare.state.modeOverride)
        assertEquals(9, diagnostics.size, "got $diagnostics")
    }

    @Test
    fun aThrowingHandlerReportsOneBoundedSingleLineDiagnostic() {
        val scope = scope(withoutMetadata)

        scope.click(button(call("loud")))

        val message = diagnostics.single()
        assertTrue("loud" in message && "line one" in message, message)
        assertFalse('\n' in message, message)
        assertTrue(message.length < 160, "bounded: ${message.length}")
    }

    @Test
    fun aRoutedFunctionThatRequiresActivationIsSentOnlyFromAUserActivatedAction() {
        val scope = scope(withCatalog)
        val bound =
            ComponentNode(
                "t",
                "Label",
                JsonObject(mapOf("text" to call("track", "q" to JsonPrimitive("a")))),
            )

        assertNull(scope.string(bound, "text"))
        assertTrue(calls().isEmpty(), "a property is never a user activation")
        assertTrue(
            diagnostics.any { "requires user activation; it was not sent" in it },
            "the property reports its refusal: $diagnostics",
        )
        diagnostics.clear()

        scope.action(button(call("track", "q" to JsonPrimitive("a"))), "onClick").invoke()
        assertTrue(calls().isEmpty())
        assertEquals(1, diagnostics.count { "user activation" in it }, "got $diagnostics")

        scope.click(button(call("track", "q" to JsonPrimitive("a"))))
        assertEquals(
            FunctionInvocation("track", catalogId, buildJsonObject { put("q", "a") }),
            calls().single().callFunction,
        )

        // Only a JSON `true` declares the requirement.
        scope.action(button(call("quoted")), "onClick").invoke()
        assertEquals(2, calls().size)
    }

    @Test
    fun theAgentCannotCallAFunctionThatRequiresAUserActivation() {
        scope(withCatalog)
        scope(withoutMetadata)
        // By its held declaration alone, and by its registry entry alone.
        for ((host, name) in listOf(withCatalog to "gated", withoutMetadata to "needsGesture")) {
            transport.sent.clear()
            host.apply(
                CallRendererFunction(
                    "f1",
                    FunctionInvocation(name, catalogId, JsonObject(emptyMap())),
                )
            )

            val failure =
                assertIs<FunctionResult.Failure>(
                    transport.sent.filterIsInstance<RendererFunctionResponse>().single().result,
                    name,
                )
            assertEquals(A2uiError.INVALID_FUNCTION_CALL, failure.code)
            assertEquals(
                "Function '$name' requires user activation context to execute.",
                failure.message,
                name,
            )
        }
    }

    // #1580: a local handler that throws in an action sends the agent one EXECUTION_ERROR.

    private fun surfaceErrors() = transport.sent.filterIsInstance<A2uiError.Surface>()

    @Test
    fun aThrowingHandlerSendsOneBoundedExecutionError() {
        val scope = scope(withoutMetadata)

        scope.click(button(call("loud")))

        val error = surfaceErrors().single()
        assertEquals(A2uiError.EXECUTION_ERROR, error.code)
        assertEquals("main", error.surfaceId)
        assertTrue("loud" in error.message, error.message)
        assertFalse('\n' in error.message, error.message)
        assertTrue(error.message.length < 160, "bounded: ${error.message.length}")
    }

    @Test
    fun anOpenUrlRefusalAfterItRanSendsAnExecutionErrorWithNoPartOfTheUrl() {
        val scope = scope(withoutMetadata)

        scope.click(openUrl(JsonPrimitive("javascript:alert(1)")))

        val error = surfaceErrors().single()
        assertEquals(A2uiError.EXECUTION_ERROR, error.code)
        assertEquals("main", error.surfaceId)
        assertFalse("javascript" in error.message || "alert" in error.message, error.message)
        assertTrue(error.message.length < 160, "bounded: ${error.message.length}")
        assertTrue(opened.isEmpty())
        assertNull(scope.state.pendingUrlHandOff)
    }

    @Test
    fun theAgentGetsOnlyAFixedTextForAThrowingHandlerAndTheDiagnosticKeepsTheHandlersText() {
        val scope = scope(withoutMetadata)

        scope.click(button(call("leaky")))

        val error = surfaceErrors().single()
        assertEquals(A2uiError.EXECUTION_ERROR, error.code)
        assertEquals("Action function 'leaky' failed.", error.message)
        assertFalse("abc123" in error.message || "/Users" in error.message, error.message)
        val line = diagnostics.single()
        assertTrue("abc123" in line && "leaky" in line, line)
        assertFalse('\n' in line, line)
        assertFalse("y".repeat(65) in line, "cut to 64 characters: $line")
    }
}
