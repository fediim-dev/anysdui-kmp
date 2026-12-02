package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.layout.size
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.protocol.DeleteSurface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Re-reference, lifecycle and caps of leaving and entering children (RFC-0006 MOT-03). */
@OptIn(ExperimentalTestApi::class)
class ChildLeavingLifecycleTest : ChildMotionTestBase() {

    // h) ---------------------------------------------------------------------------------------

    @Test
    fun anIdThatIsPlacedAgainMidExitIsLiveAndComposedOnce() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion()),
                listOf(column("root", "a", "p"), probe("a"), probe("p", "onClick" to clicked)),
            )
        with(f) {
            show()
            update(column("root", "a"))
            advance(16)
            advance(100)
            assertEquals(1, rec.composedCount("p"), "the copy")

            update(column("root", "a", "p"))
            advance(16)
            assertEquals(1, rec.composedCount("p"), "one composed p")
            rec.last("p").action()
            assertEquals(1, transport.actions.size, "and it is live")
        }
    }

    private fun movesFromAToB(order: List<String>) = runComposeUiTest {
        val f =
            Fixture(
                theme(motion()),
                listOf(
                    column("root", *order.toTypedArray()),
                    column("colA", "p"),
                    column("colB"),
                    probe("p", "onClick" to clicked),
                ),
            )
        with(f) {
            show()
            assertEquals(oneBox, redPixels(), "control: one p drawn")
            update(column("colA"), column("colB", "p"))
            for (frame in 1..24) {
                advance(16)
                assertTrue(redPixels() <= oneBox, "frame $frame draws p twice: ${redPixels()}")
                if (frame == 2) assertEquals(1, rec.composedCount("p"), "A's copy is gone")
            }
            // Of the compositions of p, exactly one is live: its action sends.
            rec.captures
                .filter { it.id == "p" && it.serial in rec.composedSerials }
                .groupBy { it.serial }
                .values
                .forEach { it.last().action() }
            assertEquals(1, transport.actions.size)
        }
    }

    @Test fun aMovedIdIsNeverDrawnTwiceWhenColumnAIsAboveB() = movesFromAToB(listOf("colA", "colB"))

    @Test fun aMovedIdIsNeverDrawnTwiceWhenColumnBIsAboveA() = movesFromAToB(listOf("colB", "colA"))

    @Test
    fun aDescendantMovedOutOfARemovedContainerIsNeverDrawnTwice() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion(components = setOf("Probe", "Column"))),
                listOf(
                    column("root", "p", "colB"),
                    column("p", "q"),
                    column("colB"),
                    probe("q"),
                ),
            )
        with(f) {
            show()
            assertEquals(oneBox, redPixels(), "control: one q drawn")
            // One message removes the container and moves its child into another one.
            update(column("root", "colB"), column("colB", "q"))
            for (frame in 1..24) {
                advance(16)
                assertTrue(redPixels() <= oneBox, "frame $frame draws q twice: ${redPixels()}")
            }
            assertEquals(1, rec.composedCount("q"), "the container's copy is gone")
        }
    }

    @Test
    fun aDescendantThatIsLiveElsewhereWhenTheCopyIsMadeIsNeverDrawnTwice() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion(components = setOf("Probe", "Column"))),
                listOf(
                    column("root", "colA", "colB"),
                    column("colA", "c"),
                    column("c", "q"),
                    column("colB", "q"),
                    probe("q"),
                ),
            )
        with(f) {
            show()
            assertEquals(2 * oneBox, redPixels(), "control: q drawn in both containers")
            // The container leaves while its child q is still placed in the other one.
            update(column("colA"))
            // The copy is dropped as it is remembered, so the frame that applies the update may
            // still draw it once (L36); every frame after is one box.
            advance(1)
            for (frame in 1..24) {
                assertEquals(oneBox, redPixels(), "frame $frame draws q twice")
                advance(16)
            }
        }
    }

    @Test
    fun anIdListedTwiceThenOnceLeavesNoCopy() = runComposeUiTest {
        val f = Fixture(theme(motion()), listOf(column("root", "p", "p"), probe("p")))
        with(f) {
            show()
            assertEquals(2 * oneBox, redPixels(), "control: two drawn")
            update(column("root", "p"))
            for (frame in 1..8) {
                advance(16)
                assertEquals(oneBox, redPixels(), "frame $frame")
            }
            assertEquals(1, rec.composedCount("p"))
        }
    }

    @Test
    fun anIdThatIsStillPlacedElsewhereLeavesNoCopy() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion()),
                listOf(
                    column("root", "colA", "colB"),
                    column("colA", "p"),
                    column("colB", "p"),
                    probe("p"),
                ),
            )
        with(f) {
            show()
            assertEquals(2 * oneBox, redPixels(), "control: two drawn")
            update(column("colA"))
            for (frame in 1..8) {
                advance(16)
                assertEquals(oneBox, redPixels(), "frame $frame")
            }
            assertEquals(1, rec.composedCount("p"))
        }
    }

    // i) ---------------------------------------------------------------------------------------

    @Test
    fun createSurfaceMidExitDropsTheCopyAndFreesThePool() = runComposeUiTest {
        val f = Fixture(theme(motion()), listOf(column("root", "a", "p"), probe("a"), probe("p")))
        with(f) {
            show()
            update(column("root", "a"))
            advance(16)
            advance(50)
            assertEquals(1, rec.composedCount("p"), "mid-exit")

            val many = (0 until 32).map { "q$it" }
            create(listOf(column("root", *many.toTypedArray())) + many.map { probe(it) })
            advance(16)
            assertEquals(0, rec.composedCount("p"), "no copy after a create")

            // The pool was freed: 32 of 32 leave and all 32 are kept.
            update(column("root"))
            advance(16)
            assertEquals(32, many.sumOf { rec.composedCount(it) })
        }
    }

    @Test
    fun deleteSurfaceMidExitLeavesNoCopy() = runComposeUiTest {
        val f = Fixture(theme(motion()), listOf(column("root", "a", "p"), probe("a"), probe("p")))
        with(f) {
            show()
            update(column("root", "a"))
            advance(16)
            advance(50)
            assertEquals(1, rec.composedCount("p"), "mid-exit")

            apply(DeleteSurface("s"))
            advance(16)
            assertEquals(0, rec.composedCount("p"))
            assertEquals(0, rec.composedCount("a"))
        }
    }

    // j) ---------------------------------------------------------------------------------------

    @Test
    fun atMostThirtyTwoLeavingChildrenAreKept() = runComposeUiTest {
        val names = (0 until 40).map { "q$it" }
        val f =
            Fixture(
                theme(motion()),
                listOf(column("root", *names.toTypedArray())) + names.map { probe(it) },
            )
        with(f) {
            show()
            assertEquals(40, names.sumOf { rec.composedCount(it) })
            update(column("root"))
            advance(16)
            assertEquals(32, names.sumOf { rec.composedCount(it) }, "32 copies, 8 gone at once")
            advance(400)
            assertEquals(0, names.sumOf { rec.composedCount(it) }, "all gone when the exits end")
        }
    }

    @Test
    fun atMostThirtyTwoEnteringChildrenFade() = runComposeUiTest {
        val names = (0 until 40).map { "q$it" }
        val f =
            Fixture(
                theme(motion()),
                listOf(column("root", "a"), probe("a")),
            )
        with(f) {
            show()
            update(
                column("root", "a", *names.toTypedArray()),
                *names.map { probe(it) }.toTypedArray(),
            )
            advance(16)
            advance(48)
            val alphas = names.map { alphaAt(bounds(it)) }
            assertEquals(32, alphas.count { it < 0.9f }, "32 fade: $alphas")
            assertEquals(8, alphas.count { it >= 0.99f }, "8 are full at once: $alphas")
        }
    }

    @Test
    fun oneIdPlacedFortyTimesKeepsThirtyTwoCopies() = runComposeUiTest {
        val f =
            Fixture(
                theme(motion()),
                listOf(column("root", *Array(40) { "p" }), probe("p")),
            )
        with(f) {
            show()
            assertEquals(40, rec.composedCount("p"))
            update(column("root"))
            advance(16)
            assertEquals(32, rec.composedCount("p"))
        }
    }
}
