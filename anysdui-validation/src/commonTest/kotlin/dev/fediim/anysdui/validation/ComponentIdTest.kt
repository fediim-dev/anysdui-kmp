@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class ComponentIdTest {

    private fun idOf(json: String): String? =
        componentIdOf(Json.parseToJsonElement(json) as JsonObject)

    @Test fun aStringIdIsReturned() = assertEquals("root", idOf("""{"id": "root"}"""))

    @Test
    fun aNumberIdIsReturnedAsItsText() {
        assertEquals("7", idOf("""{"id": 7}"""))
        assertEquals("7.5", idOf("""{"id": 7.5}"""))
    }

    @Test fun aBooleanIdIsReturnedAsItsText() = assertEquals("true", idOf("""{"id": true}"""))

    @Test fun aJsonNullIdReadsAsTheText() = assertEquals("null", idOf("""{"id": null}"""))

    @Test fun aMissingIdIsNull() = assertNull(idOf("""{"component": "Text"}"""))

    @Test
    fun anObjectOrArrayIdIsNull() {
        assertNull(idOf("""{"id": {"a": 1}}"""))
        assertNull(idOf("""{"id": [1]}"""))
    }
}
