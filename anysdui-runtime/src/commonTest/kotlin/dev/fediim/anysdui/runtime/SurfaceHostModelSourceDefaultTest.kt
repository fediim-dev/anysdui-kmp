package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** #1733: both `SurfaceHost` constructors default to a deny-all model-source policy. */
class SurfaceHostModelSourceDefaultTest {

    private val catalogId = "urn:test:model-default"

    private class ModelRenderer(override val catalogId: String) : CatalogRenderer {
        override val supportedComponentNames: Set<String> = setOf("Model3D")

        @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
    }

    private val registrations =
        listOf(
            CatalogRegistration(
                ModelRenderer(catalogId),
                CatalogValidator.fromJsonString(
                    """{ "catalogId": "$catalogId", "components": {
                        "Model3D": { "type": "object", "properties": { "src": { "type": "string" } } }
                    } }"""
                ),
            )
        )

    private fun create(host: SurfaceHost, src: String) =
        host.apply(
            CreateSurface(
                "s",
                catalogId,
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "Model3D")
                            put("src", src)
                        }
                    ),
            )
        )

    @Test
    fun defaultRegistrationsHostRefusesAModel3DAtIngress() {
        val host = SurfaceHost(registrations)
        create(host, "https://models.example.com/t3-default.glb")

        assertTrue("s" !in host.surfaces)
        assertTrue(
            host.emittedErrors.any {
                it.toString().contains("no model origin is allowlisted, so every model source")
            }
        )
    }

    @Test
    fun controlAllowlistedPolicyAdmitsTheSameShape() {
        val host =
            SurfaceHost(
                registrations,
                modelSourcePolicy = ModelSourcePolicy(allowedOrigins = setOf("models.example.com")),
            )
        create(host, "https://models.example.com/t3-allow.glb")

        assertTrue("s" in host.surfaces)
    }

    @Test
    fun explicitNullIsTheNoGuardOptOut() {
        val host = SurfaceHost(registrations, modelSourcePolicy = null)
        create(host, "https://models.example.com/t3-null.glb")

        assertTrue("s" in host.surfaces)
    }

    @Test
    fun bothConstructorsDefaultToDenyAll() {
        assertEquals(ModelSourcePolicy(), SurfaceHost().modelSourcePolicy)
        assertEquals(ModelSourcePolicy(), SurfaceHost(registrations).modelSourcePolicy)
    }
}
