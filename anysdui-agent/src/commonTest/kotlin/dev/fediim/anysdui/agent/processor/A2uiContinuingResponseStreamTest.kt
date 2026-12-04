package dev.fediim.anysdui.agent.processor

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.format.directjson.CLOSE
import dev.fediim.anysdui.agent.format.directjson.OPEN
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ErrorPart
import dev.fediim.anysdui.agent.parser.ReadPart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.agent.validation.A2uiValidationException
import dev.fediim.anysdui.agent.validation.FUNCTIONS
import dev.fediim.anysdui.agent.validation.basicCatalog
import dev.fediim.anysdui.agent.validation.card
import dev.fediim.anysdui.agent.validation.create
import dev.fediim.anysdui.agent.validation.functionsCatalog
import dev.fediim.anysdui.agent.validation.text
import dev.fediim.anysdui.agent.validation.update
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CallRendererFunction
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.FunctionInvocation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class A2uiContinuingResponseStreamTest {
    private fun processor(limits: AgentLimits = AgentLimits()) =
        A2uiRequestProcessor(listOf(basicCatalog), limits = limits)

    @Test
    fun aBlockTheValidatorRefusesBecomesAnErrorPartAndLeavesTheSurfaceFree() {
        val stream = processor().createContinuingStream()
        val first = stream.accept(block(createS1, invalid))
        assertIs<A2uiValidationException>(assertIs<ErrorPart>(first.single()).error)
        assertEquals(listOf(ReadPart(part(createS1))), stream.accept(block(createS1)))
    }

    @Test
    fun theOtherBlocksOfTheCallStillCount() {
        val session = processor()
        val stream = session.createContinuingStream()
        val parts = stream.accept(block(createS1) + block(invalid))
        assertEquals(2, parts.size)
        assertEquals(ReadPart(part(createS1)), parts[0])
        assertIs<A2uiValidationException>(assertIs<ErrorPart>(parts[1]).error)
        // s1 is held, so the probe is refused.
        assertFailsWith<A2uiValidationException> { session.parseResponse(block(probe)) }
    }

    @Test
    fun anUnreadableBlockBecomesAParseErrorBetweenTheTexts() {
        val stream = processor().createContinuingStream()
        val parts = stream.accept("Before ${OPEN}x$CLOSE after")
        assertEquals(3, parts.size)
        assertEquals(ReadPart(TextPart("Before")), parts[0])
        assertIs<A2uiParseException>(assertIs<ErrorPart>(parts[1]).error)
        assertEquals(ReadPart(TextPart("after")), parts[2])
    }

    @Test
    fun finishingInsideABlockGivesAnErrorPartAndClosesTheStream() {
        val stream = processor().createContinuingStream()
        stream.accept("$OPEN[")
        assertTrue(stream.isInBlock)
        assertIs<A2uiParseException>(assertIs<ErrorPart>(stream.finish().single()).error)
        assertFailsWith<IllegalStateException> { stream.accept("more") }
    }

    @Test
    fun aLimitThrowsWithoutPartialResultsAndKeepsNothingOfItsCall() {
        val session = processor(AgentLimits(maxBlockChars = 32))
        val stream = session.createContinuingStream()
        val failure =
            assertFailsWith<A2uiParseException> {
                stream.accept("t $OPEN" + "x".repeat(40))
            }
        assertEquals(emptyList(), failure.partialResults)
        assertFailsWith<IllegalStateException> { stream.accept("more") }
    }

    @Test
    fun aLimitKeepsNothingOfItsCallInTheProcessor() {
        val session = processor(AgentLimits(maxBlockChars = 2_000))
        val stream = session.createContinuingStream()
        assertFailsWith<A2uiParseException> {
            stream.accept(block(createS1) + "$OPEN" + "x".repeat(2_100))
        }
        // s1 was not remembered, so the probe is not refused for lack of its tree.
        session.parseResponse(block(probe))
    }

    @Test
    fun aFormatThatIsNotDirectJsonCannotContinue() {
        val format = ScriptedFormat(streams = true)
        val session = A2uiRequestProcessor(listOf(basicCatalog), formatFactory = format)
        assertFailsWith<UnsupportedOperationException> { session.createContinuingStream() }
    }

    private val createJson = block(createS1).removePrefix("$OPEN[").removeSuffix("]$CLOSE")

    /** A message whose first component the catalog refuses, cut after it. */
    private val refusedOpen =
        """{"version":"1.0","updateComponents":{"surfaceId":"s1","components":[{"id":"x","component":"Nope"},"""
    private val refusedRest = """{"id":"y","component":"Text","text":"</a2ui-json>"}]}}]"""

    @Test
    fun aMessageComesInTheCallWhereItClosesAndARefusedOneGivesTheErrorAtTheClose() {
        val whole = block(createS1, invalid)
        val cut = whole.indexOf(",{\"version\"") + 1
        val session = processor()
        val stream = session.createContinuingStream()
        assertEquals(listOf(ReadPart(part(createS1))), stream.accept(whole.substring(0, cut)))
        val parts = stream.accept(whole.substring(cut) + " after")
        assertEquals(2, parts.size)
        assertIs<A2uiValidationException>(assertIs<ErrorPart>(parts[0]).error)
        assertEquals(ReadPart(TextPart("after")), parts[1])
        assertEquals(
            listOf(ReadPart(part(update("s1", text("a"))))),
            stream.accept(block(update("s1", text("a")))),
        )
    }

    @Test
    fun aComponentTheCatalogRefusesSkipsTheRestOfTheBlockEvenWithATagInAString() {
        val stream = processor().createContinuingStream()
        val first = stream.accept("$OPEN[$createJson,$refusedOpen")
        assertEquals(2, first.size)
        assertEquals(ReadPart(part(createS1)), first[0])
        assertIs<A2uiValidationException>(assertIs<ErrorPart>(first[1]).error)
        assertTrue(stream.isInBlock)
        assertEquals(emptyList(), stream.accept(refusedRest.dropLast(2)))
        assertTrue(stream.isInBlock)
        assertEquals(listOf(ReadPart(TextPart("after"))), stream.accept("]$CLOSE after"))
        assertFalse(stream.isInBlock)
    }

    @Test
    fun aSkippedBlockStillOpenAtFinishAddsNothing() {
        val stream = processor().createContinuingStream()
        assertEquals(2, stream.accept("$OPEN[$createJson,$refusedOpen").size)
        assertEquals(emptyList(), stream.finish())
    }

    @Test
    fun aRefusedComponentCountsAsOneMessageTowardTheLimit() {
        val stream = processor(AgentLimits(maxMessagesPerResponse = 1)).createContinuingStream()
        assertIs<ErrorPart>(stream.accept("$OPEN[$refusedOpen").single())
        stream.accept(refusedRest + CLOSE)
        assertFailsWith<A2uiParseException> { stream.accept(block(createS1)) }
    }

    @Test
    fun aBlockWhoseMessagesAllWereReturnedIsStillLintedAtItsClose() {
        val whole = block(create("s1"), update("s1", text("a")))
        val stream = processor().createContinuingStream()
        val first = stream.accept(whole.removeSuffix("]$CLOSE") + ",")
        assertEquals(1, first.size)
        assertIs<ReadPart>(first.single())
        assertIs<A2uiValidationException>(
            assertIs<ErrorPart>(stream.accept("]$CLOSE").single()).error
        )
        // The refused block leaves nothing for the next one to be linted with.
        val next = create("s2", text("root"))
        assertEquals(listOf(ReadPart(part(next))), stream.accept(block(next)))
    }

    @Test
    fun aBlockThatEndsWithEverythingReturnedLeavesNothingForTheNextOne() {
        val first = block(create("s1", card("root", "a"), text("a")), update("s1", text("a")))
        val stream = processor().createContinuingStream()
        stream.accept(first.removeSuffix("]$CLOSE") + ",")
        assertEquals(emptyList(), stream.accept("]$CLOSE"))
        val next = create("s2", text("root"))
        assertEquals(listOf(ReadPart(part(next))), stream.accept(block(next)))
    }

    private fun rendererCall(surfaceId: String) =
        CallRendererFunction("c1", FunctionInvocation("notify", FUNCTIONS), surfaceId)

    private fun callerProcessor() = A2uiRequestProcessor(listOf(functionsCatalog))

    @Test
    fun aCallToASurfaceTheBlockCreatesLaterIsRefusedAtTheClose() {
        val whole = block(rendererCall("s1"), create("s1", catalogId = FUNCTIONS))
        val cut = whole.indexOf(",{\"version\"") + 1
        val stream = callerProcessor().createContinuingStream()
        assertEquals(emptyList(), stream.accept(whole.substring(0, cut)))
        val second = whole.substring(cut)
        assertIs<A2uiValidationException>(assertIs<ErrorPart>(stream.accept(second).single()).error)
    }

    @Test
    fun aCallToASurfaceAnEarlierGroupOfTheBlockDeletedIsRefusedAtTheClose() {
        fun encoded(message: A2uiMessage) = A2uiJson.encodeToString(A2uiMessageSerializer, message)
        val stream = callerProcessor().createContinuingStream()
        val head =
            "$OPEN[" +
                encoded(create("s1", catalogId = FUNCTIONS)) +
                "," +
                encoded(DeleteSurface("s1")) +
                ","
        stream.accept(head)
        // The call closes in a call of its own, and waits for the closing tag.
        assertEquals(emptyList(), stream.accept(encoded(rendererCall("s1")) + ","))
        assertIs<A2uiValidationException>(
            assertIs<ErrorPart>(stream.accept("]$CLOSE").single()).error
        )
    }

    @Test
    fun aCallToASurfaceAnEarlierGroupCreatedIsAcceptedLikeTheWholeBlock() {
        fun encoded(message: A2uiMessage) = A2uiJson.encodeToString(A2uiMessageSerializer, message)
        val created = encoded(create("s1", catalogId = FUNCTIONS))
        val call = encoded(rendererCall("s1"))
        // parseResponse accepts the block whole: the surface exists when the call runs.
        val whole = callerProcessor().parseResponse("$OPEN[$created,$call]$CLOSE")
        assertEquals(
            listOf(create("s1", catalogId = FUNCTIONS), rendererCall("s1")),
            whole.flatMap { (it as A2uiPart).a2ui },
        )
        val stream = callerProcessor().createContinuingStream()
        val first = assertIs<ReadPart>(stream.accept("$OPEN[$created,").single()).part
        assertEquals(listOf(create("s1", catalogId = FUNCTIONS)), assertIs<A2uiPart>(first).a2ui)
        val last = assertIs<ReadPart>(stream.accept("$call]$CLOSE").single()).part
        assertEquals(listOf(rendererCall("s1")), assertIs<A2uiPart>(last).a2ui)
    }
}
