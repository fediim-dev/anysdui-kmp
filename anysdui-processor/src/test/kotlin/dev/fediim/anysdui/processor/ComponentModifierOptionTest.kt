@file:Suppress("OPT_IN_USAGE", "OPT_IN_USAGE_ERROR")

package dev.fediim.anysdui.processor

import com.tschuchort.compiletesting.JvmCompilationResult
import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.tschuchort.compiletesting.kspArgs
import com.tschuchort.compiletesting.kspSourcesDir
import com.tschuchort.compiletesting.symbolProcessorProviders
import com.tschuchort.compiletesting.useKsp2
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

/** #2014: the `anysdui.componentModifier` option injects `modifier` in the a2ui-basic style. */
class ComponentModifierOptionTest {

    private val example =
        """[
          {"version": "1.0", "createSurface": {"surfaceId": "example"}},
          {"version": "1.0", "updateComponents": {"surfaceId": "example", "components": [
            {"id": "root", "component": "Pane", "title": "Hi",
             "modifier": [{"type": "size", "width": 120, "height": 40}]}
          ]}}
        ]"""

    private fun compile(
        vararg options: Pair<String, String>,
        withExample: Boolean = true,
    ): Pair<JvmCompilationResult, JsonObject?> {
        val literal =
            "\"" +
                example
                    .replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("$", "\\$")
                    .replace("\n", "\\n") +
                "\""
        val source =
            SourceFile.kotlin(
                "Panes.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiCatalog
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiExample

                @SduiCatalog(catalogId = "https://example.com/catalog.json")
                object PaneCatalog

                ${if (withExample) "@SduiExample(name = \"pane\", json = $literal)" else ""}
                @SduiComponent
                @Composable
                fun Pane(title: String) {}

                @SduiComponent
                @Composable
                fun Other(text: String) {}
                """
                    .trimIndent(),
            )
        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogSlug" to "panes",
                        "anysdui.schemaStyle" to "a2ui-basic",
                        *options,
                    )
            }
        val result = compilation.compile()
        val catalog =
            compilation.kspSourcesDir
                .walkTopDown()
                .firstOrNull { it.name == "catalog.json" }
                ?.let { Json.parseToJsonElement(it.readText()).jsonObject }
        return result to catalog
    }

    private fun JsonObject.properties(component: String): JsonObject =
        getValue("components")
            .jsonObject
            .getValue(component)
            .jsonObject
            .getValue("properties")
            .jsonObject

    @Test
    fun `option true declares modifier on every component and accepts it in an example`() {
        val (result, catalog) = compile("anysdui.componentModifier" to "true")
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        for (name in listOf("Pane", "Other")) {
            val modifier = catalog!!.properties(name).getValue("modifier").jsonObject
            assertTrue(
                modifier.getValue("\$ref").jsonPrimitive.content.endsWith("#/\$defs/ModifierOps")
            )
            assertTrue(modifier.getValue("description").jsonPrimitive.content.isNotBlank())
            assertTrue("weight" in catalog.properties(name))
        }
    }

    @Test
    fun `option unset or false rejects modifier in an example`() {
        val (result, _) = compile()
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode)
        assertTrue("modifier" in result.messages, result.messages)
        val (explicitOff, _) = compile("anysdui.componentModifier" to "false")
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, explicitOff.exitCode)
    }

    @Test
    fun `option unset or false declares no modifier`() {
        for (options in listOf(emptyArray(), arrayOf("anysdui.componentModifier" to "false"))) {
            val (result, catalog) = compile(*options, withExample = false)
            assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
            for (name in listOf("Pane", "Other")) {
                assertTrue("modifier" !in catalog!!.properties(name), "$name declares modifier")
                assertTrue("weight" in catalog.properties(name))
            }
        }
    }

    @Test
    fun `option with another value fails compilation`() {
        val (result, _) = compile("anysdui.componentModifier" to "maybe")
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode)
        assertTrue("anysdui.componentModifier" in result.messages, result.messages)
    }
}
