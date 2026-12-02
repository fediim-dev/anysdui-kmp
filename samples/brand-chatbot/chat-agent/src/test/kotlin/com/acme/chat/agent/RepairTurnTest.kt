package com.acme.chat.agent

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.TextPart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class RepairTurnTest {
    private val unknownComponent =
        """
        Here you go.
        <a2ui-json>
        [{"version": "1.0", "createSurface": {"surfaceId": "m1", "catalogId": "urn:acme:brand:1.0.0"}},
         {"version": "1.0", "updateComponents": {"surfaceId": "m1", "components": [
           {"id": "root", "component": "AcmeBogus"}]}}]
        </a2ui-json>
        """
            .trimIndent()

    private val calls = mutableListOf<List<ChatTurn>>()

    private fun session(vararg replies: String): ChatSession {
        val queue = replies.toMutableList()
        return ChatSession(
            loadBrandGenerator(),
            { _, turns ->
                calls.add(turns)
                queue.removeAt(0)
            },
            CAPABILITIES,
            AgentLimits(),
        )
    }

    private fun validReply(): String = runBlocking {
        scriptedModel()("system", listOf(ChatTurn(Role.User, "Hi")))
    }

    @Test
    fun aRefusedReplyGetsOneRepairTurnNamingTheFault() =
        runBlocking<Unit> {
            val parts = session(unknownComponent, validReply()).onUserText("Hi")

            assertEquals(2, calls.size)
            val repair = calls.last().last()
            assertEquals(Role.User, repair.role)
            assertTrue("AcmeBogus" in repair.text, repair.text)
            assertTrue(parts.any { it is A2uiPart })
        }

    @Test
    fun aSecondRefusalGivesOneApology() =
        runBlocking<Unit> {
            val parts = session(unknownComponent, unknownComponent).onUserText("Hi")

            assertEquals(2, calls.size)
            assertIs<TextPart>(parts.single())
        }

    @Test
    fun anUnreadableBlockIsNotRepaired() =
        runBlocking<Unit> {
            val parts = session("<a2ui-json>{not json</a2ui-json>").onUserText("Hi")

            assertEquals(1, calls.size)
            assertIs<TextPart>(parts.single())
        }
}
