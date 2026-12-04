package dev.fediim.anysdui.runtime

import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/**
 * [Invariant] Reduced when the system's animator duration scale is 0 ("Remove animations"), the
 * value Compose reads for its own animations; followed with a content observer while in the
 * composition. Battery Saver alone does not reduce it.
 */
@Composable
internal actual fun platformReducedMotion(): State<Boolean> {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val reduced = remember(resolver) { mutableStateOf(durationScaleIsZero(resolver)) }
    DisposableEffect(resolver) {
        val observer =
            object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    reduced.value = durationScaleIsZero(resolver)
                }
            }
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        // A change between the first read and the registration.
        reduced.value = durationScaleIsZero(resolver)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return reduced
}

private fun durationScaleIsZero(resolver: android.content.ContentResolver): Boolean =
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
