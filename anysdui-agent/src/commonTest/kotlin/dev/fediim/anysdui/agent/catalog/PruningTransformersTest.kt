package dev.fediim.anysdui.agent.catalog

import dev.fediim.anysdui.agent.catalogDocument
import dev.fediim.anysdui.agent.componentEntry
import dev.fediim.anysdui.agent.processor.CatalogConfig
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class PruningTransformersTest {
    private val catalog =
        RcCatalog.fromJson(
            catalogDocument(listOf("Text", "Button", "Card").associateWith { componentEntry(it) }) {
                putJsonObject("functions") {
                    put("required", buildJsonObject { put("type", "object") })
                    put("openUrl", buildJsonObject { put("type", "object") })
                }
            }
        )

    @Test
    fun componentPruningKeepsTheAllowedOnesInCatalogOrder() {
        val pruned =
            ComponentPruningTransformer(listOf("Card", "Sparkline", "Text", "Text"))
                .transform(catalog)
        assertEquals(listOf("Text", "Card"), pruned.components.keys.toList())
        assertEquals(catalog.functions, pruned.functions)
        assertEquals(catalog.catalogId, pruned.catalogId)
        assertEquals(catalog.protocolVersion, pruned.protocolVersion)
        assertEquals(listOf("Text", "Button", "Card"), catalog.components.keys.toList())
    }

    @Test
    fun functionPruningKeepsTheAllowedOnesInCatalogOrder() {
        val pruned = FunctionPruningTransformer(listOf("openUrl", "geolocate")).transform(catalog)
        assertEquals(listOf("openUrl"), pruned.functions.keys.toList())
        assertEquals(catalog.components, pruned.components)
        assertEquals(listOf("required", "openUrl"), catalog.functions.keys.toList())
    }

    @Test
    fun anEmptyAllowListKeepsNothing() {
        assertEquals(
            emptySet(),
            ComponentPruningTransformer(emptyList()).transform(catalog).components.keys,
        )
        assertEquals(
            emptySet(),
            FunctionPruningTransformer(emptyList()).transform(catalog).functions.keys,
        )
    }

    @Test
    fun catalogConfigAppliesItsTransformersInOrder() {
        val config =
            CatalogConfig(
                catalog,
                listOf(
                    ComponentPruningTransformer(listOf("Text", "Card")),
                    ComponentPruningTransformer(listOf("Text", "Button")),
                ),
            )
        assertEquals(setOf("Text"), config.transformedCatalog.components.keys)
        assertEquals(catalog, CatalogConfig(catalog).transformedCatalog)
    }

    @Test
    fun bothTransformersKeepTheSchemaId() {
        val base =
            RcCatalog.fromJson(catalogDocument { put("\$id", "https://example.com/base.json") })
        assertEquals("https://example.com/base.json", base.schemaId)
        for (pruned in
            listOf(
                ComponentPruningTransformer(listOf("Card")).transform(base),
                FunctionPruningTransformer(emptyList()).transform(base),
            )) {
            assertEquals(base.schemaId, pruned.schemaId)
        }
    }
}
