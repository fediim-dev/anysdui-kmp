package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemePolicy
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.checkThemeSpec
import dev.fediim.anysdui.validation.decodeThemeSpec
import dev.fediim.anysdui.validation.echoedId
import kotlinx.serialization.json.JsonObject

/**
 * A theme laid over the surface's for one subtree ([RenderScope.WithTheme]); [spec] is every layer
 * around the subtree merged outermost first, without `motion`.
 *
 * [Invariant] [depth] counts the layers up to and including this one. [Invariant] [over] returns
 * the same instance while the surface theme is the same instance.
 */
internal class ThemeLayer(val spec: ThemeSpec, val depth: Int = 1) {
    private var cached: Pair<ThemeSpec?, ThemeSpec>? = null

    fun over(surface: ThemeSpec?): ThemeSpec {
        cached?.let { (base, merged) -> if (base === surface) return merged }
        val merged = surface?.mergeWith(spec) ?: spec
        cached = surface to merged
        return merged
    }
}

/**
 * This scope with [theme] merged over its own ([ThemeSpec.mergeWith]), for every scope derived from
 * the result.
 *
 * [Invariant] [theme]'s `motion` is dropped: motion stays the surface's.
 */
internal fun RenderScope.withTheme(
    theme: ThemeSpec,
    layers: ThemeLayerCache? = null,
): RenderScope {
    val newLayer = {
        val layer = theme.copy(motion = null)
        ThemeLayer(
            themeLayer?.spec?.mergeWith(layer) ?: layer,
            (themeLayer?.depth ?: 0) + 1,
        )
    }
    return RenderScope(
        state,
        renderer,
        resourceResolver,
        pathPrefix,
        index,
        unknownComponent,
        errorComponent,
        budget,
        missingComponent,
        actionInterceptors,
        loadingComponent,
        readerSlot,
        leaving,
        layers?.layerFor(themeLayer, newLayer) ?: newLayer(),
        this.callerScope ?: this,
    )
}

/**
 * Renders [content] with a scope whose components resolve against [theme] merged over this scope's
 * theme: its tokens, its component defaults, variants and states, and its mode. A container
 * component wraps its children in it to theme them apart from the rest of the surface.
 *
 * [Invariant] [content] receives that scope, and it is [LocalRenderScope] inside [content];
 * children must be rendered through it (`it.RenderChild`, `it.RenderChildren`). [Invariant] The
 * wrapper never applies to the calling node: `themed.RenderChildren(node, prop)` reads `prop` under
 * the theme [node] was placed under. [Invariant] A KSP-generated renderer's slot lambda renders
 * through [LocalRenderScope] (else its own scope), so a generated container's children get the
 * wrapper. [Anti-Pattern] A hand-written renderer's pre-bound outer scope renders children with the
 * outer scope, so only token lookups change for them. [Anti-Pattern] Reading the calling node's own
 * properties through the handed scope or any scope derived from it (`themed.string(node, ...)`,
 * `themed.withIndex(i)`, `themed.withActionInterceptor`): they apply the wrapper; use the outer
 * scope. [Invariant] [LocalThemeSpec] and [LocalThemeMode] inside [content] are the handed scope's
 * theme and mode. [Invariant] [theme]'s `mode` applies unless it is `system`, which keeps the
 * enclosing mode. [Invariant] Motion (`motion`) is always the surface's. [Invariant] Nests: an
 * inner [theme] merges over the outer ones. [Anti-Pattern] A theme taken from agent input without
 * [checkComponentTheme]: the surface's own theme is checked ([SurfaceHost]); this one is not.
 * [Anti-Pattern] A new [theme] instance on every recomposition: each makes a new scope, so nothing
 * below is skipped.
 */
@Composable
public fun RenderScope.WithTheme(theme: ThemeSpec, content: @Composable (RenderScope) -> Unit) {
    WithThemeLayers(theme, null, content)
}

@Composable
internal fun RenderScope.WithThemeLayers(
    theme: ThemeSpec,
    layers: ThemeLayerCache?,
    content: @Composable (RenderScope) -> Unit,
) {
    val themed = remember(this, theme) { withTheme(theme, layers) }
    CompositionLocalProvider(
        LocalRenderScope provides themed,
        LocalThemeSpec provides themed.theme,
        LocalThemeMode provides themed.themeMode(),
    ) {
        content(themed)
    }
}

/**
 * The mode this scope resolves colours in: the innermost [RenderScope.WithTheme] mode that is not
 * `system`, else the surface's ([composedThemeMode]).
 */
@Composable
internal fun RenderScope.themeMode(): ThemeMode =
    themeLayer?.spec?.mode?.takeIf { it != ThemeMode.SYSTEM } ?: state.composedThemeMode()

/**
 * The verdict of [checkComponentTheme]: the [theme] that may apply, or the [refusal] that says why
 * none does.
 *
 * [Invariant] Exactly one of [theme] and [refusal] is non-null.
 */
@AnysduiInternalApi
public class ComponentThemeCheck(public val theme: ThemeSpec?, public val refusal: String?)

/**
 * Checks a theme an agent sent inside a component (`ThemeScope.theme`) as the `createSurface` theme
 * is checked: nesting, then size against the host's `maxThemeChars`, then that it is an object,
 * then [checkThemeSpec], then [decodeThemeSpec]. A refusal names the first error and the error
 * count.
 *
 * [Invariant] Never throws. [Invariant] `HOST_ONLY` refuses every theme; `MERGE` and `AGENT_WINS`
 * both return it to be merged over the enclosing one. [Invariant] A theme whose only failing part
 * is `motion` is returned without `motion`, with no refusal.
 */
@AnysduiInternalApi
public fun RenderScope.checkComponentTheme(theme: JsonObject): ComponentThemeCheck {
    if ((state.host?.themePolicy ?: ThemePolicy.MERGE) == ThemePolicy.HOST_ONLY) {
        return ComponentThemeCheck(null, "the host's theme policy is HOST_ONLY")
    }
    val check =
        themeObjectCheck(theme, state.maxThemeChars, state.surfaceId, "/theme", "ThemeScope theme")
    val checked =
        check.theme
            ?: return ComponentThemeCheck(
                null,
                "${check.errors.firstOrNull()?.message ?: "invalid theme"} " +
                    "(at ${echoedId("/theme")}, ${check.errors.size} error(s))",
            )
    val spec =
        decodeThemeSpec(checked).getOrElse { _ ->
            return ComponentThemeCheck(null, "ThemeScope theme could not be decoded")
        }
    return ComponentThemeCheck(spec, null)
}

/**
 * The most ThemeScope layers one subtree holds; a ThemeScope inside that many refuses its theme.
 */
internal const val MAX_THEME_SCOPE_NESTING: Int = 8

/**
 * The most ThemeLayers built from agent themes a surface counts at once. A ThemeScope that would
 * build one more is refused like a failing theme.
 *
 * [Invariant] The count is of layers built by the entries currently cached
 * ([ThemeScopeEntry.layers]), including ones a cache evicted (a live scope may still hold them):
 * dropping or replacing an entry frees its budget, so a re-sent theme starts afresh; nothing else
 * resets it. Layers of host `WithTheme` do not count. A child shared by several parents puts one
 * ThemeScope under many enclosing layers that [ThemeLayerCache] cannot share, which this bounds.
 */
internal const val MAX_AGENT_THEME_LAYERS: Int = 64

/**
 * The layers one ThemeScope component made over each enclosing layer, so every template row of it
 * shares one merged [ThemeLayer] per enclosing layer.
 *
 * [Invariant] Compared by identity; holds at most [MAX_SLOTS] enclosing layers, oldest dropped.
 * Every layer it builds is counted in [SurfaceState.agentThemeLayers] until [release]d: an evicted
 * layer may still be held by a live scope, so eviction frees nothing.
 */
internal class ThemeLayerCache(private val owner: SurfaceState?) {
    private val slots = ArrayList<Pair<ThemeLayer?, ThemeLayer>>()
    private var built = 0

    fun holds(enclosing: ThemeLayer?): Boolean = slots.any { it.first === enclosing }

    fun layerFor(enclosing: ThemeLayer?, build: () -> ThemeLayer): ThemeLayer {
        slots
            .firstOrNull { it.first === enclosing }
            ?.let {
                return it.second
            }
        val layer = build()
        if (slots.size >= MAX_SLOTS) {
            slots.removeAt(0)
        }
        slots += enclosing to layer
        built++
        owner?.let { it.agentThemeLayers++ }
        return layer
    }

    /** Gives the budget of every layer held back to the surface. */
    fun release() {
        owner?.let { it.agentThemeLayers -= built }
        built = 0
        slots.clear()
    }

    private companion object {
        const val MAX_SLOTS = 4
    }
}

/** One ThemeScope component's `theme` as last checked: the verdict and the layers made from it. */
internal class ThemeScopeEntry(
    val theme: JsonObject,
    val check: ComponentThemeCheck,
    owner: SurfaceState?,
) {
    val layers = ThemeLayerCache(owner)
    var nestingReported = false
}

@OptIn(AnysduiInternalApi::class)
private fun RenderScope.themeScopeEntry(componentId: String?, theme: JsonObject): ThemeScopeEntry {
    val entries = state.themeScopeEntries
    if (componentId != null) {
        entries[componentId]
            ?.takeIf { it.theme === theme }
            ?.let {
                return it
            }
    }
    val check = checkComponentTheme(theme)
    check.refusal?.let {
        SduiDiagnostics.report(
            "AnySDUI: ThemeScope '${echoedId(componentId)}' theme not applied: $it"
        )
    }
    val entry = ThemeScopeEntry(theme, check, state)
    if (componentId != null) {
        if (entries.size >= state.components.size) {
            val gone = entries.keys.filter { it !in state.components }
            gone.forEach { entries.remove(it)?.layers?.release() }
        }
        entries.put(componentId, entry)?.layers?.release()
    }
    return entry
}

/**
 * Renders [content] under the agent theme [theme] of the ThemeScope component [componentId], or
 * under the enclosing theme when [theme] is refused.
 *
 * [Invariant] [theme] is checked ([checkComponentTheme]) once per surface and component for as long
 * as the same [JsonObject] instance is passed, however many template rows render it, and a refusal
 * reports one `SduiDiagnostics` message; a different instance is checked again. Every row shares
 * one [ThemeSpec] and one merged layer per enclosing layer. [Invariant] A theme inside
 * [MAX_THEME_SCOPE_NESTING] ThemeScope layers is refused with one message. [Invariant] [content]
 * gets this scope when the theme is refused. [Anti-Pattern] A null [componentId] on a surface
 * component: its check is not shared between rows.
 */
@AnysduiInternalApi
@Composable
public fun RenderScope.WithAgentTheme(
    theme: JsonObject,
    componentId: String?,
    content: @Composable (RenderScope) -> Unit,
) {
    val entry = remember(this, componentId, theme) { themeScopeEntry(componentId, theme) }
    val spec = entry.check.theme
    if (spec == null) {
        content(this)
    } else if ((themeLayer?.depth ?: 0) >= MAX_THEME_SCOPE_NESTING) {
        if (!entry.nestingReported) {
            entry.nestingReported = true
            SduiDiagnostics.report(
                "AnySDUI: ThemeScope '${echoedId(componentId)}' theme not applied: nested " +
                    "inside $MAX_THEME_SCOPE_NESTING ThemeScopes"
            )
        }
        content(this)
    } else if (
        !entry.layers.holds(themeLayer) && state.agentThemeLayers >= MAX_AGENT_THEME_LAYERS
    ) {
        if (!state.agentThemeLayerCapReported) {
            state.agentThemeLayerCapReported = true
            SduiDiagnostics.report(
                "AnySDUI: ThemeScope '${echoedId(componentId)}' theme not applied: the surface " +
                    "holds $MAX_AGENT_THEME_LAYERS ThemeScope layers"
            )
        }
        content(this)
    } else {
        WithThemeLayers(spec, entry.layers, content)
    }
}
