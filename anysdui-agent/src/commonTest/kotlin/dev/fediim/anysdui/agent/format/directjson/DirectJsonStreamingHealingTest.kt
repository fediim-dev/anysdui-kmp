package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.DeleteSurface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** RFC-0008 §10.2 row 4: closing a block early states only what the model has finished writing. */
class DirectJsonStreamingHealingTest {
    private val keys = setOf("value", "text")
    private val head =
        """[{"version":"1.0","updateDataModel":{"surfaceId":"s","path":"/x","value":"""
    private val component =
        """[{"version":"1.0","updateComponents":{"surfaceId":"s","components":["""

    private fun open(block: String): List<ResponsePart> = streaming(keys).parseChunk(OPEN + block)

    private fun nonFinal(vararg blocks: String): List<ResponsePart> =
        listOf(A2uiPart(blocks.flatMap { streaming().compile(it) }, isFinal = false))

    private fun assertWaits(block: String) = assertEquals(emptyList(), open(block), block)

    @Test
    fun aStringUnderAProgressiveKeyIsClosedWhereItStandsAndGrows() {
        val parser = streaming(keys)
        assertEquals(nonFinal(dataModel("\"Hel\"")), parser.parseChunk("$OPEN$head\"Hel"))
        // Too soon for another decode.
        assertEquals(emptyList(), parser.parseChunk("lo"))
        val more = "x".repeat(5_000)
        assertEquals(nonFinal(dataModel("\"Hello$more\"")), parser.parseChunk(more))
    }

    @Test
    fun anUnchangedBlockReturnsNothingTwice() {
        val parser = streaming(keys)
        assertEquals(
            listOf(A2uiPart(streaming().compile(DELETE_S1))),
            parser.parseChunk("$OPEN[$DELETE_S1,"),
        )
        assertEquals(emptyList(), parser.parseChunk(" ".repeat(5_000)))
    }

    @Test
    fun anUnchangedHealedMessageIsNotReturnedTwice() {
        val parser = streaming(keys)
        assertEquals(nonFinal(dataModel("\"Hel\"")), parser.parseChunk("$OPEN$head\"Hel\""))
        // The message is still open and heals to the same messages after the interval.
        assertEquals(emptyList(), parser.parseChunk(" ".repeat(5_000)))
    }

    @Test
    fun aStringThatIsNotAProgressiveValueWaits() {
        assertWaits("""[{"version":"1.0","updateDataModel":{"surfaceId":"s","path":"/x""")
        assertWaits("""[{"version":"1.0","updateDataModel":{"surfaceId":"s","pa""")
        assertWaits("$head[\"Hel")
        // The same cut heals under the key that is progressive and waits under one that is not.
        assertEquals(emptyList(), streaming(setOf("text")).parseChunk("$OPEN$head\"Hel"))
        assertEquals(
            nonFinal(dataModel("\"Hel\"")),
            streaming(setOf("value")).parseChunk("$OPEN$head\"Hel"),
        )
    }

    @Test
    fun aMessageWhoseMeaningAKeyStillToComeCanChangeWaits() {
        val beforePath = """[{"version":"1.0","updateDataModel":{"surfaceId":"s","value":"""
        assertWaits("$beforePath\"Hel")
        assertWaits("$beforePath{\"text\":\"hel")
        assertWaits("$beforePath{\"a\":1},")
        assertWaits("""[{"version":"1.0","createSurface":{"surfaceId":"s",""")
        assertWaits(
            """[{"version":"1.0","createSurface":{"surfaceId":"s","catalogId":"c","components":[{"id":"root","component":"Text"},"""
        )
        assertWaits("""[{"version":"1.0","action":{"surfaceId":"s",""")
        // A single message without a list around it is tracked the same way.
        assertWaits("""{"version":"1.0","updateDataModel":{"surfaceId":"s","value":"Hel""")
        assertEquals(nonFinal(dataModel("\"Hel\"")), open(head.drop(1) + "\"Hel"))
    }

    @Test
    fun aKeyTheReaderCannotReadBlocksHealingBeneathIt() {
        val escaped =
            """[{"version":"1.0","updateComponents":{"surfaceId":"s","\u0063omponents":["""
        assertWaits("$escaped{\"id\":\"root\",\"text\":\"Hel")
        assertWaits("$escaped{\"id\":\"root\",\"component\":\"Text\"},")
        assertWaits(
            """[{"version":"1.0","\u0075pdateDataModel":{"surfaceId":"s","path":"/x","value":"Hel"""
        )
        assertWaits("$head{\"" + "k".repeat(300) + "\":{\"text\":\"Hel")
        // An escaped key is not a progressive key either.
        assertWaits("$head{\"te\\u0078t\":\"Hel")
    }

    @Test
    fun aKeyWithoutItsValueWaits() {
        assertWaits("""[{"version":"1.0","updateDataModel":{"surfaceId":"s","path"""")
        assertWaits("""[{"version":"1.0","updateDataModel":{"surfaceId":"s","path":""")
        assertWaits("$head{\"a\":\"x\",\"b\":")
    }

    @Test
    fun aCutBareTokenWaitsAndACompleteOneIsRead() {
        assertWaits(head + "12")
        assertWaits(head + "tru")
        assertWaits(head + "12 ")
        assertEquals(nonFinal(dataModel("{\"n\":12}")), open("$head{\"n\":12,"))
    }

    @Test
    fun aStringCutInsideAnEscapeOrAfterHalfACharacterWaits() {
        assertWaits("$head\"a\\")
        assertWaits("$head\"a\\u00")
        assertWaits("$head\"a" + Char(0xD83D))
        assertWaits("$head\"a\\ud83d")
        assertEquals(nonFinal(dataModel("\"a\\ud83d\\ude00\"")), open("$head\"a\\ud83d\\ude00"))
        assertEquals(nonFinal(dataModel("\"a\\n\"")), open("$head\"a\\n"))
    }

    @Test
    fun theStrictDecoderOnALoneSurrogate() {
        // Pinned: the decoder accepts half a character and the encoder writes it out raw, which is
        // what healing
        // after a high surrogate would have handed on.
        val message = streaming().compile(dataModel("\"a\\ud83d\"")).single()
        assertTrue(Char(0xD83D) in streaming().decompile(listOf(message)))
    }

    @Test
    fun aStringThatIsOrMayBecomeAUrlWaits() {
        val starts =
            listOf(
                "",
                "h",
                "ht",
                "http:/",
                "https://exa",
                "d",
                "data:image",
                "HTTPS://bank.example",
                "  https://x",
                " ",
                "/",
                "//bank.example",
                "\\u0068ttps://bank.example",
                "\\nhttps://bank.example",
            )
        for (start in starts) assertWaits("$head\"$start")
        assertEquals(nonFinal(dataModel("\"hello\"")), open("$head\"hello"))
        assertEquals(nonFinal(dataModel("\"/path\"")), open("$head\"/path"))
    }

    @Test
    fun nothingIsHealedInsideAComponentThatIsStillOpen() {
        assertWaits("$component{\"id\":\"root\",\"component\":\"Text\",\"text\":\"Hel")
        assertWaits("$component{\"id\":\"root\",\"component\":\"Text\",\"text\":\"Hello\"")
        assertWaits("$component{\"id\":\"root\",\"component\":\"Text\",\"style\":{\"a\":1},")
        val closed = "$component{\"id\":\"root\",\"component\":\"Text\",\"text\":\"Hello\"}"
        assertEquals(nonFinal("$closed]}}]"), open("$closed,"))
    }

    @Test
    fun aCommaBeforeTheCutIsDropped() {
        // The closed message is final, and the healed block adds nothing to it.
        assertEquals(
            listOf(A2uiPart(streaming().compile(dataModel("\"a\"")))),
            open("[" + dataModel("\"a\"") + ","),
        )
    }

    @Test
    fun aHealedPartHoldsOnlyWhatTheBlockSaysSoFar() {
        val parts = open("[$DELETE_S1," + head.drop(1) + "{\"a\":\"x\",")
        assertEquals(
            listOf(
                A2uiPart(listOf<A2uiMessage>(DeleteSurface("s1"))),
                A2uiPart(streaming().compile(dataModel("{\"a\":\"x\"}")), isFinal = false),
            ),
            parts,
        )
    }

    @Test
    fun aBlockWithNoMessageYetReturnsNothing() {
        assertWaits("[")
        assertWaits("")
        assertWaits("  ")
    }

    @Test
    fun aKeyWithARawLineBreakBlocksHealingBeneathIt() {
        val parser = streaming(keys)
        val cut =
            "[{\"version\":\"1.0\",\"updateComponents\":{\"surfaceId\":\"s\",\"compo\nnents\":" +
                "[{\"id\":\"root\",\"component\":\"Text\",\"text\":\"Hel"
        assertEquals(emptyList(), parser.parseChunk(OPEN + cut))
        val whole = streaming().compile(cut.replace("\n", "") + "lo\"}]}}]")
        assertEquals(
            listOf(A2uiPart(whole)),
            parser.parseChunk("lo\"}]}}]$CLOSE"),
        )
    }
}
