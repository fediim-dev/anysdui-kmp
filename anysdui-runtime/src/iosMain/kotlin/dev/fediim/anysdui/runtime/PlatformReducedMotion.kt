package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIAccessibilityReduceMotionStatusDidChangeNotification

/**
 * [Invariant] Reads `UIAccessibilityIsReduceMotionEnabled` and follows its change notification on
 * the main queue while in the composition. [Invariant] Gap: Compose's own components re-read the
 * setting only when the scene is activated (RFC-0006 §4.1), so after a mid-session toggle they keep
 * moving until then while this surface reduces at once.
 */
@Composable
internal actual fun platformReducedMotion(): State<Boolean> {
    val reduced = remember { mutableStateOf(UIAccessibilityIsReduceMotionEnabled()) }
    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        val token =
            center.addObserverForName(
                name = UIAccessibilityReduceMotionStatusDidChangeNotification,
                `object` = null,
                queue = NSOperationQueue.mainQueue,
            ) { _ ->
                reduced.value = UIAccessibilityIsReduceMotionEnabled()
            }
        // A toggle between the first read and the registration.
        reduced.value = UIAccessibilityIsReduceMotionEnabled()
        onDispose { center.removeObserver(token) }
    }
    return reduced
}
