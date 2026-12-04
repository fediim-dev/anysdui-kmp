package dev.fediim.anysdui.agent.conformance

import kotlin.test.Test
import kotlin.test.assertEquals

/** Upstream `catalog_transformer.yaml` against the pruning transformers and `CatalogConfig`. */
class CatalogTransformerConformanceTest {
    @Test
    fun catalogTransformerSuite() =
        CatalogConformance.runSuite(
            "catalog_transformer",
            mapOf(
                "top" to setOf("action", "args", "expect", "name"),
                "expect" to setOf("catalog_id", "components", "functions", "protocol_version"),
                "args" to setOf("catalog", "transformers"),
            ),
        ) { case ->
            assertEquals("transform_catalog", case.action)
            val args = CatalogConformance.args(case)
            CatalogConformance.expecting(
                case,
                {
                    CatalogConformance.registration(
                            CatalogConformance.text(args, "catalog")!!,
                            args["transformers"],
                        )
                        .transformedCatalog
                },
                CatalogConformance::assertCatalog,
            )
        }
}
