package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** #791: `SurfaceHost.apply` checks a `createSurface` theme against the held catalog's schema. */
class AgentThemeSchemaTest {

    private class RecordingTransport : SduiTransport {
        val sent = mutableListOf<A2uiMessage>()
        override val incoming: Flow<A2uiMessage> = emptyFlow()

        override fun send(message: A2uiMessage) {
            sent.add(message)
        }

        fun validationErrors() = sent.filterIsInstance<A2uiError.Validation>()
    }

    private val withSchema = "urn:test:themed:1.0.0"
    private val withoutSchema = "urn:test:plain:1.0.0"
    private val base = "/metadata/extensions/anysdui_theme"

    private val extension =
        """
        {"${'$'}defs":{"ThemeSpec":{"type":"object","properties":{
          "mode":{"type":"string","enum":["light","dark","system"]},
          "colors":{"type":"object","additionalProperties":{"type":["string","object"]}},
          "spacing":{"type":"object","additionalProperties":{"type":["number","object"]}}}}}}
        """
            .trimIndent()

    private fun catalog(id: String, extensionJson: String?) =
        CatalogValidator.fromJsonString(
            """{"catalogId":"$id","components":{"Label":{"type":"object","properties":{},"required":[]}}}""",
            extensionJson,
        )

    private val themed
        get() = catalog(withSchema, extension)

    private val plain
        get() = catalog(withoutSchema, null)

    private fun message(
        theme: JsonElement,
        catalogId: String? = withSchema,
        surfaceId: String = "s",
    ) =
        CreateSurface(
            surfaceId = surfaceId,
            catalogId = catalogId,
            metadata =
                A2uiMetadata(
                    extensions = buildJsonObject { put(CreateSurface.ANYSDUI_THEME, theme) }
                ),
        )

    private val goodTheme = buildJsonObject {
        put("mode", "dark")
        put("colors", buildJsonObject { put("primary", "#6750A4") })
        put("spacing", buildJsonObject { put("md", 12) })
    }

    private val badTheme = buildJsonObject { put("mode", "Dark") }

    private fun host(
        validator: SduiValidator,
        transport: RecordingTransport,
        mode: ValidationMode = ValidationMode.STRICT,
    ) = SurfaceHost(transport = transport, validator = validator, validationMode = mode)

    private fun SurfaceHost.surfaceTheme(id: String = "s") = assertNotNull(getSurface(id)).theme

    @Test
    fun h1SatisfyingThemeIsAppliedWithoutError() {
        val transport = RecordingTransport()
        val host = host(themed, transport)
        host.apply(message(goodTheme))
        assertNotNull(host.surfaceTheme())
        assertEquals(emptyList(), transport.validationErrors())
    }

    @Test
    fun h2StrictRefusesAThemeThatBreaksTheSchemaAndKeepsTheSurface() {
        val transport = RecordingTransport()
        val host = host(themed, transport)
        host.apply(message(badTheme))
        assertEquals(listOf("$base/mode"), transport.validationErrors().map { it.path })
        assertNull(host.surfaceTheme())
    }

    @Test
    fun h3LenientRefusesItToo() {
        val transport = RecordingTransport()
        val host = host(themed, transport, ValidationMode.LENIENT)
        host.apply(message(badTheme))
        assertEquals(listOf("$base/mode"), transport.validationErrors().map { it.path })
        assertNull(host.surfaceTheme())
    }

    @Test
    fun h4ACatalogWithoutASchemaAppliesTheTheme() {
        val transport = RecordingTransport()
        val host = host(plain, transport)
        host.apply(message(badTheme, withoutSchema))
        assertNotNull(host.surfaceTheme())
        assertEquals(emptyList(), transport.validationErrors())
    }

    @Test
    fun h5NoCatalogIdMeansNoSchema() {
        val transport = RecordingTransport()
        val host = host(themed, transport, ValidationMode.LENIENT)
        host.apply(message(badTheme, catalogId = null))
        assertNotNull(host.surfaceTheme())
        assertEquals(emptyList(), transport.validationErrors())
    }

    @Test
    fun h6ACompositeUsesTheSchemaOfTheCatalogTheSurfaceNames() {
        val transport = RecordingTransport()
        val host = host(CompositeCatalogValidator.of(themed, plain), transport)
        host.apply(message(badTheme, withoutSchema, "onB"))
        assertNotNull(host.surfaceTheme("onB"))
        assertEquals(emptyList(), transport.validationErrors())
        host.apply(message(badTheme, withSchema, "onA"))
        assertNull(host.surfaceTheme("onA"))
        assertEquals(listOf("$base/mode"), transport.validationErrors().map { it.path })
    }

    @Test
    fun h7TheSpecChecksComeFirstAndAreNotRepeated() {
        val transport = RecordingTransport()
        val host = host(themed, transport)
        // validateThemeSpec refuses the color; the schema would also refuse the mode.
        host.apply(
            message(
                buildJsonObject {
                    put("mode", "Dark")
                    put("colors", buildJsonObject { put("bad", "not_a_hex_color") })
                }
            )
        )
        val paths = transport.validationErrors().map { it.path }
        assertEquals(listOf("$base/colors/bad"), paths)
    }

    @Test
    fun h8AHostWithAModelSourcePolicyChecksTheSchemaToo() {
        val transport = RecordingTransport()
        val host = host(ModelSourceGuard(themed, ModelSourcePolicy()), transport)
        host.apply(message(badTheme))
        assertEquals(listOf("$base/mode"), transport.validationErrors().map { it.path })
        assertTrue(assertNotNull(host.getSurface("s")).theme == null)
    }
}
