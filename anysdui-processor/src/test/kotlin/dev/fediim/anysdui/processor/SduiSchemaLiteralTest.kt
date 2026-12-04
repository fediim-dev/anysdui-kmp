@file:Suppress("OPT_IN_USAGE", "OPT_IN_USAGE_ERROR")

package dev.fediim.anysdui.processor

import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.tschuchort.compiletesting.kspArgs
import com.tschuchort.compiletesting.kspSourcesDir
import com.tschuchort.compiletesting.symbolProcessorProviders
import com.tschuchort.compiletesting.useKsp2
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Test

/**
 * #942: an unquoted token in `@SduiSchema` text that the processor would write as another value, or
 * cannot write.
 */
class SduiSchemaLiteralTest {

    /** One component whose `value` property takes [schema] as its `@SduiSchema` text. */
    private fun compilation(schema: String): KotlinCompilation {
        val literal =
            "\"" +
                schema
                    .replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace(0x9b.toChar().toString(), "\\" + "u009b") +
                "\""
        val source =
            SourceFile.kotlin(
                "SchemaComponents.kt",
                """
            package dev.fediim.anysdui.test

            import androidx.compose.runtime.Composable
            import dev.fediim.anysdui.annotations.SduiComponent
            import dev.fediim.anysdui.annotations.SduiSchema

            object DsTheme

            @SduiComponent
            @Composable
            fun Meter(@SduiSchema($literal) value: Float) {}
            """
                    .trimIndent(),
            )
        return KotlinCompilation().apply {
            useKsp2()
            sources = listOf(source)
            symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
            inheritClassPath = true
            kspArgs =
                mutableMapOf(
                    "anysdui.catalogId" to "urn:anysdui:test",
                    "anysdui.libraryVersion" to "1.0.0",
                )
        }
    }

    private fun assertRejected(schema: String, expected: String, got: String): String {
        val result = compilation(schema).compile()
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode, schema)
        assertTrue(
            result.messages.contains(
                "Meter: @SduiSchema on parameter 'value': expected $expected, got $got\n"
            ),
            "for <$schema>:\n${result.messages}",
        )
        assertFalse(result.messages.contains("Exception"), result.messages)
        return result.messages
    }

    @Test
    fun `an unquoted token that is not a JSON literal fails and names the parameter`() {
        for (token in listOf("string", "1f", "01", "NaN", "Infinity", "True")) {
            assertRejected(
                """{"type": "number", "default": $token}""",
                "a quoted string, a number, true, false or null",
                token,
            )
        }
    }

    @Test
    fun `a number no 64-bit float holds fails and names the parameter`() {
        assertRejected(
            """{"type": "number", "maximum": 1e999}""",
            "a number that fits a 64-bit float",
            "1e999",
        )
    }

    @Test
    fun `the token is found at any depth, the first one is reported, and its echo is cut and kept on one line`() {
        val csi = 0x9b.toChar()
        val messages =
            assertRejected(
                """{"oneOf": [{"enum": [1, "a", {"deep": a${csi}b${"x".repeat(200)}}]}, {"const": other}]}""",
                "a quoted string, a number, true, false or null",
                "a?b" + "x".repeat(77),
            )
        assertFalse(messages.contains("got other"), messages)
    }

    @Test
    fun `quoted strings and JSON literals keep their values`() {
        val schema =
            """{"type": "number", "minimum": -1.5e3, "enum": [0, 12.25E+2, true, false, null, "string", "1f", "NaN"]}"""
        val compilation = compilation(schema)
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        val catalog =
            assertNotNull(
                compilation.kspSourcesDir.walkTopDown().firstOrNull {
                    it.isFile && it.name == "catalog.json"
                }
            )
        val written =
            Json.parseToJsonElement(catalog.readText())
                .jsonObject
                .getValue("components")
                .jsonObject
                .getValue("Meter")
                .jsonObject
                .getValue("allOf")
                .jsonArray[1]
                .jsonObject
                .getValue("properties")
                .jsonObject
                .getValue("value")
        // The writer prints a number in its own form (1225.0 for 12.25E+2); the value is the same.
        assertEquals(
            Json.parseToJsonElement(
                """{"enum": [0, 1225.0, true, false, null, "string", "1f", "NaN"], "minimum": -1500.0, "type": "number"}"""
            ),
            written,
        )
    }
}
