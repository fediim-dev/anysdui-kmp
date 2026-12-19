package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ModelSourceVerdict
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Pins the `UpdateDataModel` boundary behind security finding S6. Maps to no #136 DoD item.
 *
 * `SurfaceHost.apply` does not validate `UpdateDataModel`, so a `src` bound through a pointer can
 * be set to anything after ingress. These tests assert that gap as current intended behaviour, and
 * that the value reaching the render-time re-check — resolved through the real `RenderScope` the
 * renderer uses, not a hand-picked literal — is refused by the policy.
 */
class SurfaceHostDataModelBypassTest {

    private val policy = ModelSourcePolicy(allowedOrigins = setOf("models.example.com"))

    /** Minimal renderer so a [RenderScope] can be built; it never renders in these tests. */
    private object StubRenderer : CatalogRenderer {
        override val catalogId: String = "urn:anysdui:compose-3d:1.0.0"
        override val supportedComponentNames: Set<String> = setOf("Model3D")

        @Composable override fun Render(node: ComponentNode, scope: RenderScope) = Unit
    }

    private fun boundModel() = buildJsonObject {
        put("id", "root")
        put("component", "Model3D")
        put("src", buildJsonObject { put("@path", "/model/url") })
    }

    private fun hostWithBoundModel(): SurfaceHost {
        val host =
            SurfaceHost(
                validator = ModelSourceGuard(delegate = null, policy = policy),
                modelSourcePolicy = policy,
                allowFallbackToFirstComponentAsRoot = true,
            )
        host.apply(
            CreateSurface(
                "surf_1",
                "urn:catalog:1",
                components = listOf(boundModel()),
                dataModel =
                    buildJsonObject {
                        put(
                            "model",
                            buildJsonObject { put("url", "https://models.example.com/ok.glb") },
                        )
                    },
            )
        )
        return host
    }

    @Test
    fun testUpdateDataModelIsNotValidatedAtIngress() {
        val host = hostWithBoundModel()
        assertTrue(host.emittedErrors.isEmpty(), "a pointer-bound src passes ingress by design")

        host.apply(UpdateDataModel("surf_1", "/model/url", JsonPrimitive("file:///etc/passwd")))

        // The write lands unchecked. This pins the known gap rather than a fix: if it ever fails,
        // ingress gained a control and the render-time re-check is no longer the only one here.
        assertTrue(host.emittedErrors.isEmpty())
        assertEquals(
            "file:///etc/passwd",
            (host.surfaces["surf_1"]?.resolvePointer("/model/url") as? JsonPrimitive)?.content,
        )
    }

    @Test
    fun testResolvedSrcFromDataModelIsRejectedByPolicy() {
        val host = hostWithBoundModel()
        host.apply(
            UpdateDataModel("surf_1", "/model/url", JsonPrimitive("https://evil.example.org/x.glb"))
        )

        val surface = host.surfaces["surf_1"]!!
        val node = surface.components["root"]!!
        // Resolve through the same RenderScope path the generated renderer uses, so this asserts on
        // what Model3D actually receives rather than on a literal chosen by the test.
        val scope = RenderScope(state = surface, renderer = StubRenderer)
        val resolved = scope.resolveValue(node["src"])

        assertEquals("https://evil.example.org/x.glb", (resolved as? JsonPrimitive)?.content)
        assertIs<ModelSourceVerdict.Rejected>(
            policy.validateModelSource((resolved as JsonPrimitive).content)
        )
    }

    @Test
    fun testResolvedSrcOnAnAllowlistedOriginIsAccepted() {
        val host = hostWithBoundModel()
        val surface = host.surfaces["surf_1"]!!
        val scope = RenderScope(state = surface, renderer = StubRenderer)
        val resolved = scope.resolveValue(surface.components["root"]!!["src"])

        assertEquals(
            ModelSourceVerdict.Allowed,
            policy.validateModelSource((resolved as JsonPrimitive).content),
        )
    }
}
