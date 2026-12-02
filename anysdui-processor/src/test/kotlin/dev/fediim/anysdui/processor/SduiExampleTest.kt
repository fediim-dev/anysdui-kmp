@file:Suppress("OPT_IN_USAGE", "OPT_IN_USAGE_ERROR")

package dev.fediim.anysdui.processor

import com.tschuchort.compiletesting.JvmCompilationResult
import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.tschuchort.compiletesting.kspArgs
import com.tschuchort.compiletesting.kspSourcesDir
import com.tschuchort.compiletesting.symbolProcessorProviders
import com.tschuchort.compiletesting.useKsp2
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

/** #344: `@SduiExample`, `@SduiUsage` and the `anysdui.instructions` option. */
class SduiExampleTest {

    private val catalogId = "urn:anysdui:test:1.0.0"

    private val validExample =
        """
        [
          {"version": "1.0", "createSurface": {"surfaceId": "example"}},
          {"version": "1.0", "updateComponents": {"surfaceId": "example", "components": [
            {"id": "root", "component": "Stack", "content": ["title"]},
            {"id": "title", "component": "Label", "text": "Hello", "variant": "secondValue"}
          ]}}
        ]
        """
            .trimIndent()

    /**
     * A Kotlin string literal for [text]: an annotation argument cannot be a nested raw string
     * here.
     */
    private fun literal(text: String): String =
        "\"" +
            text
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("$", "\\$")
                .replace("\n", "\\n")
                .replace(0x9b.toChar().toString(), "\\" + "u009b") +
            "\""

    /**
     * A container (`Stack`), a leaf with a required String and an enum (`Label`), and `Gap`, used
     * by no example.
     */
    private fun fixture(
        labelAnnotations: String =
            "@SduiExample(name = \"greeting\", json = ${literal(validExample)})",
        stackAnnotations: String = "",
        catalogAnnotation: String = "",
    ) =
        SourceFile.kotlin(
            "ExampleComponents.kt",
            """
        package dev.fediim.anysdui.test

        import androidx.compose.runtime.Composable
        import dev.fediim.anysdui.annotations.SduiCatalog
        import dev.fediim.anysdui.annotations.SduiChildren
        import dev.fediim.anysdui.annotations.SduiComponent
        import dev.fediim.anysdui.annotations.SduiDefault
        import dev.fediim.anysdui.annotations.SduiExample
        import dev.fediim.anysdui.annotations.SduiUsage

        object DsTheme

        $catalogAnnotation

        enum class Variant { FIRST_VALUE, SECOND_VALUE }

        $stackAnnotations
        @SduiComponent
        @Composable
        fun Stack(@SduiChildren content: @Composable () -> Unit) {}

        $labelAnnotations
        @SduiComponent
        @Composable
        fun Label(
            text: String,
            @SduiDefault("Variant.FIRST_VALUE")
            variant: Variant = Variant.FIRST_VALUE
        ) {}

        @SduiComponent
        @Composable
        fun Gap() {}
        """
                .trimIndent(),
        )

    private fun compilation(source: SourceFile, extraArgs: Map<String, String> = emptyMap()) =
        KotlinCompilation().apply {
            useKsp2()
            sources = listOf(source)
            symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
            inheritClassPath = true
            kspArgs =
                (mapOf(
                        "anysdui.catalogId" to "urn:anysdui:test",
                        "anysdui.libraryVersion" to "1.0.0",
                    ) + extraArgs)
                    .toMutableMap()
        }

    private fun KotlinCompilation.generated(relativePath: String): File? =
        kspSourcesDir.walkTopDown().firstOrNull {
            it.isFile && it.invariantSeparatorsPath.endsWith("/$relativePath")
        }

    @Test
    fun `rule 2 - the prefixed version v1_0 fails at the first message`() {
        // #1567: only the bare "1.0" is accepted; this subject keeps the literal on purpose.
        assertRejected(
            example(validExample.replace("\"version\": \"1.0\"", "\"version\": \"v1.0\"")),
            prefix + "/0/version: expected \"1.0\"",
        )
    }

    private fun example(json: String, name: String = "greeting") =
        fixture(labelAnnotations = "@SduiExample(name = ${literal(name)}, json = ${literal(json)})")

    private fun assertRejected(
        source: SourceFile,
        expectedMessage: String,
        writesNothing: Boolean = true,
    ) {
        val compilation = compilation(source)
        val result: JvmCompilationResult = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode, expectedMessage)
        if (writesNothing)
            assertNull(
                compilation.generated("catalog.json"),
                "no catalog.json may be written for: $expectedMessage",
            )
        assertTrue(
            result.messages.contains(expectedMessage),
            "expected <$expectedMessage> in:\n${result.messages}",
        )
    }

    private fun messages(vararg components: String, extra: String = "") =
        """
        [
          {"version": "1.0", "createSurface": {"surfaceId": "example"}},
          {"version": "1.0", "updateComponents": {"surfaceId": "example", "components": [${components.joinToString()}]}}$extra
        ]
    """
            .trimIndent()

    private val root = """{"id": "root", "component": "Stack", "content": ["title"]}"""
    private val title = """{"id": "title", "component": "Label", "text": "Hello"}"""
    private val ownLabel = """{"id": "own", "component": "Label", "text": "Hello"}"""
    private val prefix = "@SduiExample \"greeting\" on Label: "

    @Test
    fun `rule 1 - a name that is not kebab-case fails`() {
        assertRejected(
            example(validExample, name = "Greeting_One"),
            "@SduiExample \"Greeting_One\" on Label: name: expected a kebab-case name used once",
        )
    }

    @Test
    fun `rule 1 - a long name is cut in both places the message repeats it`() {
        val cut = "A".repeat(80)
        assertRejected(
            example(validExample, name = "A".repeat(1000)),
            "@SduiExample \"$cut\" on Label: name: expected a kebab-case name used once, got \"$cut\"",
        )
    }

    @Test
    fun `rule 1 - a name used twice in the catalog fails`() {
        assertRejected(
            fixture(
                stackAnnotations =
                    "@SduiExample(name = \"greeting\", json = ${literal(validExample)})"
            ),
            "@SduiExample \"greeting\" on Stack: name: expected a kebab-case name used once",
        )
    }

    @Test
    fun `malformed JSON fails`() {
        assertRejected(example("[{"), prefix + "(root): expected a JSON array of messages")
    }

    @Test
    fun `rule 2 - the list shape, createSurface, surfaceId, version and envelope keys are checked`() {
        assertRejected(
            example("{}"),
            prefix + "(root): expected a non-empty JSON array of messages",
        )
        assertRejected(
            example(
                """[{"version": "1.0", "updateComponents": {"surfaceId": "example", "components": [$root, $title]}}]"""
            ),
            prefix + "/0: expected a createSurface message with a surfaceId",
        )
        assertRejected(
            example(
                validExample.replace(
                    "{\"surfaceId\": \"example\"}}",
                    "{\"surfaceId\": \"example\", \"catalogId\": \"$catalogId\"}}",
                )
            ),
            prefix + "/0/createSurface/catalogId: expected no catalogId (the processor writes it)",
        )
        assertRejected(
            example(
                validExample.replace(
                    "\"updateComponents\": {\"surfaceId\": \"example\"",
                    "\"updateComponents\": {\"surfaceId\": \"other\"",
                )
            ),
            prefix + "/1/updateComponents/surfaceId: expected \"example\", got \"other\"",
        )
        assertRejected(
            example(
                validExample.replace(
                    "{\"version\": \"1.0\", \"updateComponents\"",
                    "{\"updateComponents\"",
                )
            ),
            prefix + "/1/version: expected \"1.0\"",
        )
        assertRejected(
            example(
                messages(
                    root,
                    title,
                    extra =
                        """, {"version": "1.0", "updateDataModel": {"surfaceId": "example", "value": {}}, "note": "x"}""",
                )
            ),
            prefix +
                "/2/note: expected only version and one of updateComponents, updateDataModel, deleteSurface",
        )
        assertRejected(
            example(messages(root, title, extra = """, {"version": "1.0"}""")),
            prefix + "/2: expected one of updateComponents, updateDataModel, deleteSurface",
        )
    }

    @Test
    fun `rule 3 - ids are unique strings and one node is root`() {
        assertRejected(
            example(messages(root, title, title)),
            prefix +
                "/1/updateComponents/components/2/id: expected a unique string id, got \"title\"",
        )
        assertRejected(
            example(
                messages("""{"id": "top", "component": "Stack", "content": ["title"]}""", title)
            ),
            prefix + "/1/updateComponents/components: expected a node with id root",
        )
    }

    @Test
    fun `rule 4 - a node names a component of this catalog and no catalogId`() {
        assertRejected(
            example(messages(root, title, """{"id": "extra", "component": "Unknown"}""")),
            prefix +
                "/1/updateComponents/components/2/component: expected one of Gap, Label, Stack, got \"Unknown\"",
        )
        assertRejected(
            example(
                messages(
                    root,
                    """{"id": "title", "component": "Label", "text": "Hello", "@catalogId": "$catalogId"}""",
                )
            ),
            "$prefix/1/updateComponents/components/1/@catalogId: expected no @catalogId on a node",
        )
    }

    @Test
    fun `rule 4 - a node naming another catalog is not checked and is never an x-example`() {
        val foreign =
            """{"id": "title", "@catalogId": "urn:other:1.0.0", "component": "Row", "colour": "red"}"""
        val compilation = compilation(example(messages(root, foreign, ownLabel)))
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        val components =
            Json.parseToJsonElement(assertNotNull(compilation.generated("catalog.json")).readText())
                .jsonObject
                .getValue("components")
                .jsonObject
        assertFalse(components.containsKey("Row"))

        assertRejected(
            example(
                messages(
                    root,
                    """{"id": "title", "@catalogId": 1, "component": "Label", "text": "Hello"}""",
                )
            ),
            "$prefix/1/updateComponents/components/1/@catalogId: expected no @catalogId on a node",
        )
        assertRejected(
            example(
                messages(
                    root,
                    """{"id": "title", "@catalogId": "urn:other:1.0.0", "component": 2}""",
                )
            ),
            prefix + "/1/updateComponents/components/1/component: expected a string component name",
        )
    }

    @Test
    fun `a foreign node named like a component does not become its x-example`() {
        val foreignLabel =
            """{"id": "alien", "@catalogId": "urn:other:1.0.0", "component": "Label", "text": "Alien"}"""
        val stackRoot = """{"id": "root", "component": "Stack", "content": ["alien", "own"]}"""
        val compilation =
            compilation(
                fixture(
                    labelAnnotations = "",
                    stackAnnotations =
                        "@SduiExample(name = \"alpha\", json = ${literal(messages(stackRoot, foreignLabel, ownLabel))})",
                )
            )
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        val components =
            Json.parseToJsonElement(assertNotNull(compilation.generated("catalog.json")).readText())
                .jsonObject
                .getValue("components")
                .jsonObject
        assertEquals(
            JsonPrimitive("Hello"),
            components.getValue("Label").jsonObject.getValue("x-example").jsonObject["text"],
        )
    }

    @Test
    fun `rule 5 - an undeclared property fails`() {
        assertRejected(
            example(
                messages(
                    root,
                    """{"id": "title", "component": "Label", "text": "Hello", "colour": "red"}""",
                )
            ),
            prefix +
                "/1/updateComponents/components/1/colour: expected one of the declared properties text, variant",
        )
    }

    /**
     * #838: the basic schema style declares `weight` on every component, so an example of such a
     * catalog may use it.
     */
    @Test
    fun `rule 5 - weight is a declared property in the basic schema style only, and a number`() {
        val basic = mapOf("anysdui.schemaStyle" to "a2ui-basic")
        val weighted = """{"id": "title", "component": "Label", "text": "Hello", "weight": 1}"""

        val accepted = compilation(example(messages(root, weighted)), basic)
        assertEquals(
            KotlinCompilation.ExitCode.OK,
            accepted.compile().exitCode,
            "a numeric weight in the basic style",
        )
        val written =
            Json.parseToJsonElement(accepted.generated("examples/greeting.json")!!.readText())
                .toString()
        assertTrue("\"weight\":1" in written, written)

        for (bad in listOf("\"wide\"", "\"1\"", "true", "[1]")) {
            val result =
                compilation(
                        example(
                            messages(root, weighted.replace("\"weight\": 1", "\"weight\": $bad"))
                        ),
                        basic,
                    )
                    .compile()
            assertEquals(
                KotlinCompilation.ExitCode.COMPILATION_ERROR,
                result.exitCode,
                "weight $bad",
            )
            assertTrue(
                result.messages.contains(
                    prefix + "/1/updateComponents/components/1/weight: expected a number, got $bad"
                ),
                result.messages,
            )
        }

        assertRejected(
            example(messages(root, weighted)),
            prefix +
                "/1/updateComponents/components/1/weight: expected one of the declared properties text, variant",
        )
    }

    @Test
    fun `rule 6 - a missing required property fails`() {
        assertRejected(
            example(messages(root, """{"id": "title", "component": "Label"}""")),
            prefix + "/1/updateComponents/components/1: expected required property text",
        )
    }

    @Test
    fun `rule 7 - an enum literal outside the declared values fails with the path and the expected values`() {
        assertRejected(
            example(validExample.replace("secondValue", "thirdValue")),
            prefix +
                "/1/updateComponents/components/1/variant: expected one of firstValue, secondValue, got \"thirdValue\"",
        )
    }

    /**
     * #911: the JSON reader takes any unquoted token as a literal, and the writer turns `hello`
     * into "hello" and `1f` into 1.0.
     */
    @Test
    fun `rule 10 - an unquoted value that is not a JSON literal fails`() {
        for (token in
            listOf("hello", "1f", "NaN", "Infinity", ".5", "+1", "01", "True", "1e", "-")) {
            assertRejected(
                example(validExample.replace("\"Hello\"", token)),
                prefix +
                    "/1/updateComponents/components/1/text: expected a quoted string, a number, true, false or null, got $token\n",
            )
        }
    }

    @Test
    fun `rule 10 - an unquoted value is found at any depth and its echo is cut`() {
        val nested =
            """, {"version": "1.0", "updateDataModel": {"surfaceId": "example", "value": {"list": [1, {"deep": ${"x".repeat(200)}}]}}}"""
        assertRejected(
            example(messages(root, title, extra = nested)),
            prefix +
                "/2/updateDataModel/value/list/1/deep: expected a quoted string, a number, true, false or null, got ${"x".repeat(80)}\n",
        )
    }

    @Test
    fun `rule 10 - a number no 64-bit float holds fails with its pointer`() {
        for (token in listOf("1e999", "-1e999")) {
            val compilation = compilation(example(validExample.replace("\"Hello\"", token)))
            val result = compilation.compile()
            assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode, token)
            assertTrue(
                result.messages.contains(
                    prefix +
                        "/1/updateComponents/components/1/text: expected a number that fits a 64-bit float, got $token\n"
                ),
                result.messages,
            )
            assertFalse(result.messages.contains("Exception"), result.messages)
        }
    }

    @Test
    fun `rule 10 - an example that is one bare token gets the root message only`() {
        val result = compilation(example("hello")).compile()
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode)
        assertTrue(
            result.messages.contains(
                prefix + "(root): expected a non-empty JSON array of messages\n"
            ),
            result.messages,
        )
        assertFalse(result.messages.contains("expected a quoted string"), result.messages)
    }

    @Test
    fun `rule 10 - a long key is cut in the pointer and a control character in the token is replaced`() {
        val csi = 0x9b.toChar()
        val nested =
            """, {"version": "1.0", "updateDataModel": {"surfaceId": "example", "value": {"${"k".repeat(200)}": a${csi}b}}}"""
        assertRejected(
            example(messages(root, title, extra = nested)),
            prefix +
                "/2/updateDataModel/value/${"k".repeat(80)}: expected a quoted string, a number, true, false or null, got a?b\n",
        )
    }

    @Test
    fun `rule 10 - unquoted JSON numbers, booleans and null are still literals`() {
        for (token in listOf("0", "-1.5e3", "12.25E+2", "true", "false", "null")) {
            val compilation = compilation(example(validExample.replace("\"Hello\"", token)))
            assertEquals(KotlinCompilation.ExitCode.OK, compilation.compile().exitCode, token)
            val written =
                Json.parseToJsonElement(
                    assertNotNull(compilation.generated("resources/examples/greeting.json"))
                        .readText()
                )
            val text =
                written.jsonArray[1]
                    .jsonObject
                    .getValue("updateComponents")
                    .jsonObject
                    .getValue("components")
                    .jsonArray[1]
                    .jsonObject
                    .getValue("text")
            val number = token.toDoubleOrNull()
            if (number != null) assertEquals(number, text.jsonPrimitive.double, token)
            else assertEquals(Json.parseToJsonElement(token), text, token)
        }
    }

    @Test
    fun `rule 8 - a child id names a node of the example in both ChildList forms`() {
        assertRejected(
            example(
                messages(
                    """{"id": "root", "component": "Stack", "content": ["title", "missing"]}""",
                    title,
                )
            ),
            prefix +
                "/1/updateComponents/components/0/content/1: expected the id of a component in this example, got \"missing\"",
        )
        assertRejected(
            example(
                messages(
                    """{"id": "root", "component": "Stack", "content": {"componentId": "row", "path": "/items"}}""",
                    title,
                )
            ),
            prefix +
                "/1/updateComponents/components/0/content/componentId: expected the id of a component in this example, got \"row\"",
        )
    }

    private fun frameFixture(frameContent: String) =
        SourceFile.kotlin(
            "FrameComponents.kt",
            """
        package dev.fediim.anysdui.test

        import androidx.compose.runtime.Composable
        import dev.fediim.anysdui.annotations.SduiChild
        import dev.fediim.anysdui.annotations.SduiComponent
        import dev.fediim.anysdui.annotations.SduiExample

        @SduiComponent
        @Composable
        fun Frame(@SduiChild content: @Composable () -> Unit) {}

        @SduiExample(name = "greeting", json = ${literal(messages("""{"id": "root", "component": "Frame", "content": "$frameContent"}""", """{"id": "title", "component": "Label", "text": "Hello"}"""))})
        @SduiComponent
        @Composable
        fun Label(text: String) {}
        """
                .trimIndent(),
        )

    @Test
    fun `rule 8 - a single child id names a node of the example`() {
        assertRejected(
            frameFixture("missing"),
            prefix +
                "/1/updateComponents/components/0/content: expected the id of a component in this example, got \"missing\"",
        )
        val result = compilation(frameFixture("title")).compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
    }

    @Test
    fun `rule 9 - the annotated component appears in its own example`() {
        assertRejected(
            example(messages("""{"id": "root", "component": "Stack", "content": []}""")),
            prefix + "(root): expected a Label node",
        )
    }

    @Test
    fun `a blank example or usage argument fails`() {
        // Like a blank @Deprecated message, the scan phase drops the component and the build fails.
        assertRejected(
            example("  "),
            "@SduiExample on Label needs a non-blank name and json",
            writesNothing = false,
        )
        assertRejected(
            fixture(labelAnnotations = "@SduiUsage(text = \" \")"),
            "@SduiUsage on Label needs a non-blank text",
            writesNothing = false,
        )
    }

    @Test
    fun `a valid example is written as a message list and as x-example per component`() {
        val compilation =
            compilation(fixture(stackAnnotations = "@SduiUsage(text = \"Use Stack as the root.\")"))
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)

        val exampleFile =
            assertNotNull(
                compilation.generated("resources/examples/greeting.json"),
                "examples/greeting.json",
            )
        val expected =
            Json.parseToJsonElement(validExample).jsonArray.mapIndexed { index, message ->
                if (index != 0) return@mapIndexed message
                val createSurface = message.jsonObject.getValue("createSurface").jsonObject
                JsonObject(
                    message.jsonObject +
                        ("createSurface" to
                            JsonObject(createSurface + ("catalogId" to JsonPrimitive(catalogId))))
                )
            }
        assertEquals(expected, Json.parseToJsonElement(exampleFile.readText()).jsonArray.toList())

        val components =
            Json.parseToJsonElement(assertNotNull(compilation.generated("catalog.json")).readText())
                .jsonObject
                .getValue("components")
                .jsonObject
        val nodes =
            Json.parseToJsonElement(validExample)
                .jsonArray[1]
                .jsonObject
                .getValue("updateComponents")
                .jsonObject
                .getValue("components")
                .jsonArray
        assertEquals(
            nodes[1],
            components.getValue("Label").jsonObject["x-example"],
            "the annotated component's own node",
        )
        assertEquals(
            nodes[0],
            components.getValue("Stack").jsonObject["x-example"],
            "a component another example uses",
        )
        assertFalse(
            components.getValue("Gap").jsonObject.containsKey("x-example"),
            "a component in no example",
        )

        assertEquals(
            JsonPrimitive("Use Stack as the root."),
            components.getValue("Stack").jsonObject["x-usage"],
        )
        assertFalse(components.getValue("Label").jsonObject.containsKey("x-usage"))
    }

    @Test
    fun `a component's own example wins over an earlier-named example that uses it`() {
        val shared = messages(root, """{"id": "title", "component": "Label", "text": "Shared"}""")
        val own = messages(root, """{"id": "title", "component": "Label", "text": "Own"}""")
        val compilation =
            compilation(
                fixture(
                    labelAnnotations = "@SduiExample(name = \"zeta\", json = ${literal(own)})",
                    stackAnnotations = "@SduiExample(name = \"alpha\", json = ${literal(shared)})",
                )
            )
        assertEquals(KotlinCompilation.ExitCode.OK, compilation.compile().exitCode)

        val components =
            Json.parseToJsonElement(assertNotNull(compilation.generated("catalog.json")).readText())
                .jsonObject
                .getValue("components")
                .jsonObject
        assertEquals(
            JsonPrimitive("Own"),
            components.getValue("Label").jsonObject.getValue("x-example").jsonObject["text"],
        )
    }

    @Test
    fun `example output is deterministic`() {
        fun outputs(): Pair<String, String> {
            val compilation = compilation(fixture())
            assertEquals(KotlinCompilation.ExitCode.OK, compilation.compile().exitCode)
            return assertNotNull(compilation.generated("catalog.json")).readText() to
                assertNotNull(compilation.generated("resources/examples/greeting.json")).readText()
        }
        assertEquals(outputs(), outputs())
    }

    @Test
    fun `the instructions option reaches the catalog trimmed and otherwise verbatim`() {
        val text = "Use `Stack` as the root.\nBind with {\"@path\": \"/title\"}."
        val compilation =
            compilation(
                fixture(labelAnnotations = ""),
                mapOf("anysdui.instructions" to "\n  $text \n"),
            )
        assertEquals(KotlinCompilation.ExitCode.OK, compilation.compile().exitCode)

        val catalog =
            Json.parseToJsonElement(assertNotNull(compilation.generated("catalog.json")).readText())
                .jsonObject
        assertEquals(JsonPrimitive(text), catalog["instructions"])
    }

    @Test
    fun `instructions declared by the option and by SduiCatalog fail`() {
        val compilation =
            compilation(
                fixture(
                    labelAnnotations = "",
                    catalogAnnotation =
                        "@SduiCatalog(instructions = \"From the annotation\")\nclass TestCatalog",
                ),
                mapOf("anysdui.instructions" to "From the option"),
            )
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode)
        assertTrue(
            result.messages.contains(
                "the anysdui.instructions KSP option and @SduiCatalog(instructions)"
            ),
            result.messages,
        )
    }
}
