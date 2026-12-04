package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * The classifier on the repository's own catalogs, with the errors the runtime's validator really
 * returns. Moved from the server's `ModelReadableErrorsTest`; the tree is checked as the
 * playground checks it, with the compose-3d catalog held beside the surface's.
 */
class ModelReadableErrorVendoredTest {
    private fun catalog(file: String): CatalogValidator =
        CatalogValidator.fromJsonObject(
            Json.parseToJsonElement(
                    File(AgentConformanceSuite.repoRoot, "contract/catalogs/$file").readText()
                )
                .jsonObject
        )

    private val material3 = catalog("compose-material3-catalog.json")
    private val foundation = catalog("compose-foundation-catalog.json")
    private val threeD = catalog("compose-3d-catalog.json")
    private val material3Names = material3.components.keys.toList()

    private fun node(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    private fun column(vararg children: String) =
        node(
            """{"id":"root","component":"M3Column","content":[${children.joinToString(",") { "\"$it\"" }}]}"""
        )

    private fun errors(
        components: List<JsonObject>,
        owner: CatalogValidator = material3,
    ): List<ModelReadableError> {
        val owners = listOf(owner, threeD)
        val raw =
            CompositeCatalogValidator(owners)
                .validateTree(
                    components,
                    "s1",
                    ValidationMode.STRICT,
                    defaultCatalogId = owner.catalogId,
                )
        return classifyComponentErrors(raw.errors, components, owners, owner.catalogId)
    }

    private fun single(
        components: List<JsonObject>,
        owner: CatalogValidator = material3,
    ): ModelReadableError = errors(components, owner).single()

    @Test
    fun `unknown component is reported with its name, path and the allowed names`() {
        val error = single(listOf(column("b"), node("""{"id":"b","component":"Button"}""")))

        assertEquals(ModelErrorKind.UNKNOWN_COMPONENT, error.kind)
        assertEquals("/components/1/component", error.path)
        assertEquals("Button", error.unknownName)
        assertEquals(material3Names, error.allowed, "only the catalog the node resolves to")
    }

    @Test
    fun `unknown component on the foundation catalog, which has no Button`() {
        val error = single(listOf(node("""{"id":"b","component":"Button"}""")), foundation)
        assertEquals(ModelErrorKind.UNKNOWN_COMPONENT, error.kind)
        assertEquals("Button", error.unknownName)
    }

    @Test
    fun `a non-string component is an invalid value, a missing one is missing`() {
        val invalid = single(listOf(node("""{"id":"x","component":{"name":"M3Text"}}""")))
        assertEquals(ModelErrorKind.INVALID_VALUE, invalid.kind)
        assertEquals("/components/0/component", invalid.path)
        assertEquals(null, invalid.unknownName)

        val missing = single(listOf(node("""{"id":"x"}""")))
        assertEquals(ModelErrorKind.MISSING_REQUIRED, missing.kind)
        assertEquals("/components/0/component", missing.path)
    }

    @Test
    fun `a missing or non-scalar id is reported at the id path`() {
        val missing = single(listOf(node("""{"component":"M3Text","text":"Hi"}""")))
        assertEquals(ModelErrorKind.MISSING_REQUIRED, missing.kind)
        assertEquals("/components/0/id", missing.path)

        val invalid = single(listOf(node("""{"id":{"a":1},"component":"M3Text","text":"Hi"}""")))
        assertEquals(ModelErrorKind.INVALID_VALUE, invalid.kind)
        assertEquals("/components/0/id", invalid.path)
    }

    @Test
    fun `bad enum value lists the allowed values`() {
        val text = node("""{"id":"b","component":"M3Text","text":"Hi","textAlign":"diagonal"}""")
        val error = single(listOf(text))

        assertEquals(ModelErrorKind.INVALID_ENUM, error.kind)
        assertEquals("/components/0/textAlign", error.path)
        assertEquals(listOf("left", "right", "center", "justify", "start", "end"), error.allowed)
    }

    @Test
    fun `unknown property names the property and lists the declared ones`() {
        val error =
            single(listOf(node("""{"id":"t","component":"M3Text","text":"Hi","fontSize":12}""")))

        assertEquals(ModelErrorKind.UNKNOWN_PROPERTY, error.kind)
        assertEquals("/components/0/fontSize", error.path)
        assertEquals("fontSize", error.unknownName)
        assertEquals(
            listOf(
                    "@accessibility",
                    "color",
                    "maxLines",
                    "minLines",
                    "modifier",
                    "overflow",
                    "softWrap",
                    "style",
                    "text",
                    "textAlign",
                )
                .sorted(),
            error.allowed!!.sorted(),
        )
    }

    @Test
    fun `missing required property is reported at its path`() {
        val error = single(listOf(node("""{"id":"t","component":"M3Text"}""")))
        assertEquals(ModelErrorKind.MISSING_REQUIRED, error.kind)
        assertEquals("/components/0/text", error.path)
    }

    @Test
    fun `unknown colour token lists the catalog's colour tokens`() {
        val card =
            node(
                """{"id":"c","component":"M3Card","content":[],"containerColor":{"type":"color","value":"blue"}}"""
            )
        val error = single(listOf(card))

        assertEquals(ModelErrorKind.INVALID_VALUE, error.kind)
        assertEquals("/components/0/containerColor", error.path)
        assertTrue("blue" in error.expected, error.expected)
        val tokens = material3.colorTokens
        assertTrue(tokens.isNotEmpty())
        assertEquals(tokens.sorted(), error.allowed)
    }

    @Test
    fun `a ref shape error keeps the path and the validator message`() {
        val error =
            single(listOf(node("""{"id":"t","component":"M3Text","text":["not","a","string"]}""")))
        assertEquals(ModelErrorKind.INVALID_VALUE, error.kind)
        assertEquals("/components/0/text", error.path)
        assertTrue(error.expected.startsWith("Expected DynamicString"), error.expected)
        assertEquals(null, error.allowed)
    }

    @Test
    fun `an unheld catalogId is an invalid value listing the held ids`() {
        val error =
            single(
                listOf(
                    node("""{"id":"t","component":"M3Text","catalogId":"urn:nope","text":"Hi"}""")
                )
            )
        assertEquals(ModelErrorKind.INVALID_VALUE, error.kind)
        assertEquals("/components/0/@catalogId", error.path)
        assertEquals(listOf(material3.catalogId, threeD.catalogId), error.allowed)
    }

    @Test
    fun `a huge value is capped and stripped of control characters`() {
        // The validator now bounds what its messages repeat, so the classifier is fed a
        // message of the old size: it must still cap whatever text a validator hands it.
        val huge = "x".repeat(200_000) + "\u0007\n"
        val tree = listOf(node("""{"id":"t","component":"M3Text","text":"Hi"}"""))
        val raw =
            listOf(
                A2uiError.Validation(
                    message = "Expected DynamicString, got: $huge",
                    surfaceId = "s1",
                    path = "/components/0/text",
                )
            )
        val error =
            classifyComponentErrors(raw, tree, listOf(material3, threeD), material3.catalogId)
                .single()

        assertTrue(error.expected.length <= 201, "expected is ${error.expected.length} chars")
        assertFalse(error.expected.any { it.isISOControl() })
        assertTrue(error.expected.endsWith("…"))
    }

    @Test
    fun `a long unknown name is truncated and a slash in a key is escaped`() {
        val longName = "B".repeat(500) + "\u0000"
        val error =
            single(
                listOf(node("""{"id":"b","component":"$longName"}""".replace("\u0000", "\\u0000")))
            )
        assertEquals(65, error.unknownName!!.length)
        assertFalse(error.unknownName!!.any { it.isISOControl() })

        val slash =
            single(listOf(node("""{"id":"t","component":"M3Text","text":"Hi","a/b~c":1}""")))
        assertEquals("/components/0/a~1b~0c", slash.path)
        assertEquals("a/b~c", slash.unknownName)
    }

    @Test
    fun `a nested key with slash and tilde is escaped segment by segment`() {
        val card =
            node(
                """{"id":"c","component":"M3Card","content":[],"containerColor":{"type":"color","value":"primary","a/b~c":1}}"""
            )
        val error = single(listOf(card))

        assertEquals(ModelErrorKind.INVALID_VALUE, error.kind)
        assertEquals("/components/0/containerColor/a~1b~0c", error.path)
    }

    @Test
    fun `a nested fault inside an array keeps the index as its own segment`() {
        val text =
            node(
                """{"id":"t","component":"M3Text","text":"Hi","modifier":[{"type":"fillMaxWidth"},{"type":"spin"}]}"""
            )
        val errors = errors(listOf(text))

        assertTrue(errors.isNotEmpty())
        assertTrue(errors.all { it.path.startsWith("/components/0/modifier/1") }, errors.toString())
    }

    @Test
    fun `validating and classifying a node of 20,000 unknown keys stays under 3 s`() {
        val keys = 20_000
        val tree =
            listOf(
                node(
                    buildJsonObject {
                        put("id", "t")
                        put("component", "M3Text")
                        put("text", "Hi")
                        repeat(keys) { put("k$it", 1) }
                    }
                        .toString()
                )
            )

        val started = System.nanoTime()
        val errors = errors(tree)
        val elapsedMs = (System.nanoTime() - started) / 1_000_000

        // The runtime lists 100 errors for one component and counts the rest in one last error
        //, so the
        // classifier sees 101 of them; the time bound still covers validating and classifying a
        // node of 20,000 keys.
        assertEquals(101, errors.size)
        assertEquals(100, errors.count { it.kind == ModelErrorKind.UNKNOWN_PROPERTY })
        // The 101st error is the runtime's count of the rest, which the classifier keeps in
        // `expected`.
        assertEquals(ModelErrorKind.INVALID_VALUE, errors.last().kind)
        assertTrue(
            "${keys - 100} more are not listed" in errors.last().expected,
            errors.last().expected,
        )
        assertTrue(elapsedMs < 3_000, "classification took $elapsedMs ms")
    }

    @Test
    fun `a name the compose-3d catalog declares gets its catalog id as a hint`() {
        val unstamped =
            single(
                listOf(
                    column("m"),
                    node("""{"id":"m","component":"Model3D","src":"https://example.com/a.glb"}"""),
                )
            )
        assertEquals(ModelErrorKind.UNKNOWN_COMPONENT, unstamped.kind)
        assertEquals(material3Names, unstamped.allowed)
        assertTrue(
            "\"@catalogId\": \"${threeD.catalogId}\"" in unstamped.expected,
            unstamped.expected,
        )
    }

    @Test
    fun `a Button is offered the design system's own button`() {
        val node = node("""{"id":"b","component":"Button"}""")
        assertEquals("Did you mean 'M3Button'?", single(listOf(node)).hint)
    }

    @Test
    fun `text on a button points to a separate text component in its content`() {
        val node = node("""{"id":"b","component":"M3Button","text":"Save"}""")
        val error = errors(listOf(node)).single { it.kind == ModelErrorKind.UNKNOWN_PROPERTY }
        val hint = error.hint.orEmpty()
        assertTrue("text component" in hint && "'content'" in hint, hint)
    }
}
