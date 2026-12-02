@file:Suppress("OPT_IN_USAGE", "OPT_IN_USAGE_ERROR")

package dev.fediim.anysdui.processor

import com.tschuchort.compiletesting.KotlinCompilation
import com.tschuchort.compiletesting.SourceFile
import com.tschuchort.compiletesting.kspArgs
import com.tschuchort.compiletesting.kspSourcesDir
import com.tschuchort.compiletesting.symbolProcessorProviders
import com.tschuchort.compiletesting.useKsp2
import dev.fediim.anysdui.processor.emit.buildGenerationProfile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** LLM-05 (#354): the strict-subset generation profile built from a catalog (RFC-0003 §4.3). */
class GenerationProfileEmitterTest {

    private val commonTypes: JsonObject by lazy {
        val text =
            checkNotNull(javaClass.getResourceAsStream("/a2ui/common_types.json")) {
                    "a2ui/common_types.json is not on the test classpath"
                }
                .use { it.readBytes().toString(Charsets.UTF_8) }
        Json.parseToJsonElement(text).jsonObject
    }

    private val extensionTypes: JsonObject =
        Json.parseToJsonElement("""{"${'$'}id": "anysdui_types.test.json", "${'$'}defs": {}}""")
            .jsonObject

    private fun parse(text: String): JsonObject =
        Json.parseToJsonElement(text.replace("@ref", "${'$'}ref").replace("@defs", "${'$'}defs"))
            .jsonObject

    /** A catalog with the Card component, an optional [extra] property and the functions below. */
    private fun catalog(extraRequired: Boolean = false): JsonObject =
        parse(
            """
            {
              "protocolVersion": "1.0",
              "catalogId": "urn:test:catalog",
              "instructions": "Use Card.",
              "components": {
                "Card": {
                  "type": "object",
                  "description": "A card.",
                  "x-usage": "Wrap one Column.",
                  "x-stateSupport": ["pressed"],
                  "x-example": {"component": "Card", "id": "c", "zeta": "z"},
                  "unevaluatedProperties": false,
                  "allOf": [
                    {"@ref": "common_types.json#/@defs/ComponentCommon"},
                    {
                      "properties": {
                        "component": {"const": "Card"},
                        "tag": {
                          "type": "string",
                          "pattern": "^a$",
                          "description": "A tag.",
                          "x-default": "a"
                        },
                        "elevation": {"type": "number", "minimum": 0},
                        "zeta": {"type": "string"},
                        "alpha": {"type": "string"},
                        "label": {"@ref": "common_types.json#/@defs/DynamicString"},
                        "mode": {
                          "type": "string",
                          "enum": ["a", "b"],
                          "x-enumDescriptions": {"a": "Alpha.", "b": "Beta."}
                        },
                        "content": {
                          "@ref": "common_types.json#/@defs/ChildList",
                          "x-scope": "RowScope"
                        },
                        "extra": {
                          "type": "object",
                          "additionalProperties": {"@ref": "common_types.json#/@defs/DynamicValue"}
                        }
                      },
                      "required": ["component", "zeta", "alpha"${if (extraRequired) ", \"extra\"" else ""}]
                    }
                  ]
                },
                "Old": {
                  "type": "object",
                  "deprecated": true,
                  "x-deprecated-reason": "Use Card.",
                  "unevaluatedProperties": false,
                  "allOf": [
                    {"@ref": "common_types.json#/@defs/ComponentCommon"},
                    {"properties": {"component": {"const": "Old"}}, "required": ["component"]}
                  ]
                }
              },
              "functions": {
                "fmt": {
                  "type": "object",
                  "description": "Formats.",
                  "returnType": "string",
                  "requiresUserActivation": false,
                  "properties": {
                    "@call": {"const": "fmt"},
                    "args": {
                      "type": "object",
                      "properties": {"value": {"@ref": "common_types.json#/@defs/DynamicString"}},
                      "required": ["value"],
                      "unevaluatedProperties": false
                    }
                  },
                  "required": ["@call", "args"]
                },
                "setTheme": {
                  "type": "object",
                  "allowedCallers": "agentOnly",
                  "properties": {"@call": {"const": "setTheme"}},
                  "required": ["@call"]
                }
              },
              "@defs": {"anyComponent": {"oneOf": []}, "anyFunction": {"oneOf": []}}
            }
            """
                .trimIndent()
        )

    private fun profile(catalog: JsonObject = catalog()): JsonObject =
        buildGenerationProfile(catalog, extensionTypes, commonTypes)

    private fun JsonObject.at(vararg path: String): JsonElement =
        path.fold(this as JsonElement) { node, key ->
            checkNotNull(node.jsonObject[key]) { "no '$key' on the way to ${path.toList()}" }
        }

    private fun JsonObject.card(): JsonObject = at("components", "Card").jsonObject

    private fun JsonObject.cardProperties(): JsonObject = card().at("properties").jsonObject

    /** Every `$ref` target reachable from [start], following `#/$defs/<Name>`. */
    private fun reachableRefs(profile: JsonObject, start: JsonElement): Set<String> {
        val seen = linkedSetOf<String>()
        fun walk(node: JsonElement) {
            when (node) {
                is JsonObject ->
                    node.forEach { (key, value) ->
                        if (key == "\$ref" && value is JsonPrimitive) {
                            if (seen.add(value.content) && value.content.startsWith("#/\$defs/")) {
                                profile
                                    .at("\$defs", value.content.removePrefix("#/\$defs/"))
                                    .let(::walk)
                            }
                        } else {
                            walk(value)
                        }
                    }
                is JsonArray -> node.forEach(::walk)
                else -> Unit
            }
        }
        walk(start)
        return seen
    }

    @Test
    fun `a pattern and a minimum become constraint prose`() {
        val properties = profile().cardProperties()
        val tag = properties.getValue("tag").jsonObject
        assertEquals(
            "A tag. Constraint: pattern ^a$.",
            tag.getValue("description").jsonPrimitive.content,
        )
        assertFalse("pattern" in tag)
        val elevation = properties.getValue("elevation").jsonObject
        assertEquals(
            "Constraint: minimum 0.",
            elevation.getValue("description").jsonPrimitive.content,
        )
        assertFalse("minimum" in elevation)
    }

    @Test
    fun `allOf is flattened and closed with id and accessibility only from the common part`() {
        val card = profile().card()
        assertFalse("allOf" in card)
        assertEquals(JsonPrimitive(false), card["additionalProperties"])
        assertFalse("unevaluatedProperties" in card)
        val properties = card.getValue("properties").jsonObject
        assertTrue("id" in properties && "@accessibility" in properties)
        assertFalse("@catalogId" in properties)
        assertFalse("metadata" in properties)
        assertEquals(
            listOf("id", "component", "zeta", "alpha"),
            card.getValue("required").jsonArray.map { it.jsonPrimitive.content },
        )
    }

    @Test
    fun `a deprecated component is dropped and its usage is folded into the description`() {
        val profile = profile()
        assertEquals(setOf("Card"), profile.getValue("components").jsonObject.keys)
        val card = profile.card()
        assertEquals(
            "A card. Usage: Wrap one Column.",
            card.getValue("description").jsonPrimitive.content,
        )
        assertFalse("x-usage" in card)
    }

    @Test
    fun `an agentOnly function is dropped and every ref is a local definition`() {
        val profile = profile()
        assertEquals(setOf("fmt"), profile.getValue("functions").jsonObject.keys)
        val refs = reachableRefs(profile, profile)
        assertTrue(refs.isNotEmpty())
        assertTrue(
            refs.all { it.startsWith("#/\$defs/") || it.startsWith("#/functions/") },
            "$refs",
        )
        assertEquals(
            listOf("#/functions/fmt"),
            profile.at("\$defs", "anyFunction", "anyOf").jsonArray.map {
                it.jsonObject.getValue("\$ref").jsonPrimitive.content
            },
        )
    }

    @Test
    fun `FunctionCall is unreachable below args`() {
        val profile = profile()
        val args = profile.at("functions", "fmt", "properties", "args")
        assertEquals(
            "#/\$defs/DynamicStringArg",
            args.jsonObject.at("properties", "value", "\$ref").jsonPrimitive.content,
        )
        assertFalse(
            reachableRefs(profile, args).contains("#/\$defs/FunctionCall"),
            "the args of a function must not reach FunctionCall",
        )
        // At a component's own properties the call branch stays.
        assertTrue(
            reachableRefs(profile, profile.cardProperties().getValue("label"))
                .contains("#/\$defs/FunctionCall")
        )
    }

    @Test
    fun `an optional map is omitted and a required map throws`() {
        assertFalse("extra" in profile().cardProperties())
        assertFailsWith<IllegalStateException> { profile(catalog(extraRequired = true)) }
    }

    @Test
    fun `example enum descriptions and scope are kept and x-default is dropped`() {
        val profile = profile()
        assertEquals(
            JsonPrimitive("Card"),
            profile.card().at("x-example", "component").jsonPrimitive,
        )
        val properties = profile.cardProperties()
        assertEquals(
            "Alpha.",
            properties.at("mode", "x-enumDescriptions", "a").jsonPrimitive.content,
        )
        assertEquals("RowScope", properties.at("content", "x-scope").jsonPrimitive.content)
        assertFalse("x-default" in properties.getValue("tag").jsonObject)
        assertFalse("x-stateSupport" in profile.card())
    }

    @Test
    fun `the top level is a non-normative profile of the real catalog`() {
        val profile = profile()
        assertEquals(JsonPrimitive(true), profile["x-nonNormative"])
        assertEquals("urn:test:catalog", profile.getValue("catalogId").jsonPrimitive.content)
        assertEquals("1.0", profile.getValue("protocolVersion").jsonPrimitive.content)
        assertEquals("Use Card.", profile.getValue("instructions").jsonPrimitive.content)
        assertTrue("\$comment" in profile)
        assertFalse("Extensions" in profile.getValue("\$defs").jsonObject)
    }

    @Test
    fun `two runs give identical bytes`() {
        assertEquals(profile().toString(), profile().toString())
    }

    private fun compile(source: SourceFile): KotlinCompilation {
        val compilation =
            KotlinCompilation().apply {
                useKsp2()
                sources = listOf(source)
                symbolProcessorProviders = mutableListOf(AnySduiProcessorProvider())
                inheritClassPath = true
                kspArgs =
                    mutableMapOf(
                        "anysdui.catalogId" to "urn:anysdui:test",
                        "anysdui.libraryVersion" to "1.0.0",
                    )
            }
        val result = compilation.compile()
        assertEquals(KotlinCompilation.ExitCode.OK, result.exitCode, result.messages)
        return compilation
    }

    // --- T10: @SduiPreferred selection (x-preferred in the catalog) ---

    private fun catalogOf(vararg components: String): JsonObject =
        parse(
            """
            {
              "protocolVersion": "1.0",
              "catalogId": "urn:test:catalog",
              "instructions": "Use them.",
              "components": { ${components.joinToString(",")} },
              "functions": {},
              "@defs": {}
            }
            """
                .trimIndent()
        )

    /** The `ComponentCommon` composition; [properties] and [required] are JSON member lists. */
    private fun composed(
        name: String,
        properties: String,
        required: String = "",
        extra: String = "",
        checkable: Boolean = false,
    ): String =
        """
        "$name": {
          "type": "object", $extra
          "unevaluatedProperties": false,
          "allOf": [
            {"@ref": "common_types.json#/@defs/ComponentCommon"},
            ${if (checkable) """{"@ref": "common_types.json#/@defs/Checkable"},""" else ""}
            {
              "properties": {"component": {"const": "$name"}${if (properties.isEmpty()) "" else ", $properties"}},
              "required": ["component"${if (required.isEmpty()) "" else ", $required"}]
            }
          ]
        }
        """
            .trimIndent()

    /** The flat a2ui-basic shape: no composition, open object. */
    private fun flat(
        name: String,
        properties: String,
        required: String,
        extra: String = "",
    ): String =
        """
        "$name": {
          "type": "object", $extra
          "properties": {"component": {"const": "$name"}, $properties},
          "required": ["component", $required]
        }
        """
            .trimIndent()

    private fun string(extra: String = ""): String = """{"type": "string"$extra}"""

    private val marked = """, "x-preferred": true"""

    private fun JsonObject.propertyNames(component: String): Set<String> =
        at("components", component, "properties").jsonObject.keys

    @Test
    fun `a catalog with no x-preferred keeps every non-deprecated component and property`() {
        val profile =
            profile(
                catalogOf(
                    composed("A", """"a1": ${string()}, "a2": ${string()}""", """"a1""""),
                    flat("B", """"b1": ${string()}, "b2": ${string()}""", """"b1""""),
                    composed("Old", "", extra = """"deprecated": true,"""),
                )
            )
        assertEquals(setOf("A", "B"), profile.getValue("components").jsonObject.keys)
        assertEquals(
            setOf("component", "a1", "a2", "id", "@accessibility"),
            profile.propertyNames("A"),
        )
        assertEquals(
            setOf("component", "b1", "b2", "id", "@accessibility"),
            profile.propertyNames("B"),
        )
    }

    @Test
    fun `one marked component is the only one kept and a marked deprecated one is dropped`() {
        val profile =
            profile(
                catalogOf(
                    composed("A", """"a1": ${string()}""", extra = """"x-preferred": true,"""),
                    composed("B", """"b1": ${string()}"""),
                    composed(
                        "Old",
                        "",
                        extra = """"deprecated": true, "x-preferred": true,""",
                    ),
                )
            )
        assertEquals(setOf("A"), profile.getValue("components").jsonObject.keys)
    }

    @Test
    fun `a marked property keeps the required ones, id, accessibility and checks`() {
        val profile =
            profile(
                catalogOf(
                    composed(
                        "P",
                        """"req": ${string()}, "pick": ${string(marked)}, "other": ${string()}""",
                        """"req"""",
                        checkable = true,
                    ),
                    flat(
                        "F",
                        """"title": ${string()}, "subtitle": ${string(marked)}, "other": ${string()}""",
                        """"title"""",
                    ),
                )
            )
        assertEquals(
            setOf("component", "req", "pick", "id", "@accessibility", "@checks"),
            profile.propertyNames("P"),
        )
        assertEquals(
            setOf("component", "title", "subtitle", "id", "@accessibility"),
            profile.propertyNames("F"),
        )
    }

    @Test
    fun `an unmarked component keeps every own property beside one with a marked property`() {
        val profile =
            profile(
                catalogOf(
                    composed(
                        "P",
                        """"req": ${string()}, "pick": ${string(marked)}, "other": ${string()}""",
                        """"req"""",
                    ),
                    composed("U", """"u1": ${string()}, "u2": ${string()}"""),
                )
            )
        assertEquals(
            setOf("component", "u1", "u2", "id", "@accessibility"),
            profile.propertyNames("U"),
        )
        assertFalse("other" in profile.propertyNames("P"))
    }

    @Test
    fun `x-preferred appears nowhere in the profile`() {
        val profile =
            profile(
                catalogOf(
                    composed(
                        "P",
                        """"pick": ${string(marked)}""",
                        extra = """"x-preferred": true,""",
                    )
                )
            )
        assertFalse("x-preferred" in profile.toString())
        assertEquals(setOf("P"), profile.getValue("components").jsonObject.keys)
    }

    // --- T11: the annotation, end to end through KSP ---

    @Test
    fun `SduiPreferred is written to the catalog and selects the profile`() {
        val source =
            SourceFile.kotlin(
                "PreferredComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent
                import dev.fediim.anysdui.annotations.SduiDefault
                import dev.fediim.anysdui.annotations.SduiPreferred
                import dev.fediim.anysdui.annotations.SduiSchema

                object DsTheme

                @SduiPreferred
                @SduiComponent
                @Composable
                fun MyCard(
                    @SduiPreferred @SduiDefault("\"\"") title: String = "",
                    @SduiPreferred @SduiDefault("\"a\"") @SduiSchema("{\"type\": \"string\", \"enum\": [\"a\", \"b\"]}") mode: String = "a",
                    @SduiDefault("\"\"") other: String = "",
                ) {}

                @SduiComponent
                @Composable
                fun MyLabel(text: String) {}
                """
                    .trimIndent(),
            )
        val compilation = compile(source)
        val catalog =
            Json.parseToJsonElement(
                    compilation.kspSourcesDir
                        .walkTopDown()
                        .first { it.name == "catalog.json" }
                        .readText()
                )
                .jsonObject
        val card = catalog.at("components", "MyCard").jsonObject
        assertEquals(JsonPrimitive(true), card["x-preferred"])
        assertFalse("x-preferred" in catalog.at("components", "MyLabel").jsonObject)
        val properties =
            card.getValue("allOf").jsonArray.last().jsonObject.getValue("properties").jsonObject
        assertEquals(JsonPrimitive(true), properties.at("title", "x-preferred"))
        assertEquals(JsonPrimitive(true), properties.at("mode", "x-preferred"))
        assertFalse("x-preferred" in properties.getValue("other").jsonObject)
        val profile =
            Json.parseToJsonElement(
                    compilation.kspSourcesDir
                        .walkTopDown()
                        .first { it.name.endsWith(".generation-profile.json") }
                        .readText()
                )
                .jsonObject
        assertEquals(setOf("MyCard"), profile.getValue("components").jsonObject.keys)
        assertEquals(
            setOf("component", "title", "mode", "id", "@accessibility"),
            profile.propertyNames("MyCard"),
        )
    }

    @Test
    fun `the processor emits the profile file for a catalog`() {
        val source =
            SourceFile.kotlin(
                "MyComponents.kt",
                """
                package dev.fediim.anysdui.test

                import androidx.compose.runtime.Composable
                import dev.fediim.anysdui.annotations.SduiComponent

                object DsTheme

                @SduiComponent
                @Composable
                fun MyLabel(text: String) {}
                """
                    .trimIndent(),
            )
        val compilation = compile(source)
        val file =
            compilation.kspSourcesDir.walkTopDown().firstOrNull {
                it.name.endsWith(".generation-profile.json")
            }
        assertNotNull(file, "<slug>.generation-profile.json should be generated")
        val emitted = Json.parseToJsonElement(file.readText()).jsonObject
        assertEquals(JsonPrimitive(true), emitted["x-nonNormative"])
        val catalogFile =
            compilation.kspSourcesDir.walkTopDown().first { it.name == "catalog.json" }
        val catalogId = Json.parseToJsonElement(catalogFile.readText()).jsonObject["catalogId"]
        assertEquals(catalogId, emitted["catalogId"])
        assertTrue("MyLabel" in emitted.getValue("components").jsonObject)
    }

    @Test
    fun `a catalog leaf def named like a common type is refused`() {
        // #1567: a leaf `$defs` entry (like `Weight`) that shares a name with a common_types.json
        // definition would silently replace it in the profile.
        val defs = buildJsonObject {
            put("anyComponent", parse("""{"oneOf": []}"""))
            put("anyFunction", parse("""{"oneOf": []}"""))
            put("DynamicString", parse("""{"type": "number"}"""))
        }
        val clashing = JsonObject(catalog() + ("${'$'}defs" to defs))
        val message = assertFailsWith<IllegalStateException> { profile(clashing) }.message.orEmpty()
        assertTrue("DynamicString" in message, message)
        // A leaf with its own name is kept.
        val weight = buildJsonObject {
            put("anyComponent", parse("""{"oneOf": []}"""))
            put("anyFunction", parse("""{"oneOf": []}"""))
            put("Weight", parse("""{"type": "number"}"""))
        }
        profile(JsonObject(catalog() + ("${'$'}defs" to weight)))
    }
}
