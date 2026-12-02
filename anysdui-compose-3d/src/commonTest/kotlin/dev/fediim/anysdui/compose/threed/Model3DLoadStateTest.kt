package dev.fediim.anysdui.compose.threed

import dev.fediim.anysdui.runtime.ModelSourcePolicy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class Model3DLoadStateTest {

    @Test
    fun testModelViewportSpecEqualityWithResolvedBytes() {
        val bytesA = byteArrayOf(1, 2, 3, 4)
        val bytesB = byteArrayOf(1, 2, 3, 4)
        val bytesC = byteArrayOf(5, 6, 7, 8)
        val sharedTap = {}
        val sharedError = {}

        val spec1 =
            ModelViewportSpec(
                src = "https://example.com/model.glb",
                alt = "chair",
                autoRotate = false,
                cameraDistance = 4f,
                cameraAzimuth = 0f,
                cameraElevation = 15f,
                gesturesEnabled = true,
                environment = "default",
                lightIntensity = 80000f,
                castShadows = true,
                onTap = sharedTap,
                onLoadError = sharedError,
                resolvedBytes = bytesA,
            )

        val spec2 =
            ModelViewportSpec(
                src = "https://example.com/model.glb",
                alt = "chair",
                autoRotate = false,
                cameraDistance = 4f,
                cameraAzimuth = 0f,
                cameraElevation = 15f,
                gesturesEnabled = true,
                environment = "default",
                lightIntensity = 80000f,
                castShadows = true,
                onTap = sharedTap,
                onLoadError = sharedError,
                resolvedBytes = bytesB,
            )

        val specDifferentBytes = spec1.copy(resolvedBytes = bytesC)
        val specNullBytes = spec1.copy(resolvedBytes = null)

        assertEquals(spec1, spec2)
        assertEquals(spec1.hashCode(), spec2.hashCode())
        assertNotEquals(spec1, specDifferentBytes)
        assertNotEquals(spec1, specNullBytes)
    }

    @Test
    fun testModelLoadStateTransitions() {
        val ready1 = ModelLoadState.Ready("https://example.com/model.glb", byteArrayOf(1, 2))
        val ready2 = ModelLoadState.Ready("https://example.com/model.glb", byteArrayOf(1, 2))
        val readyDiffBytes =
            ModelLoadState.Ready("https://example.com/model.glb", byteArrayOf(3, 4))
        val rejected = ModelLoadState.Rejected("Untrusted origin")
        val failed = ModelLoadState.Failed("Connection refused")

        assertEquals(ready1, ready2)
        assertEquals(ready1.hashCode(), ready2.hashCode())
        assertNotEquals(ready1, readyDiffBytes)
        assertNotEquals<ModelLoadState>(ready1, rejected)
        assertNotEquals<ModelLoadState>(rejected, failed)
        assertEquals(ModelLoadState.Loading, ModelLoadState.Loading)
    }

    @Test
    fun testMockAssetLoaderRejectionLifecycle() {
        val policy =
            ModelSourcePolicy(
                allowedOrigins = setOf("trusted.com"),
                maxBytes = 1024,
            )

        // 1. Untrusted origin direct check
        val initialVerdict = policy.validateModelSource("https://evil.com/model.glb")
        assertTrue(initialVerdict is dev.fediim.anysdui.runtime.ModelSourceVerdict.Rejected)
        assertEquals("model origin 'evil.com' is not allowlisted", initialVerdict.reason)

        // 2. Allowlisted URL within byte ceiling
        val validVerdict = policy.validateModelSource("https://trusted.com/model.glb")
        assertTrue(validVerdict is dev.fediim.anysdui.runtime.ModelSourceVerdict.Allowed)

        // 3. Byte count check
        val overCapVerdict = policy.validateByteCount(2048)
        assertTrue(overCapVerdict is dev.fediim.anysdui.runtime.ModelSourceVerdict.Rejected)
    }
}
