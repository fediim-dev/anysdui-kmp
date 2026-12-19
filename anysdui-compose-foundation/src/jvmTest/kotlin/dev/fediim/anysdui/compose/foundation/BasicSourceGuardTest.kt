package dev.fediim.anysdui.compose.foundation

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Keeps Ktor and OkHttp inside the image loader. `.fediim/guards.json` matches a path prefix and
 * cannot except one file, so the per-file rule lives here.
 */
class BasicSourceGuardTest {

    /**
     * Kotlin files under every `*Main` directory; Gradle runs from the module, an IDE may run from
     * the root.
     */
    private val sources: List<File> =
        listOf(File("src"), File("anysdui-compose-foundation/src"))
            .first { File(it, "commonMain").isDirectory }
            .listFiles { file -> file.isDirectory && file.name.endsWith("Main") }!!
            .flatMap { dir -> dir.walk().filter { it.isFile && it.extension == "kt" } }

    private val clients =
        listOf("jvm", "android", "ios", "js", "wasmJs").map { "ImageHttpClient.$it.kt" }

    private fun namesMentioning(word: String) =
        sources.filter { word in it.readText() }.map { it.name }.sorted()

    @Test
    fun onlyTheImageLoaderMentionsKtor() {
        assertTrue(sources.size >= 20, "scanned ${sources.size} files")
        assertEquals((clients + "ImageLoading.kt").sorted(), namesMentioning("io.ktor"))
    }

    @Test
    fun onlyTheJvmAndAndroidClientsMentionOkHttp() {
        assertEquals(
            listOf("ImageHttpClient.android.kt", "ImageHttpClient.jvm.kt"),
            namesMentioning("okhttp3"),
        )
    }

    @Test
    fun theJvmAndAndroidClientsAreTheSameTextAndUseNoProxy() {
        val (android, jvm) =
            listOf("ImageHttpClient.android.kt", "ImageHttpClient.jvm.kt").map { name ->
                sources.single { it.name == name }.readText()
            }
        assertEquals(jvm, android)
        assertTrue("proxy = Proxy.NO_PROXY" in jvm)
        assertTrue("dns = ImageDns(resolver)" in jvm)
    }

    @Test
    fun publicHttpsImagesAreAvailableExactlyWhereTheClientChecksResolvedAddresses() {
        val expected =
            mapOf(
                "jvm" to true,
                "android" to true,
                "ios" to false,
                "js" to false,
                "wasmJs" to false,
            )
        for ((target, available) in expected) {
            val text = sources.single { it.name == "ImageHttpClient.$target.kt" }.readText()
            assertEquals("ImageDns(" in text, available, target)
            assertEquals(
                "actual val publicHttpsImagesAvailable: Boolean = true" in text,
                available,
                target,
            )
            assertTrue("actual val publicHttpsImagesAvailable: Boolean = " in text, target)
        }
    }

    @Test
    fun theMarkdownImageRulePassesTheFlagNotALiteral() {
        val text = sources.single { it.name == "ImageLoading.kt" }.readText()
        val body =
            text.substringAfter("fun rememberMarkdownImage(url: String)").substringBefore("\n\n")
        assertTrue("rememberMarkdownImageIn(url, publicHttpsImagesAvailable)" in body, body)
    }
}
