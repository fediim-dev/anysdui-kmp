package dev.fediim.anysdui.protocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Pins the single-`@` reservation and the `@@` escape of a literal DynamicValue object. */
class ReservedKeysTest {

    @Test
    fun testUnknownReservedKeyMatchesOnlyUnknownSingleAt() {
        for (key in listOf("@", "@x")) assertTrue(isUnknownReservedKey(key), key)
        for (key in listOf("@path", "@call", "@@path", "path", "", "a@b")) {
            assertFalse(isUnknownReservedKey(key), key)
        }
    }

    @Test
    fun testUnescapeReservedKeysDropsOneAtFromTopLevelKeys() {
        val value = buildJsonObject {
            put("@@@x", 1)
            put("@@path", "/s")
            put("plain", 2)
        }
        assertEquals(setOf("@@x", "@path", "plain"), unescapeReservedKeys(value).keys)
    }

    @Test
    fun testUnescapeReservedKeysReturnsSameInstanceWhenNothingChanges() {
        val value = buildJsonObject { put("a", JsonPrimitive(1)) }
        assertSame(value, unescapeReservedKeys(value))
    }

    @Test
    fun testReservedKeyFaultNamesTheFirstBrokenRule() {
        fun fault(json: String) = reservedKeyFault(Json.parseToJsonElement(json) as JsonObject)
        assertEquals(ReservedKeyFault.BOTH_RESERVED_KEYS, fault("""{"@path":"/a","@call":"f"}"""))
        assertEquals(ReservedKeyFault.UNKNOWN_KEY, fault("""{"@x":1}"""))
        assertEquals(ReservedKeyFault.PATH_WITH_OTHER_KEYS, fault("""{"@path":"/a","b":1}"""))
        assertEquals(ReservedKeyFault.CALL_WITH_OTHER_KEYS, fault("""{"@call":"f","b":1}"""))
        for (ok in
            listOf(
                """{"@path":"/a"}""",
                """{"@call":"f","args":{},"catalogId":"c"}""",
                """{"path":"/a","call":"f"}""",
                """{"@@path":1}""",
            )) {
            assertEquals(null, fault(ok), ok)
        }
    }
}
