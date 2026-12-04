package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiJson
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** #387: the depth scan against the decoder it protects, and the fixture transport's use of it. */
class JsonDepthGuardJvmLogicTest {

    private val alphabet = "[]{}\"\\,:a1 u".toList()

    private fun treeDepth(element: JsonElement): Int =
        when (element) {
            is JsonArray -> 1 + (element.maxOfOrNull { treeDepth(it) } ?: 0)
            is JsonObject -> 1 + (element.values.maxOfOrNull { treeDepth(it) } ?: 0)
            else -> 0
        }

    /** Runs [block] on a thread with a 256 KB stack and rethrows what it threw. */
    private fun onSmallStack(block: () -> Unit) {
        var failure: Throwable? = null
        val thread =
            Thread(
                null,
                {
                    try {
                        block()
                    } catch (e: Throwable) {
                        failure = e
                    }
                },
                "depth-scan",
                256 * 1024L,
            )
        thread.start()
        thread.join()
        failure?.let { throw it }
    }

    @Test
    fun theScanNeverCountsFewerLevelsThanTheParserRecurses() {
        val tails = listOf("[".repeat(50_000), "{\"a\":[".repeat(25_000))
        val prefixes = mutableListOf<String>()
        fun generate(prefix: String, left: Int) {
            prefixes += prefix
            if (left > 0) alphabet.forEach { generate(prefix + it, left - 1) }
        }
        generate("", 3)
        val random = Random(387)
        repeat(2_000) {
            prefixes += buildString {
                repeat(random.nextInt(4, 14)) { append(alphabet[random.nextInt(alphabet.size)]) }
            }
        }

        var overflowed = 0
        val missed = mutableListOf<String>()
        onSmallStack {
            for (prefix in prefixes) for (tail in tails) {
                val text = prefix + tail
                val parserRecursed =
                    try {
                        A2uiJson.parseToJsonElement(text)
                        false
                    } catch (_: StackOverflowError) {
                        true
                    } catch (_: Exception) {
                        false
                    }
                if (parserRecursed) {
                    overflowed++
                    if (!exceedsJsonDepth(text)) missed += prefix
                }
            }
        }
        assertTrue(
            overflowed > 0,
            "no input reached the parser's recursion, so nothing was compared",
        )
        assertEquals(
            emptyList(),
            missed,
            "prefixes after which the parser overflowed and the scan said shallow",
        )

        var parsed = 0
        repeat(50_000) {
            val text = buildString {
                repeat(random.nextInt(1, 16)) { append(alphabet[random.nextInt(alphabet.size)]) }
            }
            val tree =
                try {
                    A2uiJson.parseToJsonElement(text)
                } catch (_: Exception) {
                    null
                } ?: return@repeat
            parsed++
            val depth = treeDepth(tree)
            if (depth > 0)
                assertTrue(exceedsJsonDepth(text, depth - 1), "a tree $depth deep from: $text")
        }
        assertTrue(parsed > 100, "only $parsed random texts parsed")
    }
}
