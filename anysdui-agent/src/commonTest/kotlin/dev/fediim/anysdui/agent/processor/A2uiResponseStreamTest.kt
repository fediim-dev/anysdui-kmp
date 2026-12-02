package dev.fediim.anysdui.agent.processor

import dev.fediim.anysdui.agent.format.directjson.CLOSE
import dev.fediim.anysdui.agent.format.directjson.DirectJsonFormatFactory
import dev.fediim.anysdui.agent.format.directjson.DirectJsonParser
import dev.fediim.anysdui.agent.format.directjson.OPEN
import dev.fediim.anysdui.agent.format.directjson.outcome
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.agent.validation.A2uiValidationException
import dev.fediim.anysdui.agent.validation.FUNCTIONS
import dev.fediim.anysdui.agent.validation.basicCatalog
import dev.fediim.anysdui.agent.validation.card
import dev.fediim.anysdui.agent.validation.create
import dev.fediim.anysdui.agent.validation.functionsCatalog
import dev.fediim.anysdui.agent.validation.text
import dev.fediim.anysdui.agent.validation.update
import dev.fediim.anysdui.protocol.A2uiError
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
import kotlin.test.assertTrue

class A2uiResponseStreamTest {
    private fun processor() = A2uiRequestProcessor(listOf(basicCatalog))

    @Test
    fun aRefusedBlockInALaterCallKeepsWhatEarlierCallsReturned() {
        val session = processor()
        val stream = session.createStream()
        assertEquals(listOf<ResponsePart>(part(createS1)), stream.accept(block(createS1)))
        assertFailsWith<A2uiValidationException> { stream.accept(block(invalid)) }
        assertFailsWith<IllegalStateException> { stream.accept("more") }
        assertFailsWith<IllegalStateException> { stream.finish() }
        // The first call returned, so its surface is held.
        assertFailsWith<A2uiValidationException> { session.parseResponse(block(probe)) }
    }

    @Test
    fun aCallToARendererOnlyFunctionIsRefusedInTheStream() {
        val stream = A2uiRequestProcessor(listOf(functionsCatalog)).createStream()
        val first = create("s1", catalogId = FUNCTIONS)
        assertEquals(listOf<ResponsePart>(part(first)), stream.accept(block(first)))
        val fmt = CallRendererFunction("c1", FunctionInvocation("fmt", FUNCTIONS))
        val refused = assertFailsWith<A2uiValidationException> { stream.accept(block(fmt)) }
        val message = (refused.errors.first() as A2uiError.Validation).message
        assertTrue("fmt" in message && "rendererOnly" in message, message)
        assertFailsWith<IllegalStateException> { stream.accept("more") }
    }

    @Test
    fun aRefusedBlockInTheSameCallTakesTheValidOneWithIt() {
        val session = processor()
        val stream = session.createStream()
        assertFailsWith<A2uiValidationException> { stream.accept(block(createS1) + block(invalid)) }
        assertFailsWith<IllegalStateException> { stream.accept("more") }
        session.parseResponse(block(probe))
    }

    @Test
    fun anUnfinishedBlockIsNeverReturned() {
        val head =
            """<a2ui-json>[{"version":"1.0","updateDataModel":{"surfaceId":"s","path":"/x","value":"Hel"""
        // The parser on its own hands out the unfinished block.
        val raw = DirectJsonParser(listOf(basicCatalog), setOf("value")).parseChunk(head)
        assertTrue(raw.any { it is A2uiPart && !it.isFinal }, raw.toString())

        val stream =
            A2uiRequestProcessor(
                    listOf(basicCatalog),
                    formatFactory = DirectJsonFormatFactory(progressiveKeys = setOf("value")),
                )
                .createStream()
        assertEquals(emptyList(), stream.accept(head))
        val closed = stream.accept("""lo"}}]</a2ui-json>""")
        assertEquals(1, closed.size)
        assertTrue((closed.single() as A2uiPart).isFinal)
    }

    @Test
    fun textArrivesAsWrittenAcrossChunks() {
        val stream = processor().createStream()
        val parts =
            listOf(
                    "Hel",
                    "lo  wor",
                    "ld <a2",
                    "ui-json>[",
                    """{"version":"1.0","deleteSurface":{"surfaceId":"s9"}}]</a2ui-json> done""",
                )
                .flatMap(stream::accept) + stream.finish()
        assertEquals(listOf("Hello  world", listOf(DeleteSurface("s9")), "done"), outcome(parts))
    }

    @Test
    fun finishReturnsHeldTextAndRefusesAnOpenBlock() {
        val held = processor().createStream()
        assertEquals(listOf<ResponsePart>(TextPart("bye")), held.accept("bye <a2ui-js"))
        assertEquals(listOf<ResponsePart>(TextPart(" <a2ui-js")), held.finish())
        assertFailsWith<IllegalStateException> { held.accept("more") }

        val open = processor().createStream()
        open.accept("<a2ui-json>[")
        assertFailsWith<A2uiParseException> { open.finish() }
        assertFailsWith<IllegalStateException> { open.finish() }
    }

    @Test
    fun aRefusedPartAtTheEndTakesTheValidOneWithIt() {
        val format =
            ScriptedFormat(
                streams = true,
                { emptyList() },
                { listOf(part(createS1), part(invalid)) },
                { listOf(part(probe)) },
            )
        val session = A2uiRequestProcessor(listOf(basicCatalog), formatFactory = format)
        val stream = session.createStream()
        stream.accept("chunk")
        assertFailsWith<A2uiValidationException> { stream.finish() }
        // s1 passed its own check inside finish(); it is not held.
        session.parseResponse("probe")
    }

    @Test
    fun aParserThatBreaksClosesTheStreamAndKeepsEarlierCalls() {
        val format =
            ScriptedFormat(
                streams = true,
                { listOf(part(createS1)) },
                { thenThrows(part(DeleteSurface("s1"))) },
                { listOf(part(probe)) },
            )
        val session = A2uiRequestProcessor(listOf(basicCatalog), formatFactory = format)
        val stream = session.createStream()
        stream.accept("one")
        assertFailsWith<IllegalStateException> { stream.accept("two") }
        assertFailsWith<IllegalStateException> { stream.accept("three") }
        // The delete of the broken call was not kept: s1 is still held, so the probe is refused.
        assertFailsWith<A2uiValidationException> { session.parseResponse("probe") }
    }

    @Test
    fun aMessageIsValidatedAndReturnedInTheCallWhereItCloses() {
        val whole = block(createS1, update("s1", text("a")))
        val cut = whole.indexOf(",{\"version\"") + 1
        val stream = processor().createStream()
        assertEquals(listOf<ResponsePart>(part(createS1)), stream.accept(whole.substring(0, cut)))
        assertEquals(
            listOf<ResponsePart>(part(update("s1", text("a")))),
            stream.accept(whole.substring(cut)),
        )
    }

    @Test
    fun aBlockWhoseMessagesAllWereReturnedIsStillLintedAtItsClose() {
        // The surface has no root, which the lint refuses an update for; the call that returns
        // both messages checks them without it.
        val whole = block(create("s1"), update("s1", text("a")))
        val stream = processor().createStream()
        assertEquals(
            2,
            stream
                .accept(whole.removeSuffix("]$CLOSE") + ",")
                .filterIsInstance<A2uiPart>()
                .single()
                .a2ui
                .size,
        )
        assertFailsWith<A2uiValidationException> { stream.accept("]$CLOSE") }
    }

    @Test
    fun aBlockThatEndsWithEverythingReturnedLeavesNothingForTheNextOne() {
        val first = block(create("s1", card("root", "a"), text("a")), update("s1", text("a")))
        val stream = processor().createStream()
        stream.accept(first.removeSuffix("]$CLOSE") + ",")
        assertEquals(emptyList(), stream.accept("]$CLOSE"))
        val next = create("s2", text("root"))
        assertEquals(listOf<ResponsePart>(part(next)), stream.accept(block(next)))
    }

    @Test
    fun oneCharacterAtATimeGivesWhatTheWholeResponseGives() {
        val response =
            "Hi " +
                block(createS1) +
                " then\n" +
                block(DeleteSurface("s1"), createS1) +
                " bye  <a2ui-js"
        val whole = outcome(processor().parseResponse(response))
        val stream = processor().createStream()
        val streamed =
            outcome(response.map { it.toString() }.flatMap(stream::accept) + stream.finish())
        assertEquals(whole, streamed)
        assertEquals("bye  <a2ui-js", streamed.last())
    }

    @Test
    fun aFailureCarriesNoPartialResultsAndClosesTheStream() {
        val stream = processor().createStream()
        val failure = assertFailsWith<A2uiParseException> { stream.accept("Before ${OPEN}x$CLOSE") }
        assertEquals(emptyList(), failure.partialResults)
        assertFailsWith<IllegalStateException> { stream.accept("more") }
    }

    @Test
    fun aValidBlockBeforeAnUnreadableOneIsNotRemembered() {
        val session = processor()
        assertFailsWith<A2uiParseException> {
            session.createStream().accept(block(createS1) + "${OPEN}x$CLOSE")
        }
        session.parseResponse(block(probe))
    }

    @Test
    fun parseResponseCarriesNoPartialResultsEither() {
        val failure =
            assertFailsWith<A2uiParseException> {
                processor().parseResponse("Before ${OPEN}x$CLOSE")
            }
        assertEquals(emptyList(), failure.partialResults)
    }

    @Test
    fun isInBlockIsTrueInsideABlockAndFalseAfterFinish() {
        val stream = processor().createStream()
        assertFalse(stream.isInBlock)
        stream.accept("$OPEN[")
        assertTrue(stream.isInBlock)
        assertFailsWith<A2uiParseException> { stream.finish() }
        assertFalse(stream.isInBlock)
        val ended = processor().createStream()
        ended.accept("text")
        ended.finish()
        assertFalse(ended.isInBlock)
    }

    private fun rendererCall(surfaceId: String) =
        CallRendererFunction("c1", FunctionInvocation("notify", FUNCTIONS), surfaceId)

    private fun callerProcessor() = A2uiRequestProcessor(listOf(functionsCatalog))

    @Test
    fun aCallToASurfaceTheBlockCreatesLaterIsRefusedAtTheClose() {
        val whole = block(rendererCall("s1"), create("s1", catalogId = FUNCTIONS))
        val cut = whole.indexOf(",{\"version\"") + 1
        val stream = callerProcessor().createStream()
        assertEquals(emptyList(), stream.accept(whole.substring(0, cut)))
        val second = whole.substring(cut)
        assertFailsWith<A2uiValidationException> { stream.accept(second) }
    }

    @Test
    fun aCallToASurfaceAnEarlierGroupOfTheBlockDeletedIsRefusedAtTheClose() {
        fun encoded(message: A2uiMessage) = A2uiJson.encodeToString(A2uiMessageSerializer, message)
        val stream = callerProcessor().createStream()
        val head =
            "$OPEN[" +
                encoded(create("s1", catalogId = FUNCTIONS)) +
                "," +
                encoded(DeleteSurface("s1")) +
                ","
        stream.accept(head)
        // The call closes in a call of its own, and waits for the closing tag.
        assertEquals(emptyList(), stream.accept(encoded(rendererCall("s1")) + ","))
        assertFailsWith<A2uiValidationException> { stream.accept("]$CLOSE") }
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
        val stream = callerProcessor().createStream()
        assertEquals(
            listOf(create("s1", catalogId = FUNCTIONS)),
            (stream.accept("$OPEN[$created,").single() as A2uiPart).a2ui,
        )
        assertEquals(
            listOf(rendererCall("s1")),
            (stream.accept("$call]$CLOSE").single() as A2uiPart).a2ui,
        )
    }
}
