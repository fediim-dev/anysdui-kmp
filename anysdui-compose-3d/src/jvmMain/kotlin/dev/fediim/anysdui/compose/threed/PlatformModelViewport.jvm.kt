package dev.fediim.anysdui.compose.threed

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import java.io.File

private val hostGap =
    System.getProperty("os.name").orEmpty().let { os ->
        filamentRuntimeGap(os, System.getProperty("os.arch").orEmpty())
            ?: if (os.lowercase().startsWith("linux")) {
                vulkanBackendGap(System.getenv(), File("/"))
            } else {
                null
            }
    }

@Composable
internal actual fun PlatformModelViewport(spec: ModelViewportSpec, modifier: Modifier) {
    if (hostGap == null) {
        SceneViewModelViewport(spec, modifier, platform = "Desktop")
    } else {
        ModelViewportPlaceholder(
            platform = "Desktop",
            reason = hostGap,
            alt = spec.alt,
            modifier = modifier,
        )
    }
}

/**
 * Returns null when Filament's JNI runtimes cover the host: Linux or Windows on x64 or arm64, and
 * macOS on arm64. Otherwise returns the placeholder reason naming [osName] and [osArch]. sceneview
 * has no host check of its own, so an uncovered host would fail to load the native library inside
 * composition.
 */
internal fun filamentRuntimeGap(osName: String, osArch: String): String? {
    val os = osName.lowercase()
    val arch =
        when (osArch.lowercase()) {
            "amd64",
            "x86_64" -> "x64"
            "aarch64",
            "arm64" -> "arm64"
            else -> null
        }
    val covered =
        when {
            os.startsWith("linux") || os.startsWith("windows") -> arch != null
            os.startsWith("mac") -> arch == "arm64"
            else -> false
        }
    return if (covered) null else "Filament ships no native runtime for $osName $osArch"
}
