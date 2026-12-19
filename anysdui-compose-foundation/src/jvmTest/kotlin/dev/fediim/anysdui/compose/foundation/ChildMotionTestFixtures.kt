package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.CompositeCatalogRenderer
import dev.fediim.anysdui.runtime.LocalColumnScope
import dev.fediim.anysdui.runtime.LocalRowScope
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SduiTransport
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.SurfaceState
import dev.fediim.anysdui.runtime.TwoWayCodec
import dev.fediim.anysdui.runtime.bindValue
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.MotionComponentSpec
import dev.fediim.anysdui.validation.MotionDurationToken
import dev.fediim.anysdui.validation.MotionEnterExit
import dev.fediim.anysdui.validation.MotionPreset
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeMotion
import dev.fediim.anysdui.validation.ThemeSpec
import kotlin.math.abs
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * The probe catalog and the fixtures the child enter and exit tests share (RFC-0006 MOT-03).
 *
 * The clock is the test's own (`autoAdvance = false`). Every case starts from the state its rule
 * ends in, and the control of a rule is the same step without the removal.
 */
@OptIn(ExperimentalTestApi::class)
abstract class ChildMotionTestBase {

    internal val probeCatalog = "urn:test:probe:1.0.0"
    internal val boxWidth = 40
    internal val boxHeight = 12

    /** What one composition of a `Probe` handed out. */
    internal class Capture(
        val serial: Int,
        val id: String,
        val text: String,
        val shownValue: String,
        val action: () -> Unit,
        val write: (String, JsonElement) -> Boolean,
        val update: ((String) -> Unit)?,
        val requester: FocusRequester,
        val call: JsonElement?,
    )

    internal class Recorder {
        val captures = mutableListOf<Capture>()
        val composed = mutableMapOf<String, Int>()
        val focused = mutableMapOf<Int, Boolean>()
        val composedSerials = mutableSetOf<Int>()
        val counter = mutableIntStateOf(0)
        var nextSerial = 0

        fun last(id: String): Capture = captures.last { it.id == id }

        fun composedCount(id: String): Int = composed[id] ?: 0
    }

    internal class RecordingTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()
        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) {
            sent += message
        }

        val actions: List<Action>
            get() = sent.filterIsInstance<Action>()

        val calls: List<CallAgentFunction>
            get() = sent.filterIsInstance<CallAgentFunction>()
    }

    /**
     * `Probe` draws a red box and records itself; `PCard` places its children in a plain Box and
     * provides no scope; `PCol` is a Column that provides its scope.
     */
    internal inner class ProbeRenderer(val rec: Recorder) : CatalogRenderer {
        override val catalogId: String = probeCatalog
        override val supportedComponentNames = setOf("Probe", "PCard", "PCol")

        override fun canRender(componentName: String) = true

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            when (node.component) {
                "PCard" -> Box { scope.RenderChildren(node, "children") }
                "PCol" ->
                    Column {
                        CompositionLocalProvider(
                            LocalColumnScope provides this,
                            LocalRowScope provides null,
                        ) {
                            scope.RenderChildren(node, "children")
                        }
                    }
                else -> ProbeBody(node, scope)
            }
        }

        @Composable
        internal fun ProbeBody(node: ComponentNode, scope: RenderScope) {
            val serial = remember { rec.nextSerial++ }
            // `width` sizes the box; `overflow` draws a blue strip beside it, outside its bounds.
            val width = (node["width"] as? JsonPrimitive)?.intOrNull ?: boxWidth
            val overflow = (node["overflow"] as? JsonPrimitive)?.booleanOrNull == true
            rec.counter.intValue
            val text = scope.string(node, "text").orEmpty()
            val binding = scope.bindValue(node, "value", TwoWayCodec.Text)
            // The call binding is read only once the test opens the gate, so a test chooses
            // whether the live placement or the copy makes the first read.
            val call =
                if (rec.counter.intValue > 0) node["call"]?.let { scope.resolveValue(it) } else null
            val source = scope.state.interactionSourceFor(node.id)
            val requester = remember { FocusRequester() }
            val action = scope.action(node, "onClick")
            rec.captures +=
                Capture(
                    serial,
                    node.id,
                    text,
                    binding.value,
                    action,
                    scope::writeScoped,
                    binding.update,
                    requester,
                    call,
                )
            DisposableEffect(serial) {
                rec.composed.merge(node.id, 1, Int::plus)
                rec.composedSerials += serial
                onDispose {
                    rec.composed.merge(node.id, -1, Int::plus)
                    rec.composedSerials -= serial
                }
            }
            Box(
                scope
                    .modifier(node, "modifier")
                    .testTag(node.id)
                    .size(width.dp, boxHeight.dp)
                    .drawBehind {
                        drawRect(Color.Red)
                        // Beside the box, outside its bounds: a clip on the child hides it.
                        if (overflow) {
                            drawRect(
                                Color.Blue,
                                topLeft = Offset(size.width, 0f),
                                size = Size(20f, size.height),
                            )
                        }
                    }
                    .focusRequester(requester)
                    .onFocusChanged { rec.focused[serial] = it.isFocused }
                    .clickable(interactionSource = source, indication = null) { action() }
            ) {
                BasicText(text)
            }
        }
    }

    internal fun node(id: String, component: String, vararg props: Pair<String, JsonElement>) =
        JsonObject(
            mapOf("id" to JsonPrimitive(id), "component" to JsonPrimitive(component)) + props
        )

    internal fun ids(vararg ids: String) = JsonArray(ids.map { JsonPrimitive(it) })

    internal fun column(id: String, vararg children: String) =
        node(id, "Column", "children" to ids(*children))

    internal fun row(id: String, vararg children: String) =
        node(id, "Row", "children" to ids(*children))

    internal fun templateColumn(id: String, componentId: String, path: String) =
        node(
            id,
            "Column",
            "children" to
                buildJsonObject {
                    put("componentId", componentId)
                    put("path", path)
                },
        )

    internal fun probe(id: String, vararg props: Pair<String, JsonElement>) =
        node(id, "Probe", "@catalogId" to JsonPrimitive(probeCatalog), *props)

    internal fun pcard(id: String, vararg children: String) =
        node(
            id,
            "PCard",
            "@catalogId" to JsonPrimitive(probeCatalog),
            "children" to ids(*children),
        )

    internal fun bound(path: String) = buildJsonObject { put("@path", path) }

    internal val clicked = buildJsonObject {
        put("event", buildJsonObject { put("name", "clicked") })
    }

    internal fun fade(millis: Int = 300, vararg more: MotionPreset) =
        MotionEnterExit(
            listOf(MotionPreset.Fade, *more),
            MotionTransition(duration = if (millis == 1000) "d1000" else "d300", easing = "linear"),
        )

    internal fun motion(
        enter: MotionEnterExit? = fade(),
        exit: MotionEnterExit? = fade(),
        components: Set<String> = setOf("Probe"),
    ) =
        ThemeMotion(
            durations =
                mapOf(
                    "d300" to MotionDurationToken(millis = 300),
                    "d1000" to MotionDurationToken(millis = 1000),
                ),
            components =
                components.associateWith { MotionComponentSpec(enter = enter, exit = exit) },
        )

    internal fun theme(motion: ThemeMotion?) = ThemeSpec(mode = ThemeMode.LIGHT, motion = motion)

    /** A surface, its probes and the transport; shown by [show]. */
    internal inner class Fixture(
        internal val theme: ThemeSpec?,
        components: List<JsonObject>,
        data: JsonObject = JsonObject(emptyMap()),
        validator: CompositeCatalogValidator? = null,
        catalog: String = ComposeFoundationRenderer.catalogId,
    ) {
        val rec = Recorder()
        val transport = RecordingTransport()
        val presses = mutableListOf<Interaction>()
        val renderer: CatalogRenderer
        val host: SurfaceHost?
        val state: SurfaceState
        var focusManager: FocusManager? = null

        init {
            val probes = ProbeRenderer(rec)
            renderer =
                if (validator != null) probes
                else CompositeCatalogRenderer.of(ComposeFoundationRenderer, probes)
            val create = CreateSurface("s", catalog, components = components, dataModel = data)
            if (validator != null) {
                host =
                    SurfaceHost(
                        transport = transport,
                        validator = validator,
                        hostTheme = theme,
                        coroutineScope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob()),
                    )
                host.apply(create)
                state = host.surfaces.getValue("s")
            } else {
                host = null
                state = SurfaceState("s", catalog, transport)
                state.apply(create)
                if (theme != null) state.updateTheme(theme)
            }
        }

        fun apply(message: A2uiMessage) = host?.apply(message) ?: state.apply(message)

        /** `createSurface` drops the theme of a state without a host, so it is set again. */
        fun create(components: List<JsonObject>) {
            apply(CreateSurface("s", ComposeFoundationRenderer.catalogId, components = components))
            if (host == null && theme != null) state.updateTheme(theme)
        }

        fun update(vararg components: JsonObject) =
            apply(UpdateComponents("s", components.toList()))

        fun write(path: String, value: JsonElement) = apply(UpdateDataModel("s", path, value))

        fun ComposeUiTest.show(listenTo: String? = null) {
            mainClock.autoAdvance = false
            setContent {
                focusManager = LocalFocusManager.current
                if (listenTo != null) {
                    val source = remember { state.interactionSourceFor(listenTo) }
                    LaunchedEffect(source) { source.interactions.collect { presses += it } }
                }
                SduiSurface(
                    state,
                    renderer,
                    errorComponent = { n, e -> throw AssertionError("render error in ${n.id}", e) },
                )
            }
            mainClock.advanceTimeBy(48)
        }
    }

    internal fun ComposeUiTest.advance(ms: Long) = mainClock.advanceTimeBy(ms)

    internal fun ComposeUiTest.bounds(tag: String, index: Int = 0): DpRect =
        onAllNodesWithTag(tag)[index].getBoundsInRoot()

    /** The alpha of the pixel at the centre of [bounds] in the current frame. */
    internal fun ComposeUiTest.alphaAt(bounds: DpRect): Float {
        val pixels = onRoot().captureToImage().toPixelMap()
        val x = ((bounds.left.value + bounds.right.value) / 2f).toInt()
        val y = ((bounds.top.value + bounds.bottom.value) / 2f).toInt()
        return pixels[x, y].alpha
    }

    /** The colour of the pixel at ([x], [y]) in the current frame. */
    internal fun ComposeUiTest.pixelAt(x: Int, y: Int): Color =
        onRoot().captureToImage().toPixelMap()[x, y]

    /**
     * How many pixels of the current frame are red and visible: one drawn probe is `boxWidth *
     * boxHeight`.
     */
    internal fun ComposeUiTest.redPixels(): Int {
        val pixels = onRoot().captureToImage().toPixelMap()
        var count = 0
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val c = pixels[x, y]
            if (c.alpha > 0.02f && c.red > c.green + 0.1f) count++
        }
        return count
    }

    internal val oneBox
        get() = boxWidth * boxHeight

    internal fun assertNear(expected: Float, actual: Float, delta: Float, message: String) =
        assertTrue(
            abs(expected - actual) <= delta,
            "$message: $actual, expected $expected ± $delta",
        )
}
