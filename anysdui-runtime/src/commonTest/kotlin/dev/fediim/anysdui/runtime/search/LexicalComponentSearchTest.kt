package dev.fediim.anysdui.runtime.search

import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class LexicalComponentSearchTest {

    private fun catalog(components: String): RcCatalog =
        RcCatalog.fromJson(
            Json.parseToJsonElement(
                """{"catalogId": "t", "protocolVersion": "1.0", "components": $components}"""
            ) as JsonObject
        )

    @Test
    fun `a component named by the query outranks components that mention the word more often`() {
        val chatty = """{"description": "text text text text text", "properties": {}}"""
        val search =
            LexicalComponentSearch(
                listOf(
                    catalog(
                        """{"ChipA": $chatty, "ChipB": $chatty, "Text": {"description": "Shows a string.", "properties": {}}}"""
                    )
                )
            )

        assertEquals(listOf("Text", "ChipA", "ChipB"), search.search("text", "t", 8))
    }

    @Test
    fun `a partial name match ranks below a whole-name match and by term frequency among partials`() {
        val search =
            LexicalComponentSearch(
                listOf(
                    catalog(
                        """{"OutlinedCard": {"description": "card card card card", "properties": {}}, "ElevatedCard": {"description": "card", "properties": {}}, "Card": {"description": "A surface.", "properties": {}}}"""
                    )
                )
            )

        assertEquals(listOf("Card", "OutlinedCard", "ElevatedCard"), search.search("card", "t", 8))
    }

    @Test
    fun `componentText holds the name, the description, allOf properties and x-usage`() {
        val entry =
            Json.parseToJsonElement(
                """{"description": "Shows a string.", "allOf": [{"properties": {"label": {"description": "The caption."}}}], "x-usage": ["Use for titles.", 7]}"""
            ) as JsonObject

        val text = LexicalComponentSearch.componentText("Text", entry)

        assertEquals("Text\nShows a string.\nlabel\nThe caption.\nUse for titles.", text)
    }
}
