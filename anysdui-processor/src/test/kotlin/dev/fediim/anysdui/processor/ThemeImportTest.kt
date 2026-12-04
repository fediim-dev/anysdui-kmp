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
import kotlin.test.assertTrue
import org.junit.Test

/** #1304: a third-party `@SduiTheme` object is imported by the renderer, whatever its name. */
class ThemeImportTest {

    private class Output(val renderer: String, val mappers: String)

    private fun compile(vararg sources: SourceFile): Output {
        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                this.sources = sources.toList()
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:test-brand",
                        "anysdui.libraryVersion" to "1.0.0",
                    )
            }
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        fun generated(suffix: String): String =
            compilation.kspSourcesDir
                .walkTopDown()
                .first { it.isFile && it.name.endsWith(suffix) }
                .readText()
        return Output(generated("Renderer.kt"), generated("Mappers.kt"))
    }

    private fun theme(name: String, pkg: String = "dev.fediim.anysdui.test") =
        SourceFile.kotlin(
            "$name.kt",
            """
            package $pkg

            import androidx.compose.ui.graphics.Color
            import dev.fediim.anysdui.annotations.ResType
            import dev.fediim.anysdui.annotations.SduiTheme

            @SduiTheme(ResType.COLOR)
            object $name {
                val primary = Color(1)
                val muted = Color(2)
            }
            """
                .trimIndent(),
        )

    private fun colorComponent(default: String) =
        SourceFile.kotlin(
            "Components.kt",
            """
            package dev.fediim.anysdui.test.components

            import androidx.compose.runtime.Composable
            import androidx.compose.ui.graphics.Color
            import dev.fediim.anysdui.annotations.ResType
            import dev.fediim.anysdui.annotations.SduiComponent
            import dev.fediim.anysdui.annotations.SduiDefault
            import dev.fediim.anysdui.annotations.SduiRes

            @SduiComponent
            @Composable
            fun AcmeText(
                @SduiRes(ResType.COLOR) @SduiDefault("$default") color: Color = Color.Unspecified
            ) {}
            """
                .trimIndent(),
        )

    private val plainComponent =
        SourceFile.kotlin(
            "Plain.kt",
            """
            package dev.fediim.anysdui.test.components

            import androidx.compose.runtime.Composable
            import dev.fediim.anysdui.annotations.SduiComponent

            @SduiComponent
            @Composable
            fun Plain(title: String) {}
            """
                .trimIndent(),
        )

    @Test
    fun `a theme object of any name is imported and no DsTheme is named`() {
        val out = compile(theme("BrandColors"), colorComponent("BrandColors.muted"))
        assertFalse(out.renderer.contains("DsTheme"))
        assertTrue(out.renderer.contains("import dev.fediim.anysdui.test.BrandColors"))
        assertTrue(out.renderer.contains("resolveDsColor("))
        assertTrue(out.mappers.contains("\"muted\" -> dev.fediim.anysdui.test.BrandColors.muted"))
    }

    @Test
    fun `a token-free catalog imports no theme`() {
        val out = compile(theme("BrandColors"), plainComponent)
        assertFalse(out.renderer.contains("BrandColors"))
        assertFalse(out.renderer.contains("DsTheme"))
    }

    @Test
    fun `a theme named like a fixed import is not imported`() {
        val out = compile(theme("Brush"), colorComponent("dev.fediim.anysdui.test.Brush.muted"))
        assertFalse(out.renderer.contains("import dev.fediim.anysdui.test.Brush"))
    }

    @Test
    fun `a theme named like an imported parameter type is not imported`() {
        val tone =
            SourceFile.kotlin(
                "ToneEnum.kt",
                """
                package dev.fediim.anysdui.test.ds

                enum class Tone { A, B }
                """
                    .trimIndent(),
            )
        val component =
            SourceFile.kotlin(
                "ToneComponent.kt",
                """
                package dev.fediim.anysdui.test.components

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault
                import dev.fediim.anysdui.test.ds.Tone

                @SduiComponent
                @Composable
                fun Toned(@SduiDefault("Tone.A") tone: Tone = Tone.A) {}

                @SduiComponent
                @Composable
                fun Colored(
                    @dev.fediim.anysdui.annotations.SduiRes(
                        dev.fediim.anysdui.annotations.ResType.COLOR
                    )
                    @SduiDefault("dev.fediim.anysdui.test.Tone.primary")
                    color: androidx.compose.ui.graphics.Color =
                        androidx.compose.ui.graphics.Color.Unspecified
                ) {}
                """
                    .trimIndent(),
            )
        val out = compile(theme("Tone"), tone, component)
        assertTrue(out.renderer.contains("import dev.fediim.anysdui.test.ds.Tone"))
        assertFalse(out.renderer.contains("import dev.fediim.anysdui.test.Tone"))
    }
}
