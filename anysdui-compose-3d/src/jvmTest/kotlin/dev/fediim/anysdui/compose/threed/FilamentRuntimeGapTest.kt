package dev.fediim.anysdui.compose.threed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilamentRuntimeGapTest {

    @Test
    fun publishedRuntimeHostsHaveNoGap() {
        listOf(
                "Linux" to "amd64",
                "Linux" to "aarch64",
                "Mac OS X" to "aarch64",
                "Windows 11" to "amd64",
                "Windows 11" to "aarch64",
            )
            .forEach { (os, arch) -> assertNull(filamentRuntimeGap(os, arch), "$os $arch") }
    }

    @Test
    fun macX64NamesTheMissingRuntime() {
        assertEquals(
            "Filament ships no native runtime for Mac OS X x86_64",
            filamentRuntimeGap("Mac OS X", "x86_64"),
        )
    }

    @Test
    fun unknownHostsGetAGapNamingOsAndArch() {
        listOf("Linux" to "x86", "Linux" to "riscv64", "FreeBSD" to "amd64", "" to "").forEach {
            (os, arch) ->
            val gap = assertNotNull(filamentRuntimeGap(os, arch), "$os $arch")
            assertTrue(gap.contains(os) && gap.contains(arch), gap)
        }
    }
}
