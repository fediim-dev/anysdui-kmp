package dev.fediim.anysdui.runtime

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf

private val STATIC_FALSE_HOVER_STATE: State<Boolean> = mutableStateOf(false)

public actual fun isPlatformHoverSupported(): Boolean = false

@Composable
public actual fun collectPlatformHoverAsState(
    interactionSource: MutableInteractionSource?
): State<Boolean> = STATIC_FALSE_HOVER_STATE
