package dev.fediim.anysdui.compose.foundation

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.runtime.LocalUrlHandOffTimeSource
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SduiTransport
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.SurfaceState
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * #592: a link in the basic `Text`'s Markdown hands off through `openUrl`: a click shows the
 * destination host, and the link opens once, only when the user confirms. A destination `openUrl`
 * would refuse is plain text.
 */
class MarkdownLinkClickTest {

    private fun ImageComposeScene.nodes(): List<SemanticsNode> = semanticsOwners.flatMap {
        it.getAllSemanticsNodes(mergingEnabled = false)
    }

    private fun SemanticsNode.annotated(): List<AnnotatedString> =
        config.getOrNull(SemanticsProperties.Text).orEmpty()

    private fun SemanticsNode.texts(): List<String> = annotated().map { it.text }

    private fun SemanticsNode.click() {
        val onClick =
            assertNotNull(
                config.getOrNull(SemanticsActions.OnClick)?.action,
                "the node has no click action",
            )
        onClick()
    }

    private fun List<SemanticsNode>.clickable() = filter {
        it.config.getOrNull(SemanticsActions.OnClick) != null
    }

    private fun text(markdown: String) =
        CreateSurface(
            "s",
            components =
                listOf(
                    buildJsonObject {
                        put("id", "root")
                        put("component", "Text")
                        put("text", markdown)
                    }
                ),
        )

    @Test
    fun aClickOnAMarkdownLinkShowsTheHostAndOpensOnceOnConfirmation() {
        val opened = mutableListOf<String>()
        val host =
            SurfaceHost(functionRegistry = FunctionRegistry.default(urlOpener = { opened += it }))
        host.apply(text("See [our prices](https://example.com/pricing) today"))
        assertEquals(emptyList(), host.emittedErrors.toList())

        val scene =
            ImageComposeScene(400, 300, Density(1f), Dispatchers.Unconfined) {
                MaterialTheme {
                    SduiSurface(host = host, surfaceId = "s", renderer = ComposeFoundationRenderer)
                }
            }
        try {
            scene.render(0)
            assertTrue(
                scene.nodes().any { "See our prices today" in it.texts() },
                "the label is shown without its markers",
            )
            assertTrue(
                scene.nodes().none { node -> node.texts().any { "example.com" in it } },
                "no prompt before the click",
            )

            scene.nodes().clickable().single().click()
            scene.render(16_000_000)
            scene.render(32_000_000)

            assertTrue(opened.isEmpty(), "the click alone opens nothing")
            val prompt = scene.nodes()
            assertTrue(
                prompt.any { node -> node.texts().any { "example.com" in it } },
                "the prompt shows the host: ${prompt.flatMap { it.texts() }}",
            )
            assertTrue(
                prompt.none { node -> node.texts().any { "pricing" in it } },
                "the prompt shows only the host",
            )

            Thread.sleep(600)
            scene.nodes().single { "Open" in it.texts() }.click()
            scene.render(48_000_000)

            assertEquals(listOf("https://example.com/pricing"), opened)
        } finally {
            scene.close()
            host.coroutineScope.cancel()
        }
    }

    @Test
    fun aBareAddressIsALinkWithoutItsTrailingDotAndOpensOnceOnConfirmation() {
        val opened = mutableListOf<String>()
        val host =
            SurfaceHost(functionRegistry = FunctionRegistry.default(urlOpener = { opened += it }))
        host.apply(text("Visit https://example.com/pricing."))
        assertEquals(emptyList(), host.emittedErrors.toList())

        val scene =
            ImageComposeScene(400, 300, Density(1f), Dispatchers.Unconfined) {
                MaterialTheme {
                    SduiSurface(host = host, surfaceId = "s", renderer = ComposeFoundationRenderer)
                }
            }
        try {
            scene.render(0)
            scene.nodes().clickable().single().click()
            scene.render(16_000_000)
            scene.render(32_000_000)

            assertTrue(opened.isEmpty(), "the click alone opens nothing")
            val prompt = scene.nodes()
            assertTrue(prompt.any { node -> node.texts().any { "example.com" in it } })
            assertTrue(
                // The Text itself shows the whole address; the prompt names only the host.
                prompt.none { node -> node.texts().any { "pricing" in it && "Visit" !in it } },
                "the prompt shows only the host",
            )

            Thread.sleep(600)
            scene.nodes().single { "Open" in it.texts() }.click()
            scene.render(48_000_000)

            assertEquals(listOf("https://example.com/pricing"), opened)
        } finally {
            scene.close()
            host.coroutineScope.cancel()
        }
    }

    @Test
    fun aLinkWithAnUpperCaseSchemeOpensWithALowerCaseScheme() {
        val opened = mutableListOf<String>()
        val host =
            SurfaceHost(functionRegistry = FunctionRegistry.default(urlOpener = { opened += it }))
        host.apply(text("See [our prices](HTTPS://Example.com/Pricing?Plan=Pro#Top) today"))
        assertEquals(emptyList(), host.emittedErrors.toList())

        val scene =
            ImageComposeScene(400, 300, Density(1f), Dispatchers.Unconfined) {
                MaterialTheme {
                    SduiSurface(host = host, surfaceId = "s", renderer = ComposeFoundationRenderer)
                }
            }
        try {
            scene.render(0)
            scene.nodes().clickable().single().click()
            scene.render(16_000_000)
            scene.render(32_000_000)
            assertTrue(opened.isEmpty(), "the click alone opens nothing")

            Thread.sleep(600)
            scene.nodes().single { "Open" in it.texts() }.click()
            scene.render(48_000_000)

            assertEquals(listOf("https://Example.com/Pricing?Plan=Pro#Top"), opened)
        } finally {
            scene.close()
            host.coroutineScope.cancel()
        }
    }

    @Test
    fun aRefusedDestinationIsPlainTextAndOpensNothing() {
        val refused =
            listOf(
                "javascript:alert",
                "http://2130706433/",
                "/relative",
                "https://a.example:70000/",
                "https://-/",
            )
        for (destination in refused) {
            val opened = mutableListOf<String>()
            val host =
                SurfaceHost(
                    functionRegistry = FunctionRegistry.default(urlOpener = { opened += it })
                )
            host.apply(text("See [the label]($destination) today"))
            val scene =
                ImageComposeScene(400, 300, Density(1f), Dispatchers.Unconfined) {
                    MaterialTheme {
                        SduiSurface(
                            host = host,
                            surfaceId = "s",
                            renderer = ComposeFoundationRenderer,
                        )
                    }
                }
            try {
                scene.render(0)
                val shown =
                    scene
                        .nodes()
                        .flatMap { it.annotated() }
                        .single { it.text == "See the label today" }
                assertTrue(scene.nodes().clickable().isEmpty(), "$destination: nothing to click")
                assertTrue(
                    shown.getLinkAnnotations(0, shown.length).isEmpty(),
                    "$destination: no link annotation",
                )
                assertTrue(
                    shown.spanStyles.none { it.item.textDecoration == TextDecoration.Underline },
                    "$destination: the label is not styled as a link",
                )
                assertTrue(opened.isEmpty(), destination)
            } finally {
                scene.close()
                host.coroutineScope.cancel()
            }
        }
    }

    /** A surface drawn without a host (a fixture or a preview) has no `openUrl` to run. */
    @Test
    fun aLinkOnASurfaceWithoutAHostOpensNothingAndReportsOnce() {
        val state =
            SurfaceState("s", ComposeFoundationRenderer.catalogId).apply {
                apply(text("[a link](https://example.com/)"))
            }
        val diagnostics = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { synchronized(diagnostics) { diagnostics += it } }
        val scene =
            ImageComposeScene(400, 300, Density(1f), Dispatchers.Unconfined) {
                MaterialTheme { SduiSurface(state, ComposeFoundationRenderer) }
            }
        try {
            scene.render(0)
            scene.nodes().clickable().single().click()
            scene.render(16_000_000)
            assertTrue(
                scene.nodes().none { node -> node.texts().any { "example.com" in it } },
                "no prompt",
            )
            assertEquals(1, synchronized(diagnostics) { diagnostics.size }, "got $diagnostics")
        } finally {
            scene.close()
            SduiDiagnostics.handler = original
        }
    }

    private class RecordingTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()
        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) {
            sent += message
        }
    }

    private fun ImageComposeScene.promptNames(host: String) =
        nodes().any { node -> node.texts().any { host in it } }

    /** Renders two frames numbered from [frame], so a click's effects are composed and drawn. */
    private fun ImageComposeScene.settle(frame: Int) {
        render(frame * 16_000_000L)
        render(frame * 16_000_000L + 8_000_000L)
    }

    private fun ImageComposeScene.pointerClick(at: Offset) {
        sendPointerEvent(PointerEventType.Move, at)
        sendPointerEvent(PointerEventType.Press, at)
        settle(1)
        sendPointerEvent(PointerEventType.Release, at)
        settle(2)
    }

    /**
     * Shows [host]'s surface `s` and runs [block] with the scene, the clock the prompt arms on
     * (advance it past 500 ms before clicking Open) and the diagnostics reported so far.
     */
    private fun onSurface(
        host: SurfaceHost,
        block: (ImageComposeScene, TestTimeSource, List<String>) -> Unit,
    ) {
        val diagnostics = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { synchronized(diagnostics) { diagnostics += it } }
        val clock = TestTimeSource()
        val scene =
            ImageComposeScene(400, 400, Density(1f), Dispatchers.Unconfined) {
                CompositionLocalProvider(LocalUrlHandOffTimeSource provides clock) {
                    MaterialTheme {
                        SduiSurface(
                            host = host,
                            surfaceId = "s",
                            renderer = ComposeFoundationRenderer,
                        )
                    }
                }
            }
        try {
            assertEquals(emptyList(), host.emittedErrors.toList())
            scene.render(0)
            block(scene, clock, diagnostics)
        } finally {
            scene.close()
            SduiDiagnostics.handler = original
            host.coroutineScope.cancel()
        }
    }

    private fun buttonWithALinkInItsLabel(transport: RecordingTransport) =
        SurfaceHost(
                transport = transport,
                functionRegistry = FunctionRegistry.default(urlOpener = {}),
            )
            .apply {
                apply(
                    CreateSurface(
                        "s",
                        components =
                            listOf(
                                buildJsonObject {
                                    put("id", "root")
                                    put("component", "Button")
                                    put("child", "label")
                                    putJsonObject("action") {
                                        putJsonObject("event") { put("name", "go") }
                                    }
                                },
                                buildJsonObject {
                                    put("id", "label")
                                    put("component", "Text")
                                    put("text", "Go [there](https://example.com/a)")
                                },
                            ),
                    )
                )
            }

    /**
     * #609: the link takes a pointer click on it and the button's action does not fire; elsewhere
     * the button does.
     */
    @Test
    fun aLinkInAButtonLabelTakesItsOwnClickAndTheButtonTakesTheRest() {
        val onLink = RecordingTransport()
        onSurface(buttonWithALinkInItsLabel(onLink)) { scene, _, _ ->
            val (button, link) =
                scene.nodes().clickable().also {
                    assertEquals(2, it.size, "the button and the link")
                }
            assertTrue(
                button.boundsInRoot.contains(link.boundsInRoot.center),
                "the link lies inside the button",
            )
            scene.pointerClick(link.boundsInRoot.center)
            assertTrue(scene.promptNames("example.com"), "the link's prompt is shown")
            assertEquals(emptyList(), onLink.sent.toList(), "the button's action did not fire")
        }
        val onButton = RecordingTransport()
        onSurface(buttonWithALinkInItsLabel(onButton)) { scene, _, _ ->
            val button = scene.nodes().clickable().first().boundsInRoot
            scene.pointerClick(Offset(button.left + 4f, button.center.y))
            assertEquals(listOf("go"), onButton.sent.filterIsInstance<Action>().map { it.name })
            assertEquals(1, onButton.sent.size)
            assertTrue(!scene.promptNames("example.com"), "no prompt for a click beside the link")
        }
    }

    /**
     * #609: a prompt that is waiting is kept; the second link opens nothing and is reported once.
     */
    @Test
    fun aSecondLinkClickedWhileAPromptIsPendingKeepsTheFirst() {
        val opened = mutableListOf<String>()
        val host =
            SurfaceHost(functionRegistry = FunctionRegistry.default(urlOpener = { opened += it }))
        host.apply(text("[one](https://one.example/) and [two](https://two.example/)"))
        onSurface(host) { scene, clock, diagnostics ->
            val (first, second) = scene.nodes().clickable().also { assertEquals(2, it.size) }
            first.click()
            scene.settle(1)
            second.click()
            scene.settle(2)

            assertTrue(scene.promptNames("one.example"), "the first prompt is kept")
            assertTrue(!scene.promptNames("two.example"), "the second link shows no prompt")
            val reported = synchronized(diagnostics) { diagnostics.toList() }
            assertEquals(1, reported.size, "got $reported")
            assertTrue(
                "another link is waiting for confirmation" in reported.single(),
                reported.single(),
            )

            clock += 600.milliseconds
            scene.nodes().single { "Open" in it.texts() }.click()
            scene.settle(3)
            assertEquals(listOf("https://one.example/"), opened)
        }
    }

    /**
     * #609: the prompt holds the URL it showed; new text under it does not change what Open opens.
     */
    @Test
    fun openOpensTheUrlFirstShownWhenTheTextIsReplacedMeanwhile() {
        val opened = mutableListOf<String>()
        val host =
            SurfaceHost(functionRegistry = FunctionRegistry.default(urlOpener = { opened += it }))
        host.apply(
            CreateSurface(
                "s",
                dataModel = buildJsonObject { put("t", "[one](https://one.example/)") },
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "Text")
                            putJsonObject("text") { put("@path", "/t") }
                        }
                    ),
            )
        )
        onSurface(host) { scene, clock, _ ->
            scene.nodes().clickable().single().click()
            scene.settle(1)
            host.apply(
                UpdateDataModel(
                    surfaceId = "s",
                    path = "/t",
                    value = JsonPrimitive("[two](https://two.example/)"),
                )
            )
            scene.settle(2)

            assertTrue(scene.nodes().any { "two" in it.texts() }, "the new text is shown")
            assertTrue(scene.promptNames("one.example"), "the prompt still names the first host")
            assertTrue(!scene.promptNames("two.example"))

            clock += 600.milliseconds
            scene.nodes().single { "Open" in it.texts() }.click()
            scene.settle(3)
            assertEquals(listOf("https://one.example/"), opened)
        }
    }

    /**
     * #609: a host with no local `openUrl` whose held catalog declares it sends the call to the
     * agent. Nothing is shown, so nothing can be opened here; the sent call shows the click did
     * reach `openUrl`.
     */
    @Test
    fun aLinkOnAHostWithoutALocalOpenUrlIsSentToTheAgentAndShowsNoPrompt() {
        val id = ComposeFoundationRenderer.catalogId
        val catalog =
            CatalogValidator.fromJsonString(
                """{ "catalogId": "$id",
                 "components": { "Text": { "type": "object", "properties": { "text": { "type": "string" } }, "required": [] } },
                 "functions": { "openUrl": { "returnType": "void", "requiresUserActivation": true,
                   "properties": { "@call": { "const": "openUrl" }, "args": { "type": "object" } } } } }"""
            )
        val transport = RecordingTransport()
        val host =
            SurfaceHost(
                transport = transport,
                validator = catalog,
                functionRegistry = FunctionRegistry(),
            )
        host.apply(
            CreateSurface(
                "s",
                catalogId = id,
                components = text("[one](https://one.example/)").components,
            )
        )
        onSurface(host) { scene, _, diagnostics ->
            scene.nodes().clickable().single().click()
            scene.settle(1)

            assertTrue(!scene.promptNames("one.example"), "no prompt")
            assertEquals(emptyList(), synchronized(diagnostics) { diagnostics.toList() })
            val call = transport.sent.single() as CallAgentFunction
            assertEquals("openUrl", call.callFunction.call)
            assertTrue(
                "https://one.example/" in call.callFunction.args.toString(),
                "${call.callFunction.args}",
            )
        }
    }

    /**
     * #609: Enter on the focused link is a click on it. The key events have no public constructor.
     */
    @OptIn(InternalComposeUiApi::class)
    @Test
    fun enterOnAFocusedLinkShowsThePrompt() {
        val opened = mutableListOf<String>()
        val host =
            SurfaceHost(functionRegistry = FunctionRegistry.default(urlOpener = { opened += it }))
        host.apply(text("[one](https://one.example/)"))
        onSurface(host) { scene, _, _ ->
            val focus =
                assertNotNull(
                    scene
                        .nodes()
                        .clickable()
                        .single()
                        .config
                        .getOrNull(SemanticsActions.RequestFocus)
                        ?.action
                )
            assertTrue(focus(), "the link takes focus")
            scene.settle(1)
            assertTrue(!scene.promptNames("one.example"), "focus alone shows no prompt")

            scene.sendKeyEvent(KeyEvent(Key.Enter, KeyEventType.KeyDown))
            scene.sendKeyEvent(KeyEvent(Key.Enter, KeyEventType.KeyUp))
            scene.settle(2)

            assertTrue(scene.promptNames("one.example"), "Enter shows the prompt")
            assertTrue(opened.isEmpty(), "the key press alone opens nothing")
        }
    }
}
