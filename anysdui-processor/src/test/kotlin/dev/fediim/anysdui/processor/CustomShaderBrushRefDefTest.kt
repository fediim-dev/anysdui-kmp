package dev.fediim.anysdui.processor

import dev.fediim.anysdui.processor.emit.customShaderBrushRefBranch
import dev.fediim.anysdui.processor.emit.linearGradientRefBranch
import dev.fediim.anysdui.processor.emit.radialGradientRefBranch
import dev.fediim.anysdui.processor.emit.sweepGradientRefBranch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** #1414: the custom `shader` BrushRef branch, and the gradient branches moved beside it. */
class CustomShaderBrushRefDefTest {

    private val branch = customShaderBrushRefBranch()
    private val props = branch.getValue("properties").jsonObject

    @Test
    fun branchMatchesTheInterface() {
        assertEquals(setOf("type", "source", "uniforms", "fallback"), props.keys)
        assertEquals(JsonPrimitive("shader"), props.getValue("type").jsonObject["const"])
        val source = props.getValue("source").jsonObject
        assertEquals(JsonPrimitive(1), source["minLength"])
        assertEquals(JsonPrimitive(8192), source["maxLength"])
        val uniforms = props.getValue("uniforms").jsonObject
        assertEquals(JsonPrimitive(32), uniforms["maxProperties"])
        val names = uniforms.getValue("propertyNames").jsonObject
        assertEquals(JsonPrimitive("^[A-Za-z_][A-Za-z0-9_]*$"), names["pattern"])
        assertEquals(JsonPrimitive(64), names["maxLength"])
        val kinds =
            uniforms.getValue("additionalProperties").jsonObject.getValue("anyOf").jsonArray.map {
                it.jsonObject
            }
        assertEquals(JsonPrimitive("number"), kinds[0]["type"])
        assertEquals(JsonPrimitive("#/\$defs/ColorRef"), kinds[1]["\$ref"])
        assertEquals(
            listOf("type", "source", "fallback"),
            branch.getValue("required").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(JsonPrimitive(false), branch["additionalProperties"])
        assertFalse(branch.getValue("description").jsonPrimitive.content.isEmpty())
    }

    @Test
    fun fallbackOffersFourBranchesAndNeverBrushRef() {
        val options =
            props.getValue("fallback").jsonObject.getValue("oneOf").jsonArray.map { it.jsonObject }
        assertEquals(4, options.size)
        assertFalse("BrushRef" in props.getValue("fallback").toString())
        assertEquals(JsonPrimitive("#/\$defs/ColorRef"), options[0]["\$ref"])
    }

    @Test
    fun gradientBranchesEqualTheirPreMoveJson() {
        val golden = preMoveGradientBranches()
        val built =
            JsonArray(
                listOf(
                    linearGradientRefBranch(),
                    radialGradientRefBranch(),
                    sweepGradientRefBranch(),
                )
            )
        assertEquals(golden, built)
    }
}
