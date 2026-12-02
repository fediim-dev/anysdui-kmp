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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Test

/**
 * The accessor a generated renderer reads a Color, Dp or Float parameter through, and the
 * `anysdui.animatesInternally` and `anysdui.animatedFloats` KSP options (RFC-0006 MD-4).
 */
class MotionEmissionTest {

    private val source =
        SourceFile.kotlin(
            "Components.kt",
            """
            package dev.fediim.anysdui.test

            import androidx.compose.runtime.Composable
            import androidx.compose.ui.graphics.Color
            import androidx.compose.ui.unit.Dp
            import dev.fediim.anysdui.annotations.ResType
            import dev.fediim.anysdui.annotations.SduiComponent
            import dev.fediim.anysdui.annotations.SduiDefault
            import dev.fediim.anysdui.annotations.SduiRes
            import dev.fediim.anysdui.annotations.SduiTheme

            @SduiTheme(ResType.COLOR)
            class TestColors(val primary: Color)

            object DsTheme {
                val colors = TestColors(Color(0))
            }

            @SduiComponent
            @Composable
            fun MBox(
                @SduiRes(ResType.COLOR)
                @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
                containerColor: Color = Color.Unspecified,
                @SduiDefault("androidx.compose.ui.unit.Dp(0f)")
                pad: Dp = Dp(0f),
                @SduiDefault("null")
                gap: Dp? = null,
                @SduiDefault("0.5f")
                ratio: Float = 0.5f,
                @SduiDefault("null")
                nullableRatio: Float? = null,
                @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
                contentColor: Color = Color.Unspecified,
            ) {}

            @SduiComponent
            @Composable
            fun MInner(
                @SduiRes(ResType.COLOR)
                @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
                tint: Color = Color.Unspecified,
                @SduiDefault("androidx.compose.ui.unit.Dp(0f)")
                size: Dp = Dp(0f),
            ) {}

            @SduiComponent
            @Composable
            fun MSlider(
                value: Float,
                onValueChange: (Float) -> Unit,
            ) {}
            """
                .trimIndent(),
        )

    private fun compile(
        options: Map<String, String>
    ): Pair<KotlinCompilation, JvmCompilationResult> {
        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    (mapOf(
                            "anysdui.catalogId" to "urn:anysdui:motion-test",
                            "anysdui.libraryVersion" to "1.0.0",
                        ) + options)
                        .toMutableMap()
            }
        return compilation to compilation.compile()
    }

    private fun renderer(options: Map<String, String>): String {
        val (compilation, result) = compile(options)
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        val file =
            compilation.kspSourcesDir.walkTopDown().firstOrNull { it.name.endsWith("Renderer.kt") }
        assertNotNull(file, "the renderer is generated")
        return file.readText()
    }

    @Test
    fun `a non-null Color and a Dp with a fallback go through the animated accessors`() {
        val code = renderer(emptyMap())
        assertTrue(
            code.contains("containerColor = scope.animatedColor(node, \"containerColor\", "),
            code,
        )
        assertTrue(
            code.contains("contentColor = scope.animatedColor(node, \"contentColor\", "),
            code,
        )
        assertTrue(code.contains("pad = scope.animatedDp(node, \"pad\", "), code)
        assertTrue(code.contains("tint = scope.animatedColor(node, \"tint\", "), code)
        assertTrue(code.contains("size = scope.animatedDp(node, \"size\", "), code)
        assertFalse(code.contains("resolvedColor(node"), code)
    }

    @Test
    fun `today's expression is the accessor's default`() {
        val code = renderer(emptyMap())
        assertTrue(
            code.contains(
                "scope.animatedColor(node, \"tint\", decoded.tint?.let { resolveDsColor(it) } ?: androidx.compose.ui.graphics.Color.Unspecified)"
            ),
            code,
        )
    }

    @Test
    fun `a nullable Dp without a default keeps today's expression`() {
        val code = renderer(emptyMap())
        assertTrue(code.contains("gap = decoded.gap?.let { scope.dp(it) } ?: null,"), code)
        assertFalse(code.contains("animatedDp(node, \"gap\""), code)
    }

    @Test
    fun `a component in animatesInternally reads the resolved accessors`() {
        val code = renderer(mapOf("anysdui.animatesInternally" to "MInner"))
        assertTrue(code.contains("tint = scope.resolvedColor(node, \"tint\", "), code)
        assertTrue(code.contains("size = scope.resolvedDp(node, \"size\", "), code)
        assertTrue(code.contains("containerColor = scope.animatedColor("), code)
    }

    @Test
    fun `a Component dot param entry affects only that parameter`() {
        val code = renderer(mapOf("anysdui.animatesInternally" to " MBox.containerColor , "))
        assertTrue(
            code.contains("containerColor = scope.resolvedColor(node, \"containerColor\", "),
            code,
        )
        assertTrue(
            code.contains("contentColor = scope.animatedColor(node, \"contentColor\", "),
            code,
        )
        assertTrue(code.contains("pad = scope.animatedDp(node, \"pad\", "), code)
    }

    @Test
    fun `a listed Float goes through the accessor and an unlisted one does not`() {
        val listed = renderer(mapOf("anysdui.animatedFloats" to "MBox.ratio"))
        assertTrue(
            listed.contains("ratio = scope.animatedFloat(node, \"ratio\", decoded.ratio),"),
            listed,
        )
        assertTrue(listed.contains("scope.number(node, \"ratio\")?.toFloat()"), listed)

        val internal =
            renderer(
                mapOf(
                    "anysdui.animatedFloats" to "MBox.ratio",
                    "anysdui.animatesInternally" to "MBox.ratio",
                )
            )
        assertTrue(
            internal.contains("ratio = scope.resolvedFloat(node, \"ratio\", decoded.ratio),"),
            internal,
        )

        val unlisted = renderer(emptyMap())
        assertTrue(unlisted.contains("scope.number(node, \"ratio\")?.toFloat()"), unlisted)
        assertFalse(unlisted.contains("animatedFloat(node"), unlisted)
        assertFalse(unlisted.contains("resolvedFloat(node"), unlisted)
        assertTrue(unlisted.contains("ratio = decoded.ratio,"), unlisted)
    }

    private fun assertBuildError(options: Map<String, String>, fragment: String) {
        val (_, result) = compile(options)
        assertEquals(KotlinCompilation.ExitCode.COMPILATION_ERROR, result.exitCode, result.messages)
        assertTrue(result.messages.contains(fragment), "expected '$fragment' in ${result.messages}")
    }

    @Test
    fun `an unknown component or parameter is a build error`() {
        assertBuildError(
            mapOf("anysdui.animatesInternally" to "NoSuchComponent"),
            "'NoSuchComponent' names a component that is not in the catalog",
        )
        assertBuildError(
            mapOf("anysdui.animatesInternally" to "MBox.nope"),
            "'MBox.nope' names a parameter that 'MBox' does not have",
        )
        assertBuildError(
            mapOf("anysdui.animatedFloats" to "MBox.nope"),
            "'MBox.nope' names a parameter that 'MBox' does not have",
        )
    }

    @Test
    fun `a listed parameter that is not a non-null Float is a build error`() {
        assertBuildError(
            mapOf("anysdui.animatedFloats" to "MBox.pad"),
            "'MBox.pad' is not a non-null Float",
        )
        assertBuildError(
            mapOf("anysdui.animatedFloats" to "MBox.nullableRatio"),
            "'MBox.nullableRatio' is not a non-null Float",
        )
        assertBuildError(
            mapOf("anysdui.animatedFloats" to "MBox"),
            "must be written as Component.param",
        )
    }

    @Test
    fun `a listed two-way value is a build error`() {
        assertBuildError(
            mapOf("anysdui.animatedFloats" to "MSlider.value"),
            "'MSlider.value' is the two-way value",
        )
    }

    @Test
    fun `the catalog, the types and the bundle do not depend on the options`() {
        val (without, resultWithout) = compile(emptyMap())
        val (with, resultWith) =
            compile(
                mapOf(
                    "anysdui.animatesInternally" to "MInner,MBox.containerColor",
                    "anysdui.animatedFloats" to "MBox.ratio",
                )
            )
        assertEquals(KotlinCompilation.ExitCode.OK, resultWithout.exitCode)
        assertEquals(KotlinCompilation.ExitCode.OK, resultWith.exitCode)

        fun others(c: KotlinCompilation) =
            c.kspSourcesDir
                .walkTopDown()
                .filter { it.isFile && !it.name.endsWith("Renderer.kt") }
                .associate { it.relativeTo(c.kspSourcesDir).path to it.readText() }

        val a = others(without)
        val b = others(with)
        assertTrue(a.keys.any { it.endsWith("catalog.json") }, "${a.keys}")
        assertEquals(a, b)
    }
}
