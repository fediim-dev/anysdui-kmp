package dev.fediim.anysdui.compose.threed

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VulkanBackendGapTest {

    private val noLoader = "Filament needs Vulkan on Linux, and libvulkan.so.1 is missing"
    private val noDriver = "Filament needs Vulkan on Linux, and no Vulkan driver is installed"
    private val noGpu =
        "Filament needs Vulkan on Linux, and no GPU is present for the installed Vulkan drivers"

    private fun withRoot(block: (File) -> Unit) {
        val root = Files.createTempDirectory("vulkan-gap").toFile()
        try {
            block(root)
        } finally {
            // Restore permissions before listing, so an unreadable directory is still deleted.
            root
                .walkTopDown()
                .onEnter {
                    it.setReadable(true)
                    it.setExecutable(true)
                    true
                }
                .forEach {}
            root.deleteRecursively()
        }
    }

    private fun File.touch(path: String) {
        val file = File(this, path)
        file.parentFile.mkdirs()
        file.writeText("")
    }

    private fun File.write(path: String, text: String) {
        val file = File(this, path)
        file.parentFile.mkdirs()
        file.writeText(text)
    }

    @Test
    fun missingLoaderIsReported() = withRoot { root ->
        root.touch("usr/share/vulkan/icd.d/lvp_icd.x86_64.json")
        assertEquals(noLoader, vulkanBackendGap(emptyMap(), root))
    }

    @Test
    fun loaderFoundOnlyThroughLdSoConfInclude() = withRoot { root ->
        root.write("etc/ld.so.conf", "include ld.so.conf.d/*.conf\n")
        root.write(
            "etc/ld.so.conf.d/x86_64-linux-gnu.conf",
            "# multiarch\nusr/lib/x86_64-linux-gnu\n",
        )
        root.touch("usr/lib/x86_64-linux-gnu/libvulkan.so.1")
        root.touch("usr/share/vulkan/icd.d/lvp_icd.x86_64.json")
        assertNull(vulkanBackendGap(emptyMap(), root))
    }

    @Test
    fun loaderWithoutManifestNamesMissingDriver() = withRoot { root ->
        root.touch("usr/lib/libvulkan.so.1")
        assertEquals(noDriver, vulkanBackendGap(emptyMap(), root))
    }

    @Test
    fun icdFilenamesToMissingFileReplacesTheSearch() = withRoot { root ->
        root.touch("usr/lib/libvulkan.so.1")
        root.touch("usr/share/vulkan/icd.d/lvp_icd.x86_64.json")
        assertEquals(
            noDriver,
            vulkanBackendGap(mapOf("VK_ICD_FILENAMES" to "/nonexistent.json"), root),
        )
    }

    @Test
    fun emptyIcdFilenamesReplacesTheSearch() = withRoot { root ->
        root.touch("usr/lib/libvulkan.so.1")
        root.touch("usr/share/vulkan/icd.d/lvp_icd.x86_64.json")
        assertEquals(noDriver, vulkanBackendGap(mapOf("VK_ICD_FILENAMES" to ""), root))
    }

    @Test
    fun driverFilesWinOverIcdFilenames() = withRoot { root ->
        root.touch("usr/lib/libvulkan.so.1")
        root.touch("opt/vk/lvp_icd.json")
        val env =
            mapOf(
                "VK_DRIVER_FILES" to "/opt/vk/lvp_icd.json",
                "VK_ICD_FILENAMES" to "/missing.json",
            )
        assertNull(vulkanBackendGap(env, root))
    }

    @Test
    fun addDriverFilesDirectoryIsSearched() = withRoot { root ->
        root.touch("usr/lib/libvulkan.so.1")
        root.touch("opt/extra/lvp_icd.json")
        assertNull(vulkanBackendGap(mapOf("VK_ADD_DRIVER_FILES" to "/opt/extra"), root))
    }

    @Test
    fun manifestUnderHomeLocalShareIsFound() = withRoot { root ->
        root.touch("usr/lib/libvulkan.so.1")
        root.touch("home/user/.local/share/vulkan/icd.d/lvp_icd.json")
        assertNull(vulkanBackendGap(mapOf("HOME" to "/home/user"), root))
    }

    @Test
    fun hardwareManifestNeedsADeviceNode() = withRoot { root ->
        root.touch("usr/lib/libvulkan.so.1")
        root.touch("usr/share/vulkan/icd.d/radeon_icd.x86_64.json")
        assertEquals(noGpu, vulkanBackendGap(emptyMap(), root))
        root.touch("dev/dri/renderD128")
        assertNull(vulkanBackendGap(emptyMap(), root))
    }

    @Test
    fun nvidiaManifestWithNvidiaDeviceIsEnough() = withRoot { root ->
        root.touch("usr/lib/libvulkan.so.1")
        root.touch("usr/share/vulkan/icd.d/nvidia_icd.json")
        root.touch("dev/nvidia0")
        assertNull(vulkanBackendGap(emptyMap(), root))
    }

    @Test
    fun loaderFoundOnlyInLdLibraryPath() = withRoot { root ->
        root.touch("opt/vulkan/lib/libvulkan.so.1")
        root.touch("usr/share/vulkan/icd.d/lvp_icd.json")
        assertNull(vulkanBackendGap(mapOf("LD_LIBRARY_PATH" to "/opt/vulkan/lib"), root))
    }

    @Test
    fun driverFilesMayNameADirectory() = withRoot { root ->
        root.touch("usr/lib/libvulkan.so.1")
        root.touch("opt/drivers/lvp_icd.json")
        assertNull(vulkanBackendGap(mapOf("VK_DRIVER_FILES" to "/opt/drivers"), root))
    }

    @Test
    fun unreadableLdSoConfDirectoryDoesNotThrow() = withRoot { root ->
        root.write("etc/ld.so.conf", "include /etc/ld.so.conf.d/*.conf\n")
        root.touch("etc/ld.so.conf.d/a.conf")
        root.touch("usr/lib/libvulkan.so.1")
        root.touch("usr/share/vulkan/icd.d/lvp_icd.json")
        File(root, "etc/ld.so.conf.d").setReadable(false)
        assertNull(vulkanBackendGap(emptyMap(), root))
    }
}
