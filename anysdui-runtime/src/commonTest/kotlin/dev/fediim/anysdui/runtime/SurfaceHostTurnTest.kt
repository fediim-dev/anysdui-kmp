package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * #663: a STRICT validating host keeps a child that has not arrived pending while a turn is open.
 */
class SurfaceHostTurnTest {

    private val catalogId = "urn:test:turn"
    private val common = "https://a2ui.org/specification/v1_0/common_types.json#/\$defs"

    private val validator =
        CatalogValidator.fromJsonString(
            """{ "catalogId": "$catalogId", "components": {
            "Column": { "type": "object", "properties": { "children": { "${'$'}ref": "$common/ChildList" } } },
            "Card": { "type": "object", "properties": { "child": { "${'$'}ref": "$common/Child" } } },
            "Text": { "type": "object", "properties": { "text": { "type": "string" } } }
        } }"""
        )

    private fun strictHost(transport: SduiTransport? = null) =
        SurfaceHost(
            transport = transport,
            validator = validator,
            validationMode = ValidationMode.STRICT,
        )

    private fun node(id: String, component: String, build: JsonObjectBuilder.() -> Unit = {}) =
        buildJsonObject {
            put("id", id)
            put("component", component)
            build()
        }

    private fun column(id: String, vararg children: String) =
        node(id, "Column") { putJsonArray("children") { children.forEach { add(it) } } }

    private fun card(id: String, child: String) = node(id, "Card") { put("child", child) }

    private fun templated(id: String, componentId: String) =
        node(id, "Column") {
            putJsonObject("children") {
                put("componentId", componentId)
                put("path", "/items")
            }
        }

    private fun text(id: String) = node(id, "Text") { put("text", "t") }

    private fun SurfaceHost.codes() = emittedErrors.map { it.code }

    private fun SurfaceHost.create(surfaceId: String, vararg components: JsonObject) =
        apply(CreateSurface(surfaceId, catalogId, components = components.toList()))

    @Test
    fun t1_aChildThatIsNotThereYetIsAcceptedWhileTheTurnIsOpen() {
        val host = strictHost()
        host.beginTurn()
        host.create("s1", column("root", "kid"))
        host.apply(
            UpdateComponents(
                "s1",
                listOf(
                    column("root", "kid", "c", "t"),
                    card("c", "nope"),
                    templated("t", "row"),
                ),
            )
        )
        assertEquals(emptyList(), host.codes())
        assertTrue("t" in assertNotNull(host.surfaces["s1"]).components.keys)

        host.apply(UpdateComponents("s1", listOf(text("kid"), text("row"), text("nope"))))
        host.endTurn()
        assertEquals(emptyList(), host.codes())
    }

    @Test
    fun t2_aChildThatNeverArrivesIsReportedOncePerSurfaceAndKept() {
        val host = strictHost()
        host.beginTurn()
        host.create("s1", column("root", "kid"))
        host.create("s2", column("root", "kid"))
        host.create("s3", column("root", "kid"), text("kid"))
        host.endTurn()
        assertEquals(
            listOf(A2uiError.DANGLING_REFERENCE, A2uiError.DANGLING_REFERENCE),
            host.codes(),
        )
        assertEquals(
            setOf("s1", "s2"),
            host.emittedErrors.map { (it as A2uiError.Surface).surfaceId }.toSet(),
        )
        assertTrue("root" in assertNotNull(host.surfaces["s1"]).components.keys)

        host.endTurn()
        assertEquals(2, host.emittedErrors.size)

        // A turn that touches no surface does not report the dangling one again.
        host.beginTurn()
        host.endTurn()
        assertEquals(2, host.emittedErrors.size)

        // One that touches it without fixing it does.
        host.beginTurn()
        host.apply(UpdateComponents("s1", listOf(column("root", "kid"))))
        host.endTurn()
        assertEquals(3, host.emittedErrors.size)

        // The child sent in the next turn is accepted.
        host.beginTurn()
        host.apply(UpdateComponents("s1", listOf(text("kid"))))
        host.endTurn()
        assertEquals(3, host.emittedErrors.size)
        assertTrue("kid" in assertNotNull(host.surfaces["s1"]).components.keys)
    }

    @Test
    fun t3_aHostWithNoTurnSignalRejectsAtOnce() {
        val host = strictHost()
        host.endTurn()
        host.create("s1", text("root"))
        host.apply(UpdateComponents("s1", listOf(column("root", "missing"))))
        assertEquals(listOf(A2uiError.DANGLING_REFERENCE), host.codes())
        assertEquals(
            "Text",
            assertNotNull(host.surfaces["s1"]).components.getValue("root").component,
        )

        host.beginTurn()
        host.endTurn()
        host.apply(UpdateComponents("s1", listOf(column("root", "missing"))))
        assertEquals(2, host.emittedErrors.size)
        assertEquals("Text", host.surfaces.getValue("s1").components.getValue("root").component)
    }

    @Test
    fun t4_onlyTheDanglingRuleIsRelaxed() {
        fun rejected(code: String, vararg update: JsonObject) {
            val host = strictHost()
            host.beginTurn()
            host.create("s1", column("root", "title"), text("title"))
            host.apply(UpdateComponents("s1", update.toList()))
            assertEquals(listOf(code), host.codes(), code)
            val surface = assertNotNull(host.surfaces["s1"])
            assertEquals(setOf("root", "title"), surface.components.keys.toSet(), code)
            assertEquals("Column", surface.components.getValue("root").component, code)
        }
        rejected(A2uiError.SELF_REFERENCE, card("title", "title"))
        rejected(
            A2uiError.CIRCULAR_REFERENCE,
            column("root", "title"),
            card("title", "root"),
        )
        rejected(A2uiError.ORPHANED_COMPONENT, text("stray"))
        rejected(A2uiError.DUPLICATE_COMPONENT_ID, text("a"), text("a"))
        rejected(A2uiError.VALIDATION_FAILED, text("not an id"))
        val chain =
            (0..SurfaceHost.MAX_NESTING_DEPTH + 1).map { i ->
                val id = if (i == 0) "root" else "c$i"
                if (i == SurfaceHost.MAX_NESTING_DEPTH + 1) text(id) else card(id, "c${i + 1}")
            }
        rejected(A2uiError.RECURSION_LIMIT_EXCEEDED, *chain.toTypedArray())
    }

    @Test
    fun t5_oneBoundedErrorPerSurfaceAndNothingOnOtherHosts() {
        val host = strictHost()
        host.beginTurn()
        host.create(
            "s1",
            node("root", "Column") {
                putJsonArray("children") { repeat(200) { add("m$it") } }
            },
        )
        host.endTurn()
        val error = host.emittedErrors.single()
        assertTrue("(and 199 more)" in error.message, error.message)

        for (other in
            listOf(
                SurfaceHost(validator = validator, validationMode = ValidationMode.LENIENT),
                SurfaceHost(validationMode = ValidationMode.STRICT),
            )) {
            other.beginTurn()
            other.create("s1", column("root", "kid"))
            other.endTurn()
            assertEquals(emptyList(), other.codes())
            assertFalse(other.missingChildrenFailed)
        }
    }

    @Test
    fun aSecondBeginTurnInAnOpenTurnKeepsWhatTheTurnTouched() {
        val host = strictHost()
        host.beginTurn()
        host.create("s1", column("root", "kid"))
        host.beginTurn()
        host.endTurn()
        assertEquals(listOf(A2uiError.DANGLING_REFERENCE), host.codes())
    }

    @Test
    fun surfacesCreatedAndDeletedInOneOpenTurnLeaveNothingTouchedAndNothingReported() {
        val host = strictHost()
        host.beginTurn()
        repeat(500) { i ->
            host.create("x$i", column("root", "kid"))
            host.apply(DeleteSurface("x$i"))
        }
        host.create("keep", column("root", "kid"))
        assertEquals(setOf("keep"), host.touchedInTurn.toSet())
        host.endTurn()
        assertEquals(listOf("keep"), host.emittedErrors.map { (it as A2uiError.Surface).surfaceId })
    }

    @Test
    fun t6_aTurnEndRequestedFromInsideAnApplyRunsAfterThatMessage() {
        lateinit var host: SurfaceHost
        val transport =
            object : SduiTransport {
                var ended = false

                override fun send(message: A2uiMessage) {
                    if (!ended) {
                        ended = true
                        host.endTurn()
                    }
                }

                override val incoming: Flow<A2uiMessage> = emptyFlow()
            }
        host = strictHost(transport)
        host.beginTurn()
        // A theme that fails its checks is reported to the transport while the message is being
        // applied; the surface is still created, with its dangling child.
        host.apply(
            CreateSurface(
                "s1",
                catalogId,
                components = listOf(column("root", "kid")),
                metadata =
                    A2uiMetadata(
                        buildJsonObject { put(CreateSurface.ANYSDUI_THEME, "not a theme") }
                    ),
            )
        )
        assertTrue(transport.ended, "the theme error reached the transport")
        assertEquals(
            listOf(A2uiError.VALIDATION_FAILED, A2uiError.DANGLING_REFERENCE),
            host.codes(),
        )
    }
}
