package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The DoD pin of #1205 on a STRICT host: `{"@path"}` binds, `{"path"}` is literal data, an unknown
 * single-`@` key or a mixed object is rejected, `@@` unescapes one level.
 */
class ReservedKeyBindingTest {

    private val catalogId = "urn:test:reserved-keys"
    private val common = "https://a2ui.org/specification/v1_0/common_types.json#/\$defs"

    private val validator =
        CatalogValidator.fromJsonString(
            """{ "catalogId": "$catalogId", "components": {
            "Text": { "type": "object", "properties": { "text": { "${'$'}ref": "$common/DynamicString" } } },
            "Probe": { "type": "object", "properties": { "v": { "${'$'}ref": "$common/DynamicValue" } } },
            "List": { "type": "object", "properties": { "children": { "${'$'}ref": "$common/ChildList" } } }
        } }"""
        )

    private val renderer =
        object : CatalogRenderer {
            override val catalogId = this@ReservedKeyBindingTest.catalogId
            override val supportedComponentNames: Set<String> = emptySet()

            @Composable override fun Render(node: ComponentNode, scope: RenderScope) = Unit
        }

    private val data = buildJsonObject { put("x", "from the model") }

    private fun host() = SurfaceHost(validator = validator, validationMode = ValidationMode.STRICT)

    private fun probe(value: JsonElement) = buildJsonObject {
        put("id", "root")
        put("component", "Probe")
        put("v", value)
    }

    private fun obj(build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) =
        buildJsonObject(build)

    private fun createWith(host: SurfaceHost, vararg components: JsonObject) {
        host.apply(
            CreateSurface("s", catalogId, components = components.toList(), dataModel = data)
        )
    }

    private fun resolved(host: SurfaceHost, value: JsonElement): JsonElement? {
        val surface = assertNotNull(host.surfaces["s"], "${host.emittedErrors.toList()}")
        return RenderScope(surface, renderer).resolveValue(value)
    }

    @Test
    fun testAtPathBindsToTheModelValue() {
        val host = host()
        createWith(
            host,
            buildJsonObject {
                put("id", "root")
                put("component", "Text")
                put("text", obj { put("@path", "/x") })
            },
        )
        assertEquals(emptyList(), host.emittedErrors.toList())
        assertEquals(
            JsonPrimitive("from the model"),
            resolved(host, obj { put("@path", "/x") }),
        )
    }

    @Test
    fun testBarePathObjectIsLiteralDataWithoutError() {
        val host = host()
        val literal = obj { put("path", "/x") }
        createWith(host, probe(literal))
        assertEquals(emptyList(), host.emittedErrors.toList())
        assertEquals(literal, resolved(host, literal))
    }

    @Test
    fun testBareCallObjectIsLiteralData() {
        val host = host()
        val literal = obj { put("call", "formatString") }
        createWith(host, probe(literal))
        assertEquals(emptyList(), host.emittedErrors.toList())
        assertEquals(literal, resolved(host, literal))
    }

    @Test
    fun testUnknownAndMixedReservedKeysFailValidationAtThePropertyPointer() {
        val rejected =
            listOf(
                obj { put("@foo", 1) },
                obj { put("@", 1) },
                obj {
                    put("@path", "/a")
                    put("extra", 1)
                },
                obj {
                    put("@call", "x")
                    put("@path", "/a")
                },
            )
        for (value in rejected) {
            val host = host()
            createWith(host, probe(value))
            val errors = host.emittedErrors.filterIsInstance<A2uiError.Validation>()
            assertTrue(errors.isNotEmpty(), "$value must be rejected")
            assertEquals(A2uiError.VALIDATION_FAILED, errors.first().code, "$value")
            assertTrue(errors.first().path.endsWith("/v"), "${errors.first().path} for $value")
        }
    }

    @Test
    fun testDoubledAtIsAcceptedAndUnescapedOnce() {
        val host = host()
        val escaped = obj { put("@@path", "/s") }
        createWith(host, probe(escaped))
        assertEquals(emptyList(), host.emittedErrors.toList())
        assertEquals(obj { put("@path", "/s") }, resolved(host, escaped))

        val nested = obj { put("a", obj { put("@@b", 1) }) }
        assertEquals(nested, resolved(host, nested))
    }

    @Test
    fun testAtCallIndexWorksInATemplateAndAtPathIndexStillResolves() {
        val host = host()
        createWith(
            host,
            buildJsonObject {
                put("id", "root")
                put("component", "List")
                put(
                    "children",
                    obj {
                        put("componentId", "row")
                        put("path", "/items")
                    },
                )
            },
            buildJsonObject {
                put("id", "row")
                put("component", "Text")
                put(
                    "text",
                    obj {
                        put("@call", "@index")
                        put("args", obj {})
                    },
                )
            },
        )
        assertEquals(emptyList(), host.emittedErrors.toList())
        val surface = assertNotNull(host.surfaces["s"])
        val inRow = RenderScope(surface, renderer, index = 2)
        assertEquals(JsonPrimitive(2), inRow.resolveValue(obj { put("@call", "@index") }))
        assertNull(RenderScope(surface, renderer).resolveValue(obj { put("@path", "/missing") }))
    }

    /**
     * #1205 L4: a host that does not reject the shape reads it as a literal, never as a binding.
     */
    @Test
    fun testALenientHostReadsABadReservedKeyShapeAsALiteral() {
        val shapes =
            listOf(
                obj {
                    put("@path", "/x")
                    put("extra", 1)
                },
                obj {
                    put("@call", "formatString")
                    put("args", obj { put("value", "hi") })
                    put("extra", 1)
                },
                obj {
                    put("@path", "/x")
                    put("@call", "formatString")
                },
                obj {
                    put("@foo", 1)
                    put("a", 1)
                },
            )
        val host = SurfaceHost(validator = validator, validationMode = ValidationMode.LENIENT)
        createWith(
            host,
            buildJsonObject {
                put("id", "root")
                put("component", "Text")
                put("text", "ok")
            },
        )
        for (shape in shapes) assertEquals(shape, resolved(host, shape), "$shape")
    }
}
