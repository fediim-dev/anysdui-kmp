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
import kotlinx.serialization.json.jsonObject
import org.junit.Test

/** #2013: the `anysdui.themeObjects` KSP option uses a library's `@SduiTheme` objects as tokens. */
class ThemeObjectsOptionTest {

    private val library =
        SourceFile.kotlin(
            "LibraryTokens.kt",
            """
            package dev.fediim.lib

            import androidx.compose.ui.graphics.Color
            import dev.fediim.anysdui.annotations.ResType
            import dev.fediim.anysdui.annotations.SduiTheme

            @SduiTheme(ResType.COLOR)
            object LibraryColors {
                val brand = Color(1)
                val accent = Color(2)
            }

            object NotATheme {
                val plain = Color(3)
            }
            """
                .trimIndent(),
        )

    private val component =
        SourceFile.kotlin(
            "Components.kt",
            """
            package dev.fediim.host.components

            import androidx.compose.runtime.Composable
            import androidx.compose.ui.graphics.Color
            import dev.fediim.anysdui.annotations.ResType
            import dev.fediim.anysdui.annotations.SduiComponent
            import dev.fediim.anysdui.annotations.SduiDefault
            import dev.fediim.anysdui.annotations.SduiRes

            @SduiComponent
            @Composable
            fun HostText(
                @SduiRes(ResType.COLOR) @SduiDefault("dev.fediim.lib.LibraryColors.brand") color: Color = Color.Unspecified
            ) {}
            """
                .trimIndent(),
        )

    private class Compiled(val compilation: KotlinCompilation, val result: JvmCompilationResult)

    private fun compileLibrary(): Compiled {
        val compilation =
            KotlinCompilation().apply {
                sources = listOf(library)
                inheritClassPath = true
            }
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        return Compiled(compilation, result)
    }

    private fun compileHost(lib: Compiled, themeObjects: String): Compiled {
        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(component)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                classpaths = classpaths + lib.compilation.classesDir
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:host-test",
                        "anysdui.libraryVersion" to "1.0.0",
                        "anysdui.themeObjects" to themeObjects,
                    )
            }
        return Compiled(compilation, compilation.compile())
    }

    @Test
    fun `a named library theme object supplies the catalog tokens and the resolver calls it`() {
        val host = compileHost(compileLibrary(), " dev.fediim.lib.LibraryColors , ")
        assertEquals(KotlinCompilation.ExitCode.OK, host.result.exitCode, host.result.messages)

        val types =
            host.compilation.kspSourcesDir.parentFile.walkTopDown().first {
                it.name.startsWith("anysdui_types") && it.name.endsWith(".json")
            }
        val colors =
            Json.parseToJsonElement(types.readText())
                .jsonObject["\$defs"]!!
                .jsonObject["ColorRef"]!!
                .toString()
        assertTrue("accent" in colors && "brand" in colors, colors)
        val generated =
            host.compilation.kspSourcesDir
                .walkTopDown()
                .filter { it.isFile }
                .joinToString("\n") {
                    it.readText()
                }
        assertTrue("dev.fediim.lib.LibraryColors" in generated, "resolver names the library object")
    }

    @Test
    fun `an unknown class and a class without SduiTheme each fail naming the entry`() {
        val lib = compileLibrary()
        val unknown = compileHost(lib, "dev.fediim.lib.Missing")
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, unknown.result.exitCode)
        assertTrue("dev.fediim.lib.Missing" in unknown.result.messages, unknown.result.messages)

        val plain = compileHost(lib, "dev.fediim.lib.NotATheme")
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, plain.result.exitCode)
        assertTrue("dev.fediim.lib.NotATheme" in plain.result.messages, plain.result.messages)
    }
}
