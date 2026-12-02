package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #743 part 3, D1: a whole value of a plain or host-typed property that has the shape of a call is
 * validated as a `DynamicValue`.
 */
class WholeValueCallTest {

    private fun types(name: String) =
        "https://a2ui.org/specification/v1_0/common_types.json#/\$defs/$name"

    private val validator =
        CatalogValidator.fromJsonString(
            """
        {
          "catalogId": "urn:test:whole:1.0.0",
          "components": {
            "Holder": { "type": "object", "properties": {
              "note": { "type": "string" },
              "name": { "oneOf": [
                { "type": "string" },
                { "type": "object", "properties": { "svgPath": { "${'$'}ref": "${types("DynamicString")}" } } } ] },
              "mixed": { "oneOf": [
                { "${'$'}ref": "${types("DynamicString")}" },
                { "type": "object" } ] },
              "custom": { "${'$'}ref": "${types("HostDefinedType")}" },
              "list": { "${'$'}ref": "${types("DynamicStringList")}" }
            }, "required": [] }
          },
          "functions": {
            "formatString": { "returnType": "string", "properties": { "@call": { "const": "formatString" } } },
            "open": { "returnType": "string", "properties": { "@call": { "const": "open" } } },
            "rows": { "returnType": "array", "properties": { "@call": { "const": "rows" } } },
            "fire": { "returnType": "void", "properties": { "@call": { "const": "fire" } } },
            "secret": { "returnType": "string", "allowedCallers": "agentOnly", "properties": { "@call": { "const": "secret" } } }
          }
        }
        """
                .trimIndent()
        )

    private fun call(name: String) = buildJsonObject { put("@call", name) }

    private fun holder(property: String, value: JsonElement) =
        JsonObject(
            mapOf(
                "id" to JsonPrimitive("n"),
                "component" to JsonPrimitive("Holder"),
                property to value,
            )
        )

    private fun errorsOf(property: String, value: JsonElement) =
        validator
            .validateTree(listOf(holder(property, value)), "s", ValidationMode.STRICT)
            .errors
            .map { it.path to it.message }

    private val wholeValueProperties = listOf("note", "name", "custom", "list")

    @Test
    fun testAnUndeclaredFunctionAsAWholeValueIsRefused() {
        for (property in wholeValueProperties) assertEquals(
            listOf(
                "/components/0/$property" to "Unrecognized function 'nope' in a DynamicValue value"
            ),
            errorsOf(property, call("nope")),
            property,
        )
    }

    @Test
    fun testAVoidFunctionAsAWholeValueIsRefused() {
        for (property in wholeValueProperties) assertEquals(
            listOf(
                "/components/0/$property" to
                    "Function 'fire' returns void, which DynamicValue does not accept"
            ),
            errorsOf(property, call("fire")),
            property,
        )
    }

    @Test
    fun testADeclaredFunctionAsAWholeValueIsAccepted() {
        for (property in wholeValueProperties) for (name in listOf("open", "rows")) assertEquals(
            emptyList(),
            errorsOf(property, call(name)),
            "$name in $property",
        )
    }

    @Test
    fun testAnAgentOnlyFunctionAsAWholeValueIsReportedOnce() {
        for (property in wholeValueProperties) assertEquals(
            listOf(
                "/components/0/$property" to
                    "Function 'secret' is agentOnly and cannot be bound in a component"
            ),
            errorsOf(property, call("secret")),
            property,
        )
    }

    @Test
    fun testHostDataThatIsNotACallIsAccepted() {
        for (data in
            listOf(
                """{"@@call":"nope"}""",
                """{"call":"nope"}""",
                """{"@type":"x"}""",
                """{"data":{"@call":"nope"}}""",
            )) {
            assertEquals(
                emptyList(),
                errorsOf("custom", Json.parseToJsonElement(data)),
                data,
            )
        }
    }

    @Test
    fun testACallObjectWithAnotherKeyIsRefusedForItsReservedKeys() {
        assertEquals(
            listOf("/components/0/custom" to "A '@call' call takes only 'args' and 'catalogId'"),
            errorsOf(
                "custom",
                Json.parseToJsonElement("""{"@call":"open","x":1}"""),
            ),
        )
    }

    @Test
    fun testLenientReplacesTheComponentWhoseWholeValueNamesAnUndeclaredFunction() {
        val result =
            validator.validateTree(
                listOf(holder("custom", call("nope"))),
                "s",
                ValidationMode.LENIENT,
            )
        assertTrue(result.errors.isNotEmpty())
        assertNotEquals(
            "Holder",
            (result.validComponents.single()["component"] as JsonPrimitive).content,
        )
    }

    @Test
    fun testAWholeValueTheSchemaTypesAsAStringSlotGetsNoSecondError() {
        assertEquals(
            listOf(
                "/components/0/mixed" to
                    "Function 'rows' returns array, which DynamicString does not accept"
            ),
            errorsOf("mixed", call("rows")),
        )
        assertEquals(
            listOf(
                "/components/0/mixed" to "Unrecognized function 'nope' in a DynamicString value"
            ),
            errorsOf("mixed", call("nope")),
        )
    }
}
