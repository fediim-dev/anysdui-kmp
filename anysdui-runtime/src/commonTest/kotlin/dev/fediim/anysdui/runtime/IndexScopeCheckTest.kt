package dev.fediim.anysdui.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * FN-01 #337: the `@index` scope check at ingress (ledger `fn01-index-scope-order`, PR #386
 * reviews).
 */
class IndexScopeCheckTest {

    private fun obj(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    @Test
    fun testTemplateChildUpdatedAloneIsValidWhenItsListIsOnTheSurface() {
        val list =
            obj(
                """{"id":"list","component":"List","children":{"componentId":"row","path":"/items"}}"""
            )
        val row = obj("""{"id":"row","component":"Text","text":{"@call":"@index","args":{}}}""")

        assertTrue(IndexScopeCheck.check(listOf(row), mapOf("list" to list), "s").isEmpty())
        assertEquals(1, IndexScopeCheck.check(listOf(row), emptyMap(), "s").size)
    }

    @Test
    fun testIndexUnderANonChildrenSlotInsideATemplateIsAccepted() {
        val list =
            obj(
                """{"id":"list","component":"List","children":{"componentId":"modal","path":"/items"}}"""
            )
        val modal = obj("""{"id":"modal","component":"Modal","trigger":"btn","content":"txt"}""")
        val txt =
            obj(
                """{"id":"txt","component":"Text","text":{"@call":"formatString","args":{"value":"#${'$'}{@index()}"}}}"""
            )

        assertTrue(IndexScopeCheck.check(listOf(list, modal, txt), emptyMap(), "s").isEmpty())
    }

    @Test
    fun testHostileNestingDoesNotOverflowTheStack() {
        var value: JsonElement = JsonPrimitive("leaf")
        repeat(50_000) { value = JsonObject(mapOf("x" to value)) }
        val component =
            JsonObject(
                mapOf(
                    "id" to JsonPrimitive("deep"),
                    "component" to JsonPrimitive("Text"),
                    "junk" to value,
                )
            )

        assertTrue(IndexScopeCheck.check(listOf(component), emptyMap(), "s").isEmpty())
    }
}
