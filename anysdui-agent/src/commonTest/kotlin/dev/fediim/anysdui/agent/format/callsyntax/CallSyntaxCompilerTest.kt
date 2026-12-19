package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.StructureCompileException
import dev.fediim.anysdui.agent.format.directjson.protocolReferencedDocuments
import dev.fediim.anysdui.agent.validation.ModelErrorKind
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

private val compilerTestExtDocs: Map<String, JsonObject> =
    protocolReferencedDocuments +
        mapOf(
            "anysdui_types.test.json" to
                (Json.parseToJsonElement(
                    """
                    {
                      "${'$'}defs": {
                        "ColorRef": {
                          "type": "object",
                          "properties": {
                            "type": {"const": "color"},
                            "value": {"enum": ["primary", "surface", "error"]}
                          },
                          "required": ["type", "value"]
                        },
                        "ShapeToken": {
                          "type": "object",
                          "properties": {
                            "type": {"const": "shape"},
                            "value": {"${'$'}ref": "#/${'$'}defs/ShapeEnum"}
                          },
                          "required": ["type", "value"]
                        },
                        "ShapeAlias": {
                          "${'$'}ref": "#/${'$'}defs/ShapeEnum"
                        },
                        "ShapeEnum": {
                          "type": "string",
                          "enum": ["small", "medium", "large"]
                        },
                        "ModifierOps": {
                          "type": "array",
                          "items": {
                            "anyOf": [
                              {"type": "object", "properties": {"type": {"const": "padding"}, "all": {"type": "number"}, "horizontal": {"type": "number"}, "vertical": {"type": "number"}}},
                              {"type": "object", "properties": {"type": {"const": "fillMaxWidth"}, "fraction": {"type": "number"}}},
                              {"type": "object", "properties": {"type": {"const": "background"}, "color": {"${'$'}ref": "#/${'$'}defs/ColorRef"}}, "required": ["color"]},
                              {"type": "object", "properties": {"type": {"const": "clip"}, "shape": {"${'$'}ref": "#/${'$'}defs/ShapeToken"}}, "required": ["shape"]},
                              {"type": "object", "properties": {"type": {"const": "weight"}, "weight": {"type": "number"}}, "required": ["weight"], "x-requiresScope": ["ColumnScope", "RowScope"]},
                              {"type": "object", "properties": {"type": {"const": "align"}, "alignment": {"type": "string", "enum": ["TopStart", "Center", "BottomEnd"]}}, "required": ["alignment"], "x-requiresScope": ["BoxScope"]},
                              {"type": "object", "properties": {"type": {"const": "alignHorizontally"}, "alignment": {"type": "string", "enum": ["Start", "CenterHorizontally", "End"]}}, "required": ["alignment"], "x-requiresScope": ["ColumnScope"]}
                            ]
                          }
                        }
                      }
                    }
                    """
                        .trimIndent()
                ) as JsonObject)
        )

private val compilerTestCatalog: RcCatalog =
    RcCatalog.fromJson(
        Json.parseToJsonElement(
            """
            {
              "catalogId": "urn:test:callsyntax:compiler",
              "protocolVersion": "1.0",
              "${'$'}defs": {
                "ColorRef": {
                  "type": "object",
                  "properties": {
                    "type": {"const": "color"},
                    "value": {"enum": ["primary", "surface", "error"]}
                  },
                  "required": ["type", "value"]
                }
              },
              "components": {
                "Text": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "Text"},
                    "text": {"${'$'}ref": "common_types.json#/${'$'}defs/DynamicString"},
                    "modifier": {"${'$'}ref": "anysdui_types.test.json#/${'$'}defs/ModifierOps"}
                  },
                  "required": ["component", "text"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "display", "traits": ["markdown"], "paramOrder": ["text"]}}}
                },
                "Column": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "Column"},
                    "children": {"${'$'}ref": "common_types.json#/${'$'}defs/ChildList", "x-scope": "ColumnScope"},
                    "modifier": {"${'$'}ref": "anysdui_types.test.json#/${'$'}defs/ModifierOps"}
                  },
                  "required": ["component", "children"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "container", "traits": ["has_children", "vertical_container"], "paramOrder": ["children"]}}}
                },
                "Card": {
                  "type": "object",
                  "x-preferred": true,
                  "properties": {
                    "component": {"const": "Card"},
                    "child": {"${'$'}ref": "common_types.json#/${'$'}defs/Child"}
                  },
                  "required": ["component", "child"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "container", "traits": ["has_children"], "paramOrder": ["child"]}}}
                },
                "Spacer": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "Spacer"},
                    "width": {"${'$'}ref": "common_types.json#/${'$'}defs/DynamicNumber"}
                  },
                  "required": ["component"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "container", "paramOrder": ["width"]}}}
                },
                "ShapeBox": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "ShapeBox"},
                    "shape": {"${'$'}ref": "anysdui_types.test.json#/${'$'}defs/ShapeToken"}
                  },
                  "required": ["component", "shape"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "embed", "paramOrder": ["shape"]}}}
                },
                "Box": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "Box"},
                    "children": {"${'$'}ref": "common_types.json#/${'$'}defs/ChildList", "x-scope": "BoxScope"},
                    "modifier": {"${'$'}ref": "anysdui_types.test.json#/${'$'}defs/ModifierOps"}
                  },
                  "required": ["component", "children"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "container", "traits": ["has_children"], "paramOrder": ["children"]}}}
                },
                "Button": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "Button"},
                    "child": {"${'$'}ref": "common_types.json#/${'$'}defs/Child"},
                    "action": {"${'$'}ref": "common_types.json#/${'$'}defs/Action"}
                  },
                  "required": ["component", "child", "action"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "action", "traits": ["has_children", "interactive"], "paramOrder": ["child", "action"]}}}
                },
                "M3OutlinedButton": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "M3OutlinedButton"},
                    "onClick": {"${'$'}ref": "common_types.json#/${'$'}defs/Action"},
                    "content": {"${'$'}ref": "common_types.json#/${'$'}defs/Child"}
                  },
                  "required": ["component", "onClick", "content"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "action", "traits": ["has_children", "interactive"], "paramOrder": ["onClick", "content"]}}}
                },
                "M3OutlinedCard": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "M3OutlinedCard"},
                    "children": {"${'$'}ref": "common_types.json#/${'$'}defs/ChildList"}
                  },
                  "required": ["component", "children"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "container", "traits": ["has_children"], "paramOrder": ["children"]}}}
                },
                "M3Badge": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "M3Badge"},
                    "containerColor": {"${'$'}ref": "#/${'$'}defs/ColorRef"},
                    "content": {"${'$'}ref": "common_types.json#/${'$'}defs/Child"}
                  },
                  "required": ["component"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "container", "traits": ["has_children"], "paramOrder": ["containerColor", "content"]}}}
                },
                "M3AssistChip": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "M3AssistChip"},
                    "onClick": {"${'$'}ref": "common_types.json#/${'$'}defs/Action"},
                    "label": {"${'$'}ref": "common_types.json#/${'$'}defs/Child"}
                  },
                  "required": ["component", "label", "onClick"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "action", "traits": ["has_children", "interactive"], "paramOrder": ["onClick", "label"]}}}
                },
                "Modal": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "Modal"},
                    "trigger": {"${'$'}ref": "common_types.json#/${'$'}defs/Child"},
                    "content": {"${'$'}ref": "common_types.json#/${'$'}defs/Child"}
                  },
                  "required": ["component", "trigger", "content"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "overlay", "traits": ["has_children"], "paramOrder": ["trigger", "content"]}}}
                },
                "Tabs": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "Tabs"},
                    "tabs": {
                      "type": "array",
                      "items": {
                        "type": "object",
                        "properties": {
                          "title": {"${'$'}ref": "common_types.json#/${'$'}defs/DynamicString"},
                          "child": {"${'$'}ref": "common_types.json#/${'$'}defs/Child"}
                        },
                        "required": ["title", "child"]
                      }
                    }
                  },
                  "required": ["component", "tabs"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "navigation", "traits": ["has_children"], "paramOrder": ["tabs"]}}}
                },
                "ChoicePicker": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "ChoicePicker"},
                    "options": {
                      "type": "array",
                      "items": {
                        "type": "object",
                        "properties": {
                          "label": {"${'$'}ref": "common_types.json#/${'$'}defs/DynamicString"},
                          "value": {"type": "string"}
                        },
                        "required": ["label", "value"]
                      }
                    },
                    "value": {"${'$'}ref": "common_types.json#/${'$'}defs/DynamicStringList"}
                  },
                  "required": ["component", "options"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "input", "traits": ["two_way"], "paramOrder": ["options", "value"]}}}
                },
                "ThemeScope": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "ThemeScope"},
                    "theme": {"type": "object", "properties": {"mode": {"type": "string", "enum": ["light", "dark", "system"]}}},
                    "children": {"${'$'}ref": "common_types.json#/${'$'}defs/ChildList"}
                  },
                  "required": ["component", "theme", "children"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "container", "traits": ["has_children"], "paramOrder": ["theme", "children"]}}}
                }
              }
            }
            """
                .trimIndent()
        ) as JsonObject
    )

class CallSyntaxCompilerTest {
    private val compiler =
        CallSyntaxToIrCompiler(
            catalogs = listOf(compilerTestCatalog),
            referencedDocuments = compilerTestExtDocs,
        )

    @Test
    fun `positional trailing slot lowering and Modal trigger plus body work accurately`() {
        val src =
            """
            Column(Modifier.padding(16.dp)) {
              Button("Click", event("save"))
              M3OutlinedButton(event("outline")) { Text("Outline") }
              M3OutlinedCard { Text("Card body") }
              M3Badge(primary)
              M3AssistChip(event("chip")) { Text("Assist") }
              Modal(trigger = { Text("Open Modal") }) {
                Text("Modal Content 1")
                Text("Modal Content 2")
              }
            }
            """
                .trimIndent()
        val result = compiler.compile(src, CallSyntaxOptions(surfaceId = "s1"))
        val comps =
            result.messages
                .filterIsInstance<UpdateComponents>()
                .flatMap { it.components }
                .associateBy {
                    stringOf(it["id"]).orEmpty()
                }
        val modal = comps.values.first { stringOf(it["component"]) == "Modal" }
        val triggerText = comps[stringOf(modal["trigger"])]!!
        assertEquals("Open Modal", stringOf(triggerText["text"]))
        // Multi-child trailing block inside single Child slot Modal.content wrapped in Column
        val modalContent = comps[stringOf(modal["content"])]!!
        assertEquals("Column", stringOf(modalContent["component"]))
        val badge = comps.values.first { stringOf(it["component"]) == "M3Badge" }
        assertEquals("primary", stringOf((badge["containerColor"] as JsonObject)["value"]))
    }

    @Test
    fun `Modal without trigger fails with missing required trigger instead of colliding on body slot`() {
        val ex =
            assertFailsWith<StructureCompileException> {
                compiler.compile("Modal { Text(\"Only Body\") }")
            }
        assertEquals(ModelErrorKind.MISSING_REQUIRED, ex.errors.single().kind)
        assertTrue(ex.errors.single().path.contains("trigger"))
    }

    @Test
    fun `pre normalization rejects unknown named argument and invalid primitive before normalizeIr strips`() {
        val unknownArg =
            assertFailsWith<StructureCompileException> {
                compiler.compile("Text(\"Hi\", bogusParam = \"ignored\")")
            }
        assertEquals(ModelErrorKind.UNKNOWN_PROPERTY, unknownArg.errors.single().kind)
        assertEquals("bogusParam", unknownArg.errors.single().unknownName)

        val badEnum =
            assertFailsWith<StructureCompileException> {
                compiler.compile("M3Badge(containerColor = nonexistentColor)")
            }
        assertEquals(ModelErrorKind.INVALID_ENUM, badEnum.errors.single().kind)
    }

    @Test
    fun `Tabs ChoicePicker items templates ThemeScope and Modifier scope validation succeed`() {
        val src =
            """
            Column {
              ThemeScope(mode = "dark") {
                Tabs(tabs = [{ title = "Home", child = { Text("Welcome") } }])
              }
              ChoicePicker(options = [{ label = "A", value = "a" }], value = bind("/sel"))
              Column {
                Text("Weighted", modifier = Modifier.weight(1f).align(CenterHorizontally))
              }
              Box {
                Text("Centered", modifier = Modifier.align(Center))
              }
              Column {
                items("/users") { Text(bind("/name")) }
              }
            }
            """
                .trimIndent()
        val result = compiler.compile(src)
        assertNotNull(result.messages.firstOrNull())

        val outOfScope =
            assertFailsWith<StructureCompileException> {
                compiler.compile("Box { Text(\"Bad\", modifier = Modifier.weight(1f)) }")
            }
        assertTrue(outOfScope.errors.single().expected.contains("ColumnScope"))
    }

    @Test
    fun `enforces maxComponentsPerSurface bound`() {
        val tight =
            CallSyntaxToIrCompiler(
                listOf(compilerTestCatalog),
                limits = AgentLimits(maxComponentsPerSurface = 2),
                referencedDocuments = compilerTestExtDocs,
            )
        assertFailsWith<StructureCompileException> {
            tight.compile("Column { Text(\"1\"); Text(\"2\") }")
        }
    }

    @Test
    fun `resolves external extension defs skips Child-only preferred Card checks immediate scope only and rejects string on DynamicNumber`() {
        val compiler =
            CallSyntaxToIrCompiler(
                listOf(compilerTestCatalog),
                referencedDocuments = compilerTestExtDocs,
            )
        // Extension-only #/$defs/ShapeToken (not in catalog.$defs) resolves cleanly from
        // anysdui_types.test.json
        val okClip = compiler.compile("""Text("Hi", Modifier.clip(Shape.Medium))""")
        val clipText =
            okClip.messages
                .filterIsInstance<UpdateComponents>()
                .flatMap { it.components }
                .first { stringOf(it["component"]) == "Text" }
        assertTrue(clipText["modifier"].toString().contains("medium"))

        // Invalid extension ShapeToken fails with INVALID_ENUM
        val badToken =
            assertFailsWith<StructureCompileException> {
                compiler.compile("""Text("Hi", Modifier.clip("BogusShape"))""")
            }
        assertEquals(ModelErrorKind.INVALID_ENUM, badToken.errors.first().kind)

        // Component property referencing an extension doc with an internal #/$defs/ShapeEnum lowers
        // and rejects cleanly
        val okPropShape = compiler.compile("""ShapeBox(shape = Shape.Medium)""")
        val propComp =
            okPropShape.messages
                .filterIsInstance<UpdateComponents>()
                .flatMap { it.components }
                .first { stringOf(it["component"]) == "ShapeBox" }
        assertTrue(propComp["shape"].toString().contains("medium"))

        val badPropShape =
            assertFailsWith<StructureCompileException> {
                compiler.compile("""ShapeBox(shape = "BogusShape")""")
            }
        assertEquals(ModelErrorKind.INVALID_ENUM, badPropShape.errors.first().kind)

        // Display slot child synthesis also propagates ownerDoc for extension internal #/$defs refs
        val displayExtCatalog =
            RcCatalog.fromJson(
                Json.parseToJsonElement(
                    """
                    {
                      "catalogId": "urn:test:callsyntax:displayext",
                      "protocolVersion": "1.0",
                      "components": {
                        "Card": {
                          "type": "object",
                          "properties": {
                            "component": {"const": "Card"},
                            "child": {"${'$'}ref": "common_types.json#/${'$'}defs/Child"}
                          },
                          "required": ["component", "child"],
                          "metadata": {"extensions": {"anysdui_ontology": {"role": "container", "traits": ["has_children"], "paramOrder": ["child"]}}}
                        },
                        "BadgeLabel": {
                          "type": "object",
                          "properties": {
                            "component": {"const": "BadgeLabel"},
                            "badge": {"${'$'}ref": "anysdui_types.test.json#/${'$'}defs/ShapeAlias"}
                          },
                          "required": ["component", "badge"],
                          "metadata": {"extensions": {"anysdui_ontology": {"role": "display", "paramOrder": ["badge"]}}}
                        }
                      }
                    }
                    """
                        .trimIndent()
                ) as JsonObject
            )
        val displayExtCompiler =
            CallSyntaxToIrCompiler(
                listOf(displayExtCatalog),
                referencedDocuments = compilerTestExtDocs,
            )
        val okDisplayExt = displayExtCompiler.compile("""Card("medium")""")
        val synthesized =
            okDisplayExt.messages
                .filterIsInstance<UpdateComponents>()
                .flatMap { it.components }
                .first { stringOf(it["component"]) == "BadgeLabel" }
        assertEquals("medium", stringOf(synthesized["badge"]))
        val badDisplayExt =
            assertFailsWith<StructureCompileException> {
                displayExtCompiler.compile("""Card("bogus")""")
            }
        assertEquals(ModelErrorKind.INVALID_ENUM, badDisplayExt.errors.first().kind)

        // Multi-child Card skips Child-only preferred Card and wraps with vertical_container Column
        val cardRes = compiler.compile("""Card { Text("One"); Text("Two") }""")
        val comps = cardRes.messages.filterIsInstance<UpdateComponents>().flatMap { it.components }
        assertTrue(comps.any { stringOf(it["component"]) == "Column" })

        // Immediate parent scope replaces grandparent ColumnScope so Box child rejects weight
        val scopeErr =
            assertFailsWith<StructureCompileException> {
                compiler.compile("""Column { Box { Text("Bad", Modifier.weight(1f)) } }""")
            }
        assertEquals(ModelErrorKind.INVALID_VALUE, scopeErr.errors.first().kind)

        // DynamicNumber (which includes DataBinding @path) rejects bare string literals
        val numErr =
            assertFailsWith<StructureCompileException> {
                compiler.compile("""Spacer(width = "bad")""")
            }
        assertEquals(ModelErrorKind.INVALID_VALUE, numErr.errors.first().kind)

        // Surface(theme = ...) preserves theme on CreateSurface and decompiler stays stack-safe on
        // cycles
        val themed = compiler.compile("""Surface(theme = { mode = "dark" }) { Text("Hi") }""")
        val create =
            themed.messages.filterIsInstance<dev.fediim.anysdui.protocol.CreateSurface>().first()
        assertNotNull(
            create.metadata
                ?.extensions
                ?.get(dev.fediim.anysdui.protocol.CreateSurface.ANYSDUI_THEME)
        )
    }

    @Test
    fun `decompiler terminates on cyclic components and parser ignores closing tag inside strings`() {
        val decompiler =
            CallSyntaxDecompiler(
                CallSyntaxSchemaIndex(
                    listOf(compilerTestCatalog),
                    referencedDocuments = compilerTestExtDocs,
                )
            )
        val cyclic =
            listOf(
                dev.fediim.anysdui.protocol.CreateSurface(
                    surfaceId = "main",
                    catalogId = compilerTestCatalog.catalogId,
                ),
                UpdateComponents(
                    surfaceId = "main",
                    components =
                        listOf(
                            Json.parseToJsonElement(
                                """{"id":"root","component":"Card","child":"b"}"""
                            ) as JsonObject,
                            Json.parseToJsonElement(
                                """{"id":"b","component":"Card","child":"root"}"""
                            ) as JsonObject,
                        ),
                ),
            )
        val rendered = decompiler.decompile(cyclic)
        assertTrue(rendered.contains("Card"))

        val parser =
            CallSyntaxParser(
                listOf(compilerTestCatalog),
                referencedDocuments = compilerTestExtDocs,
            )
        val parts =
            parser.parseResponse(
                "<a2ui-call>Text(\"contains </a2ui-call> safely\")</a2ui-call>",
                wrapped = true,
            )
        val text =
            parts
                .filterIsInstance<dev.fediim.anysdui.agent.parser.A2uiPart>()
                .flatMap { it.a2ui }
                .filterIsInstance<UpdateComponents>()
                .flatMap { it.components }
                .first()
        assertEquals("contains </a2ui-call> safely", stringOf(text["text"]))
    }

    @OptIn(dev.fediim.anysdui.validation.AnysduiInternalApi::class)
    @Test
    fun `concatenation folds static strings lowers dynamic binds to STRICT formatString handles backslashes and trims partial plus`() {
        val parser =
            CallSyntaxParser(
                listOf(compilerTestCatalog),
                referencedDocuments = compilerTestExtDocs,
            )
        val compiler =
            CallSyntaxToIrCompiler(
                listOf(compilerTestCatalog),
                referencedDocuments = compilerTestExtDocs,
            )

        // 1. Static literal folding & enum/token matching
        val staticMsgs =
            parser
                .parseResponse(
                    """Column { Text("Hello " + "world", Modifier.background("pri" + "mary")) }""",
                    wrapped = false,
                )
                .filterIsInstance<dev.fediim.anysdui.agent.parser.A2uiPart>()
                .flatMap { it.a2ui }
        val staticText =
            staticMsgs
                .filterIsInstance<UpdateComponents>()
                .flatMap { it.components }
                .first { stringOf(it["component"]) == "Text" }
        assertEquals("Hello world", stringOf(staticText["text"]))
        val modArr = staticText["modifier"] as kotlinx.serialization.json.JsonArray
        val bgColor = (modArr.first() as JsonObject)["color"] as JsonObject
        assertEquals("primary", stringOf(bgColor["value"]))

        // 2. Dynamic bind concat lowers to A2UI v1.0 formatString @call and passes STRICT
        // validation
        val dynMsgs =
            parser
                .parseResponse(
                    """Column { Text("Hi " + bind("/user/name") + "!") }""",
                    wrapped = false,
                )
                .filterIsInstance<dev.fediim.anysdui.agent.parser.A2uiPart>()
                .flatMap { it.a2ui }
        val dynText =
            dynMsgs
                .filterIsInstance<UpdateComponents>()
                .flatMap { it.components }
                .first { stringOf(it["component"]) == "Text" }
        val callObj = dynText["text"] as JsonObject
        assertEquals("formatString", stringOf(callObj["@call"]))
        val template = stringOf((callObj["args"] as JsonObject)["value"])!!
        assertEquals("Hi \${/user/name}!", template)
        assertTrue(
            dev.fediim.anysdui.agent.validation
                .AgentMessageValidator(listOf(compilerTestCatalog))
                .freshSession()
                .validate(dynMsgs)
                .isEmpty()
        )

        // 3. Literal "${" escaping + single & consecutive trailing backslashes before bind(...)
        val escCases =
            listOf(
                """Text("cost ${'$'}{x} " + bind("/p"))""" to "cost \${x} ",
                """Text("a\\" + bind("/p"))""" to "a\\",
                """Text("a\\\\" + bind("/p"))""" to "a\\\\",
            )
        for ((src, expectedLiteral) in escCases) {
            val msgs = compiler.compile(src).messages
            val comp = msgs.filterIsInstance<UpdateComponents>().flatMap { it.components }.first()
            val tpl = stringOf(((comp["text"] as JsonObject)["args"] as JsonObject)["value"])!!
            val parsed = dev.fediim.anysdui.validation.ExpressionTemplateParser.parse(tpl)
            assertEquals(2, parsed.size, "Expected [Literal, Path] for $src -> $tpl, got $parsed")
            val lit = parsed[0] as dev.fediim.anysdui.validation.ExpressionPart.Literal
            val path = parsed[1] as dev.fediim.anysdui.validation.ExpressionPart.Path
            assertEquals(expectedLiteral, lit.value.content, "Literal mismatch for $src -> $tpl")
            assertEquals("/p", path.path)
        }

        // 4. Partial snapshot healer strips trailing '+' cleanly
        val partial = parser.parseChunk("""Column { Text("Hi" +""", wrapped = false)
        assertTrue(
            partial.filterIsInstance<dev.fediim.anysdui.agent.parser.A2uiPart>().isNotEmpty()
        )

        // 5. Unsupported '+' operands fail with INVALID_VALUE
        val numConcatErr =
            assertFailsWith<StructureCompileException> { compiler.compile("""Text(1 + "a")""") }
        assertEquals(ModelErrorKind.INVALID_VALUE, numConcatErr.errors.first().kind)
        val eventConcatErr =
            assertFailsWith<StructureCompileException> {
                compiler.compile("""Text(event("go") + "a")""")
            }
        assertEquals(ModelErrorKind.INVALID_VALUE, eventConcatErr.errors.first().kind)
    }
}
