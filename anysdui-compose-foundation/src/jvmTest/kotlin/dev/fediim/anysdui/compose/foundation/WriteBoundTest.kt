package dev.fediim.anysdui.compose.foundation

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceState
import dev.fediim.anysdui.validation.ComponentNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #606: the write `ChoicePicker` and `DateTimeInput` make for their `value` takes only a string
 * `path` as a binding.
 */
class WriteBoundTest {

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

    private class ScopeCapture : CatalogRenderer {
        var scope: RenderScope? = null
        override val catalogId: String = CATALOG_ID
        override val supportedComponentNames: Set<String> = setOf("Input")

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            this.scope = scope
        }
    }

    /** A scope of a composed surface: `RenderScope` cannot be constructed outside the runtime. */
    private fun scope(): RenderScope {
        val state = SurfaceState("s", CATALOG_ID)
        state.apply(
            CreateSurface(
                "s",
                CATALOG_ID,
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "Input")
                        }
                    ),
            )
        )
        val renderer = ScopeCapture()
        val recomposer = Recomposer(Dispatchers.Unconfined)
        val composition = Composition(UnitApplier(), recomposer)
        try {
            composition.setContent { SduiSurface(state, renderer) }
        } finally {
            composition.dispose()
            recomposer.cancel()
        }
        return assertNotNull(renderer.scope, "the surface did not render")
    }

    @Test
    fun onlyAStringPathIsWrittenTo() {
        val scope = scope()
        val notBindings: List<JsonElement?> =
            listOf(
                buildJsonObject { put("@path", 5) },
                buildJsonObject { put("@path", true) },
                JsonPrimitive("/literal"),
                null,
            )
        for (binding in notBindings) assertFalse(
            scope.writeBound(binding, JsonPrimitive("picked")),
            "wrote for $binding",
        )
        assertEquals(
            buildJsonObject {},
            scope.state.dataModel.root,
            "nothing may be stored at /5, /true or /literal",
        )

        assertTrue(
            scope.writeBound(buildJsonObject { put("@path", "/sel") }, JsonPrimitive("picked"))
        )
        assertEquals(JsonPrimitive("picked"), scope.state.dataModel["/sel"])
    }

    private companion object {
        const val CATALOG_ID = "urn:test:foundation-write:1.0.0"
    }
}
