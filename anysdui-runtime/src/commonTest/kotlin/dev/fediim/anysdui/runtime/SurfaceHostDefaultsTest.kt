package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** #1732: a host built with only a transport and `registrations` validates STRICT with limits. */
class SurfaceHostDefaultsTest {

    private val catalogId = "urn:test:defaults"
    private val common = "https://a2ui.org/specification/v1_0/common_types.json#/\$defs"

    private class RecordingTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()

        override fun send(message: A2uiMessage) {
            sent.add(message)
        }

        override val incoming = emptyFlow<A2uiMessage>()
    }

    private class NoopRenderer(override val catalogId: String) : CatalogRenderer {
        override val supportedComponentNames: Set<String> = setOf("Column", "Leaf")

        @Composable override fun Render(node: ComponentNode, scope: RenderScope) {}
    }

    private val transport = RecordingTransport()

    private val host =
        SurfaceHost(
            registrations =
                listOf(
                    CatalogRegistration(
                        NoopRenderer(catalogId),
                        CatalogValidator.fromJsonString(
                            """{ "catalogId": "$catalogId", "components": {
                            "Column": { "type": "object", "properties": { "children": { "${'$'}ref": "$common/ChildList" } } },
                            "Leaf": { "type": "object", "properties": {} }
                        } }"""
                        ),
                    )
                ),
            transport = transport,
        )

    private fun leaf(id: String) = buildJsonObject {
        put("id", id)
        put("component", "Leaf")
    }

    /** A `root` Column over `n - 1` leaves: reachable, so only the catalog and limits judge it. */
    private fun tree(n: Int): List<JsonObject> {
        val root = buildJsonObject {
            put("id", "root")
            put("component", "Column")
            putJsonArray("children") { (1 until n).forEach { add("c$it") } }
        }
        return listOf(root) + (1 until n).map { leaf("c$it") }
    }

    private fun create(
        id: String,
        components: List<JsonObject> = listOf(leaf("root")),
        model: JsonObject? = null,
    ) = host.apply(CreateSurface(id, catalogId, components = components, dataModel = model))

    private fun modelOf(bytes: Int) = buildJsonObject { put("k", "a".repeat(bytes - 8)) }

    private fun errors() = host.emittedErrors.toList()

    @Test
    fun theHostDefaultsToStrictWithTheDefaultLimits() {
        assertEquals(ValidationMode.STRICT, host.validationMode)
        assertEquals(SurfaceHostLimits.DEFAULT, host.limits)
        assertNotNull(host.validator)
    }

    @Test
    fun aCatalogBreakingMessageIsRefused() {
        host.apply(
            CreateSurface(
                "s",
                catalogId,
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "NotInTheCatalog")
                        }
                    ),
            )
        )
        assertTrue("s" !in host.surfaces)
        assertTrue(errors().isNotEmpty())
        assertTrue(transport.sent.any { it is A2uiError })
    }

    @Test
    fun aNonIdentifierIdAndARootlessUpdateAreRefused() {
        create("s")
        host.apply(UpdateComponents("s", listOf(leaf("bad id"))))
        assertEquals(1, errors().size)
        assertTrue("bad id" !in host.surfaces.getValue("s").components)

        host.apply(CreateSurface("rootless", catalogId))
        host.apply(UpdateComponents("rootless", listOf(leaf("x"))))
        val error = assertIs<A2uiError.Validation>(errors()[1])
        assertEquals(2, errors().size)
        assertEquals("/components", error.path)
        assertTrue(error.message.startsWith("Missing root component"), error.message)
        assertTrue("x" !in host.surfaces.getValue("rootless").components)
    }

    @Test
    fun aSurfaceTakesTwoHundredComponentsAndNotOneMore() {
        create("at", tree(200))
        assertEquals(200, host.surfaces.getValue("at").components.size)
        assertEquals(emptyList(), errors())

        create("over", tree(201))
        assertTrue("over" !in host.surfaces)
        val error = assertIs<A2uiError.Validation>(errors().single())
        assertEquals("/components", error.path)
    }

    @Test
    fun theSeventeenthSurfaceIsRefused() {
        repeat(16) { create("s$it") }
        assertEquals(emptyList(), errors())
        create("s16")
        assertTrue("s16" !in host.surfaces)
        val error = assertIs<A2uiError.Surface>(errors().single())
        assertEquals(SurfaceHost.SURFACE_LIMIT_EXCEEDED, error.code)
    }

    @Test
    fun aDataModelTakesTheBoundAndNotOneByteMore() {
        create("at", model = modelOf(256 * 1024))
        assertTrue("at" in host.surfaces)
        assertEquals(emptyList(), errors())

        create("over", model = modelOf(256 * 1024 + 1))
        assertTrue("over" !in host.surfaces)
        assertEquals("/dataModel", assertIs<A2uiError.Validation>(errors().single()).path)
    }

    @Test
    fun aDefaultHostShowsAnApplyAtOnce() {
        create("s", tree(5))
        assertEquals(5, host.surfaces.getValue("s").components.size)
        host.apply(UpdateComponents("s", tree(6)))
        assertEquals(emptyList(), errors())
        assertTrue("c5" in host.surfaces.getValue("s").components)

        host.apply(UpdateDataModel("s", path = "/k", value = JsonPrimitive("v")))
        assertEquals(emptyList(), errors())
        assertEquals(JsonPrimitive("v"), host.surfaces.getValue("s").dataModel["/k"])
    }

    @Test
    fun aBareHostIsStrictForIntegrityAndBlindToTheCatalog() {
        val bare = SurfaceHost()
        assertEquals(ValidationMode.STRICT, bare.validationMode)
        assertEquals(SurfaceHostLimits.DEFAULT, bare.limits)
        bare.apply(CreateSurface("s", components = listOf(leaf("root"))))
        bare.apply(UpdateComponents("s", listOf(leaf("bad id"))))
        assertEquals(1, bare.emittedErrors.size)
        val unknown = buildJsonObject {
            put("id", "known")
            put("component", "TypeNoCatalogKnows")
        }
        bare.apply(UpdateComponents("s", listOf(unknown)))
        assertEquals(1, bare.emittedErrors.size)
        assertTrue("known" in bare.surfaces.getValue("s").components)
    }
}
