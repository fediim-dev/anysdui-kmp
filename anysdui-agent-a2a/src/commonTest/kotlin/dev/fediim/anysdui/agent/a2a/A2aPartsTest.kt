package dev.fediim.anysdui.agent.a2a

import dev.fediim.anysdui.a2a.model.PartV03
import dev.fediim.anysdui.a2a.model.isA2uiPart
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.protocol.DeleteSurface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class A2aPartsTest {
    private val block = A2uiPart(listOf(DeleteSurface("a"), DeleteSurface("b")))
    private val empty = A2uiPart(emptyList())

    @Test
    fun partsKeepTheirOrder() {
        val parts =
            listOf(TextPart("one"), block, TextPart("two"), A2uiPart(listOf(DeleteSurface("c"))))
        val v10 = parts.toA2aPartsV10()
        assertEquals(listOf("one", null, "two", null), v10.map { it.text })
        assertEquals(listOf(false, true, false, true), v10.map { it.isA2uiPart() })
        val v03 = parts.toA2aPartsV03()
        assertEquals(listOf(false, true, true, false, true), v03.map { it.isA2uiPart() })
        assertEquals(listOf("one", "two"), v03.filterIsInstance<PartV03.Text>().map { it.text })
    }

    @Test
    fun anEmptyBlockIsLeftOut() {
        val parts = listOf(TextPart("one"), empty, TextPart("two"))
        assertEquals(listOf("one", "two"), parts.toA2aPartsV10().map { it.text })
        assertEquals(2, parts.toA2aPartsV03().size)
        assertEquals(emptyList(), listOf<ResponsePart>(empty).toA2aPartsV10())
        assertEquals(emptyList(), emptyList<ResponsePart>().toA2aPartsV10())
        assertEquals(emptyList(), emptyList<ResponsePart>().toA2aPartsV03())
    }

    @Test
    fun anUnfinishedPartIsRefusedAndNothingIsConverted() {
        val unfinished =
            listOf(
                listOf(TextPart("one"), block, block.copy(isFinal = false)),
                listOf<ResponsePart>(empty.copy(isFinal = false)),
            )
        for (parts in unfinished) {
            assertFailsWith<IllegalArgumentException> { parts.toA2aPartsV10() }
            assertFailsWith<IllegalArgumentException> { parts.toA2aPartsV03() }
        }
    }
}
