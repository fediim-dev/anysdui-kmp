package dev.fediim.anysdui.agent.format.directjson

import dev.fediim.anysdui.agent.catalog.InMemoryCatalogProvider
import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * #1894: without a guide setting the prompt of every catalog bundle in `contract/catalogs/` is byte
 * for byte what it was before design guides existed. Each hash was recorded from the generator at
 * 62f59d0e4; when a catalog itself changes, re-record its hash from the failure message.
 */
class DirectJsonPromptGoldenTest {
    private val golden =
        mapOf(
            "compose-3d-catalog.bundle.json" to
                "19b4855e44c330e017a9e1d6d275102e924deab2cee30e0855f38aa2e6a999ea",
            "compose-basic-catalog.bundle.json" to
                "5693c9042e426d40c8bf78345321d9c85ec2471d7558f4a109a09776a429091c",
            "compose-charts-catalog.bundle.json" to
                "6eebf2bc604801a8d033ec708c3cdae81fbfc795e047c475cec7cea5eaafc232",
            "compose-cupertino-catalog.bundle.json" to
                "0f604907b9c28044c0c7c6f41d6ee46fb5bcffb9ddff41f001faed7644d4a779",
            "compose-foundation-catalog.bundle.json" to
                "24acc73a8693f042ce7224b99924bce373c96035d30620eeca8d1477fbaf8e5a",
            "compose-markdown-catalog.bundle.json" to
                "f68d8a4898802a80ae67b007ed6dbb2970d8a6b6325993c57e9cc79007e91fae",
            "compose-material-catalog.bundle.json" to
                "9c1fb424d0bfb7764ecc4631503b5c7b02bcb663562e4f1fdf85c26fab6a0b45",
            "compose-material3-catalog.bundle.json" to
                "a2903b5032362248891c77990fb7d1376b5da902c05e9d820185326b3205a96b",
            "compose-mcp-catalog.bundle.json" to
                "d6163cb1370810eab25961d4b725c74592b01b9a63b23c6d3d84984c96066ce4",
            "compose-xr-catalog.bundle.json" to
                "9fc7897df9f72b57ccdac1149dcdbb4cddae1c75849dc9dd840ac618bff2ef32",
            "sample-designsystem-catalog.bundle.json" to
                "8e9d2f8305deaaebd956c90ff22afcd78f982fe16f3039e6fe79d2632e2cfb41",
        )

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") {
            "%02x".format(it)
        }

    @Test
    fun withoutGuidesEveryCatalogPromptEqualsThePreChangeGolden() {
        val bundles =
            File(AgentConformanceSuite.repoRoot, "contract/catalogs")
                .listFiles { file -> file.name.endsWith("-catalog.bundle.json") }
                .orEmpty()
                .sortedBy { it.name }
        val actual = bundles.associate { bundle ->
            val catalog =
                InMemoryCatalogProvider(Json.parseToJsonElement(bundle.readText()) as JsonObject)
                    .load()
            val prompt = DirectJsonPromptGenerator(listOf(catalog)).generate()
            assertEquals(
                prompt,
                DirectJsonPromptGenerator(listOf(catalog), designGuides = null).generate(),
            )
            bundle.name to sha256(prompt)
        }
        assertEquals(golden, actual)
    }
}
