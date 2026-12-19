@file:Suppress("OPT_IN_USAGE", "OPT_IN_USAGE_ERROR")

package dev.fediim.anysdui.processor

import com.tschuchort.compiletesting.JvmCompilationResult
import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.tschuchort.compiletesting.kspArgs
import com.tschuchort.compiletesting.kspSourcesDir
import com.tschuchort.compiletesting.symbolProcessorProviders
import com.tschuchort.compiletesting.useKsp2
import dev.fediim.anysdui.runtime.CatalogRenderer
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

/** #2012: the `anysdui.includeCatalogs` KSP option merges another catalog into this one. */
class IncludedCatalogTest {

    private class Compiled(val compilation: KotlinCompilation, val result: JvmCompilationResult) {
        fun catalogFile(): File =
            compilation.kspSourcesDir.parentFile.walkTopDown().first { it.name == "catalog.json" }

        fun rendererSource(): File =
            compilation.kspSourcesDir.walkTopDown().first { it.name.endsWith("Renderer.kt") }

        /** The generated renderer's fully qualified name, read from its source. */
        fun rendererFqn(): String {
            val file = rendererSource()
            val pkg = file.readLines().first { it.startsWith("package ") }.removePrefix("package ")
            return "$pkg.${file.nameWithoutExtension}"
        }
    }

    private fun compile(
        slug: String,
        includes: String?,
        extraClasspath: File?,
        vararg sources: SourceFile,
        extraArgs: Map<String, String> = emptyMap(),
    ): Compiled {
        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                this.sources = sources.toList()
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                if (extraClasspath != null) classpaths = classpaths + extraClasspath
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:$slug",
                        "anysdui.libraryVersion" to "1.0.0",
                    )
                if (includes != null) kspArgs["anysdui.includeCatalogs"] = includes
                kspArgs.putAll(extraArgs)
            }
        return Compiled(compilation, compilation.compile())
    }

    private fun component(pkg: String, name: String, parameter: String, modifier: String = "") =
        SourceFile.kotlin(
            "$name.kt",
            """
            package $pkg

            import androidx.compose.runtime.Composable
            import dev.fediim.anysdui.annotations.SduiComponent
            import dev.fediim.anysdui.annotations.SduiExample

            @SduiComponent(name = "$name")
            @Composable
            fun $name($parameter: String$modifier) {}
            """
                .trimIndent(),
        )

    private fun catalogA(): Compiled {
        val a =
            compile(
                "alpha-test",
                null,
                null,
                component(
                    "dev.fediim.inc.a.components",
                    "Alpha",
                    "title",
                    ", modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier",
                ),
            )
        assertEquals(KotlinCompilation.ExitCode.OK, a.result.exitCode, a.result.messages)
        return a
    }

    private fun include(a: Compiled) = "${a.rendererFqn()}=${a.catalogFile().absolutePath}"

    private fun catalogB(a: Compiled, vararg sources: SourceFile, includes: String = include(a)) =
        compile("beta-test", includes, a.compilation.classesDir, *sources)

    private fun beta() = component("dev.fediim.inc.b.components", "Beta", "label")

    @Test
    fun `T1 included components are listed beside host components and refs name the host types file`() {
        val a = catalogA()
        val b = catalogB(a, beta())
        assertEquals(KotlinCompilation.ExitCode.OK, b.result.exitCode, b.result.messages)

        val catalog = Json.parseToJsonElement(b.catalogFile().readText()).jsonObject
        assertEquals(setOf("Alpha", "Beta"), catalog["components"]!!.jsonObject.keys)
        val any =
            catalog["\$defs"]!!.jsonObject["anyComponent"]!!.jsonObject["oneOf"]!!.jsonArray.map {
                it.jsonObject["\$ref"]!!.jsonPrimitive.content
            }
        assertEquals(listOf("#/components/Alpha", "#/components/Beta"), any)

        val alpha = catalog["components"]!!.jsonObject["Alpha"]!!.toString()
        assertTrue(alpha.contains("anysdui_types.beta-test.json"), alpha)
        assertTrue(!alpha.contains("anysdui_types.alpha-test.json"), alpha)
    }

    @Test
    fun `T2 the generated renderer dispatches included components to the included renderer`() {
        val a = catalogA()
        val b = catalogB(a, beta())
        assertEquals(KotlinCompilation.ExitCode.OK, b.result.exitCode, b.result.messages)

        val source = b.rendererSource().readText()
        assertTrue(source.contains("\"Alpha\" -> ${a.rendererFqn()}.Render(node, scope)"), source)
        assertTrue(source.contains("\"Alpha\" -> ${a.rendererFqn()}.isReady(node, scope)"), source)
        val renderer =
            b.result.classLoader.loadClass(b.rendererFqn()).getField("INSTANCE").get(null)
                as CatalogRenderer
        assertEquals(setOf("Alpha", "Beta"), renderer.supportedComponentNames)
    }

    @Test
    fun `T3 a host component named like an included one fails naming both`() {
        val a = catalogA()
        val b =
            catalogB(
                a,
                component(
                    "dev.fediim.inc.b.components",
                    "Alpha",
                    "title",
                    ", modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier",
                ),
            )
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, b.result.exitCode)
        assertTrue(
            b.result.messages.contains("Component 'Alpha' is declared by"),
            b.result.messages,
        )
        assertTrue(
            b.result.messages.contains("dev.fediim.inc.b.components.Alpha"),
            b.result.messages,
        )
        assertTrue(b.result.messages.contains(a.rendererFqn()), b.result.messages)
        assertTrue(b.result.messages.contains(a.catalogFile().absolutePath), b.result.messages)
    }

    @Test
    fun `T4 a malformed entry and a missing file each fail naming the entry`() {
        val a = catalogA()
        val malformed = catalogB(a, beta(), includes = "just-a-name")
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, malformed.result.exitCode)
        assertTrue(malformed.result.messages.contains("'just-a-name'"), malformed.result.messages)

        val missingPath = "/nonexistent/catalog.json"
        val missing = catalogB(a, beta(), includes = "${a.rendererFqn()}=$missingPath")
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, missing.result.exitCode)
        assertTrue(missing.result.messages.contains(missingPath), missing.result.messages)
    }

    @Test
    fun `T5 an example may use an included component by its declared properties`() {
        val a = catalogA()
        fun example(alphaKey: String): String {
            val json =
                """[{"version":"1.0","createSurface":{"surfaceId":"s"}},""" +
                    """{"version":"1.0","updateComponents":{"surfaceId":"s","components":[""" +
                    """{"id":"root","component":"Beta","label":"x"},""" +
                    """{"id":"a","component":"Alpha","$alphaKey":"y"}]}}]"""
            return "@SduiExample(name = \"inc\", json = \"${json.replace("\"", "\\\"")}\")"
        }
        val ok = catalogB(a, SourceFile.kotlin("Beta.kt", betaWithExample(example("title"))))
        assertEquals(KotlinCompilation.ExitCode.OK, ok.result.exitCode, ok.result.messages)

        val bad = catalogB(a, SourceFile.kotlin("Beta.kt", betaWithExample(example("bogus"))))
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, bad.result.exitCode)
        assertTrue(bad.result.messages.contains("bogus"), bad.result.messages)
    }

    private fun betaWithExample(annotation: String) =
        """
        package dev.fediim.inc.b.components

        import androidx.compose.runtime.Composable
        import dev.fediim.anysdui.annotations.SduiComponent
        import dev.fediim.anysdui.annotations.SduiExample

        $annotation
        @SduiComponent(name = "Beta")
        @Composable
        fun Beta(label: String) {}
        """
            .trimIndent()

    @Test
    fun `T6 an included a2ui-basic catalog keeps its Weight def in a host of the default style`() {
        val a =
            compile(
                "alpha-basic-test",
                null,
                null,
                component("dev.fediim.inc.a.components", "Alpha", "title"),
                extraArgs = mapOf("anysdui.schemaStyle" to "a2ui-basic"),
            )
        assertEquals(KotlinCompilation.ExitCode.OK, a.result.exitCode, a.result.messages)
        val alphaWeight =
            Json.parseToJsonElement(a.catalogFile().readText())
                .jsonObject["\$defs"]!!
                .jsonObject["Weight"]
        assertNotNull(alphaWeight, "the a2ui-basic catalog declares Weight")

        val b = catalogB(a, beta())
        assertEquals(KotlinCompilation.ExitCode.OK, b.result.exitCode, b.result.messages)
        val defs =
            Json.parseToJsonElement(b.catalogFile().readText()).jsonObject["\$defs"]!!.jsonObject
        assertEquals(alphaWeight, defs["Weight"], "the included Weight def is written to the host")
    }
}
