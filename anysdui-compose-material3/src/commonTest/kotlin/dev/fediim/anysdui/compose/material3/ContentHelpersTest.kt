@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.compose.material3

import androidx.compose.material3.BadgeDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.graphics.Color
import dev.fediim.anysdui.runtime.toggledKeys
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers

/** Pins the pure helpers behind the content-tier components (issue #1184). */
class ContentHelpersTest {

    @Test
    fun toggledKeysAddsAnAbsentKeyAtTheEnd() {
        assertEquals(listOf("cheese", "ham"), toggledKeys(listOf("cheese"), "ham"))
    }

    @Test
    fun toggledKeysRemovesAPresentKeyAndKeepsTheOrderOfTheRest() {
        assertEquals(listOf("a", "c"), toggledKeys(listOf("a", "b", "c"), "b"))
    }

    @Test
    fun toggledKeysAddsToAnEmptyList() {
        assertEquals(listOf("ham"), toggledKeys(emptyList(), "ham"))
    }

    @Test
    fun toggledKeysKeepsADuplicatedInputKeySingle() {
        assertEquals(listOf("a", "b"), toggledKeys(listOf("a", "a"), "b"))
        assertEquals(listOf("b"), toggledKeys(listOf("a", "a", "b"), "a"))
    }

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

    /** Synchronous and coroutine-free, as in `CardColorsTest`; the colours emit no UI. */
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

    @Test
    fun unspecifiedBadgeColoursResolveToTheMaterialDefaultsOutsideASurface() {
        var resolved: Pair<Color, Color>? = null
        var materialContainer: Color? = null
        var onError: Color? = null
        composeOnce {
            MaterialTheme {
                materialContainer = BadgeDefaults.containerColor
                onError = MaterialTheme.colorScheme.onError
                resolved = m3BadgeColors(Color.Unspecified, Color.Unspecified)
            }
        }
        assertEquals(materialContainer, resolved?.first)
        assertEquals(onError, resolved?.second, "content must follow the error container")
    }

    @Test
    fun explicitContainerDerivesItsMatchingContentColour() {
        var resolved: Pair<Color, Color>? = null
        var primary: Color? = null
        var onPrimary: Color? = null
        composeOnce {
            MaterialTheme {
                primary = MaterialTheme.colorScheme.primary
                onPrimary = MaterialTheme.colorScheme.onPrimary
                resolved = m3BadgeColors(MaterialTheme.colorScheme.primary, Color.Unspecified)
            }
        }
        assertEquals(primary, resolved?.first)
        assertEquals(onPrimary, resolved?.second)
    }

    @Test
    fun explicitContentColourWins() {
        var resolved: Pair<Color, Color>? = null
        composeOnce { MaterialTheme { resolved = m3BadgeColors(Color.Unspecified, Color.Magenta) } }
        assertEquals(Color.Magenta, resolved?.second)
    }
}
