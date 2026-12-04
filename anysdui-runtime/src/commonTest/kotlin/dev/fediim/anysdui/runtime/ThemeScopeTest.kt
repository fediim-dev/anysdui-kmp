package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.graphics.Color
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.ColorToken
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ComponentOverrideSpec
import dev.fediim.anysdui.validation.ComponentStyleSpec
import dev.fediim.anysdui.validation.EffectiveComponentNode
import dev.fediim.anysdui.validation.MotionDurationToken
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeMotion
import dev.fediim.anysdui.validation.ThemeSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** #1290: [WithTheme] themes a component subtree apart from the surface. */
class ThemeScopeTest {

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

    /** [Invariant] Synchronous and coroutine-free, so it runs on every commonTest target. */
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

    private class Seen(
        val id: String,
        val text: String?,
        val effective: Boolean,
        val interactive: Boolean,
    )

    /** Records what each rendered node reads through its scope; a `Box` runs [boxBody]. */
    private class RecordingRenderer(
        val boxBody: @Composable (ComponentNode, RenderScope) -> Unit = { _, _ -> }
    ) : CatalogRenderer {
        override val catalogId: String = "urn:test:catalog:1.0.0"
        override val supportedCatalogIds: List<String> = listOf(catalogId)
        override val supportedComponentNames: Set<String> =
            setOf("Box", "Leaf", "DsButton", "DsCard")
        val seen = mutableListOf<Seen>()

        override fun canRender(componentName: String): Boolean = true

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            seen +=
                Seen(
                    node.id,
                    scope.string(node, "text"),
                    node is EffectiveComponentNode,
                    scope.interactionSource(node) != null,
                )
            if (node.component == "Box") boxBody(node, scope)
        }

        val ids: List<String>
            get() = seen.map { it.id }
    }

    private fun textDefault(component: String, text: String) =
        component to
            ComponentOverrideSpec(
                defaults = ComponentStyleSpec(properties = buildJsonObject { put("text", text) })
            )

    private fun component(id: String, type: String, block: JsonObjectBuilderBlock = {}) =
        buildJsonObject {
            put("id", id)
            put("component", type)
            block()
        }

    private val button = ComponentNode("b", "DsButton", buildJsonObject {})
    private val card = ComponentNode("c", "DsCard", buildJsonObject {})

    private fun bareState(): Pair<SurfaceState, RecordingRenderer> {
        val renderer = RecordingRenderer()
        return SurfaceState(surfaceId = "s", catalogId = renderer.catalogId) to renderer
    }

    /** The surface from [components] with [theme] set, and the scope to render it with. */
    private fun surface(
        renderer: RecordingRenderer,
        theme: ThemeSpec?,
        vararg components: JsonObject,
        dataModel: JsonObject? = null,
    ): RenderScope {
        val host = SurfaceHost()
        host.apply(CreateSurface("s1", components = components.toList(), dataModel = dataModel))
        val state = assertNotNull(host.getSurface("s1"), "surface: ${host.emittedErrors}")
        theme?.let(state::updateTheme)
        return RenderScope(state, renderer)
    }

    private fun renderRoot(scope: RenderScope) {
        composeOnce { RenderRoot(scope, scope.state.components.getValue("root")) }
    }

    @Test
    fun layerAppliesToComponentsRenderedThroughTheWrapperOnly() {
        var handed: RenderScope? = null
        var localScope: RenderScope? = null
        var localSpec: ThemeSpec? = null
        val renderer = RecordingRenderer { _, scope ->
            scope.RenderChild("out")
            val wrapper =
                ThemeSpec(
                    components =
                        mapOf(
                            "DsButton" to
                                ComponentOverrideSpec(
                                    defaults =
                                        ComponentStyleSpec(
                                            properties = buildJsonObject { put("text", "inner") }
                                        ),
                                    states =
                                        mapOf(
                                            "hovered" to
                                                ComponentStyleSpec(
                                                    properties =
                                                        buildJsonObject { put("text", "hover") }
                                                )
                                        ),
                                )
                        )
                )
            scope.WithTheme(wrapper) { themed ->
                handed = themed
                localScope = LocalRenderScope.current
                localSpec = LocalThemeSpec.current
                themed.RenderChild("in")
            }
        }
        val scope =
            surface(
                renderer,
                ThemeSpec(components = mapOf(textDefault("DsButton", "surface"))),
                component("root", "Box"),
                component("out", "DsButton"),
                component("in", "DsButton"),
            )

        renderRoot(scope)

        val out = renderer.seen.single { it.id == "out" }
        val inside = renderer.seen.single { it.id == "in" }
        assertEquals("surface", out.text)
        assertEquals("inner", inside.text)
        assertFalse(out.interactive)
        assertTrue(inside.interactive)
        assertSame(handed, localScope)
        assertSame(handed?.theme, localSpec)
    }

    @Test
    fun derivedScopesKeepTheLayer() {
        val (state, renderer) = bareState()
        state.updateTheme(ThemeSpec(components = mapOf(textDefault("DsButton", "surface"))))
        val themed =
            RenderScope(state, renderer)
                .withTheme(ThemeSpec(components = mapOf(textDefault("DsButton", "inner"))))
        val row = themed.withIndex(0, "/items/0")
        assertEquals("inner", row.string(row.resolveEffectiveNode(button), "text"))

        val rowsRenderer = RecordingRenderer { node, scope ->
            val wrapper = ThemeSpec(components = mapOf(textDefault("DsButton", "inner")))
            scope.WithTheme(wrapper) { it.RenderChildren(node, "rows") }
        }
        val scope =
            surface(
                rowsRenderer,
                ThemeSpec(components = mapOf(textDefault("DsButton", "surface"))),
                component("root", "Box") {
                    put(
                        "rows",
                        buildJsonObject {
                            put("componentId", "b")
                            put("path", "/items")
                        },
                    )
                },
                component("b", "DsButton"),
                dataModel =
                    buildJsonObject {
                        put(
                            "items",
                            buildJsonArray {
                                add(JsonPrimitive(1))
                                add(JsonPrimitive(2))
                            },
                        )
                    },
            )

        renderRoot(scope)

        val rows = rowsRenderer.seen.filter { it.id == "b" }
        assertEquals(listOf("inner", "inner"), rows.map { it.text })
    }

    @Test
    fun layerMergesOverALaterSurfaceTheme() {
        val (state, renderer) = bareState()
        val themed =
            RenderScope(state, renderer)
                .withTheme(ThemeSpec(components = mapOf(textDefault("DsCard", "card"))))

        state.updateTheme(ThemeSpec(components = mapOf(textDefault("DsButton", "surface"))))

        assertEquals("surface", themed.string(themed.resolveEffectiveNode(button), "text"))
        assertEquals("card", themed.string(themed.resolveEffectiveNode(card), "text"))
        val first = themed.theme
        assertSame(first, themed.theme)

        state.updateTheme(ThemeSpec(components = mapOf(textDefault("DsButton", "later"))))

        assertNotSame(first, themed.theme)
        assertEquals("later", themed.string(themed.resolveEffectiveNode(button), "text"))
        assertEquals("card", themed.string(themed.resolveEffectiveNode(card), "text"))
    }

    @Test
    fun innerLayerWins() {
        val (state, renderer) = bareState()
        val inner =
            RenderScope(state, renderer)
                .withTheme(ThemeSpec(components = mapOf(textDefault("DsButton", "outer"))))
                .withTheme(ThemeSpec(components = mapOf(textDefault("DsButton", "inner"))))

        assertEquals("inner", inner.string(inner.resolveEffectiveNode(button), "text"))
    }

    @Test
    fun wrapperMotionIsDropped() {
        val (state, renderer) = bareState()
        val surfaceMotion = ThemeMotion(durations = mapOf("a" to MotionDurationToken(100)))
        val otherMotion = ThemeMotion(durations = mapOf("b" to MotionDurationToken(200)))
        state.updateTheme(ThemeSpec(motion = surfaceMotion))
        val inner =
            RenderScope(state, renderer)
                .withTheme(
                    ThemeSpec(
                        components = mapOf(textDefault("DsButton", "inner")),
                        motion = ThemeMotion(durations = mapOf("w" to MotionDurationToken(300))),
                    )
                )

        assertEquals(surfaceMotion, inner.theme?.motion)

        state.updateTheme(ThemeSpec(motion = otherMotion))
        assertEquals(otherMotion, inner.theme?.motion)

        state.updateTheme(ThemeSpec())
        assertNull(inner.theme?.motion)
    }

    @Test
    fun wrapperModeIsProvidedAsLocalThemeMode() {
        fun modeInside(
            surfaceMode: ThemeMode,
            wrapper: ThemeMode,
            nested: ThemeMode? = null,
        ): ThemeMode {
            val (state, renderer) = bareState()
            state.updateTheme(ThemeSpec(mode = surfaceMode))
            var result: ThemeMode? = null
            composeOnce {
                RenderScope(state, renderer).WithTheme(ThemeSpec(mode = wrapper)) { themed ->
                    if (nested == null) {
                        result = LocalThemeMode.current
                    } else {
                        themed.WithTheme(ThemeSpec(mode = nested)) {
                            result = LocalThemeMode.current
                        }
                    }
                }
            }
            return assertNotNull(result)
        }

        assertEquals(ThemeMode.DARK, modeInside(ThemeMode.LIGHT, ThemeMode.DARK))
        assertEquals(ThemeMode.DARK, modeInside(ThemeMode.DARK, ThemeMode.SYSTEM))
        assertEquals(ThemeMode.LIGHT, modeInside(ThemeMode.LIGHT, ThemeMode.SYSTEM))
        assertEquals(
            ThemeMode.DARK,
            modeInside(ThemeMode.LIGHT, ThemeMode.DARK, nested = ThemeMode.SYSTEM),
        )
    }

    @Test
    fun messageColoursUseTheWrapperMode() {
        val (state, renderer) = bareState()
        state.updateTheme(
            ThemeSpec(
                mode = ThemeMode.LIGHT,
                colors =
                    mapOf(
                        "warning" to ColorToken(light = "#FF111111", dark = "#FF222222"),
                        "error" to ColorToken(light = "#FF333333", dark = "#FF444444"),
                    ),
            )
        )
        val scope = RenderScope(state, renderer)
        val seen = mutableMapOf<String, Color>()

        composeOnce {
            seen["outerWarning"] = scope.warningMessageColor()
            seen["outerError"] = scope.errorMessageColor()
            scope.WithTheme(ThemeSpec(mode = ThemeMode.DARK)) {
                seen["innerWarning"] = it.warningMessageColor()
                seen["innerError"] = it.errorMessageColor()
            }
        }

        assertEquals(Color(0xFF111111), seen["outerWarning"])
        assertEquals(Color(0xFF333333), seen["outerError"])
        assertEquals(Color(0xFF222222), seen["innerWarning"])
        assertEquals(Color(0xFF444444), seen["innerError"])
    }

    private fun slotRun(surfaceBoxChildren: String?, nested: Boolean): RecordingRenderer {
        val wrapper =
            ThemeSpec(
                components =
                    mapOf(
                        "Box" to
                            ComponentOverrideSpec(
                                defaults =
                                    ComponentStyleSpec(
                                        properties =
                                            buildJsonObject {
                                                put(
                                                    "children",
                                                    buildJsonArray { add(JsonPrimitive("decoy")) },
                                                )
                                            }
                                    )
                            )
                    )
            )
        val renderer = RecordingRenderer { node, scope ->
            scope.WithTheme(wrapper) { themed ->
                if (nested) {
                    themed.WithTheme(wrapper) { it.RenderChildren(node, "children") }
                } else {
                    themed.RenderChildren(node, "children")
                }
            }
        }
        val surfaceTheme =
            if (surfaceBoxChildren == null) {
                ThemeSpec(components = mapOf(textDefault("Leaf", "leaf")))
            } else {
                ThemeSpec(
                    components =
                        mapOf(
                            "Box" to
                                ComponentOverrideSpec(
                                    defaults =
                                        ComponentStyleSpec(
                                            properties =
                                                buildJsonObject {
                                                    put(
                                                        "children",
                                                        buildJsonArray {
                                                            add(JsonPrimitive(surfaceBoxChildren))
                                                        },
                                                    )
                                                }
                                        )
                                )
                        )
                )
            }
        renderRoot(
            surface(
                renderer,
                surfaceTheme,
                component("root", "Box"),
                component("kid", "Leaf"),
                component("decoy", "Leaf"),
            )
        )
        return renderer
    }

    @Test
    fun wrapperNeverAppliesToTheCallingNodesSlot() {
        val raw = slotRun(surfaceBoxChildren = null, nested = false)
        assertFalse(raw.seen.single { it.id == "root" }.effective)
        assertEquals(listOf("root"), raw.ids)

        val effective = slotRun(surfaceBoxChildren = "kid", nested = false)
        assertTrue(effective.seen.single { it.id == "root" }.effective)
        assertEquals(listOf("root", "kid"), effective.ids)

        val nested = slotRun(surfaceBoxChildren = "kid", nested = true)
        assertEquals(listOf("root", "kid"), nested.ids)
    }
}

private typealias JsonObjectBuilderBlock = kotlinx.serialization.json.JsonObjectBuilder.() -> Unit
