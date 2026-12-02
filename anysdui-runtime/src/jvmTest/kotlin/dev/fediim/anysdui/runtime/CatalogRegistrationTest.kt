package dev.fediim.anysdui.runtime

import androidx.compose.runtime.*
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.toValidator
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*

class CatalogRegistrationTest {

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

    private class SpyCatalogRenderer(
        override val catalogId: String,
        override val supportedComponentNames: Set<String>,
    ) : CatalogRenderer {
        val rendered = mutableListOf<String>()

        @Composable
        override fun Render(node: ComponentNode, scope: RenderScope) {
            rendered.add(node.component)
        }
    }

    private fun makeValidator(
        catalogId: String,
        componentDefs: Map<String, List<String>>,
    ): CatalogValidator {
        val comps = componentDefs.mapValues { (name, requiredProps) ->
            val props = requiredProps.associateWith { propName ->
                CatalogValidator.PropertyDefinition(name = propName)
            }
            CatalogValidator.ComponentDefinition(
                name = name,
                properties = props,
                required = requiredProps.toSet(),
            )
        }
        return CatalogValidator(catalogId = catalogId, components = comps)
    }

    @Test
    fun testMismatchedRendererAndValidatorCatalogIdThrowsIllegalArgumentException() {
        val renderer = SpyCatalogRenderer("urn:catA", setOf("CompA"))
        val validator = makeValidator("urn:catB", mapOf("CompB" to emptyList()))

        val ex =
            assertFailsWith<IllegalArgumentException> {
                CatalogRegistration(renderer, validator)
            }
        assertTrue(
            ex.message!!.contains("mismatch"),
            "Message should describe catalogId mismatch: ${ex.message}",
        )
        assertTrue(ex.message!!.contains("urn:catA"))
        assertTrue(ex.message!!.contains("urn:catB"))
    }

    @Test
    fun testEmptyRegistrationsThrowsIllegalArgumentException() {
        val ex1 =
            assertFailsWith<IllegalArgumentException> {
                CatalogRegistration.toRenderer(emptyList())
            }
        assertEquals("registrations must not be empty", ex1.message)

        val ex2 =
            assertFailsWith<IllegalArgumentException> {
                CatalogRegistration.toValidator(emptyList())
            }
        assertEquals("registrations must not be empty", ex2.message)

        val ex3 =
            assertFailsWith<IllegalArgumentException> {
                CatalogRegistration.toPair(emptyList())
            }
        assertEquals("registrations must not be empty", ex3.message)
    }

    @Test
    fun testSingleRegistrationCollapsesDirectly() {
        val renderer = SpyCatalogRenderer("urn:catA", setOf("CompA"))
        val validator = makeValidator("urn:catA", mapOf("CompA" to emptyList()))
        val reg = CatalogRegistration(renderer, validator)

        val (derivedRenderer, derivedValidator) = listOf(reg).toPair()
        assertSame(
            renderer,
            derivedRenderer,
            "Single registration must return raw renderer without composite wrapper",
        )
        assertSame(
            validator,
            derivedValidator,
            "Single registration must return raw validator without composite wrapper",
        )
        assertEquals(listOf("urn:catA"), derivedRenderer.supportedCatalogIds)
        assertEquals(listOf("urn:catA"), derivedValidator.supportedCatalogIds)
    }

    @Test
    fun testMultipleRegistrationsPrecedenceAligned() {
        val rA = SpyCatalogRenderer("urn:catA", setOf("CompA"))
        val vA = makeValidator("urn:catA", mapOf("CompA" to emptyList()))
        val rB = SpyCatalogRenderer("urn:catB", setOf("CompB"))
        val vB = makeValidator("urn:catB", mapOf("CompB" to emptyList()))

        val registrations =
            listOf(
                CatalogRegistration(rA, vA),
                CatalogRegistration(rB, vB),
            )

        val (renderer, validator) = registrations.toPair()
        assertTrue(renderer is CompositeCatalogRenderer)
        assertTrue(validator is CompositeCatalogValidator)
        assertEquals(listOf("urn:catA", "urn:catB"), renderer.supportedCatalogIds)
        assertEquals(listOf("urn:catA", "urn:catB"), validator.supportedCatalogIds)
        assertEquals(renderer.supportedCatalogIds, validator.supportedCatalogIds)
    }

    @Test
    fun testHazardClosedWithCollidingComponentName() {
        // Catalog A defines CompX requiring "text"
        val rA = SpyCatalogRenderer("urn:catA", setOf("CompX"))
        val vA = makeValidator("urn:catA", mapOf("CompX" to listOf("id", "component", "text")))

        // Catalog B defines CompX requiring "count"
        val rB = SpyCatalogRenderer("urn:catB", setOf("CompX"))
        val vB = makeValidator("urn:catB", mapOf("CompX" to listOf("id", "component", "count")))

        val registrationsAB =
            listOf(
                CatalogRegistration(rA, vA),
                CatalogRegistration(rB, vB),
            )

        // Aligned case: [A, B]
        val (rendererAB, validatorAB) = registrationsAB.toPair()
        val validNodeA = buildJsonObject {
            put("id", "root")
            put("component", "CompX")
            put("text", "hello from catA")
        }

        val treeResult =
            validatorAB.validateTree(
                listOf(validNodeA),
                surfaceId = "surf_aligned",
                mode = ValidationMode.STRICT,
                defaultCatalogId = "urn:catA",
            )
        assertTrue(treeResult.isValid, "Node matching Catalog A must validate clean under [A, B]")

        val host = SurfaceHost(registrations = registrationsAB)
        val state = SurfaceState("surf_aligned", "urn:catA")
        host.mutableSurfacesForTest()["surf_aligned"] = state
        state.apply(CreateSurface("surf_aligned", "urn:catA", components = listOf(validNodeA)))

        runComposeTest {
            SduiSurface(host = host, surfaceId = "surf_aligned")
        }

        assertEquals(listOf("CompX"), rA.rendered, "Catalog A must render CompX")
        assertTrue(rB.rendered.isEmpty(), "Catalog B must NOT render CompX")

        // Mismatched order: validator has [B, A] while renderer has [A, B]
        val validatorBA = CompositeCatalogValidator(listOf(vB, vA))
        val ex =
            assertFailsWith<IllegalArgumentException> {
                CatalogRegistration.checkPrecedence(rendererAB, validatorBA)
            }
        assertTrue(
            ex.message!!.contains("Catalog precedence mismatch"),
            "Message must identify mismatch: ${ex.message}",
        )
        assertTrue(ex.message!!.contains("urn:catA"))
        assertTrue(ex.message!!.contains("urn:catB"))
    }

    /** A second renderer class, so a list holds registrations of two renderer types. */
    private class OtherCatalogRenderer(override val catalogId: String) : CatalogRenderer {
        override val supportedComponentNames: Set<String> = setOf("CompB")

        @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
    }

    /**
     * #962: the registration is covariant in its renderer, so a mixed list needs no type
     * annotation.
     */
    @Test
    fun testRegistrationsOfTwoRendererClassesNeedNoTypeAnnotation() {
        val registrations =
            listOf(
                CatalogRegistration(
                    SpyCatalogRenderer("urn:catA", setOf("CompA")),
                    makeValidator("urn:catA", mapOf("CompA" to emptyList())),
                ),
                CatalogRegistration(
                    OtherCatalogRenderer("urn:catB"),
                    makeValidator("urn:catB", mapOf("CompB" to emptyList())),
                ),
            )

        val (renderer, validator) = registrations.toPair()
        assertEquals(listOf("urn:catA", "urn:catB"), renderer.supportedCatalogIds)
        assertEquals(renderer.supportedCatalogIds, validator.supportedCatalogIds)
        assertEquals(
            listOf("urn:catA", "urn:catB"),
            SurfaceHost(registrations = registrations).registeredRenderer?.supportedCatalogIds,
        )
        assertTrue(
            registrations.first().renderer is SpyCatalogRenderer,
            "each registration keeps its own renderer",
        )
    }

    @Test
    fun testSurfaceHostConstructedWithRegistrationsDerivesValidatorAndRenderer() {
        val rA = SpyCatalogRenderer("urn:catA", setOf("CompA"))
        val vA = makeValidator("urn:catA", mapOf("CompA" to emptyList()))
        val rB = SpyCatalogRenderer("urn:catB", setOf("CompB"))
        val vB = makeValidator("urn:catB", mapOf("CompB" to emptyList()))

        val registrations =
            listOf(
                CatalogRegistration(rA, vA),
                CatalogRegistration(rB, vB),
            )

        val host = SurfaceHost(registrations = registrations, modelSourcePolicy = null)
        val validator = assertNotNull(host.validator)
        assertTrue(validator is CompositeCatalogValidator)
        assertEquals(listOf("urn:catA", "urn:catB"), validator.supportedCatalogIds)

        val registeredRenderer = assertNotNull(host.registeredRenderer)
        assertTrue(registeredRenderer is CompositeCatalogRenderer)
        assertEquals(listOf("urn:catA", "urn:catB"), registeredRenderer.supportedCatalogIds)
    }

    @Test
    fun testSduiSurfaceRejectsMismatchedHostValidatorAndRendererPrecedence() {
        val rA = SpyCatalogRenderer("urn:catA", setOf("CompA"))
        val vA = makeValidator("urn:catA", mapOf("CompA" to emptyList()))
        val rB = SpyCatalogRenderer("urn:catB", setOf("CompB"))
        val vB = makeValidator("urn:catB", mapOf("CompB" to emptyList()))

        // Host initialized with validator order [B, A]
        val host = SurfaceHost(validator = CompositeCatalogValidator(listOf(vB, vA)))
        val state = SurfaceState("s1", "urn:catA")
        host.mutableSurfacesForTest()["s1"] = state
        state.apply(
            CreateSurface(
                "s1",
                "urn:catA",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "CompA")
                        }
                    ),
            )
        )

        // Caller attempts to pass renderer order [A, B]
        val ex =
            assertFailsWith<IllegalArgumentException> {
                runComposeTest {
                    SduiSurface(host = host, renderers = listOf(rA, rB), surfaceId = "s1")
                }
            }
        assertTrue(
            ex.message!!.contains("Catalog precedence mismatch"),
            "Should fail with precedence mismatch: ${ex.message}",
        )
        assertTrue(ex.message!!.contains("[urn:catA, urn:catB]"))
        assertTrue(ex.message!!.contains("[urn:catB, urn:catA]"))
    }

    @Test
    fun testSduiSurfaceWithoutExplicitRendererUsesHostRegisteredRenderer() {
        val rA = SpyCatalogRenderer("urn:catA", setOf("CompA"))
        val vA = makeValidator("urn:catA", mapOf("CompA" to emptyList()))

        val host = SurfaceHost(registrations = listOf(CatalogRegistration(rA, vA)))
        val state = SurfaceState("s1", "urn:catA")
        host.mutableSurfacesForTest()["s1"] = state
        state.apply(
            CreateSurface(
                "s1",
                "urn:catA",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "CompA")
                        }
                    ),
            )
        )

        runComposeTest {
            SduiSurface(host = host, surfaceId = "s1")
        }
        assertEquals(listOf("CompA"), rA.rendered)

        // Host without registrations throws IllegalStateException
        val bareHost = SurfaceHost()
        val ex =
            assertFailsWith<IllegalStateException> {
                runComposeTest {
                    SduiSurface(host = bareHost, surfaceId = "s1")
                }
            }
        assertTrue(
            ex.message!!.contains("not configured with registrations"),
            "Message: ${ex.message}",
        )
    }

    private fun versioned(catalogId: String, version: String) =
        CatalogValidator.fromJsonString(
            """{"catalogId":"$catalogId","protocolVersion":"$version","components":{}}"""
        )

    @Test
    fun testToValidatorHoldsOutACatalogOfAnotherProtocolVersion() {
        val validator =
            listOf(
                    CatalogRegistration(
                        SpyCatalogRenderer("urn:new", emptySet()),
                        versioned("urn:new", "1.0"),
                    ),
                    CatalogRegistration(
                        SpyCatalogRenderer("urn:old", emptySet()),
                        versioned("urn:old", "0.9"),
                    ),
                )
                .toValidator() as CompositeCatalogValidator
        assertEquals(listOf("urn:new"), validator.supportedCatalogIds)
        assertEquals(mapOf("urn:old" to "0.9"), validator.otherVersions)
    }

    /**
     * Pins the recorded asymmetry (ledger mig04-protocol-version-334): a lone registration is never
     * checked.
     */
    @Test
    fun testLoneRegistrationWithAnOldProtocolVersionIsAccepted() {
        val validator =
            listOf(
                    CatalogRegistration(
                        SpyCatalogRenderer("urn:old", emptySet()),
                        versioned("urn:old", "0.9"),
                    )
                )
                .toValidator()
        assertEquals(listOf("urn:old"), validator.supportedCatalogIds)
    }

    @Test
    fun sduiSurfaceWithDefaultModelSourcePolicyRendersAddedRegistration() {
        val rA = SpyCatalogRenderer("urn:catA", setOf("CompA"))
        val vA = makeValidator("urn:catA", mapOf("CompA" to emptyList()))
        val rB = SpyCatalogRenderer("urn:catB", setOf("CompB"))
        val vB = makeValidator("urn:catB", mapOf("CompB" to emptyList()))

        val host = SurfaceHost(registrations = listOf(CatalogRegistration(rA, vA)))
        assertNull(host.addCatalog(CatalogRegistration(rB, vB)))
        host.apply(
            CreateSurface(
                "s_added",
                "urn:catB",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "CompB")
                        }
                    ),
            )
        )

        runComposeTest { SduiSurface(host = host, surfaceId = "s_added") }
        assertEquals(listOf("CompB"), rB.rendered)
    }

    @Test
    fun concurrentAddCatalogKeepsComposedAndAtomicSnapshotsAligned() {
        for (registrationBacked in listOf(false, true)) {
            val rA = SpyCatalogRenderer("urn:catA", setOf("CompA"))
            val vA = makeValidator("urn:catA", mapOf("CompA" to emptyList()))
            val host =
                if (registrationBacked) {
                    SurfaceHost(
                        registrations = listOf(CatalogRegistration(rA, vA)),
                        modelSourcePolicy = ModelSourcePolicy(),
                    )
                } else {
                    SurfaceHost(validator = vA, modelSourcePolicy = ModelSourcePolicy())
                }
            val workerCount = 16
            val ready = CountDownLatch(workerCount + 1)
            val start = CountDownLatch(1)
            val failure = AtomicReference<Throwable?>(null)
            val results = arrayOfNulls<A2uiError.Surface>(workerCount)
            val duplicateResult = AtomicReference<A2uiError.Surface?>(null)

            val threads =
                (0 until workerCount).map { i ->
                    val id = "urn:concurrent-$i"
                    thread {
                        ready.countDown()
                        start.await()
                        try {
                            results[i] =
                                if (registrationBacked) {
                                    host.addCatalog(
                                        CatalogRegistration(
                                            SpyCatalogRenderer(id, setOf("Comp$i")),
                                            makeValidator(id, mapOf("Comp$i" to emptyList())),
                                        )
                                    )
                                } else {
                                    host.addCatalog(
                                        makeValidator(id, mapOf("Comp$i" to emptyList()))
                                    )
                                }
                        } catch (t: Throwable) {
                            failure.compareAndSet(null, t)
                        }
                    }
                }
            val dupThread = thread {
                ready.countDown()
                start.await()
                try {
                    val dup =
                        if (registrationBacked) {
                            host.addCatalog(CatalogRegistration(rA, vA))
                        } else {
                            host.addCatalog(vA)
                        }
                    duplicateResult.set(dup)
                } catch (t: Throwable) {
                    failure.compareAndSet(null, t)
                }
            }

            ready.await()
            start.countDown()
            threads.forEach { it.join() }
            dupThread.join()

            assertNull(failure.get())
            results.forEach { assertNull(it) }
            assertEquals(A2uiError.CATALOG_ERROR, duplicateResult.get()?.code)

            val expectedIds =
                (setOf("urn:catA") + (0 until workerCount).map { "urn:concurrent-$it" })
            val validatorIds = assertNotNull(host.validator?.supportedCatalogIds)
            assertEquals(17, validatorIds.size)
            assertEquals(expectedIds, validatorIds.toSet())
            assertEquals(
                validatorIds,
                host.catalogs.snapshotValidator()?.supportedCatalogIds,
            )
            if (registrationBacked) {
                val regs = assertNotNull(host.registrations)
                assertEquals(validatorIds, regs.map { it.catalogId })
                val renderer = assertNotNull(host.registeredRenderer)
                assertEquals(validatorIds, renderer.supportedCatalogIds)
                val (pairRenderer, pairValidator) = assertNotNull(host.catalogs.observedPair())
                CatalogRegistration.checkPrecedence(pairRenderer, pairValidator)
                assertEquals(validatorIds, pairRenderer.supportedCatalogIds)
            }
        }
    }
}
