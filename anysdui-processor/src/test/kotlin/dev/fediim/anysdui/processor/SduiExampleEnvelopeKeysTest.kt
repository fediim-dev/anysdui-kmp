@file:Suppress("OPT_IN_USAGE", "OPT_IN_USAGE_ERROR")

package dev.fediim.anysdui.processor

import com.tschuchort.compiletesting.JvmCompilationResult
import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.tschuchort.compiletesting.kspArgs
import com.tschuchort.compiletesting.symbolProcessorProviders
import com.tschuchort.compiletesting.useKsp2
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

/** #1701: an `@SduiExample` node writes the `@`-prefixed envelope keys. */
class SduiExampleEnvelopeKeysTest {

    private val ownCatalogId = "urn:anysdui:test:1.0.0"

    private fun literal(text: String): String =
        "\"" +
            text
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("$", "\\$")
                .replace("\n", "\\n") +
            "\""

    private fun example(extra: String): String {
        val title = """{"id": "title", "component": "Label", "text": "Hello"}"""
        return """[
          {"version": "1.0", "createSurface": {"surfaceId": "example"}},
          {"version": "1.0", "updateComponents": {"surfaceId": "example", "components": [
            {"id": "root", "component": "Stack", "content": ["title"]},
            $title, $extra
          ]}}
        ]"""
    }

    private fun compile(json: String): JvmCompilationResult {
        val source =
            SourceFile.kotlin(
                "EnvelopeComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiChildren
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiExample

                @SduiComponent
                @Composable
                fun Stack(@SduiChildren content: @Composable () -> Unit) {}

                @SduiExample(name = "greeting", json = ${literal(json)})
                @SduiComponent
                @Composable
                fun Label(text: String) {}
                """
                    .trimIndent(),
            )
        return KotlinCompilation()
            .apply {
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
            .compile()
    }

    private val at = "/1/updateComponents/components/2"

    @Test
    fun `at accessibility and at metadata are accepted on a node`() {
        val node =
            """{"id": "own", "component": "Label", "text": "x", "@accessibility": {"label": "l"}, "@metadata": {"k": "v"}}"""
        val result = compile(example(node))
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
    }

    @Test
    fun `a bare catalogId on an own-catalog node is an undeclared property`() {
        val node = """{"id": "own", "component": "Label", "text": "x", "catalogId": "urn:o:1"}"""
        val result = compile(example(node))
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode)
        assertTrue(result.messages.contains("$at/catalogId"), result.messages)
    }

    @Test
    fun `an at catalogId naming the own catalog is refused`() {
        val node =
            """{"id": "own", "component": "Label", "text": "x", "@catalogId": "$ownCatalogId"}"""
        val result = compile(example(node))
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode)
        assertTrue(
            result.messages.contains("$at/@catalogId: expected no @catalogId on a node"),
            result.messages,
        )
    }

    @Test
    fun `an at catalogId naming a foreign catalog skips the property checks`() {
        val node =
            """{"id": "own", "@catalogId": "urn:other:1.0.0", "component": "Row", "colour": "red"}"""
        val result = compile(example(node))
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
    }
}
