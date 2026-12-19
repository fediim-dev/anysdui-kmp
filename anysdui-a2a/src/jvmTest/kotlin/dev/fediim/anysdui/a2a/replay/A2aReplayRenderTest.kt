package dev.fediim.anysdui.a2a.replay

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import dev.fediim.anysdui.a2a.A2aSessionEvent
import dev.fediim.anysdui.a2a.A2aTransport
import dev.fediim.anysdui.a2a.A2aVersion
import dev.fediim.anysdui.a2a.FakeA2aAgent
import dev.fediim.anysdui.a2a.adkSdk010Dir
import dev.fediim.anysdui.a2a.connectTo
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.contract.A2uiSchemas
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.SurfaceHostLimits
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ValidationMode
import java.io.File
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.jetbrains.skia.Bitmap

/**
 * Replays the ADK 0.3 re-recording (a2ui-agent-sdk 0.10.0) and the spec-derived 1.0
 * conversation through the A2A client into a STRICT `SurfaceHost` with the basic catalog, and draws
 * every turn in a headless `ImageComposeScene`. The 0.6.0 ADK recording is not drawn: it
 * binds with `{"path": ...}`, which the A2UI re-vendor of #1205 replaced with `@path`. The
 * `anysdui-server-1.0` recordings stay message-level (`A2aReplayTest`): they use a catalog this
 * module's tests do not render.
 */
class A2aReplayRenderTest {

    /** The recording is verbatim at the bare "1.0" and replays and draws as recorded. */
    @Test fun adk03ConversationRendersEveryTurn() = replayAndDraw(adkSdk010Dir, A2aVersion.V0_3)

    @Test
    fun specDerived10ConversationRendersEveryTurn() =
        replayAndDraw(specDerived10Dir, A2aVersion.V1_0)

    /**
     * The control for the frame checks: a node no catalog can draw draws no red box, and the
     * runtime logs it as an unknown component type.
     */
    @Test
    fun anUndrawableNodeDrawsNoRedBoxAndIsLogged() {
        val host = SurfaceHost()
        host.apply(
            CreateSurface(
                "broken",
                ComposeFoundationRenderer.catalogId,
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "NoSuchComponent")
                        }
                    ),
            )
        )
        val drawn = draw(host, "broken", ComposeFoundationRenderer)
        assertFalse(drawn.pixels.any { it == ERROR_BOX_RED }, "the unknown type draws no red box")
        assertTrue(
            drawn.diagnostics.any { "[UNKNOWN_COMPONENT_TYPE]" in it },
            "the unknown type is logged: ${drawn.diagnostics}",
        )
    }

    private fun replayAndDraw(dir: File, version: A2aVersion) {
        val selection = loadReplay(dir)
        assertTrue(
            selection.included.isNotEmpty(),
            "no replayable conversation in $dir: ${selection.excluded}",
        )
        selection.included.forEach { replayAndDraw(it, version) }
    }

    private fun replayAndDraw(conversation: ReplayConversation, version: A2aVersion) {
        val label = "${conversation.dir}[${conversation.variant}]"
        FakeA2aAgent().use { agent ->
            conversation.serveOn(agent)
            val session = connectTo(agent)
            assertEquals(version, session.negotiatedVersion, label)
            val events = CopyOnWriteArrayList<A2aSessionEvent>()
            lateinit var host: SurfaceHost
            val transport =
                A2aTransport(
                    session,
                    onEvent = { events += it },
                    onTurnStart = { host.beginTurn() },
                    onTurnEnd = { host.endTurn() },
                )
            host =
                SurfaceHost(
                    registrations = basicRegistration(),
                    transport = transport,
                    validationMode = ValidationMode.STRICT,
                    limits = SurfaceHostLimits.A2A,
                )
            val scope = CoroutineScope(Dispatchers.Default)
            scope.launch { transport.incoming.collect { host.apply(it) } }
            try {
                conversation.exchanges.forEachIndexed { index, exchange ->
                    val step = "$label ${exchange.fileStem}"
                    val action = exchange.recordedAction()
                    if (action == null) {
                        exchange.drive(session)
                    } else {
                        // #436 task 3: the user fills the form and clicks the rendered button.
                        clickButton(host, action, exchange.fileStem, step) {
                            agent.requests.size > index
                        }
                        val sent = agent.requests[index].body
                        assertEquals(
                            normalisedRequest(exchange.request),
                            normalisedRequest(sent),
                            "$step: request",
                        )
                        val timestamp = checkNotNull(actionIn(sent)?.get("timestamp"), { step })
                        Instant.parse(timestamp.jsonPrimitive.content)
                    }
                    waitUntil(step) { events.count { it is A2aSessionEvent.TurnEnded } > index }

                    assertTrue(
                        events.none { it is A2aSessionEvent.Failed },
                        "$step: ${events.filterIsInstance<A2aSessionEvent.Failed>()}",
                    )
                    assertTrue(host.surfaces.isNotEmpty(), "$step: no surface")
                    val expected =
                        expectedTexts[exchange.fileStem]
                            ?: error("$step: no expected texts for ${exchange.fileStem}")
                    // SurfaceHostLimits.A2A publishes an agent's changes at most
                    // maxRepaintsPerSecond times a second, so the turn's components may trail
                    // TurnEnded by one window (SurfaceState); a surface never published
                    // fails.
                    waitUntil("$step published") {
                        host.surfaces.values.all { surface ->
                            surface.rootComponentId != null &&
                                expected.all { text ->
                                    surface.components.values.any { text in it.props.toString() }
                                }
                        }
                    }
                    assertEquals(emptyList(), host.emittedErrors.toList(), "$step: host errors")
                    for (surfaceId in host.surfaces.keys) {
                        val drawn = draw(host, surfaceId, checkNotNull(host.registeredRenderer))
                        val where = "$step surface '$surfaceId'"
                        assertEquals(emptyList(), drawn.diagnostics, "$where: diagnostics")
                        assertTrue(drawn.pixels.distinct().size > 8, "$where: the frame is blank")
                        assertFalse(
                            drawn.pixels.any { it == ERROR_BOX_RED },
                            "$where: a component drew the runtime's error box",
                        )
                        assertTrue(
                            drawn.texts.containsAll(expected),
                            "$where: texts ${drawn.texts} lack $expected",
                        )
                        if (index > 0) {
                            assertFalse(
                                "Join the beta" in drawn.texts,
                                "$where: turn 1's form is still drawn",
                            )
                        }
                    }
                }
            } finally {
                scope.cancel()
                transport.close()
            }
            assertEquals(conversation.exchanges.size, agent.requests.size, "$label: request count")
        }
    }

    /**
     * Writes the step's [userInput] into the action's surface, as the bound fields would, then
     * presses and releases the centre of the node labelled [buttonLabels] for the step; the scene
     * stays open until [sent] holds.
     */
    private fun clickButton(
        host: SurfaceHost,
        action: JsonObject,
        fileStem: String,
        step: String,
        sent: () -> Boolean,
    ) {
        val surfaceId = action.getValue("surfaceId").jsonPrimitive.content
        val surface = checkNotNull(host.surfaces[surfaceId]) { "$step: no surface '$surfaceId'" }
        userInput[fileStem].orEmpty().forEach { (pointer, value) ->
            surface.dataModel[pointer] = JsonPrimitive(value)
        }
        val label = buttonLabels[fileStem] ?: error("$step: no button label for $fileStem")
        val scene =
            ImageComposeScene(WIDTH, HEIGHT, Density(1f), Dispatchers.Unconfined) {
                SduiSurface(host, surfaceId, checkNotNull(host.registeredRenderer))
            }
        try {
            scene.render(0)
            scene.render(16_000_000)
            val button =
                scene.semanticsOwners
                    .flatMap { it.getAllSemanticsNodes(mergingEnabled = true) }
                    .single { node ->
                        SemanticsActions.OnClick in node.config &&
                            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any {
                                it.text == label
                            }
                    }
            val at: Offset = button.boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Move, at)
            scene.sendPointerEvent(PointerEventType.Press, at)
            scene.render(32_000_000)
            scene.sendPointerEvent(PointerEventType.Release, at)
            scene.render(48_000_000)
            waitUntil("$step: request after clicking '$label'", sent)
        } finally {
            scene.close()
        }
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out waiting for $what" }
            Thread.sleep(10)
        }
    }

    private class Drawn(
        val pixels: IntArray,
        val texts: List<String>,
        val diagnostics: List<String>,
    )

    /** Draws two frames of [surfaceId] without a theme; the second one is the one returned. */
    private fun draw(host: SurfaceHost, surfaceId: String, renderer: CatalogRenderer): Drawn {
        val diagnostics = mutableListOf<String>()
        val previousHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
        try {
            val scene =
                ImageComposeScene(WIDTH, HEIGHT, Density(1f), Dispatchers.Unconfined) {
                    SduiSurface(host = host, surfaceId = surfaceId, renderer = renderer)
                }
            try {
                scene.render(0)
                val bitmap = Bitmap.makeFromImage(scene.render(16_000_000))
                val pixels = IntArray(WIDTH * HEIGHT) { bitmap.getColor(it % WIDTH, it / WIDTH) }
                val texts =
                    scene.semanticsOwners
                        .flatMap { it.getAllSemanticsNodes(mergingEnabled = false) }
                        .flatMap { it.texts() }
                return Drawn(pixels, texts, diagnostics)
            } finally {
                scene.close()
            }
        } finally {
            SduiDiagnostics.handler = previousHandler
        }
    }

    private fun SemanticsNode.texts(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            children.flatMap { it.texts() }

    private fun basicRegistration(): List<CatalogRegistration<CatalogRenderer>> {
        val catalog =
            File(A2uiSchemas.fixturesDir.parentFile, "catalogs/compose-foundation-catalog.json")
        assertNotNull(catalog.takeIf { it.isFile }, "missing $catalog")
        return listOf(
            CatalogRegistration(
                ComposeFoundationRenderer,
                CatalogValidator.fromJsonString(catalog.readText()),
            )
        )
    }

    private companion object {
        const val WIDTH = 800
        const val HEIGHT = 1200
        const val ERROR_BOX_RED = 0xFFFF0000.toInt()

        // Hand-written oracles (plan L7): both conversations carry SPIKE-00's form script, and
        // the recorded action's context is what the user typed (#436 task 3). The ADK
        // re-recording has a second wiring whose files carry the `.session-state` variant.
        val userInput =
            mapOf("02-action" to mapOf("/form/email" to "ada@example.com")).let {
                it + it.mapKeys { (stem, _) -> "$stem.session-state" }
            }
        val buttonLabels =
            mapOf("02-action" to "Submit").let {
                it + it.mapKeys { (stem, _) -> "$stem.session-state" }
            }

        val expectedTexts =
            mapOf(
                    "01-user-text" to listOf("Join the beta", "Submit"),
                    "02-action" to listOf("Thanks, you are on the list"),
                )
                .let { it + it.mapKeys { (stem, _) -> "$stem.session-state" } }
    }
}

/** The A2UI `action` of a request's data part (A2A 0.3: an object; 1.0: an array), or null. */
private fun actionIn(body: JsonObject): JsonObject? =
    body
        .getValue("params")
        .jsonObject
        .getValue("message")
        .jsonObject["parts"]
        ?.jsonArray
        ?.mapNotNull { it.jsonObject["data"] }
        ?.flatMap { if (it is JsonArray) it else listOf(it) }
        ?.firstNotNullOfOrNull { it.jsonObject["action"] as? JsonObject }

private fun ReplayExchange.recordedAction(): JsonObject? = actionIn(request)
