package dev.fediim.anysdui.runtime

import androidx.compose.runtime.*
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.ComponentNode
import kotlin.test.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*

class CompositeCatalogRendererTest {

    private val catalogB = "urn:anysdui:catalog-b:1.0.0"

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

    private fun runComposeTest(block: @Composable () -> Unit) = runBlocking {
        val recomposer = Recomposer(coroutineContext)
        val composition =
            Composition(
                applier = UnitApplier(),
                parent = recomposer,
            )
        val job = launch {
            recomposer.runRecomposeAndApplyChanges()
        }
        composition.setContent(block)
        recomposer.close()
        recomposer.join()
        job.cancel()
    }

    private class CatalogARenderer : CatalogRenderer {
        override val catalogId = "urn:anysdui:catalog-a:1.0.0"
        override val supportedComponentNames = setOf("CatAText", "CatAList", "CollidingButton")
        val rendered = mutableListOf<String>()

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            rendered.add(node.component)
            if (node.component == "CatAList") {
                scope.RenderChildren(node, "children")
            }
        }
    }

    private class CatalogBRenderer : CatalogRenderer {
        override val catalogId = "urn:anysdui:catalog-b:1.0.0"
        override val supportedComponentNames = setOf("CatBButton", "CatBCard", "CollidingButton")
        val rendered = mutableListOf<String>()
        val renderedTitles = mutableListOf<String>()

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            rendered.add(node.component)
            scope.string(node, "text")?.let { renderedTitles.add(it) }
        }
    }

    @Test
    fun testMultiCatalogMixingInOneTree() {
        val rendererA = CatalogARenderer()
        val rendererB = CatalogBRenderer()
        val composite = CompositeCatalogRenderer.of(rendererA, rendererB)

        val state = SurfaceState("surf_1", composite.catalogId)
        val compA = buildJsonObject {
            put("id", "a1")
            put("component", "CatAText")
        }
        val compB = buildJsonObject {
            put("id", "b1")
            put("component", "CatBButton")
            put("@catalogId", catalogB)
        }
        state.apply(CreateSurface("surf_1", composite.catalogId, components = listOf(compA, compB)))

        val scope = RenderScope(state, composite)
        runComposeTest {
            composite.Render(state.components["a1"]!!, scope)
            composite.Render(state.components["b1"]!!, scope)
        }

        assertEquals(listOf("CatAText"), rendererA.rendered)
        assertEquals(listOf("CatBButton"), rendererB.rendered)
    }

    @Test
    fun testCrossCatalogSlotNesting() {
        val rendererA = CatalogARenderer()
        val rendererB = CatalogBRenderer()
        val composite = CompositeCatalogRenderer.of(rendererA, rendererB)

        val state = SurfaceState("surf_1", composite.catalogId)
        val container = buildJsonObject {
            put("id", "list_1")
            put("component", "CatAList")
            put(
                "children",
                buildJsonArray {
                    add(JsonPrimitive("btn_b"))
                },
            )
        }
        val childB = buildJsonObject {
            put("id", "btn_b")
            put("component", "CatBButton")
            put("@catalogId", catalogB)
        }
        state.apply(
            CreateSurface("surf_1", composite.catalogId, components = listOf(container, childB))
        )

        val scope = RenderScope(state, composite)
        runComposeTest {
            composite.Render(state.components["list_1"]!!, scope)
        }

        assertEquals(listOf("CatAList"), rendererA.rendered)
        assertEquals(listOf("CatBButton"), rendererB.rendered)
    }

    @Test
    fun testDynamicListTemplateCrossCatalog() {
        val rendererA = CatalogARenderer()
        val rendererB = CatalogBRenderer()
        val composite = CompositeCatalogRenderer.of(rendererA, rendererB)

        val state = SurfaceState("surf_1", composite.catalogId)

        val container = buildJsonObject {
            put("id", "list_1")
            put("component", "CatAList")
            put(
                "children",
                buildJsonObject {
                    put("componentId", "tpl_b")
                    put("path", "/items")
                },
            )
        }
        val templateB = buildJsonObject {
            put("id", "tpl_b")
            put("component", "CatBButton")
            put("@catalogId", catalogB)
            put(
                "text",
                buildJsonObject {
                    put("@path", "title")
                },
            )
        }
        state.apply(
            CreateSurface("surf_1", composite.catalogId, components = listOf(container, templateB))
        )

        state.dataModel["/items"] = buildJsonArray {
            add(buildJsonObject { put("title", "Item 0") })
            add(buildJsonObject { put("title", "Item 1") })
        }

        val scope = RenderScope(state, composite)
        runComposeTest {
            composite.Render(state.components["list_1"]!!, scope)
        }

        assertEquals(listOf("CatAList"), rendererA.rendered)
        // Two dynamic items rendered from template B
        assertEquals(listOf("CatBButton", "CatBButton"), rendererB.rendered)
        assertEquals(listOf("Item 0", "Item 1"), rendererB.renderedTitles)
    }

    @Test
    fun testSameNameRendersPerCatalogId() {
        val rendererA = CatalogARenderer()
        val rendererB = CatalogBRenderer()
        val composite = CompositeCatalogRenderer.of(rendererA, rendererB)

        val state = SurfaceState("surf_1", composite.catalogId)
        val defaultNode = buildJsonObject {
            put("id", "c1")
            put("component", "CollidingButton")
        }
        val explicitB = buildJsonObject {
            put("id", "c2")
            put("component", "CollidingButton")
            put("@catalogId", catalogB)
        }
        state.apply(
            CreateSurface(
                "surf_1",
                composite.catalogId,
                components = listOf(defaultNode, explicitB),
            )
        )

        val scope = RenderScope(state, composite)
        runComposeTest {
            composite.Render(state.components["c1"]!!, scope)
            composite.Render(state.components["c2"]!!, scope)
        }

        assertEquals(
            listOf("CollidingButton"),
            rendererA.rendered,
            "the surface default renders the bare node",
        )
        assertEquals(
            listOf("CollidingButton"),
            rendererB.rendered,
            "the explicit catalogId renders through B",
        )
    }

    @Test
    fun testDuplicateCatalogIdsAreRejected() {
        assertFailsWith<IllegalArgumentException> {
            CompositeCatalogRenderer.of(CatalogARenderer(), CatalogARenderer())
        }
    }

    private fun rendersUnknown(node: JsonObject, surfaceDefault: String?): Boolean {
        val rendererA = CatalogARenderer()
        val rendererB = CatalogBRenderer()
        val composite = CompositeCatalogRenderer.of(rendererA, rendererB)
        val state = SurfaceState("surf_1", surfaceDefault)
        state.apply(CreateSurface("surf_1", surfaceDefault, components = listOf(node)))
        var unknownRendered = false
        val scope = RenderScope(state, composite, unknownComponent = { unknownRendered = true })
        runComposeTest { composite.Render(state.components.values.single(), scope) }
        assertTrue(rendererA.rendered.isEmpty() && rendererB.rendered.isEmpty())
        return unknownRendered
    }

    @Test
    fun testUnresolvableExplicitCatalogIdRendersUnknown() {
        val node = buildJsonObject {
            put("id", "x")
            put("component", "CatAText")
            put("@catalogId", "urn:unheld")
        }
        assertTrue(rendersUnknown(node, "urn:anysdui:catalog-a:1.0.0"))
    }

    @Test
    fun testMissingDefaultRendersUnknown() {
        val node = buildJsonObject {
            put("id", "x")
            put("component", "CatAText")
        }
        assertTrue(rendersUnknown(node, null))
    }

    @Test
    fun testNodeOutsideItsResolvedCatalogRendersUnknown() {
        val node = buildJsonObject {
            put("id", "x")
            put("component", "CatBButton")
        }
        assertTrue(
            rendersUnknown(node, "urn:anysdui:catalog-a:1.0.0"),
            "no fallback to the catalog declaring the name",
        )
    }

    @Test
    fun testUnownedComponentRendersUnknown() {
        val rendererA = CatalogARenderer()
        val composite = CompositeCatalogRenderer.of(rendererA)

        val state = SurfaceState("surf_1", composite.catalogId)
        val unknownNode = buildJsonObject {
            put("id", "u1")
            put("component", "UnknownWidget")
        }
        state.apply(CreateSurface("surf_1", composite.catalogId, components = listOf(unknownNode)))

        var unknownRendered = false
        val scope =
            RenderScope(
                state,
                composite,
                unknownComponent = { unknownRendered = true },
            )
        assertFalse(composite.canRender("UnknownWidget"))
        runComposeTest {
            composite.Render(state.components["u1"]!!, scope)
        }
        assertTrue(unknownRendered)
    }

    @Test
    fun testCatalogIdRealUrnNoComma() {
        val rendererA = CatalogARenderer()
        val rendererB = CatalogBRenderer()
        val composite = CompositeCatalogRenderer.of(rendererA, rendererB)

        assertEquals("urn:anysdui:catalog-a:1.0.0", composite.catalogId)
        assertFalse(composite.catalogId.contains(","))
        assertEquals(
            listOf("urn:anysdui:catalog-a:1.0.0", "urn:anysdui:catalog-b:1.0.0"),
            composite.supportedCatalogIds,
        )
        assertEquals(
            setOf("CatAText", "CatAList", "CatBButton", "CatBCard", "CollidingButton"),
            composite.supportedComponentNames,
        )
    }

    @Test
    fun testDefensiveCopy() {
        val rendererA = CatalogARenderer()
        val rendererB = CatalogBRenderer()
        val mutableList = mutableListOf<CatalogRenderer>(rendererA)
        val composite = CompositeCatalogRenderer(mutableList)

        mutableList.add(rendererB)
        // Composite must still have only rendererA
        assertEquals(1, composite.renderers.size)
        assertFalse(composite.canRender("CatBButton"))
    }
}
