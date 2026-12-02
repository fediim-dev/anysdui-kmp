@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.runtime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Arrangement.HorizontalOrVertical
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.annotations.SduiHorizontalArrangement
import dev.fediim.anysdui.annotations.SduiVerticalArrangement
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** Pins the shared arrangement mapping the catalogs rely on (issue #1759). */
class CatalogLayoutHelpersTest {

    @Test
    fun zeroSpacingMapsEveryVerticalValueToItsArrangement() {
        val expected =
            mapOf(
                SduiVerticalArrangement.Top to Arrangement.Top,
                SduiVerticalArrangement.Center to Arrangement.Center,
                SduiVerticalArrangement.Bottom to Arrangement.Bottom,
                SduiVerticalArrangement.SpaceBetween to Arrangement.SpaceBetween,
                SduiVerticalArrangement.SpaceAround to Arrangement.SpaceAround,
                SduiVerticalArrangement.SpaceEvenly to Arrangement.SpaceEvenly,
            )
        assertEquals(SduiVerticalArrangement.entries.toSet(), expected.keys)
        for ((key, arrangement) in expected) {
            assertSame(arrangement, resolveVerticalArrangement(key, 0))
            assertSame(arrangement, resolveVerticalArrangement(key, -1))
        }
    }

    @Test
    fun zeroSpacingMapsEveryHorizontalValueToItsArrangement() {
        val expected =
            mapOf(
                SduiHorizontalArrangement.Start to Arrangement.Start,
                SduiHorizontalArrangement.Center to Arrangement.Center,
                SduiHorizontalArrangement.End to Arrangement.End,
                SduiHorizontalArrangement.SpaceBetween to Arrangement.SpaceBetween,
                SduiHorizontalArrangement.SpaceAround to Arrangement.SpaceAround,
                SduiHorizontalArrangement.SpaceEvenly to Arrangement.SpaceEvenly,
            )
        assertEquals(SduiHorizontalArrangement.entries.toSet(), expected.keys)
        for ((key, arrangement) in expected) {
            assertSame(arrangement, resolveHorizontalArrangement(key, 0))
            assertSame(arrangement, resolveHorizontalArrangement(key, -1))
        }
    }

    @Test
    fun positiveSpacingGivesSpacedByForEveryVerticalValue() {
        for (value in SduiVerticalArrangement.entries) {
            val result = resolveVerticalArrangement(value, 8) as HorizontalOrVertical
            assertEquals(8.dp, result.spacing, "$value")
        }
    }

    @Test
    fun positiveSpacingGivesSpacedByForEveryHorizontalValue() {
        for (value in SduiHorizontalArrangement.entries) {
            val result = resolveHorizontalArrangement(value, 8) as HorizontalOrVertical
            assertEquals(8.dp, result.spacing, "$value")
        }
    }
}
