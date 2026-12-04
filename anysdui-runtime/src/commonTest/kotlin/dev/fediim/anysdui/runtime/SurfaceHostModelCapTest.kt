package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Covers #136 DoD 3: a surface over the concurrent-viewport cap is refused.
 *
 * The accumulation case is the one that matters. `SurfaceHost.apply` hands `validateTree` only the
 * current message, and `SurfaceState` merges by id, so a cap counting one message would be defeated
 * by sending one model per update.
 */
class SurfaceHostModelCapTest {

    private val policy =
        ModelSourcePolicy(
            allowedOrigins = setOf("models.example.com"),
            maxConcurrentModels = 2,
        )

    private fun model(id: String): JsonObject = buildJsonObject {
        put("id", id)
        put("component", "Model3D")
        put("src", "https://models.example.com/$id.glb")
    }

    private fun host() =
        SurfaceHost(
            validationMode = ValidationMode.LENIENT,
            limits = SurfaceHostLimits(),
            validator = ModelSourceGuard(delegate = null, policy = policy),
            modelSourcePolicy = policy,
            allowFallbackToFirstComponentAsRoot = true,
        )

    @Test
    fun testCapRejectsSurfaceOverLimitInStrict() {
        val host = host()
        host.apply(
            CreateSurface(
                "surf_1",
                "urn:catalog:1",
                components = listOf(model("root"), model("b"), model("c")),
            )
        )

        assertTrue(host.surfaces["surf_1"] == null, "surface over the cap must not be created")
        assertEquals(1, host.emittedErrors.size)
        assertTrue(host.emittedErrors.first().message.contains("over the 2 allowed"))
    }

    @Test
    fun testCapAdmitsSurfaceAtTheLimit() {
        val host = host()
        host.apply(
            CreateSurface("surf_1", "urn:catalog:1", components = listOf(model("root"), model("b")))
        )

        assertEquals(2, host.surfaces["surf_1"]?.components?.size)
        assertTrue(host.emittedErrors.isEmpty())
    }

    @Test
    fun testCapCountsAccumulatedTreeAcrossSeparateUpdateComponents() {
        val host = host()
        host.apply(CreateSurface("surf_1", "urn:catalog:1", components = listOf(model("root"))))
        host.apply(UpdateComponents("surf_1", components = listOf(model("b"))))
        assertTrue(host.emittedErrors.isEmpty(), "two models are within the cap")

        // The third arrives in its own message; a per-message count would wave it through.
        host.apply(UpdateComponents("surf_1", components = listOf(model("c"))))

        assertEquals(2, host.surfaces["surf_1"]?.components?.size, "the third model must not land")
        assertEquals(1, host.emittedErrors.size)
        assertTrue(host.emittedErrors.first().message.contains("over the 2 allowed"))
    }

    @Test
    fun testReplacingAModelByIdDoesNotDoubleCount() {
        val host = host()
        host.apply(
            CreateSurface("surf_1", "urn:catalog:1", components = listOf(model("root"), model("b")))
        )
        // Same ids again: the merge replaces rather than adds, so the count stays at two.
        host.apply(UpdateComponents("surf_1", components = listOf(model("root"), model("b"))))

        assertTrue(host.emittedErrors.isEmpty())
        assertEquals(2, host.surfaces["surf_1"]?.components?.size)
    }

    @Test
    fun testNoPolicyMeansNoCap() {
        val host =
            SurfaceHost(
                validationMode = ValidationMode.LENIENT,
                limits = SurfaceHostLimits(),
                modelSourcePolicy = null,
                allowFallbackToFirstComponentAsRoot = true,
            )
        host.apply(
            CreateSurface(
                "surf_1",
                "urn:catalog:1",
                components = listOf(model("root"), model("b"), model("c"), model("d"), model("e")),
            )
        )

        assertEquals(5, host.surfaces["surf_1"]?.components?.size)
        assertTrue(host.emittedErrors.isEmpty())
    }
}
