package dev.fediim.anysdui.agent.conformance

import dev.fediim.anysdui.agent.processor.A2uiRendererCapabilities
import dev.fediim.anysdui.agent.processor.resolveCatalogs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/** Upstream `catalog_resolution.yaml` against [A2uiRendererCapabilities] and [resolveCatalogs]. */
class CatalogResolutionConformanceTest {
    @Test
    fun catalogResolutionSuite() =
        CatalogConformance.runSuite(
            "catalog_resolution",
            mapOf(
                "top" to setOf("action", "args", "expect", "expect_error", "name"),
                "expect" to setOf("active_catalog_ids", "catalogs"),
                "expect_error" to setOf("category"),
                "args" to setOf("accepts_inline_catalogs", "catalogs", "renderer_capabilities"),
            ),
        ) { case ->
            assertEquals("resolve_catalogs", case.action)
            val args = CatalogConformance.args(case)
            CatalogConformance.expecting(
                case,
                {
                    val registered =
                        (args["catalogs"] as JsonArray).map {
                            it as JsonObject
                            CatalogConformance.registration(
                                CatalogConformance.text(it, "catalog")!!,
                                it["transformers"],
                            )
                        }
                    // The capabilities go through the wire entry point, as they arrive in a
                    // request.
                    val capabilities =
                        args["renderer_capabilities"]?.let {
                            A2uiRendererCapabilities.fromJson(it.toString())
                        }
                    // A case that does not state the flag tests the default.
                    when (
                        val accepts =
                            (args["accepts_inline_catalogs"] as? JsonPrimitive)?.booleanOrNull
                    ) {
                        null -> resolveCatalogs(registered, capabilities)
                        else -> resolveCatalogs(registered, capabilities, accepts)
                    }
                },
            ) { expect, active ->
                // Sorted lists, not sets: a catalog returned twice must fail.
                assertEquals(
                    CatalogConformance.names(expect["active_catalog_ids"]).sorted(),
                    active.map { it.catalogId }.sorted(),
                )
                for (expected in (expect["catalogs"] as? JsonArray).orEmpty()) {
                    expected as JsonObject
                    val id = CatalogConformance.text(expected, "catalog_id")
                    CatalogConformance.assertCatalog(expected, active.single { it.catalogId == id })
                }
            }
        }
}
