package dev.fediim.anysdui.compose.material3

import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.coroutines.Dispatchers

/**
 * Pins the colour resolution of the three Material 3 card components (issue #218).
 *
 * [Invariant] Every case composes **outside** any `Surface`, so `LocalContentColor` sits at its
 * `Color.Black` default. That is the configuration in which the regression is visible — inside a
 * `Surface` the ambient content colour masks it, and a test written there would pass against the
 * broken code. The Playground preview canvas is a real render context with this property: its
 * `Surface` uses `Color.White`, which is not in Material's role map.
 */
class CardColorsTest {

    private class UnitApplier : Applier<Unit> {
        override val current: Unit = Unit

        override fun down(node: Unit) {}

        override fun up() {}

        override fun insertTopDown(index: Int, instance: Unit) {}

        override fun insertBottomUp(index: Int, instance: Unit) {}

        override fun remove(index: Int, count: Int) {}

        override fun move(from: Int, to: Int, count: Int) {}

        override fun clear() {}

        override fun onEndChanges() {}
    }

    /**
     * [Invariant] Synchronous and coroutine-free, so it is safe across JVM, JS and WasmJs. The
     * resolvers under test emit no UI, so no layout or font resolution is ever triggered.
     */
    private fun composeOnce(block: @Composable () -> Unit) {
        val recomposer = Recomposer(Dispatchers.Unconfined)
        val composition = Composition(applier = UnitApplier(), parent = recomposer)
        try {
            composition.setContent(block)
        } finally {
            composition.dispose()
            recomposer.cancel()
        }
    }

    private class Captured {
        var resolved: CardColors? = null
        var themeDefault: CardColors? = null
        var onSurface: Color? = null
        var onPrimary: Color? = null
        var primary: Color? = null
    }

    private fun capture(block: @Composable (Captured) -> Unit): Captured {
        val captured = Captured()
        composeOnce {
            MaterialTheme {
                captured.onSurface = MaterialTheme.colorScheme.onSurface
                captured.onPrimary = MaterialTheme.colorScheme.onPrimary
                captured.primary = MaterialTheme.colorScheme.primary
                block(captured)
            }
        }
        return captured
    }

    @Test
    fun testFilledCardWithNoColoursResolvesToTheThemeDefault() {
        val c = capture { captured ->
            captured.resolved = m3CardColors(Color.Unspecified, Color.Unspecified)
            captured.themeDefault = CardDefaults.cardColors()
        }
        assertEquals(
            c.themeDefault,
            c.resolved,
            "all four CardColors members must match the theme default",
        )
        // DoD 1 read literally rather than through the equality above.
        assertEquals(c.onSurface, c.resolved?.contentColor, "content must be onSurface, not black")
    }

    @Test
    fun testElevatedCardWithNoColoursResolvesToTheThemeDefault() {
        val c = capture { captured ->
            captured.resolved = m3ElevatedCardColors(Color.Unspecified, Color.Unspecified)
            captured.themeDefault = CardDefaults.elevatedCardColors()
        }
        assertEquals(c.themeDefault, c.resolved)
        assertEquals(c.onSurface, c.resolved?.contentColor)
    }

    @Test
    fun testOutlinedCardWithNoColoursResolvesToTheThemeDefault() {
        val c = capture { captured ->
            captured.resolved = m3OutlinedCardColors(Color.Unspecified, Color.Unspecified)
            captured.themeDefault = CardDefaults.outlinedCardColors()
        }
        assertEquals(c.themeDefault, c.resolved)
        assertEquals(c.onSurface, c.resolved?.contentColor)
    }

    @Test
    fun testSpecifiedContainerDerivesItsMatchingContentColour() {
        val c = capture { captured ->
            captured.resolved = m3CardColors(MaterialTheme.colorScheme.primary, Color.Unspecified)
        }
        assertNotNull(c.resolved)
        assertEquals(c.primary, c.resolved?.containerColor)
        assertEquals(
            c.onPrimary,
            c.resolved?.contentColor,
            "content must follow the container Material maps it to",
        )
    }

    @Test
    fun testExplicitContentColourIsHonouredAndLeavesTheContainerAlone() {
        val c = capture { captured ->
            captured.resolved = m3CardColors(Color.Unspecified, Color.Magenta)
            captured.themeDefault = CardDefaults.cardColors()
        }
        assertEquals(Color.Magenta, c.resolved?.contentColor, "an explicit content colour must win")
        assertEquals(
            c.themeDefault?.containerColor,
            c.resolved?.containerColor,
            "an explicit content colour must not disturb the container",
        )
    }
}
