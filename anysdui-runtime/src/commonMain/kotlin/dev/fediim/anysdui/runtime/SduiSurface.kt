package dev.fediim.anysdui.runtime

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.echoedId
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

private val EmptySurfaceFallbackStyle =
    TextStyle(
        color = Color(0xFF6B6B6B),
        fontSize = 13.sp,
    )

/**
 * Host composable displaying an active SDUI surface managed by [SurfaceHost].
 *
 * If [surfaceId] is specified, renders that surface; otherwise renders the first active surface in
 * [host].
 *
 * [Invariant] While an `openUrl` action of the surface awaits the user's confirmation, every
 * `SduiSurface` overload also shows a dialog naming the destination host; composing one surface
 * twice shows it twice.
 *
 * @param placeholder Optional composable rendered when the surface is absent or has no root, passed
 *   the reason message.
 * @param errorComponent Replaces the built-in node error placeholder; see the `SurfaceState`
 *   overload.
 * @param loadingComponent The loading slot; see the `SurfaceState` overload.
 * @throws IllegalArgumentException if its ordered catalog ids differ from [host].validator's.
 */
@Composable
public fun SduiSurface(
    host: SurfaceHost,
    surfaceId: String? = null,
    renderer: CatalogRenderer,
    placeholder: (@Composable (message: String) -> Unit)? = null,
    errorComponent: (@Composable (ComponentNode, Throwable) -> Unit)? = null,
    loadingComponent: (@Composable (componentId: String) -> Unit)? = null,
) {
    renderHostSurface(
        host,
        surfaceId,
        renderer,
        host.validator,
        placeholder,
        errorComponent,
        loadingComponent,
    )
}

/**
 * Displays an active SDUI surface using the [CatalogRenderer] registered on [host], updating when
 * catalogs are added via [SurfaceHost.addCatalog].
 *
 * @throws IllegalStateException if [host] was not configured with registrations.
 */
@Composable
public fun SduiSurface(
    host: SurfaceHost,
    surfaceId: String? = null,
) {
    val (renderer, snapshotValidator) =
        host.catalogs.observedPair()
            ?: error(
                "SurfaceHost was not configured with registrations; pass a renderer explicitly"
            )
    renderHostSurface(host, surfaceId, renderer, snapshotValidator)
}

@Composable
private fun renderHostSurface(
    host: SurfaceHost,
    surfaceId: String?,
    renderer: CatalogRenderer,
    hostValidator: dev.fediim.anysdui.validation.SduiValidator?,
    placeholder: (@Composable (message: String) -> Unit)? = null,
    errorComponent: (@Composable (ComponentNode, Throwable) -> Unit)? = null,
    loadingComponent: (@Composable (componentId: String) -> Unit)? = null,
) {
    val state = host.getSurface(surfaceId)
    if (state == null) {
        val msg = "Surface empty or loading..."
        if (placeholder != null) {
            placeholder(msg)
        } else {
            BasicText(msg, style = EmptySurfaceFallbackStyle)
        }
        return
    }
    CatalogRegistration.checkPrecedence(renderer, hostValidator)
    SduiSurface(state, renderer, placeholder, errorComponent, loadingComponent)
}

/**
 * Displays an active SDUI surface managed by [SurfaceHost] with multiple catalog renderers.
 *
 * Collapses single-element [renderers] directly or aggregates them via [CompositeCatalogRenderer].
 *
 * @throws IllegalArgumentException if [renderers] is empty or its ordered catalog ids differ from
 *   [host].validator's.
 */
@Composable
public fun SduiSurface(
    host: SurfaceHost,
    renderers: List<CatalogRenderer>,
    surfaceId: String? = null,
) {
    val renderer = resolveRenderer(renderers)
    CatalogRegistration.checkPrecedence(renderer, host.validator)
    SduiSurface(host = host, surfaceId = surfaceId, renderer = renderer)
}

/**
 * Displays an active SDUI surface managed by [SurfaceHost] with catalog registrations.
 *
 * Derives the effective renderer and asserts its ordered catalog ids match [host].validator's.
 *
 * @throws IllegalArgumentException if [registrations] is empty or their ordered catalog ids differ
 *   from [host].validator's.
 */
@Composable
@kotlin.jvm.JvmName("SduiSurfaceWithRegistrations")
public fun SduiSurface(
    host: SurfaceHost,
    registrations: List<CatalogRegistration<CatalogRenderer>>,
    surfaceId: String? = null,
) {
    val renderer = registrations.toRenderer()
    CatalogRegistration.checkPrecedence(renderer, host.validator)
    SduiSurface(host = host, surfaceId = surfaceId, renderer = renderer)
}

/**
 * Host composable displaying the SDUI screen layout from a specific [SurfaceState].
 *
 * Resolves the root component and initiates the rendering tree through the provided
 * [CatalogRenderer]. [Invariant] Provides [LocalRenderScope], [LocalComponentId], [LocalThemeSpec],
 * and [LocalThemeMode] down the composition hierarchy. [Invariant] [LocalThemeMode] is the
 * surface's mode (the `updateMode` override, else the theme's `mode`); only when that is `system`
 * does it take the [LocalThemeMode] a host provides around the surface, else the platform's dark
 * setting, so a host can show each of several surfaces in its own mode. [Invariant] Each call site
 * holds its own render budget for [state] ([SurfaceHost.MAX_RENDERED_COMPONENTS]). [Invariant]
 * Motion is reduced (RFC-0006 MD-6) when the theme has `motion` and the host's
 * [SurfaceHost.motionPolicy] is [MotionPolicy.REDUCED] or the platform's reduce-motion setting is
 * on; nothing a host, a catalog or an agent provides turns it off against the setting.
 *
 * [Invariant] The render budget lives as long as [state] is shown here: a new [renderer] instance
 * gets a new scope but the same budget, so swapping renderers never admits more placements.
 * [Invariant] A component that is not ready ([CatalogRenderer.isReady]) draws [loadingComponent] in
 * its place, or nothing without one. With a [loadingComponent], a child id that is not on the
 * surface draws it too, in place of the "Missing component reference" placeholder, for as long as
 * the child is absent. [Anti-Pattern] A trailing lambda: it binds to [loadingComponent], the last
 * parameter, not to [placeholder]. Name the argument. [Anti-Pattern] A new [errorComponent] or
 * [loadingComponent] instance on every recomposition: each makes a new scope, so nothing below is
 * skipped. Pass remembered lambdas.
 *
 * @param placeholder Optional composable rendered when the surface has no root, passed the reason
 *   message.
 * @param errorComponent Replaces the built-in node error placeholder
 *   ([RenderScope.RenderErrorComponent] for a node); the placeholder for a missing child id is not
 *   replaced.
 * @param loadingComponent The loading slot, passed the component id as the agent sent it (unbounded
 *   text).
 */
@Composable
public fun SduiSurface(
    state: SurfaceState,
    renderer: CatalogRenderer,
    placeholder: (@Composable (message: String) -> Unit)? = null,
    errorComponent: (@Composable (ComponentNode, Throwable) -> Unit)? = null,
    loadingComponent: (@Composable (componentId: String) -> Unit)? = null,
) {
    // Before the early returns: a pending link stays answerable while the surface has no root.
    state.pendingUrlHandOff?.let { UrlHandOffPrompt(state, it) }

    val rootId = state.rootComponentId
    if (rootId == null) {
        val msg = "Surface '${echoedId(state.surfaceId)}' has no root component defined."
        SduiDiagnostics.report("AnySDUI: $msg")
        if (placeholder != null) {
            placeholder(msg)
        } else {
            BasicText(msg, style = EmptySurfaceFallbackStyle)
        }
        return
    }

    val rootNode = state.components[rootId]
    if (rootNode == null) {
        val msg = "Root component id=${echoedId(rootId)} not found in active surface state."
        SduiDiagnostics.report("AnySDUI: $msg")
        if (placeholder != null) {
            placeholder(msg)
        } else {
            BasicText(msg, style = EmptySurfaceFallbackStyle)
        }
        return
    }

    val budget = remember(state) { RenderBudget(SurfaceHost.MAX_RENDERED_COMPONENTS) }
    val scope =
        remember(state, renderer, errorComponent, loadingComponent) {
            RenderScope(
                state,
                renderer,
                resolverFor(renderer),
                errorComponent = errorComponent,
                budget = budget,
                loadingComponent = loadingComponent,
            )
        }
    val currentTheme = state.theme
    val currentMode = state.composedThemeMode()
    // ponytail: one small group per surface, recomposed once per data write and only under a theme
    // that declares an enter or exit (L21). Upgrade: a snapshot apply observer, if a benchmark
    // shows the cost.
    if (state.theme?.motion.declaresChildMotion()) ShownDataRoot(state)

    // The platform reader is composed only under a motion theme, so any other theme adds no
    // listener.
    val reduced =
        currentTheme?.motion != null &&
            (state.host?.motionPolicy == MotionPolicy.REDUCED ||
                (LocalPlatformReducedMotion.current ?: platformReducedMotion()).value)

    androidx.compose.runtime.CompositionLocalProvider(
        LocalRenderScope provides scope,
        LocalThemeSpec provides currentTheme,
        LocalThemeMode provides currentMode,
        LocalReducedMotion provides reduced,
    ) {
        RenderRoot(scope, rootNode)
    }
}

/**
 * Records the data root as of the last applied frame in [SurfaceState.shownDataRoot], which the
 * inert copy of a leaving child reads (RFC-0006 §6.5).
 *
 * [Invariant] The record is a side effect, so it trails composition: a copy made in the pass that
 * removes its child reads the root of the frame before it.
 */
@Composable
private fun ShownDataRoot(state: SurfaceState) {
    val root = state.dataModel.root
    SideEffect { state.shownDataRoot = root }
}

/**
 * The clock that measures how long the `openUrl` confirmation prompt has been shown; a test
 * provides a `kotlin.time.TestTimeSource` around `SduiSurface` so it need not wait.
 *
 * [Invariant] "Open" ignores clicks for the same fixed span, measured on the provided source.
 * [Invariant] Read by `SduiSurface` itself, outside the components it renders: only code that
 * composes that `SduiSurface` can provide it, never a component the surface renders nor anything an
 * agent sends. [Anti-Pattern] Providing anything but a real-time clock outside tests: a source that
 * runs fast or jumps ahead shortens the guard against a double click in real time, down to none.
 */
public val LocalUrlHandOffTimeSource: ProvidableCompositionLocal<TimeSource> =
    staticCompositionLocalOf {
        TimeSource.Monotonic
    }

/**
 * The confirmation an `openUrl` hand-off waits for: shows [offer]'s destination host with "Cancel"
 * and "Open". Dismissing it is Cancel; only "Open" hands the URL to the platform.
 *
 * [Invariant] "Open" does nothing for the first [URL_HAND_OFF_ARMING] after the prompt appears,
 * measured on [LocalUrlHandOffTimeSource], so the second click of a double click on the component
 * underneath cannot confirm it.
 */
@Composable
private fun UrlHandOffPrompt(state: SurfaceState, offer: UrlHandOff) {
    val timeSource = LocalUrlHandOffTimeSource.current
    val shownAt = remember(offer, timeSource) { timeSource.markNow() }
    Dialog(onDismissRequest = { state.settleUrlHandOff(offer, confirmed = false) }) {
        Column(
            Modifier.background(Color.White, RoundedCornerShape(8.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            BasicText(offer.message, style = UrlHandOffPromptStyle)
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                for ((label, confirmed) in listOf("Cancel" to false, "Open" to true)) {
                    BasicText(
                        label,
                        Modifier.clickable(role = Role.Button) {
                                if (!confirmed || shownAt.elapsedNow() >= URL_HAND_OFF_ARMING)
                                    state.settleUrlHandOff(offer, confirmed)
                            }
                            .padding(8.dp),
                        style = UrlHandOffPromptStyle,
                    )
                }
            }
        }
    }
}

private val UrlHandOffPromptStyle = TextStyle(color = Color(0xFF1F1F1F), fontSize = 16.sp)

/** How long after it appears the prompt's "Open" ignores clicks. */
internal val URL_HAND_OFF_ARMING = 500.milliseconds

/**
 * Renders a surface's [rootNode] with [scope]'s renderer: the root half of [SduiSurface].
 *
 * [Invariant] Provides [LocalComponentId] and seeds [LocalRenderAncestors] with the root id, so a
 * reference cycle back to the root stops at its first repeat. [Invariant] The root takes the first
 * placement of [scope]'s render budget. [Invariant] A root its renderer reports not ready
 * ([CatalogRenderer.isReady]) draws the loading slot instead.
 */
@Composable
internal fun RenderRoot(scope: RenderScope, rootNode: ComponentNode) {
    if (!scope.budget.placementGranted()) return
    val placed = scope.placedFor(rootNode)
    androidx.compose.runtime.CompositionLocalProvider(
        LocalComponentId provides rootNode.id,
        LocalRenderAncestors provides setOf(rootNode.id),
        LocalRenderScope provides placed,
    ) {
        placed.RenderWhenReady(placed.resolveEffectiveNode(rootNode))
    }
}

/**
 * Displays the SDUI screen layout from a specific [SurfaceState] with multiple catalog renderers.
 *
 * Collapses single-element [renderers] directly or aggregates them via [CompositeCatalogRenderer].
 * Throws [IllegalArgumentException] if [renderers] is empty.
 */
@Composable
public fun SduiSurface(
    state: SurfaceState,
    renderers: List<CatalogRenderer>,
) {
    val renderer = resolveRenderer(renderers)
    SduiSurface(state = state, renderer = renderer)
}

/**
 * Displays the SDUI screen layout from a specific [SurfaceState] with catalog registrations.
 *
 * @throws IllegalArgumentException if [registrations] is empty.
 */
@Composable
@kotlin.jvm.JvmName("SduiSurfaceWithStateRegistrations")
public fun SduiSurface(
    state: SurfaceState,
    registrations: List<CatalogRegistration<CatalogRenderer>>,
) {
    val renderer = registrations.toRenderer()
    SduiSurface(state = state, renderer = renderer)
}

/**
 * Resolves a list of [CatalogRenderer] instances into a single effective renderer.
 *
 * If [renderers] contains one item, returns that item directly. If multiple items, returns a
 * [CompositeCatalogRenderer]. Throws [IllegalArgumentException] if [renderers] is empty.
 */
internal fun resolveRenderer(renderers: List<CatalogRenderer>): CatalogRenderer =
    when {
        renderers.isEmpty() -> throw IllegalArgumentException("renderers must not be empty")
        renderers.size == 1 -> renderers.first()
        else -> CompositeCatalogRenderer(renderers)
    }
