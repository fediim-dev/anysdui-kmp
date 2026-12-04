package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.ComponentNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Covers how a surface acquires a [ResourceResolver] and how colliding tokens resolve (issue #221).
 *
 * The catalog-specific half — that a real generated renderer resolves its own tokens — lives in
 * `sample-designsystem`, which is the only module that can see a generated renderer.
 */
class ResourceResolverWiringTest {

    private class UnitApplier : Applier<Unit> {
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

    private fun composeOnce(block: @Composable () -> Unit) {
        val recomposer = Recomposer(Dispatchers.Unconfined)
        val composition = Composition(applier = UnitApplier(), parent = recomposer)
        try {
            composition.setContent(block)
        } finally {
            composition.dispose()
            recomposer.cancel()
        }
    }

    private val emptyIcon: ImageVector =
        ImageVector.Builder(
                name = "empty",
                defaultWidth = Dp(0f),
                defaultHeight = Dp(0f),
                viewportWidth = 0f,
                viewportHeight = 0f,
            )
            .build()

    /** A renderer that also resolves the tokens it declares, exactly as generated renderers do. */
    private open inner class FakeCatalog(
        override val catalogId: String,
        private val tokens: Map<String, Color>,
        val componentNames: Set<String> = setOf("DsText"),
    ) : CatalogRenderer, ResourceResolver {
        val requested = mutableListOf<String>()
        override val supportedComponentNames: Set<String>
            get() = componentNames

        @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}

        @Composable
        override fun resolveColor(token: String): Color {
            requested.add(token)
            return tokens[token] ?: Color.Unspecified
        }

        @Composable override fun resolveTypography(token: String): TextStyle = TextStyle.Default

        @Composable override fun resolveIcon(token: String): ImageVector = emptyIcon
    }

    /** A catalog with no theme tokens — the `compose-3d` shape. */
    private inner class ThemelessCatalog : CatalogRenderer {
        override val catalogId = "urn:anysdui:themeless:1.0.0"
        override val supportedComponentNames = setOf("Model3D")

        @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
    }

    @Test
    fun testARendererThatResolvesIsUsedDirectly() {
        val catalog = FakeCatalog("urn:a", mapOf("primary" to Color.Red))
        assertSame(catalog, resolverFor(catalog))
    }

    @Test
    fun testARendererWithoutTokensYieldsNoResolver() {
        assertNull(
            resolverFor(ThemelessCatalog()),
            "a catalog with no tokens must not claim to resolve any",
        )
    }

    @Test
    fun testCompositeOfOneUnwrapsRatherThanNesting() {
        val catalog = FakeCatalog("urn:a", mapOf("primary" to Color.Red))
        val composite = CompositeCatalogRenderer(listOf(catalog, ThemelessCatalog()))
        assertSame(catalog, resolverFor(composite), "a single resolving delegate needs no walk")
    }

    @Test
    fun testFirstRegisteredCatalogWinsACollidingToken() {
        val first = FakeCatalog("urn:a", mapOf("primary" to Color.Red), setOf("A"))
        val second =
            FakeCatalog(
                "urn:b",
                mapOf("primary" to Color.Blue, "accent" to Color.Green),
                setOf("B"),
            )
        val resolver = resolverFor(CompositeCatalogRenderer(listOf(first, second)))
        assertTrue(resolver is CompositeResourceResolver)

        var collided: Color? = null
        var onlySecond: Color? = null
        composeOnce {
            collided = resolver.resolveColor("primary")
            onlySecond = resolver.resolveColor("accent")
        }

        assertEquals(Color.Red, collided, "first-registered must win for colliding resource names")
        assertEquals(
            Color.Green,
            onlySecond,
            "a token only the second catalog declares must still resolve",
        )
    }

    @Test
    fun testUnknownTokenDegradesAcrossEveryDelegate() {
        val first = FakeCatalog("urn:a", mapOf("primary" to Color.Red), setOf("A"))
        val second = FakeCatalog("urn:b", mapOf("accent" to Color.Green), setOf("B"))
        val resolver = resolverFor(CompositeCatalogRenderer(listOf(first, second)))!!

        var resolved: Color? = null
        composeOnce { resolved = resolver.resolveColor("noSuchToken") }

        assertEquals(Color.Unspecified, resolved, "an unknown token degrades, never throws")
        assertTrue(
            first.requested.contains("noSuchToken") && second.requested.contains("noSuchToken")
        )
    }

    @Test
    fun testModifierBackgroundTokenReachesTheResolver() {
        val catalog = FakeCatalog("urn:a", mapOf("primary" to Color.Red))
        val state = SurfaceState("surf_res", "urn:a")
        state.apply(
            CreateSurface(
                "surf_res",
                "urn:a",
                components =
                    listOf(
                        Json.parseToJsonElement(
                            """
                            { "id": "root", "component": "DsText", "text": "x",
                              "modifier": [ { "type": "background", "color": { "type": "color", "value": "primary" } } ] }
                            """
                                .trimIndent()
                        ) as JsonObject
                    ),
            )
        )
        val node = state.components["root"]!!
        val scope = RenderScope(state, catalog, resolverFor(catalog))

        composeOnce { scope.modifier(node, "modifier") }

        // Asserting the resolver was consulted, rather than introspecting the Modifier chain:
        // Modifier.background's element is internal to compose-foundation, and the headless
        // applier never lays out or draws, so the returned Color is the observable outcome.
        assertEquals(
            listOf("primary"),
            catalog.requested,
            "the background op must resolve its token",
        )
    }
}
