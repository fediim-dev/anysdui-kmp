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
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Test

/**
 * A component whose annotated function is not named like its catalog entry, and a design system
 * whose types live in another package (#1284).
 */
class WrapperComponentTest {

    private fun compile(vararg sources: SourceFile): Pair<KotlinCompilation, JvmCompilationResult> {
        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                this.sources = sources.toList()
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:wrapper-test",
                        "anysdui.libraryVersion" to "1.0.0",
                    )
            }
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        return compilation to result
    }

    private fun generated(compilation: KotlinCompilation, suffix: String): String {
        val file = compilation.kspSourcesDir.walkTopDown().firstOrNull { it.name.endsWith(suffix) }
        assertNotNull(file, "$suffix is generated")
        return file.readText()
    }

    private fun catalogJson(compilation: KotlinCompilation): String {
        val file =
            compilation.kspSourcesDir.parentFile.walkTopDown().firstOrNull {
                it.name == "catalog.json"
            }
        assertNotNull(file, "catalog.json is generated")
        return file.readText()
    }

    @Test
    fun `a renamed wrapper is called by its own name and served under the component name`() {
        val (compilation, result) =
            compile(
                SourceFile.kotlin(
                    "Fancy.kt",
                    """
                    package dev.fediim.anysdui.test.ds

                    import androidx.compose.runtime.Composable

                    @Composable
                    fun Fancy(label: String, size: Int) {}
                    """
                        .trimIndent(),
                ),
                SourceFile.kotlin(
                    "FancyWrapper.kt",
                    """
                    package dev.fediim.anysdui.test.components

                    import androidx.compose.runtime.Composable
                    import dev.fediim.anysdui.annotations.SduiComponent

                    @SduiComponent(name = "Fancy")
                    @Composable
                    fun FancyWrapper(text: String) {}
                    """
                        .trimIndent(),
                ),
            )
        val code = generated(compilation, "Renderer.kt")
        assertTrue(code.contains("dev.fediim.anysdui.test.components.FancyWrapper("), code)
        assertTrue(code.contains("\"Fancy\" -> RenderFancy(node, scope)"), code)
        assertTrue(code.contains("private class FancyDecoded("), code)
        assertTrue(code.contains("setOf(\"Fancy\")"), code)
        assertFalse(code.contains("\"FancyWrapper\""), code)

        val json = catalogJson(compilation)
        assertTrue(json.contains("\"Fancy\""), json)
        assertFalse(json.contains("FancyWrapper"), json)

        val renderer =
            result.classLoader
                .loadClass("dev.fediim.anysdui.test.anysdui.generated.WrapperTestRenderer")
                .getField("INSTANCE")
                .get(null) as CatalogRenderer
        assertEquals(setOf("Fancy"), renderer.supportedComponentNames)
    }

    @Test
    fun `an enum declared in another package compiles in the renderer and the mapper`() {
        val (compilation, _) =
            compile(
                SourceFile.kotlin(
                    "Tone.kt",
                    """
                    package dev.fediim.anysdui.test.ds

                    enum class Tone { Primary, Muted }
                    """
                        .trimIndent(),
                ),
                SourceFile.kotlin(
                    "Badge.kt",
                    """
                    package dev.fediim.anysdui.test.components

                    import androidx.compose.runtime.Composable
                    import dev.fediim.anysdui.annotations.SduiComponent
                    import dev.fediim.anysdui.annotations.SduiDefault
                    import dev.fediim.anysdui.test.ds.Tone

                    @SduiComponent(name = "Badge")
                    @Composable
                    fun BadgeWrapper(
                        @SduiDefault("Tone.Primary") tone: Tone = Tone.Primary,
                        @SduiDefault("null") alt: Tone? = null,
                    ) {}
                    """
                        .trimIndent(),
                ),
            )
        val code = generated(compilation, "Renderer.kt")
        assertTrue(code.contains("import dev.fediim.anysdui.test.ds.Tone\n"), code)
        assertTrue(code.contains("?.toTone() ?: Tone.Primary"), code)
        val mappers = generated(compilation, "Mappers.kt")
        assertTrue(
            mappers.contains("fun String.toTone(): dev.fediim.anysdui.test.ds.Tone"),
            mappers,
        )
    }

    @Test
    fun `a foreign type sharing a fixed import's simple name is not imported`() {
        val (compilation, _) =
            compile(
                SourceFile.kotlin(
                    "Shape.kt",
                    """
                    package dev.fediim.anysdui.test.ds

                    enum class Shape { Round, Square }
                    """
                        .trimIndent(),
                ),
                SourceFile.kotlin(
                    "Chip.kt",
                    """
                    package dev.fediim.anysdui.test.components

                    import androidx.compose.runtime.Composable
                    import androidx.compose.ui.unit.Dp
                    import dev.fediim.anysdui.annotations.SduiComponent
                    import dev.fediim.anysdui.annotations.SduiDefault

                    @SduiComponent(name = "Chip")
                    @Composable
                    fun ChipWrapper(
                        @SduiDefault("dev.fediim.anysdui.test.ds.Shape.Round")
                        shape: dev.fediim.anysdui.test.ds.Shape =
                            dev.fediim.anysdui.test.ds.Shape.Round,
                        @SduiDefault("androidx.compose.ui.unit.Dp(0f)") pad: Dp = Dp(0f),
                    ) {}
                    """
                        .trimIndent(),
                ),
            )
        val code = generated(compilation, "Renderer.kt")
        assertEquals(1, code.lines().count { it == "import androidx.compose.ui.graphics.Shape" })
        assertFalse(code.contains("import dev.fediim.anysdui.test.ds.Shape"), code)
        assertEquals(1, code.lines().count { it == "import androidx.compose.ui.unit.Dp" })
    }
}
