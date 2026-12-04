@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.compose.material3

import dev.fediim.anysdui.runtime.OpenMode
import dev.fediim.anysdui.runtime.openModeOf
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Pins the pure helper behind the overlay tier (issue #1186). */
class OverlayHelpersTest {

    @Test fun anAbsentOpenIsLocal() = assertEquals(OpenMode.Local, openModeOf(null))

    @Test
    fun aPathObjectIsBound() =
        assertEquals(OpenMode.Bound, openModeOf(buildJsonObject { put("@path", "/o/open") }))

    @Test
    fun aBooleanAStringAndAnObjectWithoutAPathAreLiteral() {
        assertEquals(OpenMode.Literal, openModeOf(JsonPrimitive(true)))
        assertEquals(OpenMode.Literal, openModeOf(JsonPrimitive(false)))
        assertEquals(OpenMode.Literal, openModeOf(JsonPrimitive("x")))
        assertEquals(OpenMode.Literal, openModeOf(JsonObject(emptyMap())))
    }
}
