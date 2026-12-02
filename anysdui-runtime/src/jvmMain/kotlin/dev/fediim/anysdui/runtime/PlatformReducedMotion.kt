package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf

private val NOT_REDUCED: State<Boolean> = mutableStateOf(false)

/**
 * [Invariant] Always false: Desktop has no reduce-motion signal without JNI or JNA, so a host that
 * wants reduced motion there reads the operating system's setting itself and passes
 * [MotionPolicy.REDUCED].
 */
@Composable internal actual fun platformReducedMotion(): State<Boolean> = NOT_REDUCED
