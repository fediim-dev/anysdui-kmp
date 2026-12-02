package dev.fediim.anysdui.compose.material3

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals

/** Pins the pure helpers behind the navigation tier (issue #1185). */
class NavigationHelpersTest {

    /** Runs [block] to its end; the link's suspend members never actually suspend. */
    private fun <T> runNow(block: suspend () -> T): T {
        var result: Result<T>? = null
        block.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
        return result!!.getOrThrow()
    }

    @Test
    fun keyIndexFindsTheFirstMatch() {
        assertEquals(1, keyIndex(listOf("a", "b", "c"), "b"))
    }

    @Test
    fun keyIndexOfAMissingKeyIsMinusOne() {
        assertEquals(-1, keyIndex(listOf("a", "b"), "z"))
    }

    @Test
    fun keyIndexSkipsNullKeys() {
        assertEquals(2, keyIndex(listOf(null, null, "c"), "c"))
        assertEquals(-1, keyIndex(listOf(null), "null"))
    }

    @Test
    fun keyIndexOfDuplicateKeysIsTheFirst() {
        assertEquals(0, keyIndex(listOf("a", "a"), "a"))
    }

    @Test
    fun linkWithoutATargetConsumesNothing() = runNow {
        val link = ScaffoldScrollLink()
        val source = NestedScrollSource.UserInput
        assertEquals(Offset.Zero, link.onPreScroll(Offset(1f, 2f), source))
        assertEquals(Offset.Zero, link.onPostScroll(Offset(1f, 2f), Offset(3f, 4f), source))
        assertEquals(Velocity.Zero, link.onPreFling(Velocity(5f, 6f)))
        assertEquals(Velocity.Zero, link.onPostFling(Velocity(5f, 6f), Velocity(7f, 8f)))
    }

    @Test
    fun linkWithATargetForwardsItsValuesUnchanged() = runNow {
        val link = ScaffoldScrollLink()
        link.target =
            object : NestedScrollConnection {
                override fun onPreScroll(available: Offset, source: NestedScrollSource) =
                    Offset(available.x + 10f, available.y + 10f)

                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ) = Offset(consumed.x + available.x, consumed.y + available.y)

                override suspend fun onPreFling(available: Velocity) =
                    Velocity(available.x * 2, available.y * 2)

                override suspend fun onPostFling(consumed: Velocity, available: Velocity) =
                    Velocity(consumed.x + available.x, consumed.y + available.y)
            }
        val source = NestedScrollSource.UserInput
        assertEquals(Offset(11f, 12f), link.onPreScroll(Offset(1f, 2f), source))
        assertEquals(Offset(4f, 6f), link.onPostScroll(Offset(1f, 2f), Offset(3f, 4f), source))
        assertEquals(Velocity(10f, 12f), link.onPreFling(Velocity(5f, 6f)))
        assertEquals(Velocity(12f, 14f), link.onPostFling(Velocity(5f, 6f), Velocity(7f, 8f)))
    }
}
