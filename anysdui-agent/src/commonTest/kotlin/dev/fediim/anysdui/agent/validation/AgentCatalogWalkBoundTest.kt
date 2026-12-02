package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.TimeSource
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * An untrusted inline catalog whose definitions fan out through `anyOf` (`D = anyOf[D, D]`) costs
 * the child-reference walk a bounded number of steps, as the call walk's memo does (#1205 security
 * review 1).
 */
class AgentCatalogWalkBoundTest {

    private fun ref(name: String) = buildJsonObject { put("\$ref", "#/\$defs/$name") }

    private fun fan(next: String) = buildJsonObject {
        putJsonArray("anyOf") {
            add(ref(next))
            add(ref(next))
        }
    }

    private fun catalogWith(definitions: Map<String, JsonObject>): RcCatalog =
        RcCatalog.fromJson(
            buildJsonObject {
                put("catalogId", "test/fan")
                put("protocolVersion", "1.0")
                putJsonObject("components") {
                    putJsonObject("Probe") {
                        put("type", "object")
                        putJsonObject("properties") {
                            putJsonObject("component") { put("const", "Probe") }
                            put("p", ref("D"))
                        }
                        putJsonArray("required") {
                            add(JsonPrimitive("component"))
                            add(JsonPrimitive("p"))
                        }
                    }
                }
                put("\$defs", JsonObject(definitions))
            }
        )

    private fun assertBoundedAndQuick(catalog: RcCatalog) {
        val started = TimeSource.Monotonic.markNow()
        val errors =
            AgentMessageValidator(listOf(catalog))
                .validate(
                    listOf(
                        create(
                            "s1",
                            component("root", "Probe", "p" to JsonPrimitive("x")),
                            catalogId = "test/fan",
                        )
                    )
                )
        assertTrue(errors.size <= 8, "${errors.size} errors")
        assertTrue(started.elapsedNow().inWholeSeconds < 10, "took ${started.elapsedNow()}")
    }

    @Test
    fun aDefinitionThatFansOutIntoItselfIsWalkedOncePerPosition() {
        assertBoundedAndQuick(catalogWith(mapOf("D" to fan("D"))))
    }

    @Test
    fun aChainOfFortyFanOutsIsWalkedOncePerPosition() {
        val chain = buildMap {
            for (i in 0 until 40) put(if (i == 0) "D" else "D$i", fan("D${i + 1}"))
            put("D40", buildJsonObject { put("type", "string") })
        }
        assertBoundedAndQuick(catalogWith(chain))
    }
}
