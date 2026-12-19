package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.StructureCompiler
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class SurfaceNormalizerTest {
    private val catalogId = "urn:anysdui:test-m3:1.0"

    private val testCatalog: RcCatalog =
        RcCatalog.fromJson(
            Json.parseToJsonElement(
                """
                {
                  "catalogId": "$catalogId",
                  "protocolVersion": "1.0",
                  "${'$'}defs": {
                    "ModifierOps": {
                      "type": "array",
                      "items": {
                        "oneOf": [
                          {
                            "type": "object",
                            "additionalProperties": false,
                            "properties": {
                              "type": { "const": "padding" },
                              "all": { "type": "number" },
                              "start": { "type": "number" },
                              "end": { "type": "number" }
                            }
                          },
                          {
                            "type": "object",
                            "additionalProperties": false,
                            "properties": {
                              "type": { "const": "fillMaxWidth" },
                              "fraction": { "type": "number" }
                            }
                          },
                          {
                            "type": "object",
                            "additionalProperties": false,
                            "properties": {
                              "type": { "const": "weight" },
                              "weight": { "type": "number" },
                              "fill": { "type": "boolean" }
                            },
                            "required": ["weight"],
                            "x-requiresScope": ["ColumnScope", "RowScope"]
                          },
                          {
                            "type": "object",
                            "additionalProperties": false,
                            "properties": {
                              "type": { "const": "align" },
                              "alignment": { "type": "string", "enum": ["Center", "TopStart"] }
                            },
                            "required": ["alignment"],
                            "x-requiresScope": ["BoxScope"]
                          },
                          {
                            "type": "object",
                            "additionalProperties": false,
                            "properties": {
                              "type": { "const": "alignHorizontally" },
                              "alignment": { "type": "string", "enum": ["Start", "CenterHorizontally", "End"] }
                            },
                            "required": ["alignment"],
                            "x-requiresScope": ["ColumnScope"]
                          },
                          {
                            "type": "object",
                            "additionalProperties": false,
                            "properties": {
                              "type": { "const": "shadow" },
                              "elevation": {}
                            },
                            "required": ["elevation"]
                          },
                          {
                            "type": "object",
                            "additionalProperties": false,
                            "properties": {
                              "type": { "const": "size" },
                              "width": { "type": "number" },
                              "height": { "type": "number" }
                            }
                          },
                          {
                            "type": "object",
                            "additionalProperties": false,
                            "properties": {
                              "type": { "const": "scale" },
                              "scaleX": { "type": "number" },
                              "scaleY": { "type": "number" }
                            }
                          },
                          {
                            "type": "object",
                            "additionalProperties": false,
                            "properties": {
                              "type": { "const": "border" },
                              "width": { "type": "number" },
                              "color": { "type": "string" }
                            },
                            "required": ["width"]
                          },
                          {
                            "type": "object",
                            "additionalProperties": false,
                            "properties": {
                              "type": { "const": "alpha" },
                              "alpha": { "type": "number" }
                            },
                            "required": ["alpha"]
                          }
                        ]
                      }
                    }
                  },
                  "components": {
                    "Card": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "container" } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "Card" },
                        "child": { "${'$'}ref": "common_types.json#/${'$'}defs/Child" },
                        "modifier": { "${'$'}ref": "#/${'$'}defs/ModifierOps" }
                      },
                      "required": ["id", "component", "child"]
                    },
                    "M3OutlinedCard": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "container" } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "M3OutlinedCard" },
                        "content": { "${'$'}ref": "common_types.json#/${'$'}defs/ChildList", "x-scope": "ColumnScope" },
                        "modifier": { "${'$'}ref": "#/${'$'}defs/ModifierOps" }
                      },
                      "required": ["id", "component", "content"]
                    },
                    "Column": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "container" } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "Column" },
                        "children": { "${'$'}ref": "common_types.json#/${'$'}defs/ChildList", "x-scope": "ColumnScope" },
                        "align": { "type": "string", "enum": ["start", "center", "end"] },
                        "weight": { "type": "number", "x-requiresScope": ["ColumnScope", "RowScope"] },
                        "modifier": { "${'$'}ref": "#/${'$'}defs/ModifierOps" }
                      },
                      "required": ["id", "component", "children"]
                    },
                    "Row": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "container" } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "Row" },
                        "children": { "${'$'}ref": "common_types.json#/${'$'}defs/ChildList", "x-scope": "RowScope" },
                        "modifier": { "${'$'}ref": "#/${'$'}defs/ModifierOps" }
                      },
                      "required": ["id", "component", "children"]
                    },
                    "Text": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "display", "traits": ["plain_text"] } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "Text" },
                        "text": { "${'$'}ref": "common_types.json#/${'$'}defs/DynamicString" },
                        "maxLines": { "type": "integer" },
                        "variant": { "type": "string", "enum": ["body", "h1", "caption"] },
                        "modifier": { "${'$'}ref": "#/${'$'}defs/ModifierOps" }
                      },
                      "required": ["id", "component", "text"]
                    },
                    "Tabs": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "navigation" } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "Tabs" },
                        "tabs": {
                          "type": "array",
                          "items": {
                            "type": "object",
                            "properties": {
                              "title": { "${'$'}ref": "common_types.json#/${'$'}defs/DynamicString" },
                              "child": { "${'$'}ref": "common_types.json#/${'$'}defs/Child" }
                            },
                            "required": ["title", "child"]
                          }
                        }
                      },
                      "required": ["id", "component", "tabs"]
                    },
                    "Modal": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "overlay" } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "Modal" },
                        "trigger": { "${'$'}ref": "common_types.json#/${'$'}defs/Child" },
                        "content": { "${'$'}ref": "common_types.json#/${'$'}defs/Child" }
                      },
                      "required": ["id", "component"]
                    },
                    "List": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "container" } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "List" },
                        "direction": { "type": "string", "enum": ["vertical", "horizontal"] },
                        "children": { "${'$'}ref": "common_types.json#/${'$'}defs/ChildList" },
                        "modifier": { "${'$'}ref": "#/${'$'}defs/ModifierOps" }
                      },
                      "required": ["id", "component", "children"]
                    }
                  }
                }
                """
            ) as JsonObject
        )

    private val normalizer = SurfaceNormalizer(listOf(testCatalog))
    private val catalogValidator = CatalogValidator.fromJsonObject(testCatalog.toSchema())

    private fun obj(raw: String): JsonObject = Json.parseToJsonElement(raw) as JsonObject

    @Test
    fun `fixes 2015 Card to Column weight mismatch so raw fails and normalized passes STRICT and AgentMessageValidator`() {
        val rawComponents =
            listOf(
                obj("""{"id":"root","component":"Card","child":"form_column"}"""),
                obj(
                    """{"id":"form_column","component":"Column","weight":1,"modifier":[{"type":"weight","weight":1},{"type":"align","alignment":"Center"},{"type":"padding","value":"16dp"}],"children":["title"]}"""
                ),
                obj("""{"id":"title","component":"Text","text":"Profile"}"""),
            )
        val rawMessages =
            listOf(
                CreateSurface(surfaceId = "s1", catalogId = catalogId),
                UpdateComponents(surfaceId = "s1", components = rawComponents),
            )
        assertTrue(
            AgentMessageValidator(listOf(testCatalog)).validate(rawMessages).isNotEmpty(),
            "Raw Card -> Column(weight=1) must fail AgentMessageValidator",
        )

        val normalizedMessages =
            normalizer.normalizeMessages(rawMessages, defaultCatalogId = catalogId)
        val normalizedComponents = (normalizedMessages[1] as UpdateComponents).components
        val formCol = normalizedComponents.first {
            it["id"]?.jsonPrimitive?.content == "form_column"
        }
        assertFalse("weight" in formCol, "Out-of-scope weight must be stripped inside Card")
        val mods = formCol["modifier"]!!.jsonArray
        assertEquals(1, mods.size, "Only non-scoped padding modifier should remain")
        assertEquals("padding", mods[0].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals(JsonPrimitive(16), mods[0].jsonObject["all"])

        val treeErrors =
            catalogValidator.validateTree(normalizedComponents, "s1", ValidationMode.STRICT).errors
        assertTrue(treeErrors.isEmpty(), "Expected no STRICT errors, got: $treeErrors")
        val validatorErrors =
            AgentMessageValidator(listOf(testCatalog)).validate(normalizedMessages)
        assertTrue(validatorErrors.isEmpty(), "Expected no validator errors, got: $validatorErrors")
    }

    @Test
    fun `fixes 2015 M3OutlinedCard children alias to content so raw fails and normalized passes STRICT and AgentMessageValidator`() {
        val rawComponents =
            listOf(
                obj("""{"id":"root","component":"M3OutlinedCard","children":["t1"]}"""),
                obj("""{"id":"t1","component":"Text","text":"Hello"}"""),
            )
        val rawMessages =
            listOf(
                CreateSurface(surfaceId = "s1", catalogId = catalogId),
                UpdateComponents(surfaceId = "s1", components = rawComponents),
            )
        assertTrue(
            catalogValidator
                .validateTree(rawComponents, "s1", ValidationMode.STRICT)
                .errors
                .isNotEmpty(),
            "Raw M3OutlinedCard(children=[...]) must fail STRICT",
        )
        assertTrue(
            AgentMessageValidator(listOf(testCatalog)).validate(rawMessages).isNotEmpty(),
            "Raw M3OutlinedCard(children=[...]) must fail AgentMessageValidator",
        )

        val normalizedMessages =
            normalizer.normalizeMessages(rawMessages, defaultCatalogId = catalogId)
        val normalizedComponents = (normalizedMessages[1] as UpdateComponents).components
        val card = normalizedComponents.first { it["id"]?.jsonPrimitive?.content == "root" }
        assertTrue("content" in card && "children" !in card)
        val treeErrors =
            catalogValidator.validateTree(normalizedComponents, "s1", ValidationMode.STRICT).errors
        assertTrue(treeErrors.isEmpty(), "Expected no STRICT errors, got: $treeErrors")
        val validatorErrors =
            AgentMessageValidator(listOf(testCatalog)).validate(normalizedMessages)
        assertTrue(validatorErrors.isEmpty(), "Expected no validator errors, got: $validatorErrors")
    }

    @Test
    fun `strips unknown keys and invalid optional props while preserving directives and envelope keys`() {
        val raw =
            listOf(
                obj(
                    """
                    {
                      "id": "root",
                      "component": "Column",
                      "children": ["t1"],
                      "elevation": 8,
                      "align": "invalidAlignment",
                      "@metadata": {"source": "ai"},
                      "@accessibility": {"label": "Main"},
                      "@checks": [],
                      "${'$'}bind": "/root",
                      "${'$'}event": {"onTap": "go"}
                    }
                    """
                ),
                obj(
                    """
                    {
                      "id": "t1",
                      "component": "Text",
                      "text": {"@path": "/user/name"},
                      "maxLines": "not-an-int",
                      "variant": "H1",
                      "bogusProp": true,
                      "modifier": [{"type":"unknownOp"},{"type":"clickable"},{"type":"padding","all":8}]
                    }
                    """
                ),
            )

        val normalized = normalizer.normalizeComponents(raw, catalogId)
        val col = normalized[0]
        assertFalse("elevation" in col)
        assertFalse("align" in col)
        assertTrue("@metadata" in col)
        assertTrue("@accessibility" in col)
        assertTrue("@checks" in col)
        assertTrue("\$bind" in col)
        assertTrue("\$event" in col)

        val text = normalized[1]
        assertEquals(obj("""{"@path":"/user/name"}"""), text["text"])
        assertFalse("maxLines" in text)
        assertFalse("bogusProp" in text)
        assertEquals(JsonPrimitive("h1"), text["variant"])
        assertEquals(1, text["modifier"]!!.jsonArray.size)
        assertEquals(
            "padding",
            text["modifier"]!!.jsonArray[0].jsonObject["type"]?.jsonPrimitive?.content,
        )

        // Idempotent
        assertEquals(normalized, normalizer.normalizeComponents(normalized, catalogId))
    }

    @Test
    fun `prunes dangling primitive child IDs across slots while leaving inline JsonObject children intact`() {
        val raw =
            listOf(
                obj(
                    """{"id":"root","component":"Column","children":["tabs","modal","ghost_id"]}"""
                ),
                obj(
                    """{"id":"tabs","component":"Tabs","tabs":[{"title":"Valid","child":"t1"},{"title":"Broken","child":"missing_tab"}]}"""
                ),
                obj(
                    """{"id":"modal","component":"Modal","trigger":"t1","content":"missing_modal"}"""
                ),
                obj("""{"id":"t1","component":"Text","text":"Tab 1"}"""),
            )
        val normalized = normalizer.normalizeComponents(raw, catalogId)
        val root = normalized.first { it["id"]?.jsonPrimitive?.content == "root" }
        assertEquals(
            listOf("tabs", "modal"),
            root["children"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        val tabs = normalized.first { it["id"]?.jsonPrimitive?.content == "tabs" }
        assertEquals(1, tabs["tabs"]!!.jsonArray.size)
        val modal = normalized.first { it["id"]?.jsonPrimitive?.content == "modal" }
        assertEquals("t1", modal["trigger"]?.jsonPrimitive?.content)
        assertFalse("content" in modal)

        // Inline JsonObject child must stay untouched so #1081 still fails STRICT.
        val inlineRaw =
            listOf(
                obj(
                    """{"id":"root","component":"Column","children":[{"id":"g","component":"Text","text":"Hi"}]}"""
                )
            )
        val inlineNormalized = normalizer.normalizeComponents(inlineRaw, catalogId)
        assertTrue(inlineNormalized[0]["children"]!!.jsonArray[0] is JsonObject)
        assertTrue(
            catalogValidator
                .validateTree(inlineNormalized, "s1", ValidationMode.STRICT)
                .errors
                .isNotEmpty()
        )
    }

    @Test
    fun `synthesizes root for newly created two-message surface and skips standalone edit UpdateComponents`() {
        val twoMsg =
            listOf(
                CreateSurface(surfaceId = "s1", catalogId = catalogId),
                UpdateComponents(
                    surfaceId = "s1",
                    components =
                        listOf(
                            obj("""{"id":"header","component":"Text","text":"Title"}"""),
                            obj("""{"id":"body","component":"Text","text":"Body"}"""),
                        ),
                ),
            )
        val normTwo = normalizer.normalizeMessages(twoMsg, defaultCatalogId = catalogId)
        val comps = (normTwo[1] as UpdateComponents).components
        val root = comps.first { it["id"]?.jsonPrimitive?.content == "root" }
        assertEquals("Column", root["component"]?.jsonPrimitive?.content)
        assertEquals(
            listOf("header", "body"),
            root["children"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        val twoErrors = AgentMessageValidator(listOf(testCatalog)).validate(normTwo)
        assertTrue(twoErrors.isEmpty(), "Expected no validator errors, got: $twoErrors")

        // Standalone edit UpdateComponents without CreateSurface must NOT synthesize root.
        val editOnly =
            listOf(
                UpdateComponents(
                    surfaceId = "existing",
                    components =
                        listOf(obj("""{"id":"header","component":"Text","text":"Updated"}""")),
                )
            )
        val normEdit = normalizer.normalizeMessages(editOnly, defaultCatalogId = catalogId)
        val editComps = (normEdit[0] as UpdateComponents).components
        assertEquals(1, editComps.size)
        assertFalse(editComps.any { it["id"]?.jsonPrimitive?.content == "root" })
    }

    @Test
    fun `normalizeIr strips out-of-scope weight inside Card and keeps weight inside Row`() {
        val rawIr =
            obj(
                """
                {
                  "root": {
                    "id": "root",
                    "component": "Card",
                    "child": {
                      "id": "col",
                      "component": "Column",
                      "weight": 1,
                      "children": [
                        {
                          "id": "row",
                          "component": "Row",
                          "children": [
                            {
                              "id": "inner_col",
                              "component": "Column",
                              "weight": 2,
                              "modifier": [{"type": "weight", "weight": 2}],
                              "children": []
                            }
                          ]
                        }
                      ]
                    }
                  }
                }
                """
            )
        val norm = normalizer.normalizeIr(rawIr, catalogId)
        val col = norm["root"]!!.jsonObject["child"]!!.jsonObject
        assertFalse("weight" in col, "Column inside Card must lose weight")
        val innerCol =
            col["children"]!!.jsonArray[0].jsonObject["children"]!!.jsonArray[0].jsonObject
        assertEquals(JsonPrimitive(2), innerCol["weight"], "Column inside Row must keep weight")
        assertEquals(1, innerCol["modifier"]!!.jsonArray.size)
        // Idempotent
        assertEquals(norm, normalizer.normalizeIr(norm, catalogId))
    }

    @Test
    fun `respects maxComponentsPerSurface bound`() {
        val smallNormalizer =
            SurfaceNormalizer(
                listOf(testCatalog),
                limits = AgentLimits(maxComponentsPerSurface = 1),
            )
        val two =
            listOf(
                obj("""{"id":"a","component":"Text","text":"A","bogus":1}"""),
                obj("""{"id":"b","component":"Text","text":"B","bogus":2}"""),
            )
        assertEquals(two, smallNormalizer.normalizeComponents(two, catalogId))
    }

    @Test
    fun `preserves token shadow ElevationRef, strips malformed modifier numerics and out-of-range alpha`() {
        val raw =
            listOf(
                obj(
                    """
                    {
                      "id": "root",
                      "component": "Text",
                      "text": {"@call": "formatString", "args": {"value": "Hi"}},
                      "modifier": [
                        {"type": "shadow", "elevation": {"type": "elevation", "value": "level2"}},
                        {"type": "shadow", "elevation": "4dp"},
                        {"type": "size", "width": "bad"},
                        {"type": "fillMaxWidth", "fraction": "bad"},
                        {"type": "scale", "scaleX": "bad"},
                        {"type": "border", "width": "bad", "color": "#000000"},
                        {"type": "alpha", "alpha": 1.5},
                        {"type": "alpha", "alpha": 0.5}
                      ]
                    }
                    """
                )
            )
        val normalized = normalizer.normalizeComponents(raw, catalogId)
        val text = normalized.single()
        assertEquals(
            obj("""{"@call":"formatString","args":{"value":"Hi"}}"""),
            text["text"],
        )
        val mods = text["modifier"]!!.jsonArray
        assertEquals(
            listOf("shadow", "shadow", "fillMaxWidth", "alpha"),
            mods.map { it.jsonObject["type"]!!.jsonPrimitive.content },
        )
        assertEquals(
            obj("""{"type":"elevation","value":"level2"}"""),
            mods[0].jsonObject["elevation"],
        )
        assertEquals(JsonPrimitive(4), mods[1].jsonObject["elevation"])
        assertEquals(setOf("type"), mods[2].jsonObject.keys)
        assertEquals(JsonPrimitive(0.5), mods[3].jsonObject["alpha"])
    }

    @Test
    fun `respects maxJsonDepth bound on deeply nested Structure IR`() {
        val shallowNormalizer =
            SurfaceNormalizer(listOf(testCatalog), limits = AgentLimits(maxJsonDepth = 3))
        val deepIr =
            obj(
                """
                {
                  "root": {
                    "id": "root",
                    "component": "Card",
                    "child": {
                      "id": "c1",
                      "component": "Card",
                      "child": {
                        "id": "c2",
                        "component": "Card",
                        "child": {
                          "id": "deep_txt",
                          "component": "Text",
                          "title": "ShouldStayUntouchedBeyondDepth3"
                        }
                      }
                    }
                  }
                }
                """
            )
        val normalized = shallowNormalizer.normalizeIr(deepIr, catalogId)
        val deepTxt =
            normalized["root"]!!
                .jsonObject["child"]!!
                .jsonObject["child"]!!
                .jsonObject["child"]!!
                .jsonObject
        assertEquals(JsonPrimitive("ShouldStayUntouchedBeyondDepth3"), deepTxt["title"])
        assertFalse("text" in deepTxt)
    }

    @Test
    fun `normalizeIr keeps all three ChildList template shapes intact with idempotent inner cleanup and alias remap`() {
        val templateIr =
            obj(
                """
                {
                  "surfaceId": "s1",
                  "catalogId": "$catalogId",
                  "root": {
                    "id": "root",
                    "component": "Column",
                    "children": [
                      {
                        "id": "list_tpl",
                        "component": "List",
                        "child": {
                          "path": "/items/a",
                          "template": {
                            "component": "Text",
                            "title": "AliasText",
                            "variant": "CAPTION",
                            "bogus": true,
                            "modifier": [{"type": "padding", "value": "8dp"}]
                          }
                        }
                      },
                      {
                        "id": "list_cid_obj",
                        "component": "List",
                        "children": {
                          "path": "/items/b",
                          "componentId": {
                            "component": "Text",
                            "title": "InlineComponentIdText",
                            "variant": "H1"
                          }
                        }
                      }
                    ]
                  }
                }
                """
            )
        val norm = normalizer.normalizeIr(templateIr, catalogId)
        assertEquals(
            norm,
            normalizer.normalizeIr(norm, catalogId),
            "normalizeIr must be idempotent",
        )

        val cols = norm["root"]!!.jsonObject["children"]!!.jsonArray
        val listTpl = cols[0].jsonObject
        assertFalse("child" in listTpl, "child alias must remap to children on List")
        val tplWrapper = listTpl["children"]!!.jsonObject
        assertEquals(JsonPrimitive("/items/a"), tplWrapper["path"])
        val tplInner = tplWrapper["template"]!!.jsonObject
        assertEquals(JsonPrimitive("AliasText"), tplInner["text"])
        assertFalse("title" in tplInner)
        assertFalse("bogus" in tplInner)
        assertEquals(JsonPrimitive("caption"), tplInner["variant"])
        assertEquals(JsonPrimitive(8), tplInner["modifier"]!!.jsonArray[0].jsonObject["all"])

        val listCidObj = cols[1].jsonObject
        val cidWrapper = listCidObj["children"]!!.jsonObject
        assertEquals(JsonPrimitive("/items/b"), cidWrapper["path"])
        val cidInner = cidWrapper["componentId"]!!.jsonObject
        assertEquals(JsonPrimitive("InlineComponentIdText"), cidInner["text"])
        assertEquals(JsonPrimitive("h1"), cidInner["variant"])

        val compiler = StructureCompiler(listOf(testCatalog))
        val compiledNorm = compiler.compile(norm)
        assertTrue(compiledNorm.messages.isNotEmpty())

        // EDIT-mode template shape {"path": ..., "componentId": "<id>"} in upsert survives intact.
        val editIr =
            obj(
                """
                {
                  "surfaceId": "s1",
                  "upsert": [
                    {
                      "id": "list_edit",
                      "component": "List",
                      "child": {
                        "path": "/items/c",
                        "componentId": "row_tpl"
                      }
                    }
                  ]
                }
                """
            )
        val normEdit = normalizer.normalizeIr(editIr, catalogId)
        assertEquals(normEdit, normalizer.normalizeIr(normEdit, catalogId))
        val editList = normEdit["upsert"]!!.jsonArray[0].jsonObject
        val editTpl = editList["children"]!!.jsonObject
        assertEquals(JsonPrimitive("/items/c"), editTpl["path"])
        assertEquals(JsonPrimitive("row_tpl"), editTpl["componentId"])
    }

    @Test
    fun `normalizeIr propagates parent slot scope into template objects and strips out-of-scope weight`() {
        val scopedIr =
            obj(
                """
                {
                  "root": {
                    "id": "root",
                    "component": "Column",
                    "children": [
                      {
                        "id": "row_tpl_host",
                        "component": "Row",
                        "children": {
                          "path": "/rowItems",
                          "template": {
                            "id": "row_child",
                            "component": "Column",
                            "weight": 2,
                            "modifier": [{"type": "weight", "weight": 2}],
                            "children": []
                          }
                        }
                      },
                      {
                        "id": "list_tpl_host",
                        "component": "List",
                        "children": {
                          "path": "/listItems",
                          "template": {
                            "id": "list_child",
                            "component": "Column",
                            "weight": 2,
                            "modifier": [{"type": "weight", "weight": 2}, {"type": "padding", "all": 4}],
                            "children": []
                          }
                        }
                      }
                    ]
                  }
                }
                """
            )
        val norm = normalizer.normalizeIr(scopedIr, catalogId)
        val children = norm["root"]!!.jsonObject["children"]!!.jsonArray

        val rowChild = children[0].jsonObject["children"]!!.jsonObject["template"]!!.jsonObject
        assertEquals(
            JsonPrimitive(2),
            rowChild["weight"],
            "weight must survive inside Row template",
        )
        assertEquals(1, rowChild["modifier"]!!.jsonArray.size)

        val listChild = children[1].jsonObject["children"]!!.jsonObject["template"]!!.jsonObject
        assertFalse(
            "weight" in listChild,
            "out-of-scope weight must be stripped inside List template",
        )
        val mods = listChild["modifier"]!!.jsonArray
        assertEquals(1, mods.size)
        assertEquals("padding", mods[0].jsonObject["type"]?.jsonPrimitive?.content)
    }

    @Test
    fun `normalizeIr enforces maxJsonDepth inside templates and excludes objects declaring component`() {
        val shallowNormalizer =
            SurfaceNormalizer(listOf(testCatalog), limits = AgentLimits(maxJsonDepth = 3))
        val deepTemplateIr =
            obj(
                """
                {
                  "root": {
                    "id": "root",
                    "component": "List",
                    "children": {
                      "path": "/deep",
                      "template": {
                        "id": "card_depth_3",
                        "component": "Card",
                        "child": {
                          "id": "text_depth_4",
                          "component": "Text",
                          "title": "BeyondMaxDepth3"
                        }
                      }
                    }
                  }
                }
                """
            )
        val normDeep = shallowNormalizer.normalizeIr(deepTemplateIr, catalogId)
        val deepCard =
            normDeep["root"]!!.jsonObject["children"]!!.jsonObject["template"]!!.jsonObject
        val deepText = deepCard["child"]!!.jsonObject
        assertEquals(JsonPrimitive("BeyondMaxDepth3"), deepText["title"])
        assertFalse("text" in deepText)

        // An object declaring "component" must NOT be mistaken for a template wrapper.
        val componentWithPathIr =
            obj(
                """
                {
                  "root": {
                    "id": "root",
                    "component": "List",
                    "children": {
                      "id": "not_a_template",
                      "component": "Text",
                      "path": "/items",
                      "template": {"nested": true},
                      "text": "DirectChild"
                    }
                  }
                }
                """
            )
        val normNonTpl = normalizer.normalizeIr(componentWithPathIr, catalogId)
        val wrapped = normNonTpl["root"]!!.jsonObject["children"]!!.jsonArray
        assertEquals(1, wrapped.size)
        assertEquals(JsonPrimitive("DirectChild"), wrapped[0].jsonObject["text"])

        // Flat-mode template object remains valid and inline JsonObject rejection stays
        // intact.
        val flatTemplate =
            listOf(
                obj(
                    """{"id":"root","component":"List","children":{"path":"/items","componentId":"row_t"}}"""
                ),
                obj("""{"id":"row_t","component":"Text","text":"Row"}"""),
            )
        val normFlatTpl = normalizer.normalizeComponents(flatTemplate, catalogId)
        assertTrue(normFlatTpl[0]["children"] is JsonObject)
        assertTrue(
            catalogValidator.validateTree(normFlatTpl, "s1", ValidationMode.STRICT).errors.isEmpty()
        )
    }

    // --- #2153 (REL2-03): Row flexible weight injection and deep non-scrollable root parity ---

    private val foundationStyleCatalogId = "urn:anysdui:test-foundation:1.0"

    private val foundationStyleCatalog: RcCatalog =
        RcCatalog.fromJson(
            Json.parseToJsonElement(
                """
                {
                  "catalogId": "$foundationStyleCatalogId",
                  "protocolVersion": "1.0",
                  "components": {
                    "Column": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "container", "traits": ["has_children"] } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "Column" },
                        "children": { "${'$'}ref": "common_types.json#/${'$'}defs/ChildList", "x-scope": "ColumnScope" },
                        "weight": { "type": "number", "x-requiresScope": ["ColumnScope", "RowScope"] }
                      },
                      "required": ["id", "component", "children"]
                    },
                    "Row": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "container", "traits": ["has_children"] } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "Row" },
                        "children": { "${'$'}ref": "common_types.json#/${'$'}defs/ChildList", "x-scope": "RowScope" },
                        "weight": { "type": "number", "x-requiresScope": ["ColumnScope", "RowScope"] }
                      },
                      "required": ["id", "component", "children"]
                    },
                    "List": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "container", "traits": ["has_children", "scrollable"] } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "List" },
                        "direction": { "type": "string", "enum": ["vertical", "horizontal"] },
                        "children": { "${'$'}ref": "common_types.json#/${'$'}defs/ChildList" }
                      },
                      "required": ["id", "component", "children"]
                    },
                    "Text": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "display", "traits": ["plain_text"] } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "Text" },
                        "text": { "${'$'}ref": "common_types.json#/${'$'}defs/DynamicString" },
                        "weight": { "type": "number", "x-requiresScope": ["ColumnScope", "RowScope"] }
                      },
                      "required": ["id", "component", "text"]
                    },
                    "TextField": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "input", "traits": ["interactive", "text_input"] } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "TextField" },
                        "label": { "${'$'}ref": "common_types.json#/${'$'}defs/DynamicString" },
                        "value": { "${'$'}ref": "common_types.json#/${'$'}defs/DynamicString" },
                        "weight": { "type": "number", "x-requiresScope": ["ColumnScope", "RowScope"] }
                      },
                      "required": ["id", "component", "label"]
                    },
                    "Scaffold": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "container", "traits": ["bounded_height", "has_children"] } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "Scaffold" },
                        "content": { "${'$'}ref": "common_types.json#/${'$'}defs/Child", "x-scope": "ColumnScope" }
                      },
                      "required": ["id", "component", "content"]
                    }
                  }
                }
                """
            ) as JsonObject
        )

    private val customNoWeightCatalogId = "urn:anysdui:test-cupertino-like:1.0"

    private val customNoWeightCatalog: RcCatalog =
        RcCatalog.fromJson(
            Json.parseToJsonElement(
                """
                {
                  "catalogId": "$customNoWeightCatalogId",
                  "protocolVersion": "1.0",
                  "components": {
                    "Column": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "container", "traits": ["has_children"] } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "Column" },
                        "children": { "${'$'}ref": "common_types.json#/${'$'}defs/ChildList", "x-scope": "ColumnScope" }
                      },
                      "required": ["id", "component", "children"]
                    },
                    "Row": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "container", "traits": ["has_children"] } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "Row" },
                        "children": { "${'$'}ref": "common_types.json#/${'$'}defs/ChildList", "x-scope": "RowScope" }
                      },
                      "required": ["id", "component", "children"]
                    },
                    "CupertinoLabel": {
                      "type": "object",
                      "metadata": { "extensions": { "anysdui_ontology": { "role": "display", "traits": ["plain_text"] } } },
                      "properties": {
                        "id": { "type": "string" },
                        "component": { "const": "CupertinoLabel" },
                        "text": { "${'$'}ref": "common_types.json#/${'$'}defs/DynamicString" }
                      },
                      "required": ["id", "component", "text"]
                    }
                  }
                }
                """
            ) as JsonObject
        )

    @Test
    fun `normalizeComponents and normalizeMessages inject top-level weight on Foundation Row children`() {
        val norm = SurfaceNormalizer(listOf(foundationStyleCatalog))
        val validator = CatalogValidator.fromJsonObject(foundationStyleCatalog.toSchema())
        val raw =
            listOf(
                obj("""{"id":"root","component":"Row","children":["label","field"]}"""),
                obj("""{"id":"label","component":"Text","text":"Email"}"""),
                obj(
                    """{"id":"field","component":"TextField","label":"Address","value":{"@path":"/email"}}"""
                ),
            )

        val fixed = norm.normalizeComponents(raw, foundationStyleCatalogId)
        val byId = fixed.associateBy { it["id"]!!.jsonPrimitive.content }
        assertEquals(JsonPrimitive(1), byId.getValue("label")["weight"])
        assertEquals(JsonPrimitive(1), byId.getValue("field")["weight"])
        assertEquals(fixed, norm.normalizeComponents(fixed, foundationStyleCatalogId))
        assertTrue(
            validator.validateTree(fixed, "s1", ValidationMode.STRICT).errors.isEmpty(),
            "Foundation weighted Row must pass STRICT",
        )

        val msgs =
            listOf(
                CreateSurface(
                    surfaceId = "s1",
                    catalogId = foundationStyleCatalogId,
                    components = raw,
                )
            )
        val fixedMsgs = norm.normalizeMessages(msgs, foundationStyleCatalogId)
        val agentValidator = AgentMessageValidator(listOf(foundationStyleCatalog))
        assertEquals(emptyList(), agentValidator.validate(fixedMsgs))
        assertTrue(
            agentValidator.advisories.none { it.code == SurfaceLinter.ROW_MISSING_WEIGHT },
            "No ROW_MISSING_WEIGHT advisory expected after normalization: ${agentValidator.advisories}",
        )
        assertEquals(fixedMsgs, norm.normalizeMessages(fixedMsgs, foundationStyleCatalogId))
    }

    @Test
    fun `normalizeComponents injects modifier weight on Material3 Row children and preserves existing modifiers and explicit weights`() {
        val raw =
            listOf(
                obj("""{"id":"root","component":"Row","children":["t1","t2","t3","fixed"]}"""),
                obj(
                    """{"id":"t1","component":"Text","text":"Left","modifier":[{"type":"padding","all":8}]}"""
                ),
                obj("""{"id":"t2","component":"Text","text":"Middle"}"""),
                obj(
                    """{"id":"t3","component":"Text","text":"Weighted","modifier":[{"type":"weight","weight":2}]}"""
                ),
                obj(
                    """{"id":"fixed","component":"Text","text":"Fixed","modifier":[{"type":"size","width":80}]}"""
                ),
            )
        val fixed = normalizer.normalizeComponents(raw, catalogId)
        val byId = fixed.associateBy { it["id"]!!.jsonPrimitive.content }

        val t1Mods = byId.getValue("t1")["modifier"]!!.jsonArray
        assertEquals(2, t1Mods.size)
        assertEquals("padding", t1Mods[0].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("weight", t1Mods[1].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals(JsonPrimitive(1), t1Mods[1].jsonObject["weight"])

        val t2Mods = byId.getValue("t2")["modifier"]!!.jsonArray
        assertEquals(1, t2Mods.size)
        assertEquals("weight", t2Mods[0].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals(JsonPrimitive(1), t2Mods[0].jsonObject["weight"])

        // Existing explicit weight=2 and fixed-width child remain untouched.
        val t3Mods = byId.getValue("t3")["modifier"]!!.jsonArray
        assertEquals(1, t3Mods.size)
        assertEquals(JsonPrimitive(2), t3Mods[0].jsonObject["weight"])
        val fixedMods = byId.getValue("fixed")["modifier"]!!.jsonArray
        assertEquals(1, fixedMods.size)
        assertEquals("size", fixedMods[0].jsonObject["type"]?.jsonPrimitive?.content)

        assertEquals(fixed, normalizer.normalizeComponents(fixed, catalogId))
        assertTrue(
            catalogValidator.validateTree(fixed, "s1", ValidationMode.STRICT).errors.isEmpty()
        )
        val singleChildRow =
            listOf(
                obj("""{"id":"root","component":"Row","children":["only"]}"""),
                obj("""{"id":"only","component":"Text","text":"Solo"}"""),
            )
        val singleFixed = normalizer.normalizeComponents(singleChildRow, catalogId)
        assertFalse("modifier" in singleFixed[1])
    }

    @Test
    fun `normalizeComponents skips Row weight injection when component supports neither weight prop nor modifier`() {
        val norm = SurfaceNormalizer(listOf(customNoWeightCatalog))
        val validator = CatalogValidator.fromJsonObject(customNoWeightCatalog.toSchema())
        val raw =
            listOf(
                obj("""{"id":"root","component":"Row","children":["a","b"]}"""),
                obj("""{"id":"a","component":"CupertinoLabel","text":"First"}"""),
                obj("""{"id":"b","component":"CupertinoLabel","text":"Second"}"""),
            )
        val fixed = norm.normalizeComponents(raw, customNoWeightCatalogId)
        assertEquals(raw, fixed)
        assertTrue(validator.validateTree(fixed, "s1", ValidationMode.STRICT).errors.isEmpty())
    }

    @Test
    fun `deep non-scrollable root Column wraps in scrollable List preserving ColumnScope and STRICT validity`() {
        val norm = SurfaceNormalizer(listOf(foundationStyleCatalog))
        val validator = CatalogValidator.fromJsonObject(foundationStyleCatalog.toSchema())
        val childIds = (1..8).map { "t$it" }
        val rawComponents = buildList {
            add(
                obj(
                    """{"id":"root","component":"Column","children":[${childIds.joinToString(",") { "\"$it\"" }}]}"""
                )
            )
            add(obj("""{"id":"t1","component":"Text","text":"Weighted item","weight":1}"""))
            for (i in 2..8) {
                add(obj("""{"id":"t$i","component":"Text","text":"Item $i"}"""))
            }
        }

        val fixed = norm.normalizeComponents(rawComponents, foundationStyleCatalogId)
        assertEquals(rawComponents.size + 1, fixed.size)
        val newRoot = fixed.first { it["id"]?.jsonPrimitive?.content == "root" }
        assertEquals("List", newRoot["component"]?.jsonPrimitive?.content)
        assertEquals(
            listOf("root_content"),
            newRoot["children"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        val innerCol = fixed.first { it["id"]?.jsonPrimitive?.content == "root_content" }
        assertEquals("Column", innerCol["component"]?.jsonPrimitive?.content)
        val t1 = fixed.first { it["id"]?.jsonPrimitive?.content == "t1" }
        assertEquals(JsonPrimitive(1), t1["weight"])
        assertEquals(fixed, norm.normalizeComponents(fixed, foundationStyleCatalogId))
        assertTrue(validator.validateTree(fixed, "s1", ValidationMode.STRICT).errors.isEmpty())

        val agentValidator = AgentMessageValidator(listOf(foundationStyleCatalog))
        val msgs =
            norm.normalizeMessages(
                listOf(
                    CreateSurface(
                        surfaceId = "s1",
                        catalogId = foundationStyleCatalogId,
                        components = rawComponents.drop(1),
                    ),
                    UpdateComponents(surfaceId = "s1", components = listOf(rawComponents.first())),
                ),
                foundationStyleCatalogId,
            )
        assertEquals(emptyList(), agentValidator.validate(msgs))
        assertTrue(
            agentValidator.advisories.none { it.code == SurfaceLinter.DEEP_NON_SCROLLABLE },
            "No DEEP_NON_SCROLLABLE advisory expected: ${agentValidator.advisories}",
        )
        assertEquals(msgs, norm.normalizeMessages(msgs, foundationStyleCatalogId))

        // CreateSurface without inline components followed by UpdateComponents holding the full
        // tree.
        val splitValidator = AgentMessageValidator(listOf(foundationStyleCatalog))
        val splitMsgs =
            norm.normalizeMessages(
                listOf(
                    CreateSurface(surfaceId = "s2", catalogId = foundationStyleCatalogId),
                    UpdateComponents(surfaceId = "s2", components = rawComponents),
                ),
                foundationStyleCatalogId,
            )
        assertEquals(emptyList(), splitValidator.validate(splitMsgs))
        assertTrue(
            splitValidator.advisories.none { it.code == SurfaceLinter.DEEP_NON_SCROLLABLE },
            "No DEEP_NON_SCROLLABLE advisory expected: ${splitValidator.advisories}",
        )

        // Standalone edits (no CreateSurface) and synthesizeRoot=false are never wrapped.
        val editMsgs = listOf(UpdateComponents(surfaceId = "s1", components = rawComponents))
        val normEdit = norm.normalizeMessages(editMsgs, foundationStyleCatalogId)
        assertEquals(
            "Column",
            (normEdit[0] as UpdateComponents).components[0]["component"]?.jsonPrimitive?.content,
        )
        val noSynth =
            norm.normalizeComponents(
                rawComponents,
                foundationStyleCatalogId,
                synthesizeRoot = false,
            )
        assertEquals("Column", noSynth[0]["component"]?.jsonPrimitive?.content)

        // Respects maxComponentsPerSurface cap.
        val cappedNorm =
            SurfaceNormalizer(
                listOf(foundationStyleCatalog),
                limits = AgentLimits(maxComponentsPerSurface = rawComponents.size),
            )
        val capped = cappedNorm.normalizeComponents(rawComponents, foundationStyleCatalogId)
        assertEquals("Column", capped[0]["component"]?.jsonPrimitive?.content)
    }

    @Test
    fun `deep non-scrollable root wrapping handles depth-5 columns, peer-catalog List, and skips bounded_height Scaffold`() {
        val norm = SurfaceNormalizer(listOf(foundationStyleCatalog))
        val validator = CatalogValidator.fromJsonObject(foundationStyleCatalog.toSchema())
        val nested =
            listOf(
                obj("""{"id":"root","component":"Column","children":["c2"]}"""),
                obj("""{"id":"c2","component":"Column","children":["c3"]}"""),
                obj("""{"id":"c3","component":"Column","children":["c4"]}"""),
                obj("""{"id":"c4","component":"Column","children":["c5"]}"""),
                obj("""{"id":"c5","component":"Column","children":["leaf"]}"""),
                obj("""{"id":"leaf","component":"Text","text":"Deep"}"""),
            )
        val wrappedNested = norm.normalizeComponents(nested, foundationStyleCatalogId)
        assertEquals(
            "List",
            wrappedNested
                .first { it["id"]?.jsonPrimitive?.content == "root" }["component"]
                ?.jsonPrimitive
                ?.content,
        )
        assertTrue(
            validator.validateTree(wrappedNested, "s1", ValidationMode.STRICT).errors.isEmpty()
        )

        // bounded_height root (Scaffold) must never be wrapped in List.
        val scaffoldDeep =
            listOf(
                obj("""{"id":"root","component":"Scaffold","content":"c1"}"""),
                obj(
                    """{"id":"c1","component":"Column","children":["t1","t2","t3","t4","t5","t6","t7","t8"]}"""
                ),
            ) + (1..8).map { obj("""{"id":"t$it","component":"Text","text":"Item $it"}""") }
        val fixedScaffold = norm.normalizeComponents(scaffoldDeep, foundationStyleCatalogId)
        assertEquals(
            "Scaffold",
            fixedScaffold
                .first { it["id"]?.jsonPrimitive?.content == "root" }["component"]
                ?.jsonPrimitive
                ?.content,
        )

        // Peer-catalog List receives explicit @catalogId so STRICT multi-catalog validation passes.
        val peerNorm = SurfaceNormalizer(listOf(customNoWeightCatalog, foundationStyleCatalog))
        val peerRaw =
            listOf(
                obj(
                    """{"id":"root","component":"Column","children":["t1","t2","t3","t4","t5","t6","t7","t8"]}"""
                )
            ) +
                (1..8).map {
                    obj("""{"id":"t$it","component":"CupertinoLabel","text":"Item $it"}""")
                }
        val peerMsgs =
            peerNorm.normalizeMessages(
                listOf(
                    CreateSurface(
                        surfaceId = "s1",
                        catalogId = customNoWeightCatalogId,
                        components = peerRaw,
                    )
                ),
                customNoWeightCatalogId,
            )
        val peerRoot =
            (peerMsgs[0] as CreateSurface).components!!.first {
                it["id"]?.jsonPrimitive?.content == "root"
            }
        assertEquals("List", peerRoot["component"]?.jsonPrimitive?.content)
        assertEquals(foundationStyleCatalogId, peerRoot["@catalogId"]?.jsonPrimitive?.content)
        val multiValidator =
            AgentMessageValidator(listOf(customNoWeightCatalog, foundationStyleCatalog))
        assertEquals(emptyList(), multiValidator.validate(peerMsgs))
    }

    @Test
    fun `skips Row weight on shared non-RowScope child, strips scoped props on wrapped root, wraps ChildList template Column, and skips cyclic root`() {
        // 1. Child shared between Row (RowScope) and Card (unscoped) must NOT get weight injected,
        //    otherwise AgentMessageValidator refuses the surface with SCOPE_MISMATCH.
        val sharedRaw =
            listOf(
                obj("""{"id":"root","component":"Column","children":["row1","card1"]}"""),
                obj("""{"id":"row1","component":"Row","children":["shared_txt","other_txt"]}"""),
                obj("""{"id":"card1","component":"Card","child":"shared_txt"}"""),
                obj("""{"id":"shared_txt","component":"Text","text":"Shared"}"""),
                obj("""{"id":"other_txt","component":"Text","text":"Other"}"""),
            )
        val sharedFixed = normalizer.normalizeComponents(sharedRaw, catalogId)
        val sharedById = sharedFixed.associateBy { it["id"]!!.jsonPrimitive.content }
        assertFalse("modifier" in sharedById.getValue("shared_txt"))
        assertTrue(
            sharedById.getValue("other_txt")["modifier"]!!.jsonArray.any {
                it.jsonObject["type"]?.jsonPrimitive?.content == "weight"
            }
        )
        val sharedValidator = AgentMessageValidator(listOf(testCatalog))
        assertEquals(
            emptyList(),
            sharedValidator.validate(
                listOf(
                    CreateSurface(
                        surfaceId = "s_shared",
                        catalogId = catalogId,
                        components = sharedFixed,
                    )
                )
            ),
        )
        assertEquals(sharedFixed, normalizer.normalizeComponents(sharedFixed, catalogId))

        // 2. Deep non-scrollable root carrying stale top-level `weight` is stripped when wrapped
        //    under unscoped List so the result is STRICT-valid and strictly idempotent.
        val norm = SurfaceNormalizer(listOf(foundationStyleCatalog))
        val childIds = (1..8).map { "i$it" }
        val weightedRootRaw =
            listOf(
                obj(
                    """{"id":"root","component":"Column","weight":1,"children":[${childIds.joinToString(",") { "\"$it\"" }}]}"""
                )
            ) + (1..8).map { obj("""{"id":"i$it","component":"Text","text":"Item $it"}""") }
        val wrappedWeighted = norm.normalizeComponents(weightedRootRaw, foundationStyleCatalogId)
        val innerContent = wrappedWeighted.first {
            it["id"]?.jsonPrimitive?.content == "root_content"
        }
        assertFalse("weight" in innerContent, "Wrapped root_content must not retain stale weight")
        assertEquals(
            wrappedWeighted,
            norm.normalizeComponents(wrappedWeighted, foundationStyleCatalogId),
        )
        val weightedValidator = AgentMessageValidator(listOf(foundationStyleCatalog))
        assertEquals(
            emptyList(),
            weightedValidator.validate(
                listOf(
                    CreateSurface(
                        surfaceId = "s_wrapped",
                        catalogId = foundationStyleCatalogId,
                        components = wrappedWeighted,
                    )
                )
            ),
        )

        // 3. Non-scrollable Column root holding a ChildList template wraps in scrollable List.
        val templateColRaw =
            listOf(
                obj(
                    """{"id":"root","component":"Column","children":{"path":"/items","componentId":"row_item"}}"""
                ),
                obj("""{"id":"row_item","component":"Text","text":"Item"}"""),
            )
        val wrappedTemplate = norm.normalizeComponents(templateColRaw, foundationStyleCatalogId)
        assertEquals(
            "List",
            wrappedTemplate
                .first { it["id"]?.jsonPrimitive?.content == "root" }["component"]
                ?.jsonPrimitive
                ?.content,
        )
        assertEquals(
            wrappedTemplate,
            norm.normalizeComponents(wrappedTemplate, foundationStyleCatalogId),
        )
        val tplValidator = AgentMessageValidator(listOf(foundationStyleCatalog))
        assertEquals(
            emptyList(),
            tplValidator.validate(
                listOf(
                    CreateSurface(
                        surfaceId = "s_tpl",
                        catalogId = foundationStyleCatalogId,
                        components = wrappedTemplate,
                    )
                )
            ),
        )

        // 4. Cyclic / referenced "root" and duplicate "root" are never wrapped (left intact for
        //    STRICT validation to report).
        val cyclicRaw =
            listOf(
                obj(
                    """{"id":"root","component":"Column","children":["c1","t2","t3","t4","t5","t6","t7","t8"]}"""
                ),
                obj("""{"id":"c1","component":"Column","children":["root"]}"""),
            ) + (2..8).map { obj("""{"id":"t$it","component":"Text","text":"Item $it"}""") }
        val cyclicFixed = norm.normalizeComponents(cyclicRaw, foundationStyleCatalogId)
        assertEquals(
            "Column",
            cyclicFixed
                .first { it["id"]?.jsonPrimitive?.content == "root" }["component"]
                ?.jsonPrimitive
                ?.content,
        )

        val dupRootRaw =
            listOf(
                obj(
                    """{"id":"root","component":"Column","children":["t1","t2","t3","t4","t5","t6","t7","t8"]}"""
                ),
                obj("""{"id":"root","component":"Column","children":["t1"]}"""),
            ) + (1..8).map { obj("""{"id":"t$it","component":"Text","text":"Item $it"}""") }
        val dupRootFixed = norm.normalizeComponents(dupRootRaw, foundationStyleCatalogId)
        assertEquals(
            2,
            dupRootFixed.count { it["id"]?.jsonPrimitive?.content == "root" },
        )
    }
}
