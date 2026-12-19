package dev.fediim.anysdui.agent.parser

import dev.fediim.anysdui.agent.AgentLimits
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class PartialJsonSnapshotTest {

    @Test
    fun `closes partial objects with completed nested containers and drops incomplete leaves`() {
        val prefix =
            """{"surfaceId":"s","root":{"component":"Column","children":[{"component":"Text","text":"Hi"},{"component":"Button","label":"Save"""
        val obj = assertNotNull(PartialJsonSnapshot.parse(prefix))
        assertEquals("s", obj["surfaceId"]?.jsonPrimitive?.content)
        val root = obj["root"]!!.jsonObject
        val children = root["children"]!!.jsonArray
        assertEquals(1, children.size)
        assertEquals("Text", children[0].jsonObject["component"]?.jsonPrimitive?.content)
    }

    @Test
    fun `closes partial root array prefixes for Direct JSON streaming`() {
        val arrPrefix =
            """[{"createSurface":{"surfaceId":"s","catalogId":"urn:c","components":[{"id":"root","component":"Text","text":"Ok"},{"id":"b"""
        val arr = assertNotNull(PartialJsonSnapshot.parseArray(arrPrefix, AgentLimits()))
        assertEquals(1, arr.size)
        val create = arr[0].jsonObject["createSurface"]!!.jsonObject
        assertEquals("s", create["surfaceId"]?.jsonPrimitive?.content)
        assertEquals(1, create["components"]!!.jsonArray.size)
    }

    @Test
    fun `handles escaped quotes, enforces maxDepth, and enforces AgentLimits maxBlockChars`() {
        val escaped = """{"a":"x\"y\\z","b":"open"""
        val obj = assertNotNull(PartialJsonSnapshot.parse(escaped))
        assertEquals("x\"y\\z", obj["a"]?.jsonPrimitive?.content)
        assertNull(obj["b"])

        assertNull(PartialJsonSnapshot.parse("""{"a":{"b":{"c":{"d":1}}}}""", maxDepth = 3))
        assertNull(PartialJsonSnapshot.parse("""{"a":1}""", AgentLimits(maxBlockChars = 4)))
        assertNull(PartialJsonSnapshot.parseElement("not json"))
        assertEquals(
            JsonArray(listOf(JsonPrimitive(1))),
            PartialJsonSnapshot.parseElement("[1, 2"),
        )
    }
}
