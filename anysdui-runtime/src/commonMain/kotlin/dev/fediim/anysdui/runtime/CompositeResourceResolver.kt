package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp

/**
 * Resolves theme tokens across the catalogs of a [CompositeCatalogRenderer].
 *
 * [Invariant] First-registered wins for a token several catalogs declare. Unlike components, which
 * [CompositeCatalogRenderer] resolves by `catalogId`, tokens have no per-catalog namespace yet.
 * [Invariant] Internal by design: the composition strategy is not part of the published surface, so
 * it can change when per-catalog token namespaces land without a breaking release. [Anti-Pattern]
 * Do not read "unspecified" as "absent". A catalog may legitimately declare a token whose value is
 * `Color.Unspecified` — `Material3Colors.unspecified` does — and this walk cannot distinguish that
 * from a token the catalog does not know. Both fall through to the next delegate.
 */
internal class CompositeResourceResolver(private val delegates: List<ResourceResolver>) :
    ResourceResolver {

    /**
     * [Anti-Pattern] Expect one diagnostic per delegate that does not know [token], because each
     * generated resolver reports before returning its fallback. Harmless, but it means an unknown
     * token is reported several times over, and again by the caller in `RenderScope`.
     */
    @Composable
    override fun resolveColor(token: String): Color {
        for (index in delegates.indices) {
            val candidate = delegates[index].resolveColor(token)
            if (candidate.isSpecified) return candidate
        }
        return Color.Unspecified
    }

    /** Unreachable today: nothing in the runtime resolves typography tokens. */
    @Composable
    override fun resolveTypography(token: String): TextStyle =
        delegates.firstOrNull()?.resolveTypography(token) ?: TextStyle.Default

    /** Unreachable today: nothing in the runtime resolves icon tokens. */
    @Composable
    override fun resolveIcon(token: String): ImageVector =
        delegates.firstOrNull()?.resolveIcon(token) ?: EmptyIcon

    private companion object {
        val EmptyIcon: ImageVector =
            ImageVector.Builder(
                    name = "empty",
                    defaultWidth = Dp(0f),
                    defaultHeight = Dp(0f),
                    viewportWidth = 0f,
                    viewportHeight = 0f,
                )
                .build()
    }
}

/**
 * Picks the [ResourceResolver] a surface should use for [renderer], or null when none can resolve.
 *
 * [Invariant] Generated renderers implement [ResourceResolver] when their catalog declares colour
 * tokens, so this is how a surface acquires one — no host configuration is involved, which is what
 * left every named colour token unresolved before this resolver existed.
 */
internal fun resolverFor(renderer: CatalogRenderer): ResourceResolver? =
    when (renderer) {
        is CompositeCatalogRenderer -> {
            val delegates = renderer.renderers.filterIsInstance<ResourceResolver>()
            when (delegates.size) {
                0 -> null
                1 -> delegates.single()
                else -> CompositeResourceResolver(delegates)
            }
        }
        is ResourceResolver -> renderer
        else -> null
    }
