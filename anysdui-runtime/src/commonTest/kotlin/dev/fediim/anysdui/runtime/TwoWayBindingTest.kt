package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.ComponentNode
import kotlin.test.*
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

class TwoWayBindingTest {

    @Test
    fun testTwoWayBindingStateMapping() {
        val state = SurfaceState("surf_1", "urn:catalog:1")
        state.dataModel["/user/name"] = JsonPrimitive("Ada")

        val componentJson = buildJsonObject {
            put("id", "input_1")
            put("component", "DsTextField")
            put(
                "value",
                buildJsonObject {
                    put("@path", "/user/name")
                },
            )
        }
        val node = ComponentNode("input_1", "DsTextField", componentJson)

        // Verify that the JSON contains the bound path
        val valueProp = node["value"] as? kotlinx.serialization.json.JsonObject
        assertNotNull(valueProp)
        assertEquals("/user/name", (valueProp["@path"] as? JsonPrimitive)?.content)
    }
}
