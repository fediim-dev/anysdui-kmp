package dev.fediim.anysdui.runtime

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * One hex grammar for the validators and the decoder: every row states what it must give.
 */
class HexColorTest {

    private val grinningFace = Char(0xD83D).toString() + Char(0xDE00)

    private val rows: List<Pair<String, Int?>> =
        listOf(
            "#112233" to 0xFF112233.toInt(),
            "#abcdef" to 0xFFABCDEF.toInt(),
            "#ABCDEF" to 0xFFABCDEF.toInt(),
            "#aBcDeF" to 0xFFABCDEF.toInt(),
            "#000000" to 0xFF000000.toInt(),
            "#11223344" to 0x11223344,
            "#80FF0000" to 0x80FF0000.toInt(),
            "#00000000" to 0,
            "#FFFFFFFF" to -1,
            "#ffFFffFF" to -1,
            "" to null,
            "#" to null,
            "112233" to null,
            "11223344" to null,
            "#12345" to null,
            "#1234567" to null,
            "#123456789" to null,
            "#G12233" to null,
            "#112G33" to null,
            "#11223G" to null,
            "#1122334G" to null,
            "#\uFF1112233" to null,
            " #112233" to null,
            "#112233 " to null,
            "#+12233" to null,
            "#-1122334" to null,
            "##112233" to null,
            "#0x1122" to null,
            "#11223g" to null,
            "#11223:" to null,
            // A non-BMP character is two chars, so it fills two of the six places.
            "#1122" + grinningFace to null,
        )

    @Test
    fun theColorParserIsTheSameGrammar() {
        for ((input, expected) in rows) assertEquals(
            expected?.let { Color(it) },
            parseHexColorOrNull(input),
            "'$input'",
        )
    }
}
