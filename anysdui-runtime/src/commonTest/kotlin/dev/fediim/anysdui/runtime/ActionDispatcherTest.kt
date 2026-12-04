package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.*
import dev.fediim.anysdui.validation.CallableFrom
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.Model3dCameraController
import dev.fediim.anysdui.validation.RegisteredFunction
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.*
import kotlinx.serialization.json.*

class ActionDispatcherTest {

    class FakeTransport : SduiTransport {
        val sentMessages = mutableListOf<A2uiMessage>()

        override fun send(message: A2uiMessage) {
            sentMessages.add(message)
        }

        override val incoming = kotlinx.coroutines.flow.emptyFlow<A2uiMessage>()
    }

    @Test
    fun testActionDispatchingWithContext() {
        val transport = FakeTransport()
        val host = SurfaceHost(transport = transport)
        val state =
            SurfaceState(
                surfaceId = "surf_test",
                catalogId = "urn:catalog:test",
                transport = transport,
                host = host,
            )

        // Setup some mock variables in the data model
        val data = buildJsonObject {
            put("user_name", "Ada")
            put("age", 25)
        }
        state.apply(CreateSurface("surf_test", "urn:catalog:test", dataModel = data))

        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:test"
                override val supportedComponentNames: Set<String> = emptySet()

                @androidx.compose.runtime.Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        val scope = RenderScope(state, renderer)

        // Setup action configuration object with explicit context tracking
        val actionJson = buildJsonObject {
            putJsonObject("event") {
                put("name", "submit")
                put(
                    "context",
                    buildJsonArray {
                        add(JsonPrimitive("/user_name"))
                        add(JsonPrimitive("/age"))
                    },
                )
            }
        }
        val componentJson = buildJsonObject {
            put("id", "btn_submit")
            put("component", "DsButton")
            put("onClick", actionJson)
        }
        val node = ComponentNode("btn_submit", "DsButton", componentJson)

        val triggerAction = scope.action(node, "onClick")

        assertTrue(transport.sentMessages.isEmpty())
        triggerAction()

        assertEquals(1, transport.sentMessages.size)
        val sentAction = transport.sentMessages.first() as Action
        assertEquals("submit", sentAction.name)
        assertEquals("surf_test", sentAction.surfaceId)
        assertEquals("btn_submit", sentAction.sourceComponentId)
        assertNull(sentAction.userMessage)
        val encoded = A2uiJson.encodeToJsonElement(A2uiMessageSerializer, sentAction).jsonObject
        assertNull(
            encoded["action"]?.jsonObject?.get("actionId"),
            "v1.0 actions are fire-and-forget and carry no actionId",
        )

        // Verify context elements are gathered correctly
        val contextObj = sentAction.context
        assertEquals(JsonPrimitive("Ada"), contextObj["/user_name"])
        assertEquals(JsonPrimitive(25), contextObj["/age"])
    }

    @Test
    fun testSecretLeakIsolation() {
        val transport = FakeTransport()
        val state =
            SurfaceState(
                surfaceId = "surf_secret",
                catalogId = "urn:catalog:test",
                transport = transport,
            )

        val data = buildJsonObject {
            putJsonObject("user") {
                put("sessionToken", "secret_token_xyz_987")
            }
            putJsonObject("form") {
                put("email", "ada@example.com")
            }
        }
        state.apply(CreateSurface("surf_secret", "urn:catalog:test", dataModel = data))

        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:test"
                override val supportedComponentNames: Set<String> = emptySet()

                @androidx.compose.runtime.Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        val scope = RenderScope(state, renderer)

        val actionJson = buildJsonObject {
            putJsonObject("event") {
                put("name", "submitEmail")
                put(
                    "context",
                    buildJsonArray {
                        add(JsonPrimitive("/form/email"))
                    },
                )
            }
        }
        val componentJson = buildJsonObject {
            put("id", "btn_submit_email")
            put("component", "DsButton")
            put("onClick", actionJson)
        }
        val node = ComponentNode("btn_submit_email", "DsButton", componentJson)

        val triggerAction = scope.action(node, "onClick")
        triggerAction()

        assertEquals(1, transport.sentMessages.size)
        val sentAction = transport.sentMessages.first() as Action
        assertEquals(setOf("/form/email"), sentAction.context.keys)
        assertEquals(JsonPrimitive("ada@example.com"), sentAction.context["/form/email"])
        assertFalse(sentAction.context.containsKey("/user/sessionToken"))
        assertFalse(sentAction.context.containsKey("/user"))
    }

    @Test
    fun testActionWithNoDeclaredContextEmitsEmptyContext() {
        val transport = FakeTransport()
        val state =
            SurfaceState(
                surfaceId = "surf_no_ctx",
                catalogId = "urn:catalog:test",
                transport = transport,
            )

        val data = buildJsonObject {
            put("someKey", "someValue")
        }
        state.apply(CreateSurface("surf_no_ctx", "urn:catalog:test", dataModel = data))

        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:test"
                override val supportedComponentNames: Set<String> = emptySet()

                @androidx.compose.runtime.Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        val scope = RenderScope(state, renderer)

        val actionJson = buildJsonObject {
            putJsonObject("event") {
                put("name", "simpleClick")
            }
        }
        val componentJson = buildJsonObject {
            put("id", "btn_simple")
            put("component", "DsButton")
            put("onClick", actionJson)
        }
        val node = ComponentNode("btn_simple", "DsButton", componentJson)

        scope.action(node, "onClick").invoke()

        assertEquals(1, transport.sentMessages.size)
        val sentAction = transport.sentMessages.first() as Action
        assertTrue(sentAction.context.isEmpty(), "Context must be empty {} when undeclared")
    }

    @Test
    fun testDeclaredContextInsideScopedListTemplate() {
        val transport = FakeTransport()
        val state =
            SurfaceState(
                surfaceId = "surf_scoped",
                catalogId = "urn:catalog:test",
                transport = transport,
            )

        state.dataModel["/items/0/title"] = JsonPrimitive("Item 0")
        state.dataModel["/items/1/title"] = JsonPrimitive("Item 1")

        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:test"
                override val supportedComponentNames: Set<String> = emptySet()

                @androidx.compose.runtime.Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        val rootScope = RenderScope(state, renderer)
        val itemScope = rootScope.withPrefix("/items/1")

        val actionJson = buildJsonObject {
            putJsonObject("event") {
                put("name", "selectItem")
                put(
                    "context",
                    buildJsonArray {
                        add(JsonPrimitive("title"))
                    },
                )
            }
        }
        val componentJson = buildJsonObject {
            put("id", "btn_item_1")
            put("component", "DsButton")
            put("onClick", actionJson)
        }
        val node = ComponentNode("btn_item_1", "DsButton", componentJson)

        itemScope.action(node, "onClick").invoke()

        assertEquals(1, transport.sentMessages.size)
        val sentAction = transport.sentMessages.first() as Action
        assertEquals(setOf("/items/1/title"), sentAction.context.keys)
        assertEquals(JsonPrimitive("Item 1"), sentAction.context["/items/1/title"])
    }

    @Test
    fun testContextPathsInARowReadRootWhenAbsoluteAndItemWhenRelative() {
        val transport = FakeTransport()
        val state =
            SurfaceState(
                surfaceId = "surf_row_ctx",
                catalogId = "urn:catalog:test",
                transport = transport,
            )
        state.dataModel["/x"] = JsonPrimitive("root-x")
        state.dataModel["/items/1/x"] = JsonPrimitive("item-x")
        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:test"
                override val supportedComponentNames: Set<String> = emptySet()

                @androidx.compose.runtime.Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        val itemScope = RenderScope(state, renderer).withPrefix("/items/1")
        val actionJson = buildJsonObject {
            putJsonObject("event") {
                put("name", "pick")
                putJsonObject("context") {
                    putJsonObject("absolute") { put("@path", "/x") }
                    putJsonObject("relative") { put("@path", "x") }
                }
            }
        }
        val node =
            ComponentNode(
                "btn",
                "DsButton",
                buildJsonObject {
                    put("id", "btn")
                    put("component", "DsButton")
                    put("onClick", actionJson)
                },
            )

        itemScope.action(node, "onClick").invoke()

        val sent = transport.sentMessages.single() as Action
        assertEquals(JsonPrimitive("root-x"), sent.context["absolute"])
        assertEquals(JsonPrimitive("item-x"), sent.context["relative"])
    }

    @Test
    fun testDynamicJsonObjectContextResolution() {
        val transport = FakeTransport()
        val state =
            SurfaceState(
                surfaceId = "surf_obj_ctx",
                catalogId = "urn:catalog:test",
                transport = transport,
            )

        state.dataModel["/user/firstName"] = JsonPrimitive("Grace")
        state.dataModel["/user/lastName"] = JsonPrimitive("Hopper")
        state.dataModel["/user/email"] = JsonPrimitive("grace@navy.mil")

        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:test"
                override val supportedComponentNames: Set<String> = emptySet()

                @androidx.compose.runtime.Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        val scope = RenderScope(state, renderer)

        val actionJson = buildJsonObject {
            putJsonObject("event") {
                put("name", "register")
                putJsonObject("context") {
                    putJsonObject("userEmail") {
                        put("@path", "/user/email")
                    }
                    put("role", "admin")
                    putJsonObject("displayName") {
                        put("@call", "formatString")
                        putJsonObject("args") {
                            put("value", "\${/user/firstName} \${/user/lastName}")
                        }
                    }
                }
            }
        }
        val componentJson = buildJsonObject {
            put("id", "btn_register")
            put("component", "DsButton")
            put("onClick", actionJson)
        }
        val node = ComponentNode("btn_register", "DsButton", componentJson)

        scope.action(node, "onClick").invoke()

        assertEquals(1, transport.sentMessages.size)
        val sentAction = transport.sentMessages.first() as Action
        assertEquals(JsonPrimitive("grace@navy.mil"), sentAction.context["userEmail"])
        assertEquals(JsonPrimitive("admin"), sentAction.context["role"])
        assertEquals(JsonPrimitive("Grace Hopper"), sentAction.context["displayName"])
    }

    private fun eventScope(
        transport: FakeTransport,
        actionInterceptors: List<ActionInterceptor> = emptyList(),
    ): RenderScope {
        val host = SurfaceHost(transport = transport, actionInterceptors = actionInterceptors)
        val state = SurfaceState("surf_msg", "urn:catalog:test", transport = transport, host = host)
        state.dataModel["/user/name"] = JsonPrimitive("Ada")
        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:test"
                override val supportedComponentNames: Set<String> = emptySet()

                @androidx.compose.runtime.Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {}
            }
        return RenderScope(state, renderer)
    }

    private fun eventButton(event: JsonObject) =
        ComponentNode(
            "btn_msg",
            "DsButton",
            buildJsonObject {
                put("id", "btn_msg")
                put("component", "DsButton")
                put("onClick", buildJsonObject { put("event", event) })
            },
        )

    /**
     * An event's `userMessage` is a DynamicString, resolved into the outbound `action`.
     *
     * - A2UI v1.0 `a2ui_protocol.md` §Component model › Defining actions › Agent actions (ba4c47ba)
     * - A2UI v1.0 `a2ui_protocol.md` §Renderer-to-agent event messages › `action` (ba4c47ba)
     */
    @Test
    fun testEventUserMessageIsResolvedIntoAction() {
        val transport = FakeTransport()
        val scope = eventScope(transport)
        val node =
            eventButton(
                buildJsonObject {
                    put("name", "greet")
                    put("userMessage", buildJsonObject { put("@path", "/user/name") })
                }
            )

        scope.action(node, "onClick").invoke()

        val sentAction = transport.sentMessages.single() as Action
        assertEquals("Ada", sentAction.userMessage)
    }

    /**
     * An interceptor may add `metadata.extensions` to the action; they are sent verbatim and the
     * resolved `userMessage` stays.
     *
     * - A2UI v1.0 `a2ui_protocol.md` §Component model › Defining actions › Agent actions (ba4c47ba)
     * - A2UI v1.0 `a2ui_protocol.md` §Renderer-to-agent event messages › `action` (ba4c47ba)
     * - A2UI v1.0 `a2ui_protocol.md` §Capabilities and metadata › Extensions › Wire Containers
     *   (ba4c47ba)
     */
    @Test
    fun testInterceptorAddedMetadataExtensionsAreSentVerbatim() {
        val transport = FakeTransport()
        val extensions = buildJsonObject { put("com_example_attest", "x") }
        val scope =
            eventScope(
                transport,
                listOf(ActionInterceptor { it.copy(metadata = A2uiMetadata(extensions)) }),
            )
        val node =
            eventButton(
                buildJsonObject {
                    put("name", "greet")
                    put("userMessage", buildJsonObject { put("@path", "/user/name") })
                }
            )

        scope.action(node, "onClick").invoke()

        val sentAction = transport.sentMessages.single() as Action
        assertEquals(extensions, sentAction.metadata?.extensions)
        assertEquals("Ada", sentAction.userMessage)
    }

    /**
     * #1579: `action(metadata = ...)` is the sent `Action.metadata`, a copy, before interceptors.
     */
    @Test
    fun testDispatchMetadataIsSentAsACopyAndSeenByInterceptors() {
        val transport = FakeTransport()
        val seen = mutableListOf<A2uiMetadata?>()
        val scope =
            eventScope(
                transport,
                listOf(ActionInterceptor { it.also { a -> seen.add(a.metadata) } }),
            )
        val node = eventButton(buildJsonObject { put("name", "greet") })
        val extensions =
            mutableMapOf<String, JsonElement>("com_example_attest" to JsonPrimitive("x"))

        val press = scope.action(node, "onClick", metadata = A2uiMetadata(JsonObject(extensions)))
        extensions["com_example_attest"] = JsonPrimitive("changed")
        press()

        val expected = A2uiMetadata(buildJsonObject { put("com_example_attest", "x") })
        assertEquals(expected, (transport.sentMessages.single() as Action).metadata)
        assertEquals(listOf<A2uiMetadata?>(expected), seen)

        scope.action(node, "onClick")()
        assertNull((transport.sentMessages.last() as Action).metadata)
    }

    @Test
    fun testInvalidDispatchMetadataThrowsAndSendsNothing() {
        val transport = FakeTransport()
        val scope = eventScope(transport)
        val node = eventButton(buildJsonObject { put("name", "greet") })

        val thrown =
            assertFailsWith<IllegalArgumentException> {
                scope.action(
                    node,
                    "onClick",
                    metadata = A2uiMetadata(buildJsonObject { put("com-example", 1) }),
                )
            }
        assertTrue("com-example" in thrown.message.orEmpty(), thrown.message)
        assertEquals(emptyList(), transport.sentMessages)
    }

    @Test
    fun testFunctionCallActionIgnoresDispatchMetadata() {
        val transport = FakeTransport()
        val scope = eventScope(transport)
        val node =
            ComponentNode(
                "btn",
                "DsButton",
                buildJsonObject {
                    put("id", "btn")
                    put("component", "DsButton")
                    putJsonObject("onClick") {
                        putJsonObject("functionCall") { put("call", "unregistered") }
                    }
                },
            )

        scope.action(
            node,
            "onClick",
            metadata = A2uiMetadata(buildJsonObject { put("com_example", 1) }),
        )()

        assertEquals(emptyList(), transport.sentMessages)
    }

    @Test
    fun testActionOmitsUserMessageWhenEventHasNone() {
        val transport = FakeTransport()
        val scope = eventScope(transport)

        scope.action(eventButton(buildJsonObject { put("name", "greet") }), "onClick").invoke()

        val sentAction = transport.sentMessages.single() as Action
        assertNull(sentAction.userMessage)
        val encoded = A2uiJson.encodeToJsonElement(A2uiMessageSerializer, sentAction).jsonObject
        assertNull(
            encoded["action"]?.jsonObject?.get("userMessage"),
            "a missing userMessage must be omitted on the wire",
        )
    }

    private class FakeModel3dCameraController : Model3dCameraController {
        var resetCameraCalled = false
        var frameContentCalled = false
        var lastDistance: Float? = null
        var lastAzimuth: Float? = null
        var lastElevation: Float? = null

        override fun resetCamera() {
            resetCameraCalled = true
        }

        override fun frameContent() {
            frameContentCalled = true
        }

        override fun setCamera(distance: Float?, azimuth: Float?, elevation: Float?) {
            lastDistance = distance
            lastAzimuth = azimuth
            lastElevation = elevation
        }
    }

    private fun model3dCall(functionCallId: String, call: String, args: JsonObject) =
        CallRendererFunction(
            functionCallId,
            FunctionInvocation(
                call = call,
                catalogId = "urn:anysdui:compose-3d:1.0.0",
                args = args,
            ),
        )

    @Test
    fun testModel3dResetCameraFunctionDispatchAndResponse() {
        val transport = FakeTransport()
        val host =
            SurfaceHost(
                transport = transport,
                coroutineScope =
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            )
        val controller = FakeModel3dCameraController()
        val unregister = host.registerModel3dController("model_view_1", controller)

        host.apply(
            model3dCall(
                "call_reset_1",
                "model3d_resetCamera",
                buildJsonObject { put("componentId", "model_view_1") },
            )
        )

        assertTrue(controller.resetCameraCalled)
        assertEquals(1, transport.sentMessages.size)
        val response = transport.sentMessages.first() as RendererFunctionResponse
        assertEquals("call_reset_1", response.functionCallId)
        val valueObj = (response.result as FunctionResult.Value).value as JsonObject
        assertEquals(JsonPrimitive("ok"), valueObj["status"])

        unregister()
        assertNull(host.getModel3dController("model_view_1"))
    }

    @Test
    fun testModel3dSetCameraAndFrameContentDispatch() {
        val transport = FakeTransport()
        val host =
            SurfaceHost(
                transport = transport,
                coroutineScope =
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            )
        val controller = FakeModel3dCameraController()
        host.registerModel3dController("model_view_2", controller)

        val setCameraCall =
            model3dCall(
                "call_set_1",
                "model3d_setCamera",
                buildJsonObject {
                    put("componentId", "model_view_2")
                    put("distance", 5.5)
                    put("azimuth", 45.0)
                    put("elevation", 30.0)
                },
            )
        host.apply(setCameraCall)

        assertEquals(5.5f, controller.lastDistance)
        assertEquals(45.0f, controller.lastAzimuth)
        assertEquals(30.0f, controller.lastElevation)
        assertEquals(1, transport.sentMessages.size)
        val response1 = transport.sentMessages.first() as RendererFunctionResponse
        assertEquals("call_set_1", response1.functionCallId)

        host.apply(
            model3dCall(
                "call_frame_1",
                "model3d_frameContent",
                buildJsonObject { put("componentId", "model_view_2") },
            )
        )

        assertTrue(controller.frameContentCalled)
        assertEquals(2, transport.sentMessages.size)
        val response2 = transport.sentMessages.last() as RendererFunctionResponse
        assertEquals("call_frame_1", response2.functionCallId)
    }

    @Test
    fun testModel3dFunctionCallWithUnknownComponentIdReturnsStructuredError() {
        val transport = FakeTransport()
        val host =
            SurfaceHost(
                transport = transport,
                coroutineScope =
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            )

        host.apply(
            model3dCall(
                "call_err_1",
                "model3d_resetCamera",
                buildJsonObject { put("componentId", "unknown_model_node") },
            )
        )

        assertTrue(
            host.emittedErrors.isEmpty(),
            "a failed call is answered, never reported as an error",
        )
        assertEquals(1, transport.sentMessages.size)
        val response = transport.sentMessages.first() as RendererFunctionResponse
        assertEquals("call_err_1", response.functionCallId)
        val failure = response.result as FunctionResult.Failure
        assertEquals("EXECUTION_ERROR", failure.code)
        assertTrue(failure.message.contains("unknown_model_node"))
    }

    @Test
    fun testModel3dFunctionCannotBeCalledFromRenderer() {
        val registry = FunctionRegistry.default<SurfaceHost>()

        val fnReset = registry.get("model3d_resetCamera")
        assertNotNull(fnReset)
        assertEquals(CallableFrom.AGENT_ONLY, fnReset.callableFrom)

        val fnFrame = registry.get("model3d_frameContent")
        assertNotNull(fnFrame)
        assertEquals(CallableFrom.AGENT_ONLY, fnFrame.callableFrom)

        val fnSet = registry.get("model3d_setCamera")
        assertNotNull(fnSet)
        assertEquals(CallableFrom.AGENT_ONLY, fnSet.callableFrom)
    }

    /** RFC-0004 A.6: the dotted names are a hard break with no alias (MIG-05). */
    @Test
    fun testDottedModel3dNamesAreRejectedAsUnknownFunctions() {
        val registry = FunctionRegistry.default<SurfaceHost>()
        val dottedNames = listOf("model3d.resetCamera", "model3d.frameContent", "model3d.setCamera")
        dottedNames.forEach { assertNull(registry.get(it), "'$it' must not be registered") }

        val transport = FakeTransport()
        val host =
            SurfaceHost(
                transport = transport,
                coroutineScope =
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            )
        val controller = FakeModel3dCameraController()
        host.registerModel3dController("model_view_3", controller)

        dottedNames.forEachIndexed { index, name ->
            host.apply(
                model3dCall(
                    "call_dotted_$index",
                    name,
                    buildJsonObject { put("componentId", "model_view_3") },
                )
            )
            val response = transport.sentMessages.last() as RendererFunctionResponse
            assertEquals("call_dotted_$index", response.functionCallId)
            assertEquals(
                FunctionResult.Failure("INVALID_FUNCTION_CALL", "Function not found: $name"),
                response.result,
            )
        }
        assertFalse(controller.resetCameraCalled)
        assertFalse(controller.frameContentCalled)
        assertNull(controller.lastDistance)
    }

    // #478: action interceptors.

    private class UnitApplier : androidx.compose.runtime.Applier<Unit> {
        override val current: Unit = Unit

        override fun down(node: Unit) {}

        override fun up() {}

        override fun insertTopDown(index: Int, instance: Unit) {}

        override fun insertBottomUp(index: Int, instance: Unit) {}

        override fun remove(index: Int, count: Int) {}

        override fun move(from: Int, to: Int, count: Int) {}

        override fun clear() {}

        override fun onEndChanges() {}
    }

    private fun composeOnce(block: @androidx.compose.runtime.Composable () -> Unit) {
        val recomposer =
            androidx.compose.runtime.Recomposer(kotlinx.coroutines.Dispatchers.Unconfined)
        val composition =
            androidx.compose.runtime.Composition(applier = UnitApplier(), parent = recomposer)
        try {
            composition.setContent(block)
        } finally {
            composition.dispose()
            recomposer.cancel()
        }
    }

    private open class NoopRenderer : CatalogRenderer {
        override val catalogId = "urn:catalog:test"
        override val supportedComponentNames: Set<String> = emptySet()

        @androidx.compose.runtime.Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {}
    }

    private val submitNode =
        ComponentNode(
            "btn_submit",
            "DsButton",
            buildJsonObject {
                put("id", "btn_submit")
                put("component", "DsButton")
                putJsonObject("onClick") { putJsonObject("event") { put("name", "submit") } }
            },
        )

    private val consume = ActionInterceptor { null }

    private fun scopeOn(
        transport: FakeTransport,
        host: SurfaceHost?,
        renderer: CatalogRenderer = NoopRenderer(),
    ): RenderScope =
        RenderScope(
            SurfaceState("surf_test", "urn:catalog:test", transport = transport, host = host),
            renderer,
        )

    private fun RenderScope.submit() = action(submitNode, "onClick")()

    @Test
    fun testAHostInterceptorThatReturnsNullSendsNothing() {
        val transport = FakeTransport()
        scopeOn(transport, SurfaceHost(transport = transport, actionInterceptors = listOf(consume)))
            .submit()
        assertTrue(transport.sentMessages.isEmpty())
    }

    @Test
    fun testAHostInterceptorCanChangeTheContext() {
        val transport = FakeTransport()
        val changed = buildJsonObject { put("screen", "checkout") }
        val host =
            SurfaceHost(
                transport = transport,
                actionInterceptors = listOf(ActionInterceptor { it.copy(context = changed) }),
            )
        scopeOn(transport, host).submit()

        val sent = transport.sentMessages.single() as Action
        assertEquals(changed, sent.context)
        assertEquals("submit", sent.name)
        assertEquals("btn_submit", sent.sourceComponentId)
    }

    @Test
    fun testHostInterceptorsRunInListOrder() {
        val transport = FakeTransport()
        val seen = mutableListOf<String>()
        val host =
            SurfaceHost(
                transport = transport,
                actionInterceptors =
                    listOf(
                        ActionInterceptor {
                            seen.add("first")
                            it.copy(userMessage = "from first")
                        },
                        ActionInterceptor {
                            seen.add("second saw ${it.userMessage}")
                            it
                        },
                    ),
            )
        scopeOn(transport, host).submit()

        assertEquals(listOf("first", "second saw from first"), seen)
        assertEquals("from first", (transport.sentMessages.single() as Action).userMessage)
    }

    @Test
    fun testTheRegistrationsConstructorPassesItsInterceptorsOn() {
        val transport = FakeTransport()
        val host =
            SurfaceHost(
                registrations =
                    listOf(
                        CatalogRegistration(
                            NoopRenderer(),
                            CatalogValidator("urn:catalog:test", emptyMap()),
                        )
                    ),
                transport = transport,
                actionInterceptors = listOf(consume),
            )
        scopeOn(transport, host).submit()
        assertTrue(transport.sentMessages.isEmpty())
    }

    @Test
    fun testAnInnerScopedInterceptorThatConsumesStopsTheOuterOne() {
        val transport = FakeTransport()
        val seen = mutableListOf<String>()
        val host =
            SurfaceHost(
                transport = transport,
                actionInterceptors =
                    listOf(
                        ActionInterceptor {
                            seen.add("host")
                            it
                        }
                    ),
            )
        scopeOn(transport, host)
            .withActionInterceptor {
                seen.add("outer")
                it
            }
            .withActionInterceptor {
                seen.add("inner")
                null
            }
            .submit()

        assertEquals(listOf("inner"), seen)
        assertTrue(transport.sentMessages.isEmpty())
    }

    @Test
    fun testScopedInterceptorsRunInnermostFirstThenTheHosts() {
        val transport = FakeTransport()
        val seen = mutableListOf<String>()
        val host =
            SurfaceHost(
                transport = transport,
                actionInterceptors =
                    listOf(
                        ActionInterceptor {
                            seen.add("host")
                            it
                        }
                    ),
            )
        scopeOn(transport, host)
            .withActionInterceptor {
                seen.add("outer")
                it
            }
            .withActionInterceptor {
                seen.add("inner")
                it
            }
            .submit()

        assertEquals(listOf("inner", "outer", "host"), seen)
        assertEquals(1, transport.sentMessages.size)
    }

    @Test
    fun testAScopedInterceptorThatPassesLeavesTheActionUnchanged() {
        val transport = FakeTransport()
        val scope = scopeOn(transport, SurfaceHost(transport = transport))
        scope.submit()
        scope.withActionInterceptor { it }.submit()

        val (plain, intercepted) =
            transport.sentMessages.map { (it as Action).copy(timestamp = "") }
        assertEquals(plain, intercepted)
    }

    @Test
    fun testScopeCopiesKeepTheScopedInterceptors() {
        val transport = FakeTransport()
        val scope =
            scopeOn(transport, SurfaceHost(transport = transport)).withActionInterceptor(consume)
        scope.withPrefix("/items").submit()
        assertTrue(transport.sentMessages.isEmpty(), "withPrefix dropped the interceptor")
        scope.withIndex(1).submit()
        assertTrue(transport.sentMessages.isEmpty(), "withIndex dropped the interceptor")
        scope.withItem(0, "/items/0").submit()
        assertTrue(transport.sentMessages.isEmpty(), "withItem dropped the interceptor")
    }

    @Test
    fun testAScopedInterceptorRunsWithoutAHost() {
        val transport = FakeTransport()
        val seen = mutableListOf<String>()
        scopeOn(transport, host = null)
            .withActionInterceptor {
                seen.add(it.name)
                it
            }
            .submit()

        assertEquals(listOf("submit"), seen)
        assertEquals(1, transport.sentMessages.size)
    }

    @Test
    fun testAnActionBelowAComponentThatReadsItsScopeFromTheLocalIsIntercepted() {
        val transport = FakeTransport()
        var local: RenderScope? = null
        // As the Tabs components do: ignores the scope argument and takes the local.
        val localReader =
            object : NoopRenderer() {
                @androidx.compose.runtime.Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {
                    local = LocalRenderScope.current
                    local?.action(node, "onClick")?.invoke()
                }
            }
        val base = scopeOn(transport, SurfaceHost(transport = transport), localReader)
        var handed: RenderScope? = null
        composeOnce {
            androidx.compose.runtime.CompositionLocalProvider(LocalRenderScope provides base) {
                base.WithActionInterceptor(consume) {
                    handed = it
                    base.renderer.Render(submitNode, base)
                }
            }
        }

        assertTrue(transport.sentMessages.isEmpty(), "the action went past the interceptor")
        assertNotNull(handed)
        assertSame(handed, local)
        assertNotSame(base, handed)
    }

    @Test
    fun testAThrowingInterceptorSendsNothingAndReportsOnce() {
        val transport = FakeTransport()
        val seen = mutableListOf<String>()
        val host =
            SurfaceHost(
                transport = transport,
                actionInterceptors =
                    listOf(
                        ActionInterceptor { throw IllegalStateException("boom") },
                        ActionInterceptor {
                            seen.add("after")
                            it
                        },
                    ),
            )
        val diagnostics = mutableListOf<String>()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            scopeOn(transport, host).submit()
        } finally {
            SduiDiagnostics.handler = originalHandler
        }

        assertTrue(transport.sentMessages.isEmpty())
        assertTrue(seen.isEmpty(), "a later interceptor ran after the failure")
        assertEquals(1, diagnostics.size)
        assertTrue(
            "btn_submit" in diagnostics.single() && "boom" in diagnostics.single(),
            diagnostics.single(),
        )
    }

    @Test
    fun testACancellationFromAnInterceptorIsRethrownUnreported() {
        val transport = FakeTransport()
        val host =
            SurfaceHost(
                transport = transport,
                actionInterceptors =
                    listOf(
                        ActionInterceptor {
                            throw kotlinx.coroutines.CancellationException("cancelled")
                        }
                    ),
            )
        val diagnostics = mutableListOf<String>()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            assertFailsWith<kotlinx.coroutines.CancellationException> {
                scopeOn(transport, host).submit()
            }
        } finally {
            SduiDiagnostics.handler = originalHandler
        }

        assertTrue(transport.sentMessages.isEmpty())
        assertTrue(diagnostics.isEmpty(), diagnostics.toString())
    }

    // The user-activation gate of a functionCall action is out of middleware's reach.
    @Test
    fun testAFunctionCallActionPassesNoInterceptor() {
        val transport = FakeTransport()
        val seen = mutableListOf<String>()
        val host =
            SurfaceHost(
                transport = transport,
                actionInterceptors =
                    listOf(
                        ActionInterceptor {
                            seen.add("host")
                            null
                        }
                    ),
            )
        val node =
            ComponentNode(
                "btn_fn",
                "DsButton",
                buildJsonObject {
                    put("id", "btn_fn")
                    put("component", "DsButton")
                    putJsonObject("onClick") {
                        putJsonObject("functionCall") { put("@call", "notAFunction") }
                    }
                },
            )
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = {}
        try {
            scopeOn(transport, host)
                .withActionInterceptor {
                    seen.add("scoped")
                    null
                }
                .action(node, "onClick")()
        } finally {
            SduiDiagnostics.handler = originalHandler
        }

        assertTrue(seen.isEmpty(), "a functionCall action reached $seen")
    }

    // #1578: an activation-gated call that is refused for a missing activation is reported once.
    private fun callNode(name: String, args: JsonObject = JsonObject(emptyMap())) =
        ComponentNode(
            "btn_call",
            "DsButton",
            buildJsonObject {
                put("id", "btn_call")
                put("component", "DsButton")
                putJsonObject("onClick") {
                    putJsonObject("functionCall") {
                        put("@call", name)
                        put("args", args)
                    }
                }
            },
        )

    private fun refusalFixture(
        vararg extra: RegisteredFunction<SurfaceHost>
    ): Triple<FakeTransport, RenderScope, MutableList<String>> {
        val transport = FakeTransport()
        val opened = mutableListOf<String>()
        val registry = FunctionRegistry.default<SurfaceHost> { opened += it }
        extra.forEach(registry::register)
        val host = SurfaceHost(transport = transport, functionRegistry = registry)
        return Triple(transport, scopeOn(transport, host), opened)
    }

    private fun FakeTransport.surfaceErrors() = sentMessages.filterIsInstance<A2uiError.Surface>()

    private val openUrlArgs = buildJsonObject { put("url", "https://example.com") }

    @Test
    fun testAProgrammaticGatedCallSendsOneExpressionErrorNamingIt() {
        val (transport, scope, opened) = refusalFixture()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = {}
        try {
            scope.action(callNode("openUrl", openUrlArgs), "onClick", userActivated = false)()
        } finally {
            SduiDiagnostics.handler = originalHandler
        }

        val error = transport.surfaceErrors().single()
        assertEquals(A2uiError.EXPRESSION_ERROR, error.code)
        assertEquals("surf_test", error.surfaceId)
        assertTrue("openUrl" in error.message, error.message)
        assertTrue(opened.isEmpty())
    }

    @Test
    fun testASecondProgrammaticInvocationSendsNoSecondError() {
        val (transport, scope, _) = refusalFixture()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = {}
        try {
            repeat(2) {
                scope.action(callNode("openUrl", openUrlArgs), "onClick", userActivated = false)()
            }
        } finally {
            SduiDiagnostics.handler = originalHandler
        }

        assertEquals(1, transport.surfaceErrors().size)
    }

    @Test
    fun testAHugeFunctionNameIsBoundedInTheError() {
        val name = "f".repeat(100_000)
        val (transport, scope, _) =
            refusalFixture(
                RegisteredFunction(
                    name,
                    requiresUserActivation = true,
                    handler = { _, _ -> JsonNull },
                )
            )
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = {}
        try {
            scope.action(callNode(name), "onClick", userActivated = false)()
        } finally {
            SduiDiagnostics.handler = originalHandler
        }

        val error = transport.surfaceErrors().single()
        assertTrue(error.message.length < 300, "message is ${error.message.length} characters")
    }

    @Test
    fun testAUserActivatedCallSendsNoError() {
        val (transport, scope, _) = refusalFixture()
        scope.action(callNode("openUrl", openUrlArgs), "onClick", userActivated = true)()

        assertTrue(transport.surfaceErrors().isEmpty())
    }

    @Test
    fun testARefusalForAFunctionNoneRunsSendsNoError() {
        val (transport, scope, _) = refusalFixture()
        val originalHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = {}
        try {
            scope.action(callNode("notAFunction"), "onClick", userActivated = true)()
        } finally {
            SduiDiagnostics.handler = originalHandler
        }

        assertTrue(transport.surfaceErrors().isEmpty())
    }

    // #1580: an event with no name, or a userMessage that is not a string, is refused with one
    // INVALID_ACTION and no Action.

    private fun actionNode(id: String = "btn_msg", action: JsonElement) =
        ComponentNode(
            id,
            "DsButton",
            buildJsonObject {
                put("id", id)
                put("component", "DsButton")
                put("onClick", action)
            },
        )

    private fun assertRefusedWithInvalidAction(node: ComponentNode, expectedText: String) {
        val transport = FakeTransport()
        val scope = eventScope(transport)

        val press = scope.action(node, "onClick")
        assertTrue(transport.sentMessages.isEmpty(), "building the lambda sends nothing")
        press()

        assertTrue(transport.sentMessages.none { it is Action })
        val error = transport.surfaceErrors().single()
        assertEquals(A2uiError.INVALID_ACTION, error.code)
        assertEquals("surf_msg", error.surfaceId)
        assertTrue(error.message.contains(expectedText), error.message)
    }

    @Test
    fun testEachInvocationOfARefusedActionSendsItsOwnError() {
        val transport = FakeTransport()
        val scope = eventScope(transport)
        val press =
            scope.action(
                eventButton(buildJsonObject { put("context", buildJsonObject {}) }),
                "onClick",
            )

        press()
        press()

        assertTrue(transport.sentMessages.none { it is Action })
        assertEquals(2, transport.surfaceErrors().size)
        assertTrue(transport.surfaceErrors().all { it.code == A2uiError.INVALID_ACTION })
    }

    @Test
    fun testEventWithNoNameIsRefused() =
        assertRefusedWithInvalidAction(
            eventButton(buildJsonObject { put("context", buildJsonObject {}) }),
            "has no event name",
        )

    @Test
    fun testEventWithNullNameIsRefused() =
        assertRefusedWithInvalidAction(
            eventButton(buildJsonObject { put("name", JsonNull) }),
            "has no event name",
        )

    @Test
    fun testJsonNullActionIsRefused() =
        assertRefusedWithInvalidAction(actionNode(action = JsonNull), "has no event name")

    @Test
    fun testArrayActionIsRefused() =
        assertRefusedWithInvalidAction(
            actionNode(action = buildJsonArray { add("a") }),
            "has no event name",
        )

    @Test
    fun testClickableOpActionWithNoNameIsRefused() {
        val transport = FakeTransport()
        val scope = eventScope(transport)
        val node = ComponentNode("op_msg", "DsBox", buildJsonObject { put("id", "op_msg") })

        scope.action(node, "", buildJsonObject { put("event", buildJsonObject {}) })()

        assertTrue(transport.sentMessages.none { it is Action })
        assertEquals(A2uiError.INVALID_ACTION, transport.surfaceErrors().single().code)
    }

    @Test
    fun testNonStringUserMessagesAreRefused() {
        val bad =
            listOf(
                JsonPrimitive(12345),
                JsonPrimitive(true),
                buildJsonObject { put("a", 1) },
                buildJsonObject { put("@path", "/count") },
            )
        for (value in bad) {
            val transport = FakeTransport()
            val scope = eventScope(transport)
            scope.state.dataModel["/count"] = JsonPrimitive(7)
            val node =
                eventButton(
                    buildJsonObject {
                        put("name", "greet")
                        put("userMessage", value)
                    }
                )

            scope.action(node, "onClick")()

            assertTrue(transport.sentMessages.none { it is Action }, "$value")
            val error = transport.surfaceErrors().single()
            assertEquals(A2uiError.INVALID_ACTION, error.code, "$value")
            assertTrue(error.message.contains("userMessage"), error.message)
        }
    }

    @Test
    fun testRefusalMessageIsBoundedForAHugeComponentId() {
        val transport = FakeTransport()
        val scope = eventScope(transport)
        val node =
            actionNode(
                id = "x".repeat(100_000),
                action = buildJsonObject { put("event", buildJsonObject {}) },
            )

        scope.action(node, "onClick")()

        assertTrue(transport.surfaceErrors().single().message.length < 2_000)
    }

    @Test
    fun testHostLessSurfaceSendsTheRefusalThroughItsOwnTransport() {
        val transport = FakeTransport()
        val state = SurfaceState("surf_msg", "urn:catalog:test", transport = transport)
        val renderer =
            object : CatalogRenderer {
                override val catalogId = "urn:catalog:test"
                override val supportedComponentNames: Set<String> = emptySet()

                @androidx.compose.runtime.Composable
                override fun Render(node: ComponentNode, scope: RenderScope) {}
            }

        RenderScope(state, renderer).action(eventButton(buildJsonObject {}), "onClick")()

        assertEquals(A2uiError.INVALID_ACTION, transport.surfaceErrors().single().code)
    }

    @Test
    fun testNumberNameAndNameFormsStillDispatch() {
        val cases =
            listOf(
                eventButton(buildJsonObject { put("name", 5) }) to "5",
                actionNode(action = JsonPrimitive("shorthand")) to "shorthand",
                actionNode(action = buildJsonObject { put("name", "v09") }) to "v09",
                eventButton(buildJsonObject { put("name", "plain") }) to "plain",
            )
        for ((node, expected) in cases) {
            val transport = FakeTransport()
            eventScope(transport).action(node, "onClick")()
            val sent = transport.sentMessages.single() as Action
            assertEquals(expected, sent.name)
            assertNull(sent.userMessage)
        }
    }

    @Test
    fun testUserMessageBoundToAMissingValueIsSentWithoutIt() {
        val transport = FakeTransport()
        val node =
            eventButton(
                buildJsonObject {
                    put("name", "greet")
                    put("userMessage", buildJsonObject { put("@path", "/nothing/here") })
                }
            )

        eventScope(transport).action(node, "onClick")()

        assertNull((transport.sentMessages.single() as Action).userMessage)
        assertTrue(transport.surfaceErrors().isEmpty())
    }
}
