package dev.fediim.anysdui.validation.catalog

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The embedded common types are the `$defs` of the vendored `common_types.json`. */
class CommonTypesDriftTest {

    @Test
    fun theEmbeddedDefinitionsEqualTheVendoredFile() {
        val file =
            listOf("contract/a2ui", "../contract/a2ui")
                .map { File(it, "common_types.json") }
                .first { it.exists() }
        val vendored = Json.parseToJsonElement(file.readText()).jsonObject.getValue("\$defs")
        assertEquals(vendored, publishedCommonDefs)
        // The document the agent SDK ships: the same `$defs` and no other key.
        assertEquals(setOf("\$defs"), publishedCommonTypes.keys)
        assertEquals(vendored, publishedCommonTypes["\$defs"])
    }

    /**
     * `IndexSystemFunction` declares `returnType: number` in the vendored file, and the published
     * definitions match it.
     *
     * A2UI v1.0 `a2ui_protocol.md` §Basic Component Catalog › The `@index` function, and
     * `common_types.json#/$defs/IndexSystemFunction` (ba4c47ba)
     */
    @Test
    fun indexSystemFunctionReturnsNumber() {
        val file =
            listOf("contract/a2ui", "../contract/a2ui")
                .map { File(it, "common_types.json") }
                .first { it.exists() }
        val vendored =
            Json.parseToJsonElement(file.readText())
                .jsonObject
                .getValue("\$defs")
                .jsonObject
                .getValue("IndexSystemFunction")
                .jsonObject
        val published = publishedCommonDefs.getValue("IndexSystemFunction").jsonObject

        assertEquals("number", vendored.getValue("returnType").jsonPrimitive.content)
        assertEquals("number", published.getValue("returnType").jsonPrimitive.content)
    }
}
