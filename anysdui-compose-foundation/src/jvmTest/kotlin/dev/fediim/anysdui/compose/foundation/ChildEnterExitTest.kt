package dev.fediim.anysdui.compose.foundation

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpRect
import dev.fediim.anysdui.runtime.MotionPolicy
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.attachHost
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.MotionEnterExit
import dev.fediim.anysdui.validation.MotionPreset
import dev.fediim.anysdui.validation.MotionTransition
import dev.fediim.anysdui.validation.SlideDirection
import dev.fediim.anysdui.validation.ThemeMotion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Enter and exit for the children of a Column or Row, through real layout and drawing (RFC-0006
 * MOT-03): presets, snapshots, templates, nested lists and the paths where children snap.
 */
@OptIn(ExperimentalTestApi::class)
class ChildEnterExitTest : ChildMotionTestBase() {

    // a) ---------------------------------------------------------------------------------------

    @Test
    fun aChildThatJoinsAColumnFadesInOverItsDuration() = runComposeUiTest {
        val f = Fixture(theme(motion()), listOf(column("root", "a"), probe("a")))
        with(f) {
            show()
            assertEquals(1f, alphaAt(bounds("a")), "nothing enters on the first composition")

            update(column("root", "a", "p"), probe("p"))
            advance(16)
            val p = bounds("p")
            assertTrue(alphaAt(p) < 0.15f, "enters from nothing")
            advance(150)
            assertNear(0.5f, alphaAt(p), 0.12f, "half-blended at about 150 ms")
            advance(200)
            assertEquals(1f, alphaAt(p), "full at 300 ms")
        }
    }

    @Test
    fun nothingEntersAfterCreateSurface() = runComposeUiTest {
        val f = Fixture(theme(motion()), listOf(column("root", "a"), probe("a")))
        with(f) {
            show()
            create(listOf(column("root", "a", "b"), probe("a"), probe("b")))
            advance(16)
            assertEquals(1f, alphaAt(bounds("b")), "a child of the created surface does not enter")
            // The control: after the create the list enters again.
            update(column("root", "a", "b", "c"), probe("c"))
            advance(16)
            assertTrue(alphaAt(bounds("c")) < 0.15f)
        }
    }

    // b) ---------------------------------------------------------------------------------------

    @Test
    fun anExpandingChildMovesItsSiblingsSmoothly() = runComposeUiTest {
        val expand =
            MotionEnterExit(listOf(MotionPreset.Expand), MotionTransition("d300", "linear"))
        val f =
            Fixture(
                theme(motion(enter = expand, exit = null)),
                listOf(column("root", "s"), probe("s")),
            )
        with(f) {
            show()
            val start = bounds("s").top.value
            update(column("root", "p", "s"), probe("p"))
            advance(16)
            advance(150)
            val middle = bounds("s").top.value
            advance(200)
            val end = bounds("s").top.value
            assertEquals(0f, start)
            assertEquals(boxHeight.toFloat(), end)
            assertTrue(middle > 2f && middle < boxHeight - 2f, "the sibling is mid-way: $middle")
        }
    }

    @Test
    fun anExpandedChildIsClippedOnlyWhileItEnters() = runComposeUiTest {
        val expand =
            MotionEnterExit(listOf(MotionPreset.Expand), MotionTransition("d300", "linear"))
        val f =
            Fixture(
                theme(motion(enter = expand, exit = null)),
                listOf(column("root", "w"), probe("w", "width" to JsonPrimitive(100))),
            )
        with(f) {
            show()
            update(column("root", "w", "p"), probe("p", "overflow" to JsonPrimitive(true)))
            advance(16)
            advance(150)
            val row = boxHeight + 2
            val beside = boxWidth + 10
            assertEquals(
                0f,
                pixelAt(beside, row).alpha,
                "clipped to the part-way size while it enters",
            )
            advance(300)
            val after = pixelAt(beside, boxHeight + boxHeight / 2)
            assertTrue(
                after.alpha > 0.9f && after.blue > after.red,
                "what the child draws outside its bounds shows once the enter has ended: $after",
            )
        }
    }

    // c) ---------------------------------------------------------------------------------------

    @Test
    fun theCopyKeepsTheTextAndTheBoundValueThatArrivedWithTheRemoval() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion()),
                listOf(
                    column("root", "a", "p"),
                    probe("a"),
                    probe("p", "text" to JsonPrimitive("Bye"), "value" to bound("/v")),
                ),
                buildJsonObject { put("v", "old") },
            )
        with(f) {
            show()
            val live = rec.last("p")
            assertEquals("old", live.shownValue)

            // One message changes p's text and removes it; then its bound path changes.
            update(
                column("root", "a"),
                probe("p", "text" to JsonPrimitive("New"), "value" to bound("/v")),
            )
            write("/v", JsonPrimitive("new"))
            advance(16)
            advance(100)
            val copy = rec.last("p")
            assertNotEquals(live.serial, copy.serial, "the copy is a composition of its own")
            assertEquals("Bye", copy.text)
            assertEquals("old", copy.shownValue)
        }
    }

    @Test
    fun withoutTheRemovalTheNewTextAndValueShow() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion()),
                listOf(
                    column("root", "a", "p"),
                    probe("a"),
                    probe("p", "text" to JsonPrimitive("Bye"), "value" to bound("/v")),
                ),
                buildJsonObject { put("v", "old") },
            )
        with(f) {
            show()
            update(probe("p", "text" to JsonPrimitive("New"), "value" to bound("/v")))
            write("/v", JsonPrimitive("new"))
            advance(16)
            assertEquals("New", rec.last("p").text)
            assertEquals("new", rec.last("p").shownValue)
        }
    }

    @Test
    fun theCopyShowsWhatTheChildShowedInTheFrameBeforeTheRemoval() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion()),
                listOf(
                    column("root", "a", "p"),
                    probe("a"),
                    probe("p", "text" to JsonPrimitive("Bye"), "value" to bound("/v")),
                ),
                buildJsonObject { put("v", "old") },
            )
        with(f) {
            show()
            // Frame k: a data write and a node update reach only p.
            update(probe("p", "text" to JsonPrimitive("K"), "value" to bound("/v")))
            write("/v", JsonPrimitive("k"))
            advance(16)
            assertEquals("K", rec.last("p").text)
            assertEquals("k", rec.last("p").shownValue)
            val live = rec.last("p")

            // Frame k + 1: p is removed.
            update(column("root", "a"))
            advance(16)
            val copy = rec.last("p")
            assertNotEquals(live.serial, copy.serial)
            assertEquals("K", copy.text)
            assertEquals("k", copy.shownValue)
        }
    }

    // k) ---------------------------------------------------------------------------------------

    @Test
    fun aDisabledChildTakesAtMostTwoHundredMilliseconds() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion(enter = fade(1000), exit = fade(1000))),
                listOf(column("root", "a"), probe("a")),
            )
        with(f) {
            show()
            update(
                column("root", "a", "off", "on"),
                probe("off", "enabled" to JsonPrimitive(false)),
                probe("on"),
            )
            advance(16)
            advance(232)
            assertEquals(1f, alphaAt(bounds("off")), "a disabled child is full at 200 ms")
            assertTrue(alphaAt(bounds("on")) < 0.5f, "the control still fades")
            advance(900)
            assertEquals(1f, alphaAt(bounds("on")))
        }
    }

    // l) ---------------------------------------------------------------------------------------

    private fun snaps(motion: ThemeMotion?) = runComposeUiTest {
        val f = Fixture(theme(motion), listOf(column("root", "a"), probe("a")))
        with(f) {
            show()
            update(column("root", "a", "p"), probe("p"))
            advance(16)
            assertEquals(1f, alphaAt(bounds("p")), "added at full alpha")
            update(column("root", "a"))
            advance(16)
            assertEquals(0, rec.composedCount("p"), "removed at once")
        }
    }

    @Test fun aThemeWithoutMotionAddsAndRemovesAtOnce() = snaps(null)

    @Test fun aThemeWithMotionButNoEnterOrExitAddsAndRemovesAtOnce() = snaps(motion(null, null))

    // m) ---------------------------------------------------------------------------------------

    @Test
    fun aCardThatProvidesNoScopeShowsItsChildrenAtOnce() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion()),
                listOf(column("root", "card"), pcard("card", "p")) + probe("p"),
            )
        with(f) {
            show()
            update(pcard("card", "p", "q"), probe("q"))
            advance(16)
            assertEquals(1f, alphaAt(bounds("q")), "enters at once")
            update(pcard("card", "p"))
            advance(16)
            assertEquals(0, rec.composedCount("q"), "leaves at once")
        }
    }

    // n) ---------------------------------------------------------------------------------------

    private fun templateFixture(
        count: Int,
        motion: ThemeMotion = motion(components = setOf("Probe")),
    ) =
        Fixture(
            theme(motion),
            listOf(
                templateColumn("root", "row", "/items"),
                probe("row", "text" to bound("name"), "value" to bound("name")),
            ),
            buildJsonObject {
                put(
                    "items",
                    buildJsonArray {
                        repeat(count) { add(buildJsonObject { put("name", "r$it") }) }
                    },
                )
            },
        )

    private fun items(count: Int, name: (Int) -> String = { "r$it" }) = buildJsonArray {
        repeat(count) { add(buildJsonObject { put("name", name(it)) }) }
    }

    @Test
    fun aTemplateFadesInItsNewLastRow() = runComposeUiTest {
        val f = templateFixture(2)
        with(f) {
            show()
            assertEquals(1f, alphaAt(bounds("row", 1)))
            write("/items", items(3))
            advance(16)
            advance(100)
            val alpha = alphaAt(bounds("row", 2))
            assertTrue(alpha in 0.05f..0.95f, "the new row is part-way in: $alpha")
            assertEquals(1f, alphaAt(bounds("row", 1)), "the rows that were there are not")
        }
    }

    @Test
    fun aShrunkTemplateKeepsItsLastRowAsAnInertCopyOfItsOldItem() = runComposeUiTest {
        val f = templateFixture(3)
        with(f) {
            show()
            val live = rec.last("row")
            assertEquals("r2", live.text)
            write("/items", items(2))
            advance(16)
            advance(100)
            assertEquals(3, rec.composedCount("row"), "the last row stays")
            val copy = rec.captures.last { it.text == "r2" }
            assertNotEquals(live.serial, copy.serial)
            assertEquals("r2", copy.shownValue)
            assertFalse(copy.write("/items/2/name", JsonPrimitive("x")), "its write is refused")
            copy.update!!("typed")
            assertEquals(null, state.resolvePointer("/items/2"), "nothing was written back")
            advance(300)
            assertEquals(2, rec.composedCount("row"), "gone when the exit ends")
        }
    }

    @Test
    fun aRowWrittenInTheFrameBeforeTheShrinkShowsTheWrittenValue() = runComposeUiTest {
        val f = templateFixture(3)
        with(f) {
            show()
            write("/items/2/name", JsonPrimitive("W"))
            advance(16)
            assertEquals("W", rec.last("row").text)
            write("/items", items(2))
            advance(16)
            val copy = rec.last("row")
            assertEquals("W", copy.text)
            assertEquals("W", copy.shownValue)
        }
    }

    // o) ---------------------------------------------------------------------------------------

    @Test
    fun aLeavingChildOfAnotherCatalogIsDrawnByThatCatalog() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion()),
                listOf(
                    column("root", "a", "p"),
                    probe("a"),
                    probe("p", "text" to JsonPrimitive("Bye")),
                ),
            )
        with(f) {
            show()
            update(column("root", "a"))
            advance(16)
            advance(100)
            assertEquals(1, rec.composedCount("p"))
            assertEquals("Bye", rec.last("p").text)
            assertTrue(redPixels() > oneBox, "the copy is drawn beside the live sibling")
        }
    }

    // q) ---------------------------------------------------------------------------------------

    @Test
    fun theChildrenOfAColumnInsideAColumnEnterAndLeave() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion()),
                listOf(column("root", "a", "inner"), probe("a"), column("inner", "x"), probe("x")),
            )
        with(f) {
            show()
            update(column("inner", "x", "y"), probe("y"))
            advance(16)
            assertTrue(alphaAt(bounds("y")) < 0.15f, "enters")
            advance(400)
            update(column("inner", "x"))
            advance(16)
            assertEquals(1, rec.composedCount("y"), "leaves as a copy")
            advance(400)
            assertEquals(0, rec.composedCount("y"))
        }
    }

    @Test
    fun theChildrenOfARowInsideARowEnterAndLeave() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion()),
                listOf(row("root", "a", "inner"), probe("a"), row("inner", "x"), probe("x")),
            )
        with(f) {
            show()
            update(row("inner", "x", "y"), probe("y"))
            advance(16)
            assertTrue(alphaAt(bounds("y")) < 0.15f, "enters")
            advance(400)
            update(row("inner", "x"))
            advance(16)
            assertEquals(1, rec.composedCount("y"), "leaves as a copy")
        }
    }

    @Test
    fun theChildrenOfAColumnInsideATemplateRowEnter() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion()),
                listOf(
                    templateColumn("root", "rowcol", "/items"),
                    column("rowcol", "x"),
                    probe("x"),
                ),
                buildJsonObject { put("items", items(2)) },
            )
        with(f) {
            show()
            update(column("rowcol", "x", "y"), probe("y"))
            advance(16)
            assertTrue(alphaAt(bounds("y")) < 0.15f, "a child of a row's Column enters")
        }
    }

    @Test
    fun aRemovedTemplateRowWithChildrenPlaysItsExit() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion(components = setOf("Probe", "Column"))),
                listOf(
                    templateColumn("root", "rowcol", "/items"),
                    column("rowcol", "x"),
                    probe("x"),
                ),
                buildJsonObject { put("items", items(3)) },
            )
        with(f) {
            show()
            assertEquals(3, rec.composedCount("x"), "control: one x per row")
            write("/items", items(2))
            advance(16)
            advance(100)
            // The row's descendant x is live in the other rows, which does not drop its exit.
            assertEquals(3, rec.composedCount("x"), "the removed row's copy is still shown")
            advance(300)
            assertEquals(2, rec.composedCount("x"), "and gone when its exit ends")
        }
    }

    // t) ---------------------------------------------------------------------------------------

    @Test
    fun aChildRemovedMidEnterLeavesFromWhereItWas() = runComposeUiTest {
        val f = Fixture(theme(motion()), listOf(column("root", "a"), probe("a")))
        with(f) {
            show()
            update(column("root", "a", "p"), probe("p"))
            advance(16)
            val p = bounds("p")
            advance(150)
            val before = alphaAt(p)
            assertNear(0.5f, before, 0.12f, "half-way in")
            update(column("root", "a"))
            advance(16)
            assertNear(0.5f, alphaAt(p), 0.15f, "the first exit frame is about half-blended")
            advance(400)
            assertEquals(0, rec.composedCount("p"))
        }
    }

    // Reduced motion (RFC-0006 MD-6) ---------------------------------------------------

    private val slideOnly =
        MotionEnterExit(
            listOf(MotionPreset.Slide(SlideDirection.START, 1f)),
            MotionTransition("d300", "linear"),
        )

    /**
     * The alpha at a quarter and at three quarters of the width of [bounds], at mid-height. A slide
     * of distance 1 has moved the child half its width at 150 ms, so one of the two points is
     * background (alpha 0) and the other is on the child (alpha 1) whichever way it moved; a fade
     * in place blends both to about a half. Together they tell a slide from a fade, which the
     * centre cannot: at half a width the centre is the child's edge.
     */
    private fun ComposeUiTest.alphasAtQuarters(bounds: DpRect): Pair<Float, Float> {
        val pixels = onRoot().captureToImage().toPixelMap()
        val width = bounds.right.value - bounds.left.value
        val y = ((bounds.top.value + bounds.bottom.value) / 2f).toInt()
        return pixels[(bounds.left.value + width / 4f).toInt(), y].alpha to
            pixels[(bounds.left.value + width * 3f / 4f).toInt(), y].alpha
    }

    private fun assertFadedInPlace(quarters: Pair<Float, Float>, what: String) {
        assertNear(0.5f, quarters.first, 0.15f, "$what: a quarter in")
        assertNear(0.5f, quarters.second, 0.15f, "$what: three quarters in")
    }

    private fun assertSlid(quarters: Pair<Float, Float>, what: String) {
        assertTrue(
            minOf(quarters.first, quarters.second) < 0.1f &&
                maxOf(quarters.first, quarters.second) > 0.9f,
            "$what: half the child has moved off its bounds: $quarters",
        )
    }

    @OptIn(AnysduiInternalApi::class)
    private fun Fixture.reduceMotion(reduced: Boolean) {
        if (reduced) state.attachHost(SurfaceHost(motionPolicy = MotionPolicy.REDUCED))
    }

    private fun staticQuarters(reduced: Boolean, leaving: Boolean): Pair<Float, Float> {
        var out = 0f to 0f
        runComposeUiTest {
            val f =
                Fixture(
                    theme(motion(enter = slideOnly, exit = slideOnly)),
                    listOf(
                        column("root", "a", *(if (leaving) arrayOf("p") else emptyArray())),
                        probe("a"),
                        probe("p"),
                    ),
                )
            with(f) {
                reduceMotion(reduced)
                show()
                val before = if (leaving) bounds("p") else null
                if (leaving) update(column("root", "a")) else update(column("root", "a", "p"))
                advance(16)
                advance(134)
                out = alphasAtQuarters(before ?: bounds("p"))
            }
        }
        return out
    }

    @Test
    fun aSlideOnlyExitIsAHalfBlendedFadeInPlaceUnderReducedMotion() {
        assertFadedInPlace(staticQuarters(reduced = true, leaving = true), "reduced exit")
        assertSlid(staticQuarters(reduced = false, leaving = true), "SYSTEM exit")
    }

    @Test
    fun aSlideOnlyEnterIsAHalfBlendedFadeInPlaceUnderReducedMotion() {
        assertFadedInPlace(staticQuarters(reduced = true, leaving = false), "reduced enter")
        assertSlid(staticQuarters(reduced = false, leaving = false), "SYSTEM enter")
    }

    private fun rowQuarters(reduced: Boolean, leaving: Boolean): Pair<Float, Float> {
        var out = 0f to 0f
        runComposeUiTest {
            val f =
                templateFixture(
                    if (leaving) 3 else 2,
                    motion(enter = slideOnly, exit = slideOnly, components = setOf("Probe")),
                )
            with(f) {
                reduceMotion(reduced)
                show()
                val last = if (leaving) bounds("row", 2) else null
                write("/items", items(if (leaving) 2 else 3))
                advance(16)
                advance(134)
                out = alphasAtQuarters(last ?: bounds("row", 2))
            }
        }
        return out
    }

    @Test
    fun aTemplateRowEntersAndLeavesAsAFadeInPlaceUnderReducedMotion() {
        assertFadedInPlace(rowQuarters(reduced = true, leaving = false), "reduced row enter")
        assertSlid(rowQuarters(reduced = false, leaving = false), "SYSTEM row enter")
        assertFadedInPlace(rowQuarters(reduced = true, leaving = true), "reduced row exit")
        assertSlid(rowQuarters(reduced = false, leaving = true), "SYSTEM row exit")
    }
}
