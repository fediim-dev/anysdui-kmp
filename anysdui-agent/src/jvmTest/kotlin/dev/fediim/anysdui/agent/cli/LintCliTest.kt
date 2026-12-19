package dev.fediim.anysdui.agent.cli

import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import dev.fediim.anysdui.agent.format.directjson.DirectJsonParser
import dev.fediim.anysdui.protocol.CreateSurface
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

class LintCliTest {
    private val bundle =
        File(
                AgentConformanceSuite.repoRoot,
                "contract/catalogs/compose-foundation-catalog.bundle.json",
            )
            .path

    private fun file(text: String): String =
        File.createTempFile("lint-cli", ".json")
            .apply { deleteOnExit() }
            .also { it.writeText(text) }
            .path

    private fun lint(vararg args: String): Triple<Int, String, String> {
        val out = StringBuilder()
        val err = StringBuilder()
        val code = runLint(args.toList(), out, err)
        return Triple(code, out.toString(), err.toString())
    }

    private fun payload(root: String) =
        """[{"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"${catalogId()}","components":[$root]}}]"""

    private fun catalogId(): String =
        Regex(""""catalogId"\s*:\s*"([^"]+)"""").find(File(bundle).readText())!!.groupValues[1]

    @Test
    fun anInlineChildIsCanonicalizedAndWrittenToStdout() {
        val candidate =
            file(
                payload(
                    """{"id":"root","component":"Column","children":[{"id":"title","component":"Text","text":"Hi"}]}"""
                )
            )
        val (code, out, err) = lint(candidate, bundle)
        assertEquals(0, code, err)
        val components =
            (DirectJsonParser(emptyList()).compile(out).single() as CreateSurface)
                .components
                .orEmpty()
        assertEquals(
            listOf("root", "title"),
            components.map { (it["id"] as JsonPrimitive).content },
        )
        assertEquals(JsonArray(listOf(JsonPrimitive("title"))), components[0]["children"])
    }

    @Test
    fun anUnknownComponentExitsWithOneAndNamesItsPath() {
        val candidate = file(payload("""{"id":"root","component":"Nope"}"""))
        val (code, out, err) = lint(candidate, bundle)
        assertEquals(1, code, err)
        assertEquals("", out)
        assertTrue("/components/0" in err, err)
    }

    @Test
    fun aUsageOrInputErrorExitsWithTwoAndWritesNoPayload() {
        val good = file(payload("""{"id":"root","component":"Text","text":"Hi"}"""))
        val notACatalog = file("""{"components":[]}""")
        for (args in
            listOf(
                emptyList(),
                listOf(good),
                listOf(good + ".missing", bundle),
                listOf(good, bundle + ".missing"),
                listOf(file("not json"), bundle),
                listOf(good, file("not json")),
                listOf(good, notACatalog),
            )) {
            val (code, out, err) = lint(*args.toTypedArray())
            assertEquals(2, code, "$args: $err")
            assertEquals("", out)
            assertTrue(err.isNotBlank())
        }
    }

    @Test
    fun aFileOverEightMebibytesExitsWithTwo() {
        val big = File.createTempFile("lint-cli", ".json").apply { deleteOnExit() }
        java.io.RandomAccessFile(big, "rw").use { it.setLength(8L * 1024 * 1024 + 1) }
        val (code, out, err) = lint(big.path, bundle)
        assertEquals(2, code, err)
        assertEquals("", out)
        assertTrue("8 MiB" in err, err)
    }
}
