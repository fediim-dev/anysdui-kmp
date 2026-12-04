package dev.fediim.anysdui.compose.mcp

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** #1209: the page in the shipped fixture is the one the browser tests run. */
class McpFixtureTest {

    private fun repoFile(relative: String): File =
        listOf(File(relative), File("../$relative")).first { it.exists() }

    @Test
    fun theFixtureHtmlContentEqualsFixtureAppHtml() {
        val fixture =
            Json.parseToJsonElement(repoFile("contract/fixtures/mcp-app.json").readText())
                .jsonObject
        val components =
            fixture.getValue("createSurface").jsonObject.getValue("components").jsonArray
        val app =
            components.map { it.jsonObject }.single { it["component"] == JsonPrimitive("McpApp") }
        assertEquals(FIXTURE_APP_HTML, app.getValue("htmlContent").jsonPrimitive.content)
        assertEquals(JsonArray(listOf(JsonPrimitive("greet"))), app.getValue("allowedTools"))
        assertEquals(
            JsonObject(
                mapOf("paths" to JsonObject(mapOf("toolResult" to JsonPrimitive("/greeting"))))
            ),
            app.getValue("data"),
        )
    }
}
