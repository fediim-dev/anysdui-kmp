package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.SduiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StateMachineryLogicTest {

    @Test
    fun testClosedSduiStateEnumSerialization() {
        val expectedMappings =
            mapOf(
                SduiState.PRESSED to "pressed",
                SduiState.HOVERED to "hovered",
                SduiState.FOCUSED to "focused",
                SduiState.DRAGGED to "dragged",
                SduiState.DISABLED to "disabled",
                SduiState.SELECTED to "selected",
                SduiState.CHECKED to "checked",
                SduiState.EXPANDED to "expanded",
                SduiState.READ_ONLY to "readOnly",
                SduiState.LOADING to "loading",
                SduiState.ERROR to "error",
            )

        assertEquals(
            11,
            SduiState.entries.size,
            "SduiState must declare exactly 11 closed states per RFC-0002",
        )

        for ((state, wireName) in expectedMappings) {
            assertEquals(wireName, state.wireName)

            // Serialization test
            val serialized = A2uiJson.encodeToString(SduiState.serializer(), state)
            assertEquals("\"$wireName\"", serialized)

            // Deserialization test
            val deserialized = A2uiJson.decodeFromString(SduiState.serializer(), "\"$wireName\"")
            assertEquals(state, deserialized)

            // fromWireName companion test
            val fromCompanion = SduiState.fromWireName(wireName)
            assertEquals(state, fromCompanion)
        }

        // Unknown and null wire names
        assertNull(SduiState.fromWireName("unknownState"))
        assertNull(SduiState.fromWireName(null))
        assertNull(SduiState.fromWireName(""))
    }
}
