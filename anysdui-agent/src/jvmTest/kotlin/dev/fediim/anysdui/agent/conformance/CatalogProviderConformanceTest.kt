package dev.fediim.anysdui.agent.conformance

import dev.fediim.anysdui.agent.catalog.FileSystemCatalogProvider
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** Upstream `catalog_provider.yaml` against [FileSystemCatalogProvider]. */
class CatalogProviderConformanceTest {
    @Test
    fun catalogProviderSuite() =
        CatalogConformance.runSuite(
            "catalog_provider",
            mapOf(
                "top" to setOf("action", "args", "expect", "expect_error", "name"),
                "expect" to setOf("catalog_id", "components", "functions", "protocol_version"),
                "expect_error" to setOf("category"),
                "args" to setOf("catalog_id", "path", "protocol_version", "provider"),
            ),
        ) { case ->
            assertEquals("provide_catalog", case.action)
            val args = CatalogConformance.args(case)
            assertEquals("file_system", CatalogConformance.text(args, "provider"))
            val path = CatalogConformance.text(args, "path")!!
            // A path that names no vendored file is handed over as written, so that the provider is
            // what refuses it.
            val file =
                AgentConformanceSuite.resolveUpstreamPath(path)
                    ?: File(AgentConformanceSuite.vendoredDir, "conformance/$path")
            CatalogConformance.expecting(
                case,
                {
                    FileSystemCatalogProvider(
                            file.path,
                            protocolVersion = CatalogConformance.text(args, "protocol_version"),
                            catalogId = CatalogConformance.text(args, "catalog_id"),
                        )
                        .load()
                },
                CatalogConformance::assertCatalog,
            )
        }
}
