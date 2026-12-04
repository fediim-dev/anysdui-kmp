package dev.fediim.anysdui.protocol

import kotlin.test.Test
import kotlin.test.assertSame
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Pins that decoding a parsed tree reuses its subtrees instead of parsing the body again. */
class A2uiMessageSerializerTreeReuseTest {
    @Test
    fun updateComponentsKeepsTheTreesComponentInstance() {
        val component = buildJsonObject {
            put("id", "root")
            put("component", "Text")
            put("style", buildJsonObject { put("bold", true) })
        }
        val body = buildJsonObject {
            put("surfaceId", "s")
            put("components", buildJsonArray { add(component) })
        }
        val tree = buildJsonObject {
            put("version", "1.0")
            put("updateComponents", body)
        }
        val message =
            A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, tree) as UpdateComponents
        val treeComponent = ((tree["updateComponents"] as JsonObject)["components"] as JsonArray)[0]
        // kotlinx copies the component object itself (a map copy); its values are the tree's.
        assertSame(
            (treeComponent as JsonObject)["style"],
            message.components.first()["style"],
        )
    }

    @Test
    fun updateDataModelKeepsTheTreesValueInstance() {
        val value = buildJsonObject { put("n", JsonPrimitive(1)) }
        val tree = buildJsonObject {
            put("version", "1.0")
            put(
                "updateDataModel",
                buildJsonObject {
                    put("surfaceId", "s")
                    put("path", "/a")
                    put("value", value)
                },
            )
        }
        val message = A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, tree) as UpdateDataModel
        val treeValue = (tree["updateDataModel"] as JsonObject)["value"]
        assertSame(treeValue, message.value)
    }
}
