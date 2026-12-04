package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class ComponentEnvelopeTest {

    private val pairs =
        mapOf(
            "catalogId" to "@catalogId",
            "metadata" to "@metadata",
            "accessibility" to "@accessibility",
            "checks" to "@checks",
        )

    private fun canonical(component: JsonObject, own: Set<String> = emptySet()) =
        canonicalComponentEnvelope(component, own, "/components/3")

    @Test
    fun bothFormsOfEachKeyAreInvalidAtTheBareKey() {
        for ((bare, at) in pairs) {
            val result =
                canonical(
                    buildJsonObject {
                        put("id", "a")
                        put(bare, "x")
                        put(at, "y")
                    }
                )
            val invalid = assertIs<CanonicalEnvelope.Invalid>(result, bare)
            assertEquals("/components/3/$bare", invalid.path)
            assertEquals(
                "Component carries both '$bare' and '$at'; use '$at' only",
                invalid.message,
            )
        }
    }

    @Test
    fun bothFormsAreInvalidWhenEitherValueIsNull() {
        val result =
            canonical(
                buildJsonObject {
                    put("catalogId", JsonNull)
                    put("@catalogId", "urn:x")
                }
            )
        assertIs<CanonicalEnvelope.Invalid>(result)
    }

    @Test
    fun aBareKeyMovesToItsAtKeyAndKeepsTheKeyOrder() {
        for ((bare, at) in pairs) {
            val ok =
                assertIs<CanonicalEnvelope.Ok>(
                    canonical(
                        buildJsonObject {
                            put("id", "a")
                            put(bare, "v")
                            put("z", 1)
                        }
                    )
                )
            assertEquals(listOf("id", at, "z"), ok.component.keys.toList(), bare)
            assertEquals(JsonPrimitive("v"), ok.component[at])
        }
    }

    @Test
    fun anAtOnlyComponentIsReturnedUnchanged() {
        val component = buildJsonObject {
            put("id", "a")
            put("@catalogId", "urn:x")
            put("@checks", "c")
        }
        assertEquals(CanonicalEnvelope.Ok(component), canonical(component))
    }

    @Test
    fun anOwnBareKeyStaysAndDoesNotConflictWithItsAtForm() {
        val component = buildJsonObject {
            put("id", "a")
            put("catalogId", "own")
            put("@catalogId", "urn:x")
            put("metadata", "m")
        }
        val ok = assertIs<CanonicalEnvelope.Ok>(canonical(component, setOf("catalogId")))
        assertEquals(JsonPrimitive("own"), ok.component["catalogId"])
        assertEquals(JsonPrimitive("urn:x"), ok.component["@catalogId"])
        assertEquals(JsonPrimitive("m"), ok.component["@metadata"])
        assertEquals(null, ok.component["metadata"])
    }

    @Test
    fun aNullBareCatalogIdMovesAsNull() {
        val ok =
            assertIs<CanonicalEnvelope.Ok>(
                canonical(buildJsonObject { put("catalogId", JsonNull) })
            )
        assertEquals(JsonNull, ok.component["@catalogId"])
        assertEquals(null, ok.component["catalogId"])
    }

    @Test
    fun canonicalisingTwiceChangesNothingMore() {
        val once =
            assertIs<CanonicalEnvelope.Ok>(
                canonical(
                    buildJsonObject {
                        put("catalogId", "urn:x")
                        put("checks", "c")
                    }
                )
            )
        assertEquals(once, canonical(once.component))
    }

    @Test
    fun aNestedFunctionCallCatalogIdIsNeverTouched() {
        val component = buildJsonObject {
            put("id", "a")
            putJsonObject("action") {
                putJsonObject("functionCall") {
                    put("call", "openUrl")
                    put("catalogId", "urn:fn")
                }
            }
        }
        assertEquals(CanonicalEnvelope.Ok(component), canonical(component))
    }

    @Test
    fun componentCatalogIdReadsTheAtKeyFirstThenTheBareKey() {
        val both = buildJsonObject {
            put("@catalogId", "urn:at")
            put("catalogId", "urn:bare")
        }
        assertEquals("urn:at", both.componentCatalogId())
        assertEquals(
            "urn:bare",
            buildJsonObject { put("catalogId", "urn:bare") }.componentCatalogId(),
        )
        assertEquals(null, buildJsonObject { put("catalogId", 1) }.componentCatalogId())
        assertEquals(null, buildJsonObject { put("@catalogId", JsonNull) }.componentCatalogId())
        assertEquals(null, JsonObject(emptyMap()).componentCatalogId())
    }

    @Test
    fun hasComponentCatalogIdIsTrueForEitherFormWhateverTheValue() {
        assertEquals(true, buildJsonObject { put("@catalogId", "urn:at") }.hasComponentCatalogId())
        assertEquals(true, buildJsonObject { put("catalogId", "urn:bare") }.hasComponentCatalogId())
        assertEquals(true, buildJsonObject { put("catalogId", JsonNull) }.hasComponentCatalogId())
        assertEquals(false, JsonObject(emptyMap()).hasComponentCatalogId())
    }
}
