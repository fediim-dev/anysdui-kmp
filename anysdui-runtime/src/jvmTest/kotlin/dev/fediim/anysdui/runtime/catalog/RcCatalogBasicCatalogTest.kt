package dev.fediim.anysdui.validation.catalog

import dev.fediim.anysdui.runtime.conformance.ConformanceSuite
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** MIG-05b: the upstream basic catalog, as vendored, loads and serializes stably. */
class RcCatalogBasicCatalogTest {

    private val source =
        Json.parseToJsonElement(
                File(ConformanceSuite.repoRoot, "contract/a2ui/basic_catalog.json").readText()
            )
            .jsonObject

    @Test
    fun theVendoredBasicCatalogLoadsAtItsDeclaredVersionAndSerializesStably() {
        val declared = source.getValue("protocolVersion").jsonPrimitive.content
        assertEquals("1.0", declared)
        val catalog = RcCatalog.fromJson(source)
        assertEquals(declared, catalog.protocolVersion)
        assertEquals(source.getValue("components").jsonObject.keys, catalog.components.keys)
        assertEquals(18, catalog.components.size)
        assertEquals(source.getValue("functions").jsonObject.keys, catalog.functions.keys)

        val schema = catalog.toSchema()
        assertEquals(
            source.getValue("components").jsonObject["Text"],
            schema.getValue("components").jsonObject["Text"],
        )
        assertEquals(source["functions"], schema["functions"])
        assertEquals(schema, RcCatalog.fromJson(schema, protocolVersion = declared).toSchema())
    }
}
