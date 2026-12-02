package com.acme.chat

import com.acme.chat.wire.ClientFrame
import com.acme.chat.wire.decodeClientFrame
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.Action
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class ActionTurnTest {
    private fun action(context: JsonObject) =
        Action("buy", "m3", "product", "2026-01-01T00:00:00Z", context)

    private fun sentBy(action: Action): Pair<List<String>, Action?> {
        val sent = mutableListOf<String>()
        val kept = toUserTurn { sent += it }.intercept(action)
        return sent to kept
    }

    @Test
    fun aTappedActionBecomesOneActionFrameAndIsConsumed() {
        val tapped = action(buildJsonObject { put("sku", "trail-runner") })

        val (sent, kept) = sentBy(tapped)

        assertNull(kept)
        val frame = assertIs<ClientFrame.ActionTaken>(decodeClientFrame(sent.single()))
        assertEquals(tapped, A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, frame.action))
    }

    @Test
    fun anActionWithoutContextStillProducesOneFrame() {
        val (sent, kept) = sentBy(action(JsonObject(emptyMap())))

        assertNull(kept)
        assertIs<ClientFrame.ActionTaken>(decodeClientFrame(sent.single()))
    }
}
