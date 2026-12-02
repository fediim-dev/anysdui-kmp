package dev.fediim.anysdui.agent

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EchoedTextTest {
    private fun char(code: Int): String = Char(code).toString()

    @Test
    fun dropsInvisibleAndControlCharacters() {
        assertEquals("ab", sanitizeEchoed("a" + char(0x07) + "b", 64))
        assertEquals("ab", sanitizeEchoed("a" + char(0x202E) + "b", 64))
        assertEquals("ab", sanitizeEchoed("a" + char(0xFE0F) + "b", 64))
        assertEquals("ab", sanitizeEchoed("a" + char(0x2028) + "b", 64))
        assertEquals("ab", sanitizeEchoed("a\nb", 64))
    }

    @Test
    fun turnsOtherSpacesIntoAPlainSpace() {
        assertEquals("a b", sanitizeEchoed("a" + char(0xA0) + "b", 64))
    }

    @Test
    fun replacesEverySurrogateUnit() {
        // U+E0041, an invisible tag character, as its surrogate pair.
        assertEquals("a??b", sanitizeEchoed("a" + char(0xDB40) + char(0xDC41) + "b", 64))
        assertEquals("a?b", sanitizeEchoed("a" + char(0xD800) + "b", 64))
    }

    @Test
    fun cutsToTheLengthAndMarksTheCut() {
        assertEquals("abc" + char(0x2026), sanitizeEchoed("abcdef", 3))
        assertEquals("abc", sanitizeEchoed("abc", 3))
        // Dropped characters do not count towards the length.
        assertEquals("abc", sanitizeEchoed("a" + char(0x202E).repeat(10) + "bc", 3))
    }

    @Test
    fun forAPromptATagLosesItsBracketInAnyCase() {
        assertEquals(
            "a &lt;a2ui-json> b &lt;/A2UI_schema> <b>",
            sanitizeForPrompt("a <a2ui-json> b </A2UI_schema> <b>", 64),
        )
    }

    @Test
    fun forAPromptATagThatADroppedCharacterHidIsFound() {
        val split = "<a2ui-" + char(0x200B) + "json>"
        // Sanitising alone joins the two halves into the tag.
        assertEquals("<a2ui-json>", sanitizeEchoed(split, 64))
        assertEquals("&lt;a2ui-json>", sanitizeForPrompt(split, 64))
    }

    @Test
    fun forAPromptNoCutLeavesATagForTheNextTextToFinish() {
        for (lead in 0..20) {
            val cut = sanitizeForPrompt("y".repeat(lead) + "<a2ui-json><a2ui-json>", 16)
            assertTrue(cut.length <= 17, cut)
            assertFalse("<a2ui" in cut + "a2ui-json>" + "<a2ui-json>".drop(1), cut)
        }
    }

    @Test
    fun aPathCutForAPromptNeverEndsInsideAnEscape() {
        // "/" then "~1" pairs: the 512th kept character is the `~` of a pair.
        val cut = sanitizePathForPrompt("/" + "~1".repeat(600), 512)

        assertEquals("/" + "~1".repeat(255) + "…", cut)
        assertEquals("/a~1b", sanitizePathForPrompt("/a~1b", 512))
    }
}
