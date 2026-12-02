package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentIntegrity
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ValidationConfig
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * #1741: a STRICT host that judges an `updateComponents` message through the held-graph index
 * refuses and accepts exactly what the full check over the held props and the message would, with
 * the same errors in the same order.
 */
class HeldComponentGraphTest {
    private val catalogId = "urn:test:held-graph"
    private val common = "https://a2ui.org/specification/v1_0/common_types.json#/\$defs"
    private val maxDepth = SurfaceHost.MAX_NESTING_DEPTH

    private val validator =
        CatalogValidator.fromJsonString(
            """{ "catalogId": "$catalogId", "components": {
            "Column": { "type": "object", "properties": { "children": { "${'$'}ref": "$common/ChildList" } } },
            "Card": { "type": "object", "properties": { "child": { "${'$'}ref": "$common/Child" } } },
            "Text": { "type": "object", "properties": { "text": { "type": "string" } } },
            "Blob": { "type": "object", "properties": { "data": {} } }
        } }"""
        )

    private fun node(id: String, component: String, build: JsonObjectBuilderScope = {}) =
        buildJsonObject {
            put("id", id)
            put("component", component)
            build()
        }

    private fun column(id: String, vararg children: String) =
        node(id, "Column") { putJsonArray("children") { children.forEach { add(it) } } }

    private fun card(id: String, child: String) = node(id, "Card") { put("child", child) }

    private fun text(id: String, text: String = "t") = node(id, "Text") { put("text", text) }

    private fun blob(id: String, data: JsonElement) = node(id, "Blob") { put("data", data) }

    /**
     * A host and the oracle: a map of the held props and the full check, run over the whole
     * candidate with the host's own rules (`rejectsGraph`'s body), for every message it sends.
     */
    private inner class Driver(
        val host: SurfaceHost =
            SurfaceHost(validator = validator, validationMode = ValidationMode.STRICT),
        private val strict: Boolean = true,
    ) {
        val held = LinkedHashMap<String, JsonObject>()
        var inTurn = false

        init {
            host.apply(CreateSurface("s1", catalogId, components = listOf(column("root"))))
            held["root"] = column("root")
            assertEquals(emptyList(), host.emittedErrors.toList())
        }

        fun begin() {
            host.beginTurn()
            inTurn = true
        }

        fun end(): List<String> {
            val before = host.emittedErrors.size
            host.endTurn()
            inTurn = false
            return host.emittedErrors.drop(before).map { it.code }
        }

        private fun oracle(batch: Map<String, JsonObject>): List<A2uiError> {
            val candidate = heldProps() + batch
            val errors =
                listOfNotNull(ComponentIntegrity.depthError(candidate, "s1", maxDepth))
                    .toMutableList()
            if (strict) {
                val graph =
                    ComponentIntegrity.graphErrors(
                        candidate,
                        batch.keys,
                        "root",
                        "s1",
                        declaredChildren = { validator.childReferences(it, catalogId) },
                        valueProperties = { validator.valueProperties(it, catalogId) },
                        childField = { n, id -> validator.childReferenceField(n, id, catalogId) },
                    )
                errors +=
                    if (inTurn) graph.filter { it.code != A2uiError.DANGLING_REFERENCE } else graph
            }
            return errors
        }

        /**
         * Sends [nodes]; asserts the host's errors and held props match the oracle; returns codes.
         */
        fun send(vararg nodes: JsonObject): List<String> {
            val batch = nodes.toList().associateBy { (it["id"] as JsonPrimitive).content }
            val expected = oracle(batch)
            val before = host.emittedErrors.size
            host.apply(UpdateComponents("s1", nodes.toList()))
            val actual = host.emittedErrors.drop(before)
            assertEquals(
                expected.map { it.code to it.message },
                actual.map { it.code to it.message },
                "errors for ${nodes.toList()}",
            )
            if (expected.isEmpty()) held.putAll(batch)
            assertEquals(held.toMap(), heldProps(), "held props after ${nodes.toList()}")
            return actual.map { it.code }
        }

        fun heldProps(): Map<String, JsonObject> =
            assertNotNull(host.surfaces["s1"]).components.mapValues { it.value.props }

        fun graph(): HeldComponentGraph? = assertNotNull(host.surfaces["s1"]).heldGraph
    }

    @Test
    fun aCycleThroughADormantDeclaredReferenceIsRefused() {
        val d = Driver()
        d.begin()
        assertEquals(emptyList(), d.send(column("root", "a"), card("a", "b")))
        assertTrue(A2uiError.CIRCULAR_REFERENCE in d.send(card("b", "a")))
        d.end()
    }

    @Test
    fun anOrphanBatchIdIsRefused() {
        val d = Driver()
        assertEquals(emptyList(), d.send(column("root", "a"), text("a")))
        assertTrue(A2uiError.ORPHANED_COMPONENT in d.send(text("lost")))
    }

    /** Cards `<prefix>1..<prefix><length>`, each holding the next; the last holds a Text leaf. */
    private fun chain(prefix: String, length: Int): List<JsonObject> =
        (1 until length).map { card("$prefix$it", "$prefix${it + 1}") } + text("$prefix$length")

    @Test
    fun reParentingAHeldChainUnderAnotherPastMaxDepthIsRefused() {
        val k = maxDepth / 2
        for ((j, refused) in listOf(maxDepth - k to false, maxDepth - k + 1 to true)) {
            val d = Driver()
            val held = listOf(column("root", "a1", "b1")) + chain("a", k) + chain("b", j)
            assertEquals(emptyList(), d.send(*held.toTypedArray()))
            assertNotNull(d.graph())
            // root -> a1..ak -> b1..bj is k + j levels deep once ak holds b1.
            val codes = d.send(card("a$k", "b1"))
            if (refused) assertTrue(A2uiError.RECURSION_LIMIT_EXCEEDED in codes, "k + j = ${k + j}")
            else {
                assertEquals(emptyList(), codes, "k + j = ${k + j}")
                assertNotNull(d.graph())
            }
        }
    }

    @Test
    fun rewritingATextKeepsTheIndexBoundedByWhatIsHeld() {
        val d = Driver()
        assertEquals(emptyList(), d.send(column("root", "a"), text("a", "0")))
        val size = assertNotNull(d.graph()).indexedKeys()
        for (i in 1..50) assertEquals(emptyList(), d.send(text("a", "streamed $i")))
        assertEquals(size, assertNotNull(d.graph()).indexedKeys())
    }

    @Test
    fun aDormantValueEdgeThatActivatesIsJudged() {
        val d = Driver()
        assertEquals(emptyList(), d.send(column("root", "a"), text("a", "later")))
        d.send(text("later"))
        d.send(column("root", "a", "later"))
        d.send(text("a", "root"))
    }

    @Test
    fun aBatchSelfReferenceIsRefused() {
        val d = Driver()
        assertTrue(A2uiError.SELF_REFERENCE in d.send(column("root", "root")))
    }

    @Test
    fun aDanglingReferenceIsRefusedOutsideATurnAndReportedAtItsEnd() {
        val d = Driver()
        assertTrue(A2uiError.DANGLING_REFERENCE in d.send(column("root", "gone")))
        d.begin()
        assertEquals(emptyList(), d.send(column("root", "gone")))
        assertTrue(A2uiError.DANGLING_REFERENCE in d.end())
    }

    @Test
    fun aChainOfMaxDepthPlusOneStreamedOneByOneIsJudgedLikeTheFullCheck() {
        for (length in listOf(maxDepth + 1, maxDepth + 2)) {
            val d = Driver()
            d.begin()
            val ids = (1 until length).map { "c$it" }
            d.send(column("root", ids.first()))
            var refused = false
            ids.forEachIndexed { i, id ->
                val codes =
                    if (i == ids.lastIndex) d.send(blob(id, JsonPrimitive("root")))
                    else d.send(card(id, ids[i + 1]))
                if (A2uiError.RECURSION_LIMIT_EXCEEDED in codes) refused = true
            }
            if (length == maxDepth + 2) assertTrue(refused, "a chain of $length is refused")
            d.end()
        }
    }

    @Test
    fun aHeldValueCycleFallsBackToTheFullCheck() {
        val d = Driver()
        d.begin()
        d.send(column("root", "a", "b"), text("a", "b"), text("b", "a"))
        d.send(text("c"))
        d.send(text("a", "b"))
        d.end()
    }

    @Test
    fun aHostThatIsNotStrictChecksOnlyTheChainLength() {
        val host = SurfaceHost(validator = validator, validationMode = ValidationMode.LENIENT)
        val d = Driver(host, strict = false)
        d.send(column("root", "a"), card("a", "gone"))
        d.send(card("b", "a"), card("a", "b"))
        val ids = (1..maxDepth + 2).map { "c$it" }
        assertTrue(
            A2uiError.RECURSION_LIMIT_EXCEEDED in
                d.send(
                    column("root", ids.first()),
                    *ids.zipWithNext { a, b -> card(a, b) }.toTypedArray(),
                    text(ids.last()),
                )
        )
    }

    @Test
    fun aHostWithAConfigOrThrottledNeverBuildsAGraph() {
        val configured = SurfaceHost(validator = validator, validationMode = ValidationMode.STRICT)
        configured.apply(CreateSurface("s1", catalogId, components = listOf(column("root"))))
        configured.apply(
            UpdateComponents("s1", listOf(column("root", "a"), text("a"))),
            ValidationConfig(allowOrphanComponents = true),
        )
        assertNull(assertNotNull(configured.surfaces["s1"]).heldGraph)
        assertEquals(setOf("root", "a"), configured.surfaces["s1"]!!.components.keys.toSet())

        val throttled =
            SurfaceHost(
                validator = validator,
                validationMode = ValidationMode.STRICT,
                limits = SurfaceHostLimits(maxRepaintsPerSecond = 1000),
            )
        throttled.apply(CreateSurface("s1", catalogId, components = listOf(column("root"))))
        throttled.apply(UpdateComponents("s1", listOf(column("root", "a"), text("a"))))
        assertNull(assertNotNull(throttled.surfaces["s1"]).heldGraph)
    }

    @Test
    fun anApplyOrAnEditThatBypassesTheHostRebuildsTheGraph() {
        val d = Driver()
        d.send(column("root", "a"), text("a"))
        assertNotNull(d.graph())
        val surface = assertNotNull(d.host.surfaces["s1"])
        surface.apply(
            UpdateComponents("s1", listOf(column("root", "a", "b"), text("a"), text("b")))
        )
        assertNull(surface.heldGraph)
        d.held["root"] = column("root", "a", "b")
        d.held["b"] = text("b")
        assertTrue(
            A2uiError.CIRCULAR_REFERENCE in d.send(column("root", "a", "b"), card("b", "root"))
        )
        d.send(text("b", "a"))
        assertNotNull(d.graph())
        surface.mutableComponentsForTest()
        assertNull(surface.heldGraph)
        d.send(column("root", "a", "b"))
    }

    @Test
    fun aSurfaceDeletedAndCreatedAgainStartsFromItsOwnComponents() {
        val d = Driver()
        d.send(column("root", "a"), text("a"))
        d.host.apply(DeleteSurface("s1"))
        d.host.apply(CreateSurface("s1", catalogId, components = listOf(column("root"))))
        d.held.clear()
        d.held["root"] = column("root")
        d.send(column("root", "z"), text("z"))
        assertTrue(A2uiError.ORPHANED_COMPONENT in d.send(text("lost")))
    }

    @Test
    fun aModelSourcePolicyStillCapsHeldModelComponents() {
        val host =
            SurfaceHost(
                validator = validator,
                validationMode = ValidationMode.STRICT,
                modelSourcePolicy =
                    ModelSourcePolicy(maxConcurrentModels = 2, componentName = "Text"),
            )
        val d = Driver(host)
        d.begin()
        d.send(column("root", "a", "b", "c"), text("a"), text("b"))
        val before = host.emittedErrors.size
        host.apply(UpdateComponents("s1", listOf(text("c"))))
        assertTrue(host.emittedErrors.size > before, "a third model component is refused")
        assertEquals(setOf("root", "a", "b"), d.heldProps().keys)
        host.apply(UpdateComponents("s1", listOf(text("a", "again"))))
        assertEquals("again", (d.heldProps().getValue("a")["text"] as JsonPrimitive).content)
    }

    @Test
    fun aBatchThatHoldsRootAndReParentsManyNodesIsJudgedLikeTheFullCheck() {
        val d = Driver()
        val leaves = (1..30).map { "l$it" }
        d.send(column("root", *leaves.toTypedArray()), *leaves.map { text(it) }.toTypedArray())
        d.send(column("root", "g1", "g2"), column("g1"), column("g2", *leaves.toTypedArray()))
        d.send(column("root", "g1"), column("g1", *leaves.toTypedArray()))
        assertTrue(A2uiError.ORPHANED_COMPONENT in d.send(column("g3", "g2")))
    }

    @Test
    fun aRandomStreamIsJudgedLikeTheFullCheckOverTwoHundredSeeds() {
        val pool = listOf("root", "a", "b", "c", "d", "e", "f")
        for (seed in 1..200) {
            val random = Random(seed)
            val d = Driver()
            if (random.nextInt(4) == 0) d.begin()
            repeat(14) {
                val batch =
                    pool.shuffled(random).take(1 + random.nextInt(3)).map { id ->
                        fun ref() =
                            if (random.nextInt(8) == 0) "gone" else pool[random.nextInt(pool.size)]
                        when (random.nextInt(4)) {
                            0 -> column(id, *Array(random.nextInt(3)) { ref() })
                            1 -> card(id, ref())
                            2 -> text(id, if (random.nextBoolean()) ref() else "t")
                            else ->
                                blob(
                                    id,
                                    buildJsonObject { put("k", JsonPrimitive(ref())) },
                                )
                        }
                    }
                if (random.nextInt(10) == 0) d.end().also { if (random.nextBoolean()) d.begin() }
                d.send(*batch.toTypedArray())
            }
        }
    }

    private fun graphOf(vararg props: JsonObject) =
        HeldComponentGraph.build(
            props.associate { p ->
                val id = (p["id"] as JsonPrimitive).content
                id to ComponentNode(id, (p["component"] as JsonPrimitive).content, p)
            },
            validator,
            ValidationMode.STRICT,
            maxDepth,
            catalogId,
        )

    @Test
    fun aHeldChainPastTheLimitAwayFromTheBatchIsNeverClean() {
        val chain = (0..maxDepth + 1).map { card("c$it", "c${it + 1}") } + text("c${maxDepth + 2}")
        assertFalse(graphOf(*chain.toTypedArray()).isClean(mapOf("x" to text("x")), null, true))
    }

    @Test
    fun aHeldSelfReferenceAwayFromTheBatchIsNeverClean() {
        assertFalse(graphOf(column("s", "s")).isClean(mapOf("x" to text("x")), null, true))
    }
}

private typealias JsonObjectBuilderScope = kotlinx.serialization.json.JsonObjectBuilder.() -> Unit
