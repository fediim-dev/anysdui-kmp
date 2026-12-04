package dev.fediim.anysdui.runtime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.annotations.SduiAlignment
import dev.fediim.anysdui.annotations.SduiHorizontalAlignment
import dev.fediim.anysdui.annotations.SduiHorizontalArrangement
import dev.fediim.anysdui.annotations.SduiVerticalAlignment
import dev.fediim.anysdui.annotations.SduiVerticalArrangement
import dev.fediim.anysdui.validation.AnysduiInternalApi

@AnysduiInternalApi
public fun SduiAlignment.toAlignment(): Alignment =
    when (this) {
        SduiAlignment.TopStart -> Alignment.TopStart
        SduiAlignment.TopCenter -> Alignment.TopCenter
        SduiAlignment.TopEnd -> Alignment.TopEnd
        SduiAlignment.CenterStart -> Alignment.CenterStart
        SduiAlignment.Center -> Alignment.Center
        SduiAlignment.CenterEnd -> Alignment.CenterEnd
        SduiAlignment.BottomStart -> Alignment.BottomStart
        SduiAlignment.BottomCenter -> Alignment.BottomCenter
        SduiAlignment.BottomEnd -> Alignment.BottomEnd
    }

@AnysduiInternalApi
public fun SduiHorizontalAlignment.toHorizontalAlignment(): Alignment.Horizontal =
    when (this) {
        SduiHorizontalAlignment.Start -> Alignment.Start
        SduiHorizontalAlignment.CenterHorizontally -> Alignment.CenterHorizontally
        SduiHorizontalAlignment.End -> Alignment.End
    }

@AnysduiInternalApi
public fun SduiVerticalAlignment.toVerticalAlignment(): Alignment.Vertical =
    when (this) {
        SduiVerticalAlignment.Top -> Alignment.Top
        SduiVerticalAlignment.CenterVertically -> Alignment.CenterVertically
        SduiVerticalAlignment.Bottom -> Alignment.Bottom
    }

/**
 * The vertical arrangement for [arrangement] and [spacing].
 *
 * [Invariant] With [spacing] above 0 the result is `Arrangement.spacedBy(spacing.dp)` aligned Top,
 * Center or Bottom, and any Space* value falls back to Top. With [spacing] 0 or less each value
 * maps 1:1 to its `Arrangement`.
 */
@AnysduiInternalApi
public fun resolveVerticalArrangement(
    arrangement: SduiVerticalArrangement,
    spacing: Int,
): Arrangement.Vertical {
    return if (spacing > 0) {
        val alignment =
            when (arrangement) {
                SduiVerticalArrangement.Top -> Alignment.Top
                SduiVerticalArrangement.Center -> Alignment.CenterVertically
                SduiVerticalArrangement.Bottom -> Alignment.Bottom
                else -> Alignment.Top
            }
        Arrangement.spacedBy(spacing.dp, alignment)
    } else {
        when (arrangement) {
            SduiVerticalArrangement.Top -> Arrangement.Top
            SduiVerticalArrangement.Center -> Arrangement.Center
            SduiVerticalArrangement.Bottom -> Arrangement.Bottom
            SduiVerticalArrangement.SpaceBetween -> Arrangement.SpaceBetween
            SduiVerticalArrangement.SpaceAround -> Arrangement.SpaceAround
            SduiVerticalArrangement.SpaceEvenly -> Arrangement.SpaceEvenly
        }
    }
}

/**
 * The horizontal arrangement for [arrangement] and [spacing].
 *
 * [Invariant] With [spacing] above 0 the result is `Arrangement.spacedBy(spacing.dp)` aligned
 * Start, Center or End, and any Space* value falls back to Start. With [spacing] 0 or less each
 * value maps 1:1 to its `Arrangement`.
 */
@AnysduiInternalApi
public fun resolveHorizontalArrangement(
    arrangement: SduiHorizontalArrangement,
    spacing: Int,
): Arrangement.Horizontal {
    return if (spacing > 0) {
        val alignment =
            when (arrangement) {
                SduiHorizontalArrangement.Start -> Alignment.Start
                SduiHorizontalArrangement.Center -> Alignment.CenterHorizontally
                SduiHorizontalArrangement.End -> Alignment.End
                else -> Alignment.Start
            }
        Arrangement.spacedBy(spacing.dp, alignment)
    } else {
        when (arrangement) {
            SduiHorizontalArrangement.Start -> Arrangement.Start
            SduiHorizontalArrangement.Center -> Arrangement.Center
            SduiHorizontalArrangement.End -> Arrangement.End
            SduiHorizontalArrangement.SpaceBetween -> Arrangement.SpaceBetween
            SduiHorizontalArrangement.SpaceAround -> Arrangement.SpaceAround
            SduiHorizontalArrangement.SpaceEvenly -> Arrangement.SpaceEvenly
        }
    }
}
