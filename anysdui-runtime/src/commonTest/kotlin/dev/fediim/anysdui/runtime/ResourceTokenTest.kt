package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.ComponentNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Pins `RenderScope.resourceToken`, which decodes the theme-resource references catalogs declare as
 * `ColorRef`, `TypographyRef` and `IconRef`.
 *
 * Before this existed, generated renderers read those properties with `RenderScope.string`, which
 * returns null for a JSON object. A conformant `{"type": "color", "value": "primary"}` therefore
 * never reached the token resolver and every such property silently fell back to its default.
 */
class ResourceTokenTest {

    private object StubRenderer : CatalogRenderer {
        override val catalogId: String = "urn:catalog:1"
        override val supportedComponentNames: Set<String> = setOf("DsCard")

        @Composable override fun Render(node: ComponentNode, scope: RenderScope) = Unit
    }

    private fun scopeWith(
        build: (kotlinx.serialization.json.JsonObjectBuilder).() -> Unit
    ): RenderScope {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        state.apply(
            CreateSurface(
                surfaceId = "surf_1",
                catalogId = "urn:catalog:1",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "DsCard")
                            build()
                        }
                    ),
                dataModel = buildJsonObject { put("brand", "accent") },
            )
        )
        return RenderScope(state = state, renderer = StubRenderer)
    }

    private fun node(scope: RenderScope): ComponentNode =
        scope.state.components["root"] ?: error("root component missing")

    @Test
    fun testResourceTokenReadsCatalogDeclaredReferenceObject() {
        val scope = scopeWith {
            put(
                "containerColor",
                buildJsonObject {
                    put("type", "color")
                    put("value", "primary")
                },
            )
        }
        assertEquals("primary", scope.resourceToken(node(scope), "containerColor"))
    }

    @Test
    fun testResourceTokenReadsBareTokenString() {
        val scope = scopeWith { put("containerColor", "primary") }
        assertEquals("primary", scope.resourceToken(node(scope), "containerColor"))
    }

    @Test
    fun testResourceTokenReadsHexLiteral() {
        val scope = scopeWith {
            put(
                "containerColor",
                buildJsonObject {
                    put("type", "color")
                    put("value", "#FF6750A4")
                },
            )
        }
        assertEquals("#FF6750A4", scope.resourceToken(node(scope), "containerColor"))
    }

    @Test
    fun testResourceTokenResolvesDataBinding() {
        val scope = scopeWith { put("containerColor", buildJsonObject { put("@path", "/brand") }) }
        assertEquals("accent", scope.resourceToken(node(scope), "containerColor"))
    }

    @Test
    fun testResourceTokenIsNullWhenAbsentOrShapeless() {
        val absent = scopeWith {}
        assertNull(absent.resourceToken(node(absent), "containerColor"))

        val malformed = scopeWith {
            put("containerColor", buildJsonObject { put("type", "color") })
        }
        assertNull(malformed.resourceToken(node(malformed), "containerColor"))
    }
}
