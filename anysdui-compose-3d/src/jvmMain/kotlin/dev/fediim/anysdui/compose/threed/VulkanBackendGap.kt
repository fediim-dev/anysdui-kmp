package dev.fediim.anysdui.compose.threed

import java.io.File

// ponytail: heuristic, not a probe. A manifest whose driver library is broken, a GPU node with a
// non-matching driver, VK_LOADER_DRIVERS_SELECT/DISABLE emptying the driver set, and a
// libvulkan.so.1 known only to ld.so.cache (outside every configured directory, a false
// placeholder) are not detected. Upgrade path: an exception from filament-kmp instead of abort(),
// or an in-process loader probe once the library can use the FFM API without --enable-preview (a
// JDK 22 baseline).
/**
 * Returns null when the Linux host rooted at [root] can give Filament's default backend a Vulkan
 * device, otherwise the placeholder reason. Filament aborts the whole JVM when its Vulkan backend
 * cannot start, so this check must run before the viewport is composed. It reads only the
 * filesystem under [root] and [env] and never loads a native library. Checked in order: the Vulkan
 * loader library, the driver manifests found as the Vulkan loader discovers them (an override
 * variable that is set, even empty, replaces the search), and a device (a software driver, or a GPU
 * device node). Never throws: an unreadable file or directory counts as absent. Paths from [env]
 * are resolved under [root].
 */
internal fun vulkanBackendGap(env: Map<String, String>, root: File): String? {
    if (
        !loaderDirectories(env, root).any {
            orDefault(false) { File(it, "libvulkan.so.1").exists() }
        }
    ) {
        return "Filament needs Vulkan on Linux, and libvulkan.so.1 is missing"
    }
    val manifests = driverManifests(env, root)
    if (manifests.isEmpty()) {
        return "Filament needs Vulkan on Linux, and no Vulkan driver is installed"
    }
    val software = manifests.any {
        val name = it.name.lowercase()
        name.startsWith("lvp_icd") || name.contains("swiftshader")
    }
    if (!software && !hasGpuDevice(root)) {
        return "Filament needs Vulkan on Linux, and no GPU is present for the installed Vulkan drivers"
    }
    return null
}

private const val MAX_INCLUDE_DEPTH = 4

private fun <T> orDefault(default: T, block: () -> T): T =
    try {
        block()
    } catch (_: Exception) {
        default
    }

private fun envValue(env: Map<String, String>, name: String): String? =
    env[name]?.takeIf { it.isNotBlank() }

private fun splitPaths(value: String): List<String> = value.split(':').filter { it.isNotBlank() }

private fun listFiles(dir: File): List<File> =
    orDefault(emptyList()) { dir.listFiles()?.toList() ?: emptyList() }

private fun loaderDirectories(env: Map<String, String>, root: File): List<File> {
    val fromEnv = splitPaths(env["LD_LIBRARY_PATH"].orEmpty()).map { File(root, it) }
    val fromConf = ldSoConfDirectories(File(root, "etc/ld.so.conf"), root, 0)
    val standard = listOf("lib", "usr/lib", "lib64", "usr/lib64").map { File(root, it) }
    return fromEnv + fromConf + standard
}

private fun ldSoConfDirectories(conf: File, root: File, depth: Int): List<File> {
    if (depth > MAX_INCLUDE_DEPTH) return emptyList()
    val lines = orDefault(emptyList()) { conf.readLines() }
    return lines
        .map { it.substringBefore('#').trim() }
        .filter { it.isNotEmpty() }
        .flatMap { line ->
            if (line.startsWith("include ")) {
                // ldconfig resolves a relative include against the including file's folder.
                val target = line.removePrefix("include ").trim()
                val pattern =
                    if (target.startsWith("/")) File(root, target)
                    else File(conf.parentFile, target)
                val nameRegex =
                    Regex(pattern.name.split('*').joinToString(".*") { Regex.escape(it) })
                listFiles(pattern.parentFile)
                    .filter { it.isFile && nameRegex.matches(it.name) }
                    .sortedBy { it.name }
                    .flatMap { ldSoConfDirectories(it, root, depth + 1) }
            } else {
                listOf(File(root, line))
            }
        }
}

private fun driverManifests(env: Map<String, String>, root: File): List<File> {
    val override = env["VK_DRIVER_FILES"] ?: env["VK_ICD_FILENAMES"]
    val entries =
        if (override != null) {
            splitPaths(override)
        } else {
            splitPaths(env["VK_ADD_DRIVER_FILES"].orEmpty()) + standardManifestDirectories(env)
        }
    return entries.map { File(root, it) }.flatMap { manifestsAt(it) }
}

private fun standardManifestDirectories(env: Map<String, String>): List<String> {
    val home = envValue(env, "HOME")
    val configHome = envValue(env, "XDG_CONFIG_HOME") ?: home?.let { "$it/.config" }
    val dataHome = envValue(env, "XDG_DATA_HOME") ?: home?.let { "$it/.local/share" }
    val bases =
        listOfNotNull(configHome) +
            splitPaths(envValue(env, "XDG_CONFIG_DIRS") ?: "/etc/xdg") +
            "/etc" +
            listOfNotNull(dataHome) +
            splitPaths(envValue(env, "XDG_DATA_DIRS") ?: "/usr/local/share:/usr/share")
    return bases.map { "$it/vulkan/icd.d" }
}

private fun manifestsAt(path: File): List<File> =
    orDefault(emptyList()) {
        when {
            path.isDirectory -> listFiles(path).filter { it.isFile && it.name.endsWith(".json") }
            path.isFile -> listOf(path)
            else -> emptyList()
        }
    }

private fun hasGpuDevice(root: File): Boolean =
    listFiles(File(root, "dev/dri")).any { it.name.startsWith("renderD") } ||
        orDefault(false) { File(root, "dev/nvidia0").exists() || File(root, "dev/dxg").exists() }
