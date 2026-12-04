package dev.fediim.anysdui.agent.format.directjson

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * However a response is cut into chunks, the stream ends with the final parts `parseResponse`
 * returns and with the same text per run.
 *
 * Holds for responses `parseResponse` accepts and that do not end in text that could start a tag or
 * in backticks: this test never calls `finishChunks`, so such a tail stays held.
 */
class DirectJsonStreamingSplitTest {
    private val dm = dataModel("{\"title\":\"Hello, world\",\"n\":[1,2,3]}")

    private val wrapped =
        listOf(
            "Just text, no blocks.",
            "$OPEN[$DELETE_S1]$CLOSE",
            "Intro text.\n$OPEN[$DELETE_S1]$CLOSE\nMiddle <b>bold</b> and a < b.\n$OPEN[$dm, $DELETE_S1]$CLOSE\nEnd.",
            "$OPEN[{\"version\":\"1.0\",\"deleteSurface\":{\"surfaceId\":\"a</a2ui-json>b\"}}]$CLOSE after",
            "$OPEN\n```json\n[$dm]\n```\n$CLOSE",
            "<a2ui-json version=\"1.0\">[$DELETE_S1]$CLOSE done",
            "The <a2ui-json tag is used when x > 3. $OPEN[$dm]$CLOSE",
            "`$OPEN`[$DELETE_S1]`$CLOSE` and `x` here.",
            "Use `Text` for labels.\n$OPEN[$DELETE_S1]$CLOSE ok",
            "Write `<a>` tags.",
            "```\n$OPEN[$DELETE_S1]$CLOSE done",
            "` `\n$OPEN[$DELETE_S1]$CLOSE done",
        )

    private val unwrapped =
        listOf(
            "[$DELETE_S1, $dm]",
            "```json\n[$dm]\n```",
            " \n[$DELETE_S1]\n",
            "```j\"s\"on\n[$dm]\n```",
            "```js\"on\n[$DELETE_S1]",
        )

    private fun assertEverySplit(response: String, isWrapped: Boolean) {
        val whole = outcome(streaming().parseResponse(response, isWrapped))
        fun check(chunks: List<String>, keys: Set<String>) {
            val parser = streaming(keys)
            assertEquals(
                whole,
                outcome(chunks.flatMap { parser.parseChunk(it, isWrapped) }),
                "chunks $chunks",
            )
        }
        for (keys in listOf(emptySet(), setOf("title", "surfaceId"))) {
            for (cut in 1 until response.length) check(
                listOf(response.substring(0, cut), response.substring(cut)),
                keys,
            )
            check(response.map { it.toString() }, keys)
            val random = Random(response.length)
            repeat(200) {
                val cuts =
                    List(random.nextInt(1, 7)) { random.nextInt(0, response.length + 1) }.sorted()
                check(
                    (listOf(0) + cuts + response.length).zipWithNext { from, to ->
                        response.substring(from, to)
                    },
                    keys,
                )
            }
        }
    }

    @Test
    fun everySplitOfAWrappedResponseGivesWhatParseResponseGives() = wrapped.forEach {
        assertEverySplit(it, true)
    }

    @Test
    fun everySplitOfAnUnwrappedResponseGivesWhatParseResponseGives() = unwrapped.forEach {
        assertEverySplit(it, false)
    }
}
