package dev.fediim.anysdui.protocol

import com.networknt.schema.InputFormat
import dev.fediim.anysdui.contract.A2uiSchemas
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Runs upstream's `call_function_message.json` cases (vendored under `contract/a2ui/test/`) against
 * the pinned envelope schema, with upstream's `testing_catalog.json` as the catalog, and against
 * this project's decoder.
 */
class CallFunctionMessageCasesTest {

    private val cases: JsonArray =
        A2uiJson.parseToJsonElement(
                java.io.File(A2uiSchemas.specDir, "test/call_function_message.json").readText()
            )
            .jsonObject
            .getValue("tests")
            .jsonArray

    private val schema =
        A2uiSchemas.agentToRendererWith(
            java.io.File(A2uiSchemas.specDir, "test/testing_catalog.json").readText()
        )

    private fun JsonObject.isValidCase() = getValue("valid").jsonPrimitive.boolean

    private fun JsonObject.data(): JsonObject = getValue("data").jsonObject

    private fun JsonObject.description() = getValue("description").jsonPrimitive.content

    @Test
    fun theFileHoldsEightCases() {
        assertEquals(8, cases.size)
    }

    @Test
    fun schemaVerdictMatchesEveryCase() {
        for (case in cases.map { it.jsonObject }) {
            val errors = schema.validate(case.data().toString(), InputFormat.JSON)
            assertEquals(case.isValidCase(), errors.isEmpty(), "${case.description()}: $errors")
        }
    }

    @Test
    fun validCasesDecodeAndKeepTheirSurfaceId() {
        for (case in cases.map { it.jsonObject }.filter { it.isValidCase() }) {
            val message = A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, case.data())
            val call = assertIs<CallRendererFunction>(message, case.description())
            val body = case.data().getValue("callRendererFunction").jsonObject
            assertEquals(body["surfaceId"]?.jsonPrimitive?.content, call.surfaceId)
            assertEquals(
                case.data(),
                A2uiJson.encodeToJsonElement(A2uiMessageSerializer, message),
                case.description(),
            )
        }
    }

    @Test
    fun casesMissingARequiredFieldFailToDecode() {
        val missing = listOf("catalogId", "functionCallId", "callFunction")
        val refused =
            cases
                .map { it.jsonObject }
                .filter { c ->
                    !c.isValidCase() && missing.any { c.description().contains("missing $it") }
                }
        assertEquals(3, refused.size)
        for (case in refused) {
            assertFailsWith<SerializationException>(case.description()) {
                A2uiJson.decodeFromJsonElement(A2uiMessageSerializer, case.data())
            }
        }
    }

    @Test
    fun theSurfaceIdCaseIsPresent() {
        val surfaceIds = cases.mapNotNull {
            it.jsonObject.data().getValue("callRendererFunction").jsonObject["surfaceId"]
                as? JsonPrimitive
        }
        assertEquals(1, surfaceIds.size)
    }
}
