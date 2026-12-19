package dev.fediim.anysdui.compose.foundation

import androidx.compose.ui.graphics.vector.PathNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** #340: icon names, the `svgPath` bounds of RFC-0004 A.7.3, placeholders and layout mappings. */
class BasicIconsTest {

    @Test
    fun everyBasicIconNameHasAVector() {
        assertEquals(59, BASIC_ICON_NAMES.toSet().size)
        for (name in BASIC_ICON_NAMES) assertNotNull(basicIcon(name), name)
        assertNull(basicIcon("notAnIcon"))
    }

    @Test
    fun aValidPathParses() {
        assertEquals(
            listOf(
                PathNode.MoveTo(2f, 2f),
                PathNode.LineTo(22f, 2f),
                PathNode.LineTo(12f, 22f),
                PathNode.Close,
            ),
            parseSvgPath("M2 2 L22 2 L12 22 Z"),
        )
    }

    @Test
    fun oversizedNonFiniteAndMalformedPathsAreRejected() {
        assertNull(
            parseSvgPath("M0 0" + " ".repeat(MAX_SVG_PATH_CHARS)),
            "longer than the character cap",
        )
        // One M plus 512 implicitly repeated L coordinate sets: 513 commands.
        assertNull(
            parseSvgPath("M0 0 L" + "1 1 ".repeat(MAX_SVG_PATH_COMMANDS)),
            "more commands than the cap",
        )
        assertNotNull(
            parseSvgPath("M0 0 L" + "1 1 ".repeat(MAX_SVG_PATH_COMMANDS - 1)),
            "exactly at the command cap",
        )
        assertNull(parseSvgPath("M0 0 L1e999 1"), "a non-finite number")
        assertNull(parseSvgPath("M0 0 LNaN 1"))
        assertNull(parseSvgPath("not a path"))
        assertNull(parseSvgPath(""))
    }

    @Test
    fun coordinatesAndArcRadiiAreClamped() {
        assertEquals(
            listOf(
                PathNode.MoveTo(1024f, -1024f),
                PathNode.ArcTo(1024f, 5f, 45f, true, false, 10f, 1024f),
            ),
            parseSvgPath("M5000 -5000 A9999 5 45 1 0 10 2000"),
        )
    }

    @Test
    fun thePlaceholderNamesThePlatformAndTheReason() {
        assertEquals(
            "Video is not available on Desktop: no native player in this version",
            placeholderText("Video", "Desktop", "no native player in this version"),
        )
        assertTrue(platformName.isNotBlank())
    }

    @Test
    fun layoutMappingsCoverEveryEnumValue() {
        RowJustify.entries.forEach { it.toArrangement() }
        ColumnJustify.entries.forEach { it.toArrangement() }
        ColumnAlign.entries.forEach { it.toHorizontal() }
        CrossAlign.entries.forEach {
            it.toHorizontal()
            it.toVertical()
        }
    }
}
