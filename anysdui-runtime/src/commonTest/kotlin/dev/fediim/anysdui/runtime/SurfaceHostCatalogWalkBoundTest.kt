package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.TimeSource
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * An untrusted inline catalog whose definitions fan out through `anyOf` (`D = anyOf[D, D]`) costs a
 * STRICT host a bounded number of steps (#1205 security review 1).
 */
class SurfaceHostCatalogWalkBoundTest {

    private fun fan(next: String) =
        """{"anyOf": [{"${'$'}ref": "#/${'$'}defs/$next"}, {"${'$'}ref": "#/${'$'}defs/$next"}]}"""

    private fun validatorWith(definitions: String) =
        CatalogValidator.fromJsonString(
            """{ "catalogId": "urn:test:fan", "components": {
              "Probe": { "type": "object",
                "properties": { "p": { "${'$'}ref": "#/${'$'}defs/D" } }, "required": ["p"] }
            }, "${'$'}defs": { $definitions } }"""
        )

    private fun assertBoundedAndQuick(validator: CatalogValidator) {
        val host = SurfaceHost(validator = validator, validationMode = ValidationMode.STRICT)
        val started = TimeSource.Monotonic.markNow()
        host.apply(
            CreateSurface(
                "s",
                "urn:test:fan",
                components =
                    listOf(
                        buildJsonObject {
                            put("id", "root")
                            put("component", "Probe")
                            put("p", JsonPrimitive("x"))
                        }
                    ),
            )
        )
        assertTrue(host.emittedErrors.size <= 8, "${host.emittedErrors.size} errors")
        assertTrue(started.elapsedNow().inWholeSeconds < 10, "took ${started.elapsedNow()}")
    }

    @Test
    fun aDefinitionThatFansOutIntoItselfIsWalkedOncePerPosition() {
        assertBoundedAndQuick(validatorWith(""""D": ${fan("D")}"""))
    }

    @Test
    fun aChainOfFortyFanOutsIsWalkedOncePerPosition() {
        val chain =
            (0 until 40).joinToString {
                """"${if (it == 0) "D" else "D$it"}": ${fan("D${it + 1}")}"""
            } + """, "D40": {"type": "string"}"""
        assertBoundedAndQuick(validatorWith(chain))
    }
}
