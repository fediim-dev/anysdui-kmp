package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Covers #136 DoD 1 at the seam hosts use: the guard, not the bare policy. */
class ModelSourceGuardTest {

    private val policy = ModelSourcePolicy(allowedOrigins = setOf("models.example.com"))

    private fun model(id: String, src: String): JsonObject = buildJsonObject {
        put("id", id)
        put("component", "Model3D")
        put("src", src)
    }

    private fun text(id: String): JsonObject = buildJsonObject {
        put("id", id)
        put("component", "Text")
        put("text", "hello")
    }

    @Test
    fun testGuardRejectsModel3DWithDisallowedSrcInStrict() {
        val guard = ModelSourceGuard(delegate = null, policy = policy)
        val result =
            guard.validateTree(
                listOf(model("root", "https://evil.example.org/chair.glb")),
                "surf",
                ValidationMode.STRICT,
            )
        assertFalse(result.isValid)
        assertTrue(result.validComponents.isEmpty())
        assertEquals(1, result.errors.size)
        assertEquals("/components/0/src", result.errors.first().path)
    }

    @Test
    fun testGuardWithNullDelegateStillEnforcesPolicy() {
        val guard = ModelSourceGuard(delegate = null, policy = policy)
        val allowed =
            guard.validateTree(
                listOf(model("root", "https://models.example.com/chair.glb")),
                "surf",
                ValidationMode.STRICT,
            )
        assertTrue(allowed.isValid)
        assertTrue(allowed.errors.isEmpty())
    }

    @Test
    fun testGuardPassesThroughOtherComponents() {
        val guard = ModelSourceGuard(delegate = null, policy = policy)
        val components = listOf(text("root"), text("label"))
        val result = guard.validateTree(components, "surf", ValidationMode.STRICT)
        assertTrue(result.isValid)
        assertEquals(components, result.validComponents)
    }

    @Test
    fun testLenientDropsOnlyTheOffendingModelNode() {
        val guard = ModelSourceGuard(delegate = null, policy = policy)
        val result =
            guard.validateTree(
                listOf(text("root"), model("bad", "https://evil.example.org/chair.glb")),
                "surf",
                ValidationMode.LENIENT,
            )
        assertTrue(result.isValid)
        assertEquals(listOf(text("root")), result.validComponents)
        assertEquals(1, result.errors.size)
    }

    @Test
    fun testNonLiteralSrcPassesByDefaultAndIsRefusedWhenConfigured() {
        val bound = buildJsonObject {
            put("id", "root")
            put("component", "Model3D")
            put("src", buildJsonObject { put("@path", "/model/url") })
        }

        // Default: a binding resolves after ingress, so the render-time re-check owns it.
        val lenientGuard = ModelSourceGuard(delegate = null, policy = policy)
        assertTrue(lenientGuard.validateTree(listOf(bound), "surf", ValidationMode.STRICT).isValid)

        // Server: it cannot resolve the binding, so it must not relay an unchecked src.
        val strictGuard = ModelSourceGuard(null, policy, rejectNonLiteralSource = true)
        assertFalse(strictGuard.validateTree(listOf(bound), "surf", ValidationMode.STRICT).isValid)
    }

    private class StubIdentity(
        override val catalogId: String,
        override val supportedCatalogIds: List<String> = listOf(catalogId),
    ) : CatalogIdentity

    private fun multiCatalogIdentity(): CatalogIdentity =
        StubIdentity(
            catalogId = "urn:a:1.0.0",
            supportedCatalogIds = listOf("urn:a:1.0.0", "urn:b:1.0.0"),
        )

    @Test
    fun testGuardDeclaringCatalogIdsPassesThePrecedenceCheck() {
        val identity = multiCatalogIdentity()
        val guard =
            ModelSourceGuard(
                delegate = null,
                policy = policy,
                declaredCatalogIds = identity.supportedCatalogIds,
            )

        CatalogRegistration.checkPrecedence(identity, guard)
        assertEquals(identity.supportedCatalogIds, guard.supportedCatalogIds)
    }

    @Test
    fun testGuardWithoutDeclaredCatalogIdsFailsPrecedenceAgainstAMultiCatalogIdentity() {
        assertFailsWith<IllegalArgumentException> {
            CatalogRegistration.checkPrecedence(
                multiCatalogIdentity(),
                ModelSourceGuard(delegate = null, policy = policy),
            )
        }
    }

    @Test
    fun testMissingSrcIsRejected() {
        val guard = ModelSourceGuard(delegate = null, policy = policy)
        val noSrc = buildJsonObject {
            put("id", "root")
            put("component", "Model3D")
        }
        assertFalse(guard.validateTree(listOf(noSrc), "surf", ValidationMode.STRICT).isValid)
    }

    /** The errors a validator lists for one message before it counts the rest. */
    private val cap = 256

    private val catalog =
        CatalogValidator.fromJsonObject(
            buildJsonObject {
                put("catalogId", "urn:test:guard")
                put(
                    "components",
                    buildJsonObject {
                        put(
                            "Text",
                            buildJsonObject {
                                put(
                                    "properties",
                                    buildJsonObject {
                                        put("text", buildJsonObject { put("type", "string") })
                                    },
                                )
                            },
                        )
                        put(
                            "Model3D",
                            buildJsonObject {
                                put(
                                    "properties",
                                    buildJsonObject {
                                        put("src", buildJsonObject { put("type", "string") })
                                    },
                                )
                            },
                        )
                    },
                )
            }
        )

    /** A text node with one undeclared property: one error for the catalog validator. */
    private fun faulty(id: String): JsonObject = buildJsonObject {
        put("id", id)
        put("component", "Text")
        put("text", "hello")
        put("unknown", 1)
    }

    private fun refused(count: Int) =
        List(count) { model("m$it", "https://evil.example.org/m$it.glb") }

    private val guarded = ModelSourceGuard(catalog, policy)

    @Test
    fun testADelegateOverItsBoundAndRefusedNodesGiveTheBoundPlusOneCountingBoth() {
        // 300 delegate errors: 256 listed and "44 more"; 20 refused nodes add 20 more.
        val nodes = List(300) { faulty(if (it == 0) "root" else "n$it") } + refused(20)
        val errors = guarded.validateTree(nodes, "surf", ValidationMode.STRICT).errors
        assertEquals(cap + 1, errors.size)
        assertEquals("/components", errors.last().path)
        assertEquals(
            "Message has more than $cap validation errors; 64 more are not listed",
            errors.last().message,
        )
        assertTrue(errors.dropLast(1).none { "more are not listed" in it.message })
    }

    @Test
    fun testUnderTheBoundTheDelegatesErrorsThenTheGuardsOwnAreListed() {
        val nodes = listOf(faulty("root"), faulty("a")) + refused(2)
        val errors = guarded.validateTree(nodes, "surf", ValidationMode.STRICT).errors
        assertEquals(
            listOf(
                "/components/0/unknown",
                "/components/1/unknown",
                "/components/2/src",
                "/components/3/src",
            ),
            errors.map { it.path },
        )
    }

    @Test
    fun testANullDelegateWithManyRefusedNodesStaysWithinTheBound() {
        val errors =
            ModelSourceGuard(null, policy)
                .validateTree(refused(300), "surf", ValidationMode.STRICT)
                .errors
        assertEquals(cap + 1, errors.size)
        assertEquals(
            "Message has more than $cap validation errors; 44 more are not listed",
            errors.last().message,
        )
    }

    @Test
    fun testGuardForwardsChildReferenceFieldToItsDelegate() {
        val delegate =
            CatalogValidator.fromJsonString(
                """
                { "catalogId": "urn:test:field", "components": {
                  "Stack": { "type": "object", "properties": { "slots": { "type": "array", "items": { "REF": "common_types.json#/DEFS/ComponentId" } } } } } }
                """
                    .replace("REF", "\$ref")
                    .replace("DEFS", "\$defs")
            )
        val stack = buildJsonObject {
            put("id", "p")
            put("component", "Stack")
            putJsonArray("slots") {
                add("held")
                add("missing")
            }
        }
        val guard = ModelSourceGuard(delegate = delegate, policy = policy)
        assertEquals("slots[1]", guard.childReferenceField(stack, "missing", "urn:test:field"))
        assertEquals(
            null,
            ModelSourceGuard(delegate = null, policy = policy)
                .childReferenceField(stack, "missing", "urn:test:field"),
        )
    }

    @Test
    fun testDelegatingValidatorUnwrapsToCurrentDelegateIncludingNestedGuard() {
        var backing: SduiValidator? = null
        val delegating =
            object : DelegatingValidator {
                override val current: SduiValidator?
                    get() = backing

                override val supportedCatalogIds: List<String>
                    get() = current?.supportedCatalogIds ?: emptyList()

                override fun validateComponent(
                    componentJson: JsonObject,
                    surfaceId: String,
                    componentIndex: Int?,
                    defaultCatalogId: String?,
                ): List<A2uiError.Validation> =
                    current?.validateComponent(
                        componentJson,
                        surfaceId,
                        componentIndex,
                        defaultCatalogId,
                    ) ?: emptyList()

                override fun validateTree(
                    components: List<JsonObject>,
                    surfaceId: String,
                    mode: ValidationMode,
                    defaultCatalogId: String?,
                ): ValidationResult =
                    current?.validateTree(components, surfaceId, mode, defaultCatalogId)
                        ?: ValidationResult(
                            isValid = true,
                            validComponents = components,
                            errors = emptyList(),
                        )
            }

        val guard = ModelSourceGuard(delegate = delegating, policy = policy)
        val nodes = listOf(faulty("root"), model("m", "https://models.example.com/chair.glb"))

        // When current is null, only model-source rules run (faulty text passes through).
        assertTrue(guard.validateTree(nodes, "surf", ValidationMode.STRICT).isValid)

        // Swapping current to catalog makes validateTree unwrap to catalog without recreating
        // guard.
        backing = catalog
        val catalogResult = guard.validateTree(nodes, "surf", ValidationMode.STRICT)
        assertFalse(catalogResult.isValid)
        assertEquals(listOf("/components/0/unknown"), catalogResult.errors.map { it.path })

        // Wrapping a nested ModelSourceGuard behind DelegatingValidator delegates and forwards
        // budget.
        val stricterPolicy = ModelSourcePolicy(allowedOrigins = setOf("other.example.com"))
        backing = ModelSourceGuard(delegate = catalog, policy = stricterPolicy)
        val nestedResult =
            guard.validateTree(
                nodes,
                "surf",
                ValidationMode.STRICT,
                defaultCatalogId = "urn:test:guard",
                regexBudget = RegexStepBudget(),
            )
        assertFalse(nestedResult.isValid)
        assertEquals(
            listOf("/components/0/unknown", "/components/1/src"),
            nestedResult.errors.map { it.path },
        )
    }
}
