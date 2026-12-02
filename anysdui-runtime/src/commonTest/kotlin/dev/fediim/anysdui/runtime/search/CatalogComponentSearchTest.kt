package dev.fediim.anysdui.runtime.search

import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Ranking and refusals of the component searches, on two small catalogs written here. */
class CatalogComponentSearchTest {

    private fun component(
        description: String,
        build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {},
    ): JsonObject = buildJsonObject {
        put("description", description)
        build()
    }

    private fun catalog(id: String, components: Map<String, JsonObject>) =
        RcCatalog(
            id,
            "1.0",
            components,
            emptyMap(),
            JsonObject(emptyMap()),
            JsonObject(emptyMap()),
            null,
        )

    private val shop =
        catalog(
            "urn:test:shop",
            mapOf(
                "Label" to component("Shows a line of words. Often sits beside a button."),
                "Button" to
                    component("Runs its action when tapped.") {
                        putJsonArray("x-invariants") { add("Disabled while a check fails.") }
                    },
                "TextField" to
                    component("A text input field.") {
                        // properties inside an allOf member, as the vendored catalogs write them
                        put(
                            "allOf",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        putJsonObject("properties") {
                                            putJsonObject("placeholder") {
                                                put(
                                                    "description",
                                                    "Hint shown while the field is empty.",
                                                )
                                            }
                                        }
                                    }
                                )
                            },
                        )
                    },
                "Stepper" to
                    component("Raises or lowers this number.") {
                        put("x-usage", "Use for a quantity in a basket.")
                        putJsonArray("x-antiPatterns") {
                            add("Never use it for a telephone number.")
                        }
                    },
                "Player" to
                    component("Plays a recording.") {
                        putJsonObject("x-example") {
                            put("component", "Player")
                            put("url", "https://example.com/episode.mp3")
                        }
                    },
            ),
        )
    private val other =
        catalog("urn:test:other", mapOf("Gauge" to component("A dial for a button count.")))
    private val search = LexicalComponentSearch(listOf(shop, other))

    private fun shop(query: String, limit: Int = 8) = search.search(query, "urn:test:shop", limit)

    @Test
    fun aNameMatchRanksAboveADescriptionMatch() {
        assertEquals(listOf("Button", "Label"), shop("button"))
        assertEquals(listOf("Button", "Label"), shop("Buttons"))
    }

    @Test
    fun propertyAndExtensionTextIsFound() {
        assertEquals(listOf("TextField"), shop("placeholder"))
        assertEquals(listOf("TextField"), shop("hint"))
        assertEquals(listOf("Stepper"), shop("basket quantity"))
        assertEquals(listOf("Stepper"), shop("telephone"))
        assertEquals(listOf("Button"), shop("disabled"))
        assertEquals(listOf("Player"), shop("player"))
    }

    @Test
    fun exampleValuesAndUnknownWordsFindNothing() {
        assertEquals(emptyList(), shop("episode mp3 example"))
        assertEquals(emptyList(), shop("zeppelin"))
        assertEquals(emptyList(), shop(""))
        assertEquals(emptyList(), shop("the of and"))
        // a stop word that ends in "s" is still a stop word
        assertEquals(emptyList(), shop("this"))
        assertEquals(shop("show button"), shop("show this button"))
    }

    @Test
    fun anArchetypeWordFindsWhatSuchAScreenIsMadeOf() {
        val login = shop("login")
        assertTrue("TextField" in login && "Button" in login, "$login")
        assertEquals(emptyList(), shop("screen"))
        assertEquals(login, shop("a login screen"))
    }

    @Test
    fun catalogsAreSearchedApartAndTheLimitIsHonoured() {
        assertEquals(listOf("Gauge"), search.search("button", "urn:test:other"))
        assertEquals(listOf("Button"), shop("button", limit = 1))
    }

    @Test
    fun refusals() {
        assertFailsWith<IllegalArgumentException> { search.search("button", "urn:test:none") }
        assertFailsWith<IllegalArgumentException> { shop("button", limit = 0) }
        assertFailsWith<IllegalArgumentException> { LexicalComponentSearch(listOf(shop, shop)) }
    }

    @Test
    fun aLongQueryIsReadUpToTheBound() {
        val head = "button ".repeat(LexicalComponentSearch.MAX_QUERY_CHARS / 7)
        val long = head.padEnd(LexicalComponentSearch.MAX_QUERY_CHARS) + " placeholder".repeat(800)
        assertTrue(long.length > 10_000)
        assertEquals(shop(head), shop(long))
    }

    @Test
    fun camelCaseAndDigitsSplitNames() {
        // "M" and "3" are single characters and are dropped
        assertEquals(
            listOf("outlined", "text", "field"),
            LexicalComponentSearch.tokenize("M3OutlinedTextField"),
        )
        assertEquals(listOf("fab"), LexicalComponentSearch.tokenize("M3FAB"))
        assertEquals(listOf("progress", "tab"), LexicalComponentSearch.tokenize("progress, tabs"))
    }

    private val vectors =
        EmbeddingComponentSearch(
            mapOf(
                "urn:test:shop" to
                    mapOf(
                        "Label" to floatArrayOf(1f, 0f),
                        "Button" to floatArrayOf(0f, 1f),
                        "TextField" to floatArrayOf(0.6f, 0.8f),
                    ),
                "urn:test:bad" to mapOf("Gauge" to floatArrayOf(1f, 0f, 0f)),
            )
        )

    @Test
    fun embeddingSearchOrdersByDotProduct() {
        assertEquals(
            listOf("Button", "TextField", "Label"),
            vectors.search(floatArrayOf(0.1f, 0.9f), "urn:test:shop"),
        )
        assertEquals(
            listOf("Label", "TextField"),
            vectors.search(floatArrayOf(1f, 0f), "urn:test:shop", limit = 2),
        )
    }

    @Test
    fun embeddingSearchRefusals() {
        assertFailsWith<IllegalArgumentException> {
            vectors.search(floatArrayOf(1f, 0f), "urn:test:none")
        }
        assertFailsWith<IllegalArgumentException> {
            vectors.search(floatArrayOf(1f, 0f), "urn:test:shop", limit = 0)
        }
        assertFailsWith<IllegalArgumentException> {
            vectors.search(floatArrayOf(1f, 0f), "urn:test:bad")
        }
    }
}
