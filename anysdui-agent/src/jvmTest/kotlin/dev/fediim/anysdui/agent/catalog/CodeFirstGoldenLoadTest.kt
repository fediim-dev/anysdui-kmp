package dev.fediim.anysdui.agent.catalog

import dev.fediim.anysdui.agent.conformance.AgentConformanceSuite
import dev.fediim.anysdui.agent.guide.agentCatalog
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * #1447: the document a code-first catalog generates (the golden, tied to the generator by
 * `CodeFirstMergeTest` in `anysdui-a2a`) loads through the agent's own provider.
 */
class CodeFirstGoldenLoadTest {
    private val golden =
        Json.parseToJsonElement(
                File(
                        AgentConformanceSuite.repoRoot,
                        "contract/code-first/merged-sample-catalog.json",
                    )
                    .readText()
            )
            .jsonObject

    @Test
    fun goldenLoadsWithAgreeingIdAndVersion() {
        val catalogId = golden.getValue("catalogId").jsonPrimitive.content
        val loaded =
            InMemoryCatalogProvider(golden, protocolVersion = "1.0", catalogId = catalogId).load()
        assertEquals(catalogId, loaded.catalogId)
        val basic =
            Json.parseToJsonElement(
                    File(
                            AgentConformanceSuite.repoRoot,
                            "contract/catalogs/compose-foundation-catalog.json",
                        )
                        .readText()
                )
                .jsonObject
                .getValue("components")
                .jsonObject
                .keys
        assertEquals(basic + "Badge", loaded.components.keys)
        assertTrue(agentCatalog(golden).components.containsKey("Badge"))
    }
}
