package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Applier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.State
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ThemeSpec
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// A headless composition of a real surface with a frame clock the test steps by hand, for the
// state-transition tests (RFC-0006 MOT-02). No layout and no drawing: a test reads what a probe
// component got from the accessors.

internal const val MOTION_CATALOG = "urn:test:motion:1.0.0"
internal const val MOTION_SURFACE = "motion"

private class MotionUnitApplier : Applier<Unit> {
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

/**
 * Renders `Col` as a column of its children and every other component through [body]; also the
 * catalog's resolver, with [colors] as its colour tokens.
 */
internal class MotionProbe(
    private val colors: Map<String, Color> = emptyMap(),
    override val catalogId: String = MOTION_CATALOG,
    private val body: @Composable (ComponentNode, RenderScope) -> Unit,
) : CatalogRenderer, ResourceResolver {
    override val supportedComponentNames: Set<String> = setOf("Col", "Btn")

    override fun canRender(componentName: String): Boolean = true

    @Composable
    override fun Render(node: ComponentNode, scope: RenderScope) {
        if (node.component == "Col") scope.RenderChildren(node, "children") else body(node, scope)
    }

    @Composable override fun resolveColor(token: String): Color = colors[token] ?: Color.Unspecified

    @Composable override fun resolveTypography(token: String): TextStyle = TextStyle.Default

    @Composable
    override fun resolveIcon(token: String): ImageVector =
        ImageVector.Builder("empty", Dp(0f), Dp(0f), 0f, 0f).build()
}

/** A duration scale a test can change while a run plays. */
internal class TestDurationScale(var factor: Float) : MotionDurationScale {
    override val scaleFactor: Float
        get() = factor
}

/** The surface under test and the means to step it. */
internal class MotionFrames(
    val state: SurfaceState,
    val composition: Composition,
    private val clock: BroadcastFrameClock,
    val durationScale: TestDurationScale,
) {
    private var originNanos = BASE_NANOS
    private var lastNanos = BASE_NANOS

    /**
     * Delivers pending writes, then one frame at [ms] milliseconds on the test's own timeline, and
     * lets the effects and collectors it woke run.
     */
    suspend fun frame(ms: Long) {
        Snapshot.sendApplyNotifications()
        repeat(5) { yield() }
        lastNanos = originNanos + ms * 1_000_000L
        clock.sendFrame(lastNanos)
        repeat(5) { yield() }
        Snapshot.sendApplyNotifications()
    }

    /**
     * The two frames after a change: the first recomposes the node and starts its run, the second
     * is the run's first frame, so its progress is 0 there and the test's time 0.
     */
    suspend fun begin() {
        originNanos = lastNanos + 1_000_000_000L
        frame(0)
        frame(0)
    }

    /** Lets the collectors and effects a write woke run, without a frame. */
    suspend fun settle() {
        Snapshot.sendApplyNotifications()
        repeat(10) { yield() }
    }

    private companion object {
        const val BASE_NANOS = 1_000_000_000_000L
    }
}

/**
 * Composes [state] with [renderer] and runs [block] with the frames under the test's control; the
 * duration scale is [scale].
 */
internal fun motionTest(
    state: SurfaceState,
    renderer: CatalogRenderer,
    scale: Float = 1f,
    platformReduced: State<Boolean>? = null,
    block: suspend MotionFrames.() -> Unit,
) = runBlocking {
    val clock = BroadcastFrameClock()
    val durationScale = TestDurationScale(scale)
    val recomposer = Recomposer(coroutineContext + clock + durationScale)
    val runner = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
    val composition = Composition(MotionUnitApplier(), recomposer)
    composition.setContent {
        CompositionLocalProvider(LocalPlatformReducedMotion provides platformReduced) {
            SduiSurface(state, renderer)
        }
    }
    try {
        MotionFrames(state, composition, clock, durationScale).apply {
            settle()
            block()
        }
    } finally {
        composition.dispose()
        recomposer.close()
        runner.cancel()
    }
}

/** A surface of a `Col` root over [nodes], with [theme]. */
internal fun motionSurface(
    theme: ThemeSpec?,
    nodes: List<JsonObject>,
    data: JsonObject = JsonObject(emptyMap()),
    catalogId: String = MOTION_CATALOG,
): SurfaceState {
    val root = buildJsonObject {
        put("id", "root")
        put("component", "Col")
        put(
            "children",
            buildJsonArray {
                nodes.forEach {
                    add(JsonPrimitive(it["id"]!!.let { id -> (id as JsonPrimitive).content }))
                }
            },
        )
    }
    val state = SurfaceState(MOTION_SURFACE, catalogId)
    state.apply(
        CreateSurface(
            MOTION_SURFACE,
            catalogId,
            components = listOf(root) + nodes,
            dataModel = data,
        )
    )
    if (theme != null) state.updateTheme(theme)
    return state
}

/** A `Btn` node whose `props` are [props]. */
internal fun btn(id: String, vararg props: Pair<String, JsonElement>): JsonObject =
    JsonObject(mapOf("id" to JsonPrimitive(id), "component" to JsonPrimitive("Btn")) + props)

internal fun jsonOp(type: String, vararg fields: Pair<String, JsonElement>): JsonObject =
    JsonObject(mapOf("type" to JsonPrimitive(type)) + fields)

internal fun pathOf(path: String): JsonObject = JsonObject(mapOf("@path" to JsonPrimitive(path)))

internal fun jsonArray(vararg elements: JsonElement): JsonArray = JsonArray(elements.toList())
