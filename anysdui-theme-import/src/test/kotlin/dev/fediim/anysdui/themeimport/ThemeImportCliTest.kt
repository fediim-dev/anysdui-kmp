package dev.fediim.anysdui.themeimport

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class ThemeImportCliTest {

    private class Run(val code: Int, val out: String, val err: String)

    private fun run(vararg args: String): Run {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val code = runCli(arrayOf(*args), PrintStream(out, true), PrintStream(err, true))
        return Run(code, out.toString(), err.toString())
    }

    private fun resourcePath(name: String): String =
        File(assertNotNull(javaClass.getResource(name)).toURI()).path

    private val tempDir: File =
        Files.createTempDirectory("theme-import-test").toFile().apply { deleteOnExit() }

    @Test
    fun dtcgWritesTheThemeAndReportsUnmappedTokens() {
        val target = File(tempDir, "nested/theme.json")
        val result =
            run(
                "dtcg",
                "--light",
                resourcePath("/dtcg/light.tokens.json"),
                "--dark",
                resourcePath("/dtcg/dark.tokens.json"),
                "--out",
                target.path,
            )
        assertEquals(EXIT_OK, result.code, result.err)
        val theme = Json.parseToJsonElement(target.readText()).jsonObject
        assertTrue("colors" in theme && "typography" in theme && "spacing" in theme)
        assertTrue(result.err.contains("unmapped: shadow.card:"), result.err)
        assertTrue(result.out.startsWith("Wrote "), result.out)
    }

    @Test
    fun agenuiWritesTheTheme() {
        val target = File(tempDir, "agenui.json")
        val result =
            run("agenui", "--in", resourcePath("/agenui/design-tokens.json"), "--out", target.path)
        assertEquals(EXIT_OK, result.code, result.err)
        assertTrue(target.readText().contains("Color_Text_Body"))
    }

    @Test
    fun importErrorsExitOneAndWriteNothing() {
        val input =
            File(tempDir, "cycle.tokens.json").apply {
                writeText(
                    """{"c": {"${'$'}type": "color", "a": {"${'$'}value": "{c.b}"}, "b": {"${'$'}value": "{c.a}"}}}"""
                )
            }
        val target = File(tempDir, "never.json")
        val result = run("dtcg", "--light", input.path, "--out", target.path)
        assertEquals(EXIT_IMPORT_ERRORS, result.code)
        assertTrue(result.err.contains("error: light: c.a: alias cycle"), result.err)
        assertFalse(target.exists())

        val missing =
            run("dtcg", "--light", File(tempDir, "absent.json").path, "--out", target.path)
        assertEquals(EXIT_IMPORT_ERRORS, missing.code)
    }

    @Test
    fun usageErrorsExitTwo() {
        assertEquals(EXIT_USAGE, run().code)
        assertEquals(EXIT_USAGE, run("dtcg", "--out", "x.json").code, "missing --light")
        assertEquals(
            EXIT_USAGE,
            run("agenui", "--in", "a.json", "--light", "b.json", "--out", "x.json").code,
            "unknown option",
        )
        assertEquals(EXIT_USAGE, run("figma", "--out", "x.json").code, "unknown command")
        assertEquals(EXIT_USAGE, run("dtcg", "--light").code, "dangling flag")
        assertEquals(EXIT_OK, run("--help").code)
        assertEquals(EXIT_OK, run("dtcg", "--help").code, "--help anywhere prints usage")
    }
}
