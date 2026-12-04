package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.RegisteredFunction
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #1916: a function registered with `templateArgs` receives a string-literal argument of that name
 * interpolated when a user-activated action runs it; without template args it gets the literal.
 */
class TemplateArgsActionTest {

    private class QuietTransport : SduiTransport {
        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) {}
    }

    private val catalogId = "urn:test:template-args:1.0.0"
    private val coroutineScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val plain = mutableListOf<JsonObject>()
    private val templated = mutableListOf<JsonObject>()

    private val renderer =
        object : CatalogRenderer {
            override val catalogId: String = this@TemplateArgsActionTest.catalogId
            override val supportedComponentNames: Set<String> = setOf("Label")

            override fun canRender(componentName: String): Boolean = true

            @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
        }

    private val host =
        SurfaceHost(
            transport = QuietTransport(),
            validator =
                ModelSourceGuard(
                    delegate = null,
                    policy = ModelSourcePolicy(),
                    declaredCatalogIds = listOf(catalogId),
                ),
            functionRegistry =
                FunctionRegistry.default<SurfaceHost>().apply {
                    register(
                        RegisteredFunction(
                            "plainFn",
                            handler = { args, _ ->
                                plain += args
                                JsonPrimitive(true)
                            },
                        )
                    )
                    register(
                        RegisteredFunction(
                            "templFn",
                            handler = { args, _ ->
                                templated += args
                                JsonPrimitive(true)
                            },
                        ),
                        templateArgs = setOf("text"),
                    )
                },
            coroutineScope = coroutineScope,
        )

    @AfterTest
    fun tearDown() {
        coroutineScope.cancel()
    }

    private fun click(name: String) {
        host.apply(CreateSurface("main", catalogId))
        host.apply(UpdateDataModel("main", "/who", JsonPrimitive("Ada")))
        val scope = RenderScope(assertNotNull(host.surfaces["main"]), renderer)
        val call = buildJsonObject {
            put("@call", name)
            put("args", buildJsonObject { put("text", "hi \${/who}") })
        }
        val node =
            ComponentNode(
                "b",
                "Label",
                JsonObject(mapOf("onClick" to buildJsonObject { put("functionCall", call) })),
            )
        scope.action(node, "onClick", userActivated = true).invoke()
    }

    @Test
    fun aDeclaredTemplateArgIsInterpolatedForAnAction() {
        click("templFn")
        assertEquals(listOf(buildJsonObject { put("text", "hi Ada") }), templated)
    }

    @Test
    fun withoutTemplateArgsTheActionGetsTheLiteral() {
        click("plainFn")
        assertEquals(listOf(buildJsonObject { put("text", "hi \${/who}") }), plain)
    }
}
