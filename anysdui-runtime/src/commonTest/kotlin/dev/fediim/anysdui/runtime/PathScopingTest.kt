package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.ComponentNode
import kotlin.test.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

class PathScopingTest {

    private class DummyRenderer : CatalogRenderer {
        override val catalogId = "urn:dummy:1.0"
        override val supportedComponentNames: Set<String> = emptySet()

        @androidx.compose.runtime.Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {}
    }

    @Test
    fun testGlobalAndScopedResolutions() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        state.dataModel["/global/value"] = JsonPrimitive("GlobalAda")
        state.dataModel["/items/0/value"] = JsonPrimitive("AdaAt0")
        state.dataModel["/value"] = JsonPrimitive("RootAda")

        // 1. Test global resolution (no prefix)
        val scopeGlobal = RenderScope(state, DummyRenderer())

        val valueJson1 = Json.parseToJsonElement("""{"@path": "/value"}""")
        val valueJsonGlobal = Json.parseToJsonElement("""{"@path": "/global/value"}""")

        assertEquals("RootAda", (scopeGlobal.resolveValue(valueJson1) as? JsonPrimitive)?.content)
        assertEquals(
            "GlobalAda",
            (scopeGlobal.resolveValue(valueJsonGlobal) as? JsonPrimitive)?.content,
        )

        // 2. Test scoped resolution (with prefix "/items/0")
        val scopeScoped = scopeGlobal.withPrefix("/items/0")
        // An absolute path is the root, not the item
        assertEquals("RootAda", (scopeScoped.resolveValue(valueJson1) as? JsonPrimitive)?.content)
        // A relative path is under the item
        val relativeJson = Json.parseToJsonElement("""{"@path": "value"}""")
        assertEquals("AdaAt0", (scopeScoped.resolveValue(relativeJson) as? JsonPrimitive)?.content)
        // Global path is absolute too
        assertEquals(
            "GlobalAda",
            (scopeScoped.resolveValue(valueJsonGlobal) as? JsonPrimitive)?.content,
        )

        // 3. Test nested scoping
        val scopeNested = scopeScoped.withPrefix("value")
        assertEquals("/items/0/value", scopeNested.pathPrefix)
    }

    @Test
    fun resolveScopedPathLeavesEveryPathUnchangedWithoutAPrefix() {
        val scope = RenderScope(SurfaceState("surf_1", "urn:catalog:1"), DummyRenderer())
        for (path in listOf("/x", "x", "/global/x", "")) {
            assertEquals(path, scope.resolveScopedPath(path))
        }
    }

    @Test
    fun resolveScopedPathPrefixesOnlyRelativePathsUnderAPrefix() {
        val scope =
            RenderScope(SurfaceState("surf_1", "urn:catalog:1"), DummyRenderer())
                .withPrefix("/items/0")
        assertEquals("/value", scope.resolveScopedPath("/value"))
        assertEquals("/global/x", scope.resolveScopedPath("/global/x"))
        assertEquals("/items/0/value", scope.resolveScopedPath("value"))
        assertEquals("/items/0", scope.resolveScopedPath(""))
    }
}
