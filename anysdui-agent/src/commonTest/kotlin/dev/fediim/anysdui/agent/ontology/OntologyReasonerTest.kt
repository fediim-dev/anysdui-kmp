package dev.fediim.anysdui.agent.ontology

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.validation.LintSeverity
import dev.fediim.anysdui.agent.validation.SurfaceLinter
import dev.fediim.anysdui.agent.validation.column
import dev.fediim.anysdui.agent.validation.component
import dev.fediim.anysdui.agent.validation.create
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

private fun commonRef(type: String) = """{"${'$'}ref": "common_types.json#/${'$'}defs/$type"}"""

private fun localModifierRef() = """{"${'$'}ref": "#/${'$'}defs/ModifierOps"}"""

private fun componentDef(
    name: String,
    role: String,
    traits: List<String> = emptyList(),
    valueType: String? = null,
    allowedParents: List<String>? = null,
    allowedChildren: List<String>? = null,
    vararg props: Pair<String, String>,
): String {
    val ontologyEntries = buildList {
        add(""""role": "$role"""")
        add(""""traits": [${traits.joinToString(", ") { "\"$it\"" }}]""")
        if (valueType != null) add(""""valueType": "$valueType"""")
    }
    val extraEntries = buildList {
        if (allowedParents != null) {
            add(""""allowedParents": [${allowedParents.joinToString(", ") { "\"$it\"" }}]""")
        }
        if (allowedChildren != null) {
            add(""""allowedChildren": [${allowedChildren.joinToString(", ") { "\"$it\"" }}]""")
        }
        add(
            """"metadata": {"extensions": {"anysdui_ontology": {${ontologyEntries.joinToString(", ")}}}}"""
        )
    }
    val propsJson =
        (listOf(""""component": {"const": "$name"}""") +
                props.map { (key, value) -> "\"$key\": $value" })
            .joinToString(", ")
    return """"$name": {"type": "object", "properties": {$propsJson}, "required": ["component"], ${extraEntries.joinToString(", ")}}"""
}

private fun scopedSlot(refType: String, scope: String? = null): String =
    if (scope == null) commonRef(refType)
    else """{"${'$'}ref": "common_types.json#/${'$'}defs/$refType", "x-scope": "$scope"}"""

private fun requiredScopeProp(vararg scopes: String): String =
    """{"type": "number", "x-requiresScope": [${scopes.joinToString(", ") { "\"$it\"" }}]}"""

private val modifierOpsDef: String =
    """
    "ModifierOps": {
      "type": "array",
      "items": {
        "anyOf": [
          {
            "type": "object",
            "properties": {
              "type": {"const": "weight"},
              "weight": {"type": "number"}
            },
            "x-requiresScope": ["ColumnScope", "RowScope"]
          },
          {
            "type": "object",
            "properties": {
              "type": {"const": "align"},
              "alignment": {"type": "string"}
            },
            "x-requiresScope": ["BoxScope"]
          },
          {
            "type": "object",
            "properties": {
              "type": {"const": "alignVertically"},
              "alignment": {"type": "string"}
            },
            "x-requiresScope": ["RowScope"]
          },
          {
            "type": "object",
            "properties": {
              "type": {"const": "alignHorizontally"},
              "alignment": {"type": "string"}
            },
            "x-requiresScope": ["ColumnScope"]
          },
          {
            "type": "object",
            "properties": {
              "type": {"const": "padding"},
              "all": {"type": "number"}
            }
          }
        ]
      }
    }
    """
        .trimIndent()

private fun catalogOf(catalogId: String, vararg definitions: String): RcCatalog =
    RcCatalog.fromJson(
        Json.parseToJsonElement(
            """
            {
              "catalogId": "$catalogId",
              "protocolVersion": "1.0",
              "components": {
                ${definitions.joinToString(",\n")}
              },
              "${'$'}defs": {
                $modifierOpsDef
              }
            }
            """
        ) as JsonObject
    )

private val basicCatalog: RcCatalog =
    catalogOf(
        "test/basic",
        componentDef(
            "Text",
            role = "display",
            traits = listOf("plain_text"),
            props =
                arrayOf(
                    "text" to commonRef("DynamicString"),
                    "modifier" to localModifierRef(),
                    "weight" to requiredScopeProp("RowScope", "ColumnScope"),
                ),
        ),
        componentDef(
            "TextField",
            role = "input",
            traits = listOf("interactive", "two_way"),
            valueType = "string",
            props =
                arrayOf(
                    "value" to commonRef("DynamicString"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "CheckBox",
            role = "input",
            traits = listOf("interactive", "two_way", "checkable"),
            valueType = "boolean",
            props =
                arrayOf(
                    "value" to commonRef("DynamicBoolean"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "Button",
            role = "action",
            traits = listOf("has_children", "interactive"),
            props =
                arrayOf(
                    "action" to "{}",
                    "child" to commonRef("Child"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "Row",
            role = "container",
            traits = listOf("has_children"),
            props =
                arrayOf(
                    "children" to scopedSlot("ChildList", "RowScope"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "Column",
            role = "container",
            traits = listOf("has_children"),
            props =
                arrayOf(
                    "children" to scopedSlot("ChildList", "ColumnScope"),
                    "padding" to "{}",
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "Box",
            role = "container",
            traits = listOf("has_children"),
            props =
                arrayOf(
                    "children" to scopedSlot("ChildList", "BoxScope"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "Card",
            role = "container",
            traits = listOf("has_children", "card"),
            props =
                arrayOf(
                    "child" to commonRef("Child"),
                    "padding" to "{}",
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "List",
            role = "container",
            traits = listOf("has_children", "scrollable"),
            props =
                arrayOf(
                    "children" to commonRef("ChildList"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "Modal",
            role = "overlay",
            traits = listOf("has_children"),
            props =
                arrayOf(
                    "trigger" to commonRef("Child"),
                    "content" to commonRef("Child"),
                ),
        ),
    )

private val foundationCatalog: RcCatalog =
    catalogOf(
        "test/foundation",
        componentDef(
            "BasicText",
            role = "display",
            traits = listOf("plain_text"),
            props =
                arrayOf(
                    "text" to commonRef("DynamicString"),
                    "modifier" to localModifierRef(),
                    "weight" to requiredScopeProp("RowScope", "ColumnScope"),
                ),
        ),
        componentDef(
            "BasicTextField",
            role = "input",
            traits = listOf("interactive", "two_way"),
            valueType = "string",
            props =
                arrayOf(
                    "value" to commonRef("DynamicString"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "BasicButton",
            role = "action",
            traits = listOf("has_children", "interactive"),
            props =
                arrayOf(
                    "onClick" to "{}",
                    "content" to commonRef("ChildList"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "Modal",
            role = "overlay",
            traits = listOf("has_children"),
            props =
                arrayOf(
                    "trigger" to commonRef("Child"),
                    "content" to commonRef("ChildList"),
                ),
        ),
        componentDef(
            "Column",
            role = "container",
            traits = listOf("has_children"),
            props =
                arrayOf(
                    "content" to scopedSlot("ChildList", "ColumnScope"),
                    "padding" to "{}",
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "Row",
            role = "container",
            traits = listOf("has_children"),
            props =
                arrayOf(
                    "content" to scopedSlot("ChildList", "RowScope"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "Box",
            role = "container",
            traits = listOf("has_children"),
            props =
                arrayOf(
                    "content" to scopedSlot("ChildList", "BoxScope"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "ScrollColumn",
            role = "container",
            traits = listOf("has_children", "scrollable"),
            props =
                arrayOf(
                    "content" to scopedSlot("ChildList", "ColumnScope"),
                    "modifier" to localModifierRef(),
                ),
        ),
    )

private val material3Catalog: RcCatalog =
    catalogOf(
        "test/material3",
        componentDef(
            "M3Text",
            role = "display",
            traits = listOf("plain_text"),
            props =
                arrayOf(
                    "text" to commonRef("DynamicString"),
                    "modifier" to localModifierRef(),
                    "weight" to requiredScopeProp("RowScope", "ColumnScope"),
                ),
        ),
        componentDef(
            "M3Icon",
            role = "display",
            traits = emptyList(),
            props =
                arrayOf(
                    "icon" to commonRef("DynamicString"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "M3Checkbox",
            role = "input",
            traits = listOf("interactive", "two_way", "checkable"),
            valueType = "boolean",
            props =
                arrayOf(
                    "value" to commonRef("DynamicBoolean"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "M3OutlinedTextField",
            role = "input",
            traits = listOf("interactive", "two_way"),
            valueType = "string",
            props =
                arrayOf(
                    "value" to commonRef("DynamicString"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "M3TextButton",
            role = "action",
            traits = listOf("has_children", "interactive"),
            props =
                arrayOf(
                    "content" to scopedSlot("ChildList", "RowScope"),
                    "onClick" to "{}",
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "M3IconButton",
            role = "action",
            traits = listOf("has_children", "interactive"),
            props =
                arrayOf(
                    "content" to scopedSlot("ChildList", "RowScope"),
                    "onClick" to "{}",
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "M3SingleChoiceSegmentedButtonRow",
            role = "input",
            traits = listOf("bounded_children", "has_children", "interactive", "two_way"),
            valueType = "string",
            allowedChildren = listOf("M3SegmentedButton"),
            props =
                arrayOf(
                    "content" to scopedSlot("ChildList", "SingleChoiceSegmentedButtonRowScope"),
                    "value" to commonRef("DynamicString"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "M3SegmentedButton",
            role = "input",
            traits = listOf("has_children", "interactive", "requires_parent"),
            allowedParents = listOf("M3SingleChoiceSegmentedButtonRow"),
            props =
                arrayOf(
                    "key" to commonRef("DynamicString"),
                    "label" to commonRef("Child"),
                    "onClick" to "{}",
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "M3AlertDialog",
            role = "overlay",
            traits = listOf("has_children", "interactive", "two_way"),
            props =
                arrayOf(
                    "trigger" to commonRef("Child"),
                    "confirmButton" to commonRef("Child"),
                    "text" to commonRef("Child"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "M3NavigationBar",
            role = "navigation",
            traits = listOf("has_children", "interactive"),
            props =
                arrayOf(
                    "content" to scopedSlot("ChildList", "RowScope"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "M3Row",
            role = "container",
            traits = listOf("has_children"),
            props =
                arrayOf(
                    "content" to scopedSlot("ChildList", "RowScope"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "M3Column",
            role = "container",
            traits = listOf("has_children"),
            props =
                arrayOf(
                    "content" to scopedSlot("ChildList", "ColumnScope"),
                    "padding" to "{}",
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "M3Card",
            role = "container",
            traits = listOf("has_children", "card"),
            props =
                arrayOf(
                    "content" to commonRef("ChildList"),
                    "padding" to "{}",
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "M3List",
            role = "container",
            traits = listOf("has_children", "scrollable"),
            props =
                arrayOf(
                    "content" to commonRef("ChildList"),
                    "modifier" to localModifierRef(),
                ),
        ),
    )

private val cupertinoCatalog: RcCatalog =
    catalogOf(
        "test/cupertino",
        componentDef(
            "CupertinoButton",
            role = "action",
            traits = listOf("interactive"),
            props =
                arrayOf(
                    "label" to commonRef("DynamicString"),
                    "onClick" to "{}",
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "CupertinoActionContainer",
            role = "action",
            traits = listOf("has_children", "interactive"),
            props =
                arrayOf(
                    "content" to commonRef("ChildList"),
                    "onClick" to "{}",
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "CupertinoSheet",
            role = "overlay",
            traits = listOf("has_children", "interactive", "two_way"),
            props =
                arrayOf(
                    "trigger" to commonRef("Child"),
                    "sheet" to commonRef("ChildList"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "CupertinoModalOverlay",
            role = "overlay",
            traits = listOf("has_children"),
            props =
                arrayOf(
                    "trigger" to commonRef("Child"),
                    "content" to commonRef("ChildList"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "CupertinoSegmentedControl",
            role = "input",
            traits = listOf("interactive"),
            valueType = "string",
            props =
                arrayOf(
                    "value" to commonRef("DynamicString"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "CupertinoText",
            role = "display",
            traits = listOf("plain_text"),
            props =
                arrayOf(
                    "text" to commonRef("DynamicString"),
                    "modifier" to localModifierRef(),
                    "weight" to requiredScopeProp("RowScope", "ColumnScope"),
                ),
        ),
        componentDef(
            "CupertinoColumn",
            role = "container",
            traits = listOf("has_children"),
            props =
                arrayOf(
                    "content" to scopedSlot("ChildList", "ColumnScope"),
                    "modifier" to localModifierRef(),
                ),
        ),
        componentDef(
            "CupertinoRow",
            role = "container",
            traits = listOf("has_children"),
            props =
                arrayOf(
                    "content" to scopedSlot("ChildList", "RowScope"),
                    "modifier" to localModifierRef(),
                ),
        ),
    )

private fun json(text: String): JsonElement = Json.parseToJsonElement(text)

private fun clickEvent(name: String = "submit"): JsonElement =
    json("""{"event":{"name":"$name","context":{"x":"y"}}}""")

private fun ids(vararg values: String): JsonArray = JsonArray(values.map(::JsonPrimitive))

private fun mapOfComponents(vararg entries: JsonObject): Map<String, JsonObject> =
    entries.associateBy {
        (it["id"] as JsonPrimitive).content
    }

private fun validatorFor(catalog: RcCatalog): CatalogValidator =
    CatalogValidator.fromJsonObject(catalog.toSchema())

class OntologyReasonerTest {
    // T3
    @Test
    fun cupertinoCatalogInheritsSemanticScopeAndLayoutFindingsWithoutHardcodedNames() {
        val validator = validatorFor(cupertinoCatalog)
        val linter = SurfaceLinter(listOf(validator))
        val reasoner = OntologyReasoner.fromCatalogs(listOf(cupertinoCatalog))

        val components =
            listOf(
                component(
                    "root",
                    "CupertinoColumn",
                    "content" to ids("seg", "sheet", "modal", "md", "row"),
                ),
                component(
                    "seg",
                    "CupertinoSegmentedControl",
                    "value" to JsonPrimitive("day"),
                ),
                component(
                    "sheet",
                    "CupertinoSheet",
                    "trigger" to JsonPrimitive("btn"),
                    "sheet" to ids("sheet_text"),
                ),
                component(
                    "btn",
                    "CupertinoButton",
                    "label" to JsonPrimitive("Open"),
                    "onClick" to clickEvent("open_sheet"),
                ),
                component(
                    "modal",
                    "CupertinoModalOverlay",
                    "trigger" to JsonPrimitive("modal_btn"),
                    "content" to ids("sheet_text"),
                ),
                component(
                    "modal_btn",
                    "CupertinoButton",
                    "label" to JsonPrimitive("Show"),
                    "onClick" to clickEvent("open_modal"),
                ),
                component("sheet_text", "CupertinoText", "text" to JsonPrimitive("Details")),
                component("md", "CupertinoText", "text" to JsonPrimitive("**Bold heading**")),
                component(
                    "row",
                    "CupertinoRow",
                    "content" to ids("left_txt", "right_txt"),
                ),
                component("left_txt", "CupertinoText", "text" to JsonPrimitive("Left")),
                component("right_txt", "CupertinoText", "text" to JsonPrimitive("Right")),
            )

        val lintFindings =
            linter.lint(
                listOf(create("s1", *components.toTypedArray(), catalogId = "test/cupertino"))
            )
        val lintCodes = lintFindings.map { it.code }.toSet()
        assertTrue(SurfaceLinter.UNBOUND_FORM_INPUTS in lintCodes, "missing UNBOUND_FORM_INPUTS")
        val modalFindings = lintFindings.filter {
            it.code == SurfaceLinter.MODAL_TRIGGER_REDUNDANT_ACTION
        }
        assertEquals(
            1,
            modalFindings.size,
            "unexpected MODAL_TRIGGER_REDUNDANT_ACTION: $modalFindings",
        )
        assertTrue(
            "modal_btn" in modalFindings.single().message ||
                "modal_btn" in modalFindings.single().jsonPointer,
            "expected modal_btn finding, got $modalFindings",
        )
        assertTrue(SurfaceLinter.RAW_MARKDOWN_IN_TEXT in lintCodes, "missing RAW_MARKDOWN_IN_TEXT")
        assertTrue(SurfaceLinter.ROW_MISSING_WEIGHT in lintCodes, "missing ROW_MISSING_WEIGHT")

        val badTree =
            mapOfComponents(
                component("root", "CupertinoColumn", "content" to ids("outer_action", "row")),
                component(
                    "outer_action",
                    "CupertinoActionContainer",
                    "content" to ids("inner_btn"),
                    "onClick" to clickEvent("outer"),
                ),
                component(
                    "inner_btn",
                    "CupertinoButton",
                    "label" to JsonPrimitive("Tap"),
                    "onClick" to clickEvent("inner"),
                ),
                component(
                    "row",
                    "CupertinoRow",
                    "content" to ids("c1", "c2"),
                ),
                component(
                    "c1",
                    "CupertinoText",
                    "text" to JsonPrimitive("A"),
                    "modifier" to json("""[{"type":"align","alignment":"Center"}]"""),
                ),
                component("c2", "CupertinoText", "text" to JsonPrimitive("B")),
            )
        val reasonerCodes = reasoner.evaluate(badTree, "test/cupertino").map { it.code }.toSet()
        assertTrue(SurfaceLinter.NESTED_INTERACTIVE in reasonerCodes)
        assertTrue(SurfaceLinter.SCOPE_MISMATCH in reasonerCodes)
        assertTrue(SurfaceLinter.ROW_MISSING_WEIGHT in reasonerCodes)
    }

    // T3
    @Test
    fun foundationCatalogInheritsSemanticScopeAndLayoutFindingsWithoutHardcodedNames() {
        val validator = validatorFor(foundationCatalog)
        val linter = SurfaceLinter(listOf(validator))
        val reasoner = OntologyReasoner.fromValidators(listOf(validator))

        val components =
            listOf(
                component("root", "Column", "content" to ids("field", "modal", "md", "row")),
                component("field", "BasicTextField", "value" to JsonPrimitive("raw literal")),
                component(
                    "modal",
                    "Modal",
                    "trigger" to JsonPrimitive("open_btn"),
                    "content" to ids("modal_body"),
                ),
                component(
                    "open_btn",
                    "BasicButton",
                    "content" to ids("open_label"),
                    "onClick" to clickEvent("open"),
                ),
                component("open_label", "BasicText", "text" to JsonPrimitive("Open")),
                component("modal_body", "BasicText", "text" to JsonPrimitive("Modal content")),
                component("md", "BasicText", "text" to JsonPrimitive("# Raw Heading")),
                component("row", "Row", "content" to ids("r1", "r2")),
                component("r1", "BasicText", "text" to JsonPrimitive("Left")),
                component("r2", "BasicText", "text" to JsonPrimitive("Right")),
            )
        val lintCodes =
            linter
                .lint(
                    listOf(create("s1", *components.toTypedArray(), catalogId = "test/foundation"))
                )
                .map { it.code }
                .toSet()
        assertTrue(SurfaceLinter.UNBOUND_FORM_INPUTS in lintCodes)
        assertTrue(SurfaceLinter.MODAL_TRIGGER_REDUNDANT_ACTION in lintCodes)
        assertTrue(SurfaceLinter.RAW_MARKDOWN_IN_TEXT in lintCodes)
        assertTrue(SurfaceLinter.ROW_MISSING_WEIGHT in lintCodes)

        val scopedViolations =
            mapOfComponents(
                component("root", "Column", "content" to ids("btn", "child_aligned")),
                component(
                    "btn",
                    "BasicButton",
                    "content" to ids("nested_field"),
                    "onClick" to clickEvent("go"),
                ),
                component("nested_field", "BasicTextField", "value" to json("""{"@path":"/a"}""")),
                component(
                    "child_aligned",
                    "BasicText",
                    "text" to JsonPrimitive("Bad"),
                    "modifier" to json("""[{"type":"align","alignment":"Center"}]"""),
                ),
            )
        val findings = reasoner.evaluate(scopedViolations, "test/foundation")
        assertTrue(findings.any { it.code == SurfaceLinter.NESTED_INTERACTIVE })
        assertTrue(findings.any { it.code == SurfaceLinter.SCOPE_MISMATCH })
    }

    // T4
    @Test
    fun nestedInteractiveRejectsNestedControlsButPermitsSchemaAllowedAndOverlayNavigationWrappers() {
        val reasoner = OntologyReasoner.fromCatalogs(listOf(material3Catalog))

        val directNested =
            mapOfComponents(
                component("root", "M3Column", "content" to ids("outer")),
                component(
                    "outer",
                    "M3TextButton",
                    "content" to ids("inner"),
                    "onClick" to clickEvent("outer"),
                ),
                component(
                    "inner",
                    "M3TextButton",
                    "content" to ids("inner_txt"),
                    "onClick" to clickEvent("inner"),
                ),
                component("inner_txt", "M3Text", "text" to JsonPrimitive("Nested")),
            )
        val directFindings =
            reasoner.evaluate(directNested, "test/material3").filter {
                it.code == SurfaceLinter.NESTED_INTERACTIVE
            }
        assertTrue(directFindings.isNotEmpty())
        assertTrue(directFindings.all { it.severity == LintSeverity.ERROR })

        val indirectNested =
            mapOfComponents(
                component("root", "M3Column", "content" to ids("btn")),
                component(
                    "btn",
                    "M3TextButton",
                    "content" to ids("row"),
                    "onClick" to clickEvent("tap"),
                ),
                component("row", "M3Row", "content" to ids("chk")),
                component("chk", "M3Checkbox", "value" to json("""{"@path":"/flag"}""")),
            )
        val indirectFindings =
            reasoner.evaluate(indirectNested, "test/material3").filter {
                it.code == SurfaceLinter.NESTED_INTERACTIVE
            }
        assertTrue(indirectFindings.isNotEmpty())
        assertTrue(indirectFindings.all { it.severity == LintSeverity.ERROR })

        val allowedTree =
            mapOfComponents(
                component("root", "M3Column", "content" to ids("seg_row", "dialog", "nav")),
                component(
                    "seg_row",
                    "M3SingleChoiceSegmentedButtonRow",
                    "content" to ids("seg_a", "seg_b"),
                    "value" to json("""{"@path":"/mode"}"""),
                ),
                component(
                    "seg_a",
                    "M3SegmentedButton",
                    "key" to JsonPrimitive("a"),
                    "label" to JsonPrimitive("seg_a_lbl"),
                    "onClick" to clickEvent("a"),
                ),
                component("seg_a_lbl", "M3Text", "text" to JsonPrimitive("A")),
                component(
                    "seg_b",
                    "M3SegmentedButton",
                    "key" to JsonPrimitive("b"),
                    "label" to JsonPrimitive("seg_b_lbl"),
                    "onClick" to clickEvent("b"),
                ),
                component("seg_b_lbl", "M3Text", "text" to JsonPrimitive("B")),
                component(
                    "dialog",
                    "M3AlertDialog",
                    "trigger" to JsonPrimitive("dlg_trigger"),
                    "confirmButton" to JsonPrimitive("dlg_confirm"),
                    "text" to JsonPrimitive("dlg_body"),
                ),
                component("dlg_trigger", "M3Text", "text" to JsonPrimitive("Open")),
                component("dlg_body", "M3Text", "text" to JsonPrimitive("Confirm?")),
                component(
                    "dlg_confirm",
                    "M3TextButton",
                    "content" to ids("dlg_confirm_lbl"),
                    "onClick" to clickEvent("confirm"),
                ),
                component("dlg_confirm_lbl", "M3Text", "text" to JsonPrimitive("OK")),
                component("nav", "M3NavigationBar", "content" to ids("nav_btn")),
                component(
                    "nav_btn",
                    "M3TextButton",
                    "content" to ids("nav_lbl"),
                    "onClick" to clickEvent("home"),
                ),
                component("nav_lbl", "M3Text", "text" to JsonPrimitive("Home")),
            )
        val allowedFindings =
            reasoner.evaluate(allowedTree, "test/material3").filter {
                it.code == SurfaceLinter.NESTED_INTERACTIVE
            }
        assertTrue(allowedFindings.isEmpty(), "unexpected nested interactive: $allowedFindings")
    }

    // T5
    @Test
    fun scopeMismatchAndMissingA11yLabelEnforcePropertyModifierScopesAndIconButtonLabels() {
        val reasoner = OntologyReasoner.fromCatalogs(listOf(basicCatalog, material3Catalog))

        val badPropertyScope =
            mapOfComponents(
                component("root", "Card", "child" to JsonPrimitive("weighted_prop")),
                component(
                    "weighted_prop",
                    "Text",
                    "text" to JsonPrimitive("Weighted"),
                    "weight" to JsonPrimitive(1),
                ),
            )
        val propFindings =
            reasoner.evaluate(badPropertyScope, "test/basic").filter {
                it.code == SurfaceLinter.SCOPE_MISMATCH
            }
        assertTrue(propFindings.isNotEmpty())
        assertTrue(propFindings.all { it.severity == LintSeverity.ERROR })

        val badModifierScopes =
            mapOfComponents(
                component("root", "Box", "children" to ids("weight_in_box", "nested_col")),
                component(
                    "weight_in_box",
                    "Text",
                    "text" to JsonPrimitive("Bad weight"),
                    "modifier" to json("""[{"type":"weight","weight":1}]"""),
                ),
                component("nested_col", "Column", "children" to ids("align_in_col")),
                component(
                    "align_in_col",
                    "Text",
                    "text" to JsonPrimitive("Bad align"),
                    "modifier" to json("""[{"type":"align","alignment":"Center"}]"""),
                ),
            )
        val modFindings =
            reasoner.evaluate(badModifierScopes, "test/basic").filter {
                it.code == SurfaceLinter.SCOPE_MISMATCH
            }
        assertEquals(
            2,
            modFindings.size,
            "expected both weight-in-Box and align-in-Column: $modFindings",
        )
        assertTrue(modFindings.all { it.severity == LintSeverity.ERROR })

        val validScopes =
            mapOfComponents(
                component("root", "Column", "children" to ids("row", "box")),
                component(
                    "row",
                    "Row",
                    "children" to ids("r1", "r2"),
                    "modifier" to json("""[{"type":"weight","weight":1}]"""),
                ),
                component(
                    "r1",
                    "Text",
                    "text" to JsonPrimitive("One"),
                    "weight" to JsonPrimitive(1),
                ),
                component(
                    "r2",
                    "Text",
                    "text" to JsonPrimitive("Two"),
                    "modifier" to json("""[{"type":"weight","weight":1}]"""),
                ),
                component("box", "Box", "children" to ids("b1")),
                component(
                    "b1",
                    "Text",
                    "text" to JsonPrimitive("Centered"),
                    "modifier" to json("""[{"type":"align","alignment":"Center"}]"""),
                ),
            )
        assertTrue(
            reasoner.evaluate(validScopes, "test/basic").none {
                it.code == SurfaceLinter.SCOPE_MISMATCH
            }
        )

        val validM3Scopes =
            mapOfComponents(
                component("root", "M3Column", "content" to ids("m3row")),
                component(
                    "m3row",
                    "M3Row",
                    "content" to ids("m1", "m2"),
                    "modifier" to json("""[{"type":"weight","weight":1}]"""),
                ),
                component(
                    "m1",
                    "M3Text",
                    "text" to JsonPrimitive("A"),
                    "modifier" to json("""[{"type":"weight","weight":1}]"""),
                ),
                component(
                    "m2",
                    "M3Text",
                    "text" to JsonPrimitive("B"),
                    "modifier" to json("""[{"type":"weight","weight":1}]"""),
                ),
            )
        assertTrue(
            reasoner.evaluate(validM3Scopes, "test/material3").none {
                it.code == SurfaceLinter.SCOPE_MISMATCH
            }
        )

        val missingA11y =
            mapOfComponents(
                component(
                    "root",
                    "M3Row",
                    "content" to ids("icon_btn", "labeled_icon_btn", "txt_btn"),
                ),
                component(
                    "icon_btn",
                    "M3IconButton",
                    "content" to ids("icon_only"),
                    "onClick" to clickEvent("close"),
                ),
                component("icon_only", "M3Icon", "icon" to JsonPrimitive("close")),
                component(
                    "labeled_icon_btn",
                    "M3IconButton",
                    "content" to ids("icon_labeled"),
                    "onClick" to clickEvent("save"),
                    "@accessibility" to json("""{"label":"Save item"}"""),
                ),
                component("icon_labeled", "M3Icon", "icon" to JsonPrimitive("save")),
                component(
                    "txt_btn",
                    "M3TextButton",
                    "content" to ids("txt_lbl"),
                    "onClick" to clickEvent("ok"),
                ),
                component("txt_lbl", "M3Text", "text" to JsonPrimitive("OK")),
            )
        val a11yFindings =
            reasoner.evaluate(missingA11y, "test/material3").filter {
                it.code == SurfaceLinter.MISSING_A11Y_LABEL
            }
        assertEquals(1, a11yFindings.size, "expected only icon_btn to trigger: $a11yFindings")
        assertTrue("icon_btn" in a11yFindings.single().jsonPointer)
    }

    // T6
    @Test
    fun layoutHeuristicsAndCyclicOrDeepTreeRefusalsAreIterativeAndSanitized() {
        val reasoner = OntologyReasoner.fromCatalogs(listOf(basicCatalog))

        val unweightedRow =
            mapOfComponents(
                component("root", "Row", "children" to ids("t1", "f1")),
                component("t1", "Text", "text" to JsonPrimitive("Label")),
                component("f1", "TextField", "value" to json("""{"@path":"/form/name"}""")),
            )
        assertTrue(
            reasoner.evaluate(unweightedRow, "test/basic").any {
                it.code == SurfaceLinter.ROW_MISSING_WEIGHT
            }
        )

        val weightedRow =
            mapOfComponents(
                component("root", "Row", "children" to ids("t1", "f1")),
                component(
                    "t1",
                    "Text",
                    "text" to JsonPrimitive("Label"),
                    "modifier" to json("""[{"type":"weight","weight":1}]"""),
                ),
                component(
                    "f1",
                    "TextField",
                    "value" to json("""{"@path":"/form/name"}"""),
                    "modifier" to json("""[{"type":"weight","weight":1}]"""),
                ),
            )
        assertTrue(
            reasoner.evaluate(weightedRow, "test/basic").none {
                it.code == SurfaceLinter.ROW_MISSING_WEIGHT
            }
        )

        val templateOutsideScrollable =
            mapOfComponents(
                component(
                    "root",
                    "Column",
                    "children" to json("""{"componentId":"row_tpl","path":"/items"}"""),
                ),
                component("row_tpl", "Text", "text" to json("""{"@path":"title"}""")),
            )
        assertTrue(
            reasoner.evaluate(templateOutsideScrollable, "test/basic").any {
                it.code == SurfaceLinter.DEEP_NON_SCROLLABLE
            }
        )

        val deepVerticalChildren =
            (1..12).map { idx ->
                component("item_$idx", "Text", "text" to JsonPrimitive("Row $idx"))
            }
        val deepNonScrollable =
            mapOfComponents(
                column("root", *(1..12).map { "item_$it" }.toTypedArray()),
                *deepVerticalChildren.toTypedArray(),
            )
        assertTrue(
            reasoner.evaluate(deepNonScrollable, "test/basic").any {
                it.code == SurfaceLinter.DEEP_NON_SCROLLABLE
            }
        )

        val templateInsideScrollable =
            mapOfComponents(
                component(
                    "root",
                    "List",
                    "children" to json("""{"componentId":"row_tpl","path":"/items"}"""),
                ),
                component("row_tpl", "Text", "text" to json("""{"@path":"title"}""")),
            )
        assertTrue(
            reasoner.evaluate(templateInsideScrollable, "test/basic").none {
                it.code == SurfaceLinter.DEEP_NON_SCROLLABLE
            }
        )

        val hostileId = "bad\nid\u0007<a2ui>" + "x".repeat(100)
        val cyclic =
            mapOfComponents(
                column("root", hostileId),
                column(hostileId, "b"),
                column("b", hostileId),
            )
        val cycleFindings = reasoner.evaluate(cyclic, "test/basic")
        val cycleError = cycleFindings.firstOrNull { it.code == SurfaceLinter.CYCLIC_OR_DEEP_TREE }
        assertTrue(cycleError != null, "expected CYCLIC_OR_DEEP_TREE, got $cycleFindings")
        assertEquals(LintSeverity.ERROR, cycleError.severity)
        assertSanitizedAndCapped(cycleError, maxEcho = AgentLimits().maxEchoedValueChars)

        val shallowLimits = AgentLimits(maxJsonDepth = 4)
        val shallowReasoner = OntologyReasoner.fromCatalogs(listOf(basicCatalog), shallowLimits)
        val overDepth =
            mapOfComponents(
                column("root", "d1"),
                column("d1", "d2"),
                column("d2", "d3"),
                column("d3", "d4"),
                column("d4", "d5"),
                column("d5", "d6"),
                component("d6", "Text", "text" to JsonPrimitive("Leaf")),
            )
        val depthFindings = shallowReasoner.evaluate(overDepth, "test/basic")
        val depthError = depthFindings.firstOrNull { it.code == SurfaceLinter.CYCLIC_OR_DEEP_TREE }
        assertTrue(
            depthError != null,
            "expected CYCLIC_OR_DEEP_TREE for over-depth, got $depthFindings",
        )
        assertEquals(LintSeverity.ERROR, depthError.severity)
        assertSanitizedAndCapped(depthError, maxEcho = shallowLimits.maxEchoedValueChars)
    }

    // T7
    @Test
    fun resolveRoleAndEnclosingFormInputsAreDeterministicAndNonMutating() {
        val reasoner =
            OntologyReasoner.fromCatalogs(
                listOf(basicCatalog, foundationCatalog, material3Catalog, cupertinoCatalog)
            )

        val m3TwoWayInputs =
            reasoner.resolveRole("input", "test/material3", requiredTraits = setOf("two_way"))
        assertEquals(
            m3TwoWayInputs,
            reasoner.resolveRole("input", "test/material3", requiredTraits = setOf("two_way")),
        )
        assertTrue("M3Checkbox" in m3TwoWayInputs)
        assertTrue("M3OutlinedTextField" in m3TwoWayInputs)
        assertFalse("M3SegmentedButton" in m3TwoWayInputs)

        val preferred = reasoner.resolveRole("container", "test/basic", preferredName = "Card")
        assertEquals("Card", preferred.firstOrNull())
        assertEquals(
            listOf("CupertinoActionContainer", "CupertinoButton"),
            reasoner.resolveRole("action", "test/cupertino"),
        )
        assertEquals(
            listOf("CupertinoButton", "CupertinoActionContainer"),
            reasoner.resolveRole("action", "test/cupertino", preferredName = "CupertinoButton"),
        )
        assertEquals(
            listOf("BasicText"),
            reasoner.resolveRole(
                "display",
                "test/foundation",
                requiredTraits = setOf("plain_text"),
            ),
        )
        assertTrue(reasoner.resolveRole("input", "test/nonexistent").isEmpty())

        val components =
            mapOfComponents(
                column("root", "form_col", "other_col"),
                column("form_col", "title", "email", "agree", "unbound", "submit_btn"),
                component("title", "Text", "text" to JsonPrimitive("Sign Up")),
                component("email", "TextField", "value" to json("""{"@path":"/form/email"}""")),
                component("agree", "CheckBox", "value" to json("""{"@path":"/form/agree"}""")),
                component("unbound", "TextField", "value" to JsonPrimitive("literal")),
                component(
                    "submit_btn",
                    "Button",
                    "child" to JsonPrimitive("submit_lbl"),
                    "action" to clickEvent("register"),
                ),
                component("submit_lbl", "Text", "text" to JsonPrimitive("Submit")),
                column("other_col", "outside_field"),
                component(
                    "outside_field",
                    "TextField",
                    "value" to json("""{"@path":"/outside/field"}"""),
                ),
            )
        val snapshot = components.toMap()

        val bindings = reasoner.enclosingFormInputs(components, "submit_btn", "test/basic")
        assertEquals(snapshot, components)
        assertEquals(
            listOf(
                FormInputBinding(componentId = "email", path = "/form/email", valueType = "string"),
                FormInputBinding(
                    componentId = "agree",
                    path = "/form/agree",
                    valueType = "boolean",
                ),
            ),
            bindings,
        )
    }

    // T8
    @Test
    fun reasoningOver200NodeSurfaceCompletesUnderOneMillisecondMedian() {
        val reasoner = OntologyReasoner.fromCatalogs(listOf(basicCatalog))
        val components = LinkedHashMap<String, JsonObject>()
        val rowIds = ArrayList<String>()
        // 1 root + 49 rows * 4 nodes (Row + Text + TextField + Text) = 197 + 3 = 200 nodes
        for (i in 0 until 49) {
            val rowId = "row_$i"
            val labelId = "lbl_$i"
            val fieldId = "fld_$i"
            val suffixId = "sfx_$i"
            rowIds += rowId
            components[rowId] =
                component(rowId, "Row", "children" to ids(labelId, fieldId, suffixId))
            components[labelId] =
                component(
                    labelId,
                    "Text",
                    "text" to JsonPrimitive("Field $i"),
                    "modifier" to json("""[{"type":"weight","weight":1}]"""),
                )
            components[fieldId] =
                component(
                    fieldId,
                    "TextField",
                    "value" to json("""{"@path":"/form/f$i"}"""),
                    "modifier" to json("""[{"type":"weight","weight":2}]"""),
                )
            components[suffixId] =
                component(
                    suffixId,
                    "Text",
                    "text" to JsonPrimitive("Hint"),
                    "modifier" to json("""[{"type":"weight","weight":1}]"""),
                )
        }
        val listId = "scroll_list"
        val submitId = "submit_btn"
        val submitLabelId = "submit_lbl"
        components["root"] = column("root", listId, submitId)
        components[listId] =
            component(listId, "List", "children" to JsonArray(rowIds.map(::JsonPrimitive)))
        components[submitId] =
            component(
                submitId,
                "Button",
                "child" to JsonPrimitive(submitLabelId),
                "action" to clickEvent("save"),
            )
        components[submitLabelId] =
            component(submitLabelId, "Text", "text" to JsonPrimitive("Save"))
        assertEquals(200, components.size)

        repeat(50) { reasoner.evaluate(components, "test/basic") }

        val samples = ArrayList<Duration>(21)
        repeat(21) {
            samples += measureTime { reasoner.evaluate(components, "test/basic") }
        }
        val median = samples.sorted()[samples.size / 2]
        assertTrue(
            median < 1.milliseconds,
            "expected < 1 ms median for 200-node reasoning, got $median (samples=$samples)",
        )
    }

    @Test
    fun templateSubtreeTraversalUnrootedOrderDiamondDagsAndFeedbackHostsWorkAccurately() {
        val templateCatalog =
            catalogOf(
                "test/templates",
                componentDef(
                    "List",
                    role = "container",
                    traits = listOf("has_children", "scrollable"),
                    props =
                        arrayOf(
                            "children" to commonRef("ChildList"),
                            "modifier" to localModifierRef(),
                        ),
                ),
                componentDef(
                    "Column",
                    role = "container",
                    traits = listOf("has_children"),
                    props =
                        arrayOf(
                            "content" to scopedSlot("ChildList", "ColumnScope"),
                            "modifier" to localModifierRef(),
                        ),
                ),
                componentDef(
                    "Box",
                    role = "container",
                    traits = listOf("has_children"),
                    props =
                        arrayOf(
                            "content" to commonRef("ChildList"),
                            "modifier" to localModifierRef(),
                        ),
                ),
                componentDef(
                    "ToastHost",
                    role = "feedback",
                    traits = listOf("has_children", "interactive", "two_way"),
                    props =
                        arrayOf(
                            "content" to commonRef("Child"),
                            "modifier" to localModifierRef(),
                        ),
                ),
                componentDef(
                    "Btn",
                    role = "action",
                    traits = listOf("has_children", "interactive"),
                    props =
                        arrayOf(
                            "content" to commonRef("ChildList"),
                            "onClick" to "{}",
                            "modifier" to localModifierRef(),
                        ),
                ),
                componentDef(
                    "Chk",
                    role = "input",
                    traits = listOf("interactive", "two_way"),
                    valueType = "boolean",
                    props = arrayOf("value" to commonRef("DynamicBoolean")),
                ),
                componentDef(
                    "Txt",
                    role = "display",
                    traits = listOf("plain_text"),
                    props =
                        arrayOf(
                            "text" to commonRef("DynamicString"),
                            "weight" to requiredScopeProp("ColumnScope"),
                        ),
                ),
            )
        val reasoner = OntologyReasoner.fromCatalogs(listOf(templateCatalog))

        val scrollableTemplateTree =
            mapOfComponents(
                component(
                    "root",
                    "List",
                    "children" to json("""{"componentId":"c0","path":"/items"}"""),
                ),
                component("c0", "Column", "content" to ids("c1")),
                component("c1", "Column", "content" to ids("c2")),
                component("c2", "Column", "content" to ids("c3")),
                component("c3", "Column", "content" to ids("c4")),
                component("c4", "Column", "content" to ids("c5")),
                component("c5", "Txt", "text" to JsonPrimitive("ok")),
            )
        assertTrue(
            reasoner.evaluate(scrollableTemplateTree, "test/templates").none {
                it.code == SurfaceLinter.DEEP_NON_SCROLLABLE
            }
        )

        val scopedTemplateRoot =
            mapOfComponents(
                component(
                    "root",
                    "List",
                    "children" to json("""{"componentId":"tpl_txt","path":"/items"}"""),
                ),
                component(
                    "tpl_txt",
                    "Txt",
                    "text" to JsonPrimitive("bad"),
                    "weight" to JsonPrimitive(1),
                ),
            )
        assertTrue(
            reasoner.evaluate(scopedTemplateRoot, "test/templates").any {
                it.code == SurfaceLinter.SCOPE_MISMATCH
            }
        )

        val templateCycle =
            mapOfComponents(
                component(
                    "root",
                    "List",
                    "children" to json("""{"componentId":"loop_box","path":"/items"}"""),
                ),
                component("loop_box", "Box", "content" to ids("root")),
            )
        assertTrue(
            reasoner.evaluate(templateCycle, "test/templates").any {
                it.code == SurfaceLinter.CYCLIC_OR_DEEP_TREE
            }
        )

        // Child listed before unrooted parent must still traverse parent -> child.
        val unrootedReverse =
            mapOfComponents(
                component("child_chk", "Chk", "value" to json("""{"@path":"/flag"}""")),
                component(
                    "parent_btn",
                    "Btn",
                    "content" to ids("child_chk"),
                    "onClick" to clickEvent(),
                ),
            )
        assertTrue(
            reasoner.evaluate(unrootedReverse, "test/templates").any {
                it.code == SurfaceLinter.NESTED_INTERACTIVE
            }
        )

        // Shared node reached via non-interactive branch first and interactive branch second.
        val diamondTree =
            mapOfComponents(
                component("root", "Box", "content" to ids("plain_box", "outer_btn")),
                component("plain_box", "Box", "content" to ids("shared_box")),
                component(
                    "outer_btn",
                    "Btn",
                    "content" to ids("shared_box"),
                    "onClick" to clickEvent("tap"),
                ),
                component("shared_box", "Box", "content" to ids("shared_chk")),
                component("shared_chk", "Chk", "value" to json("""{"@path":"/ok"}""")),
            )
        val diamondFindings = reasoner.evaluate(diamondTree, "test/templates")
        assertTrue(diamondFindings.none { it.code == SurfaceLinter.CYCLIC_OR_DEEP_TREE })
        assertTrue(diamondFindings.any { it.code == SurfaceLinter.NESTED_INTERACTIVE })

        // Feedback host wrapper (e.g. ToastHost) must not block inner action buttons.
        val feedbackTree =
            mapOfComponents(
                component("root", "ToastHost", "content" to JsonPrimitive("inner_btn")),
                component(
                    "inner_btn",
                    "Btn",
                    "content" to ids("inner_txt"),
                    "onClick" to clickEvent(),
                ),
                component("inner_txt", "Txt", "text" to JsonPrimitive("Save")),
            )
        assertTrue(
            reasoner.evaluate(feedbackTree, "test/templates").none {
                it.code == SurfaceLinter.NESTED_INTERACTIVE
            }
        )
    }

    private fun assertSanitizedAndCapped(finding: OntologyFinding, maxEcho: Int) {
        for (text in listOf(finding.message, finding.hint, finding.jsonPointer)) {
            assertFalse(text.any { it.isISOControl() || it.category == CharCategory.FORMAT }, text)
            assertFalse("<a2ui" in text.lowercase(), text)
            assertFalse("</a2ui" in text.lowercase(), text)
        }
        assertTrue(finding.message.length <= 200 && finding.hint.length <= 200)
        assertTrue(finding.jsonPointer.length <= 1024)
        assertFalse("x".repeat(maxEcho + 1) in finding.message, finding.message)
        assertFalse("x".repeat(maxEcho + 1) in finding.hint, finding.hint)
    }

    @Test
    fun `infers schema fallback ontology for third-party catalog and resolves via selectComponent with overlay priority`() {
        val rawThirdParty =
            RcCatalog.fromJson(
                Json.parseToJsonElement(
                        """
                        {
                          "protocolVersion": "1.0",
                          "catalogId": "urn:thirdparty:raw:1",
                          "components": {
                            "VendorLabel": {
                              "type": "object",
                              "properties": {
                                "component": { "const": "VendorLabel" },
                                "text": { "${'$'}ref": "common_types.json#/${'$'}defs/DynamicString" }
                              }
                            },
                            "VendorSwitch": {
                              "type": "object",
                              "properties": {
                                "component": { "const": "VendorSwitch" },
                                "value": { "${'$'}ref": "common_types.json#/${'$'}defs/DynamicBoolean" }
                              }
                            },
                            "VendorRow": {
                              "type": "object",
                              "properties": {
                                "component": { "const": "VendorRow" },
                                "modifier": { "type": "array" },
                                "children": { "${'$'}ref": "common_types.json#/${'$'}defs/ChildList", "x-scope": "RowScope" }
                              }
                            },
                            "VendorAltButton": {
                              "type": "object",
                              "properties": {
                                "component": { "const": "VendorAltButton" },
                                "label": { "type": "string" },
                                "action": { "${'$'}ref": "common_types.json#/${'$'}defs/Action" }
                              }
                            }
                          }
                        }
                        """
                    )
                    .jsonObject
            )

        val overlay =
            OntologyOverlay.parse(
                """
                {
                  "version": 1,
                  "catalogId": "urn:thirdparty:raw:1",
                  "overrides": {
                    "VendorAltButton": {
                      "addTraits": ["primary_action"],
                      "priority": 20
                    }
                  }
                }
                """
                    .trimIndent()
            )
        val reasoner =
            OntologyReasoner.fromCatalogs(
                listOf(rawThirdParty, basicCatalog),
                overlay = overlay,
            )

        val pickedSwitch =
            reasoner.selectComponent(
                catalogIds = listOf("urn:thirdparty:raw:1", "test/basic"),
                role = "input",
                requiredTraits = setOf("toggle_input"),
                valueType = "boolean",
            )
        assertEquals("VendorSwitch", pickedSwitch?.componentName)
        assertEquals("urn:thirdparty:raw:1", pickedSwitch?.catalogId)

        val pickedRow =
            reasoner.selectComponent(
                catalogIds = listOf("urn:thirdparty:raw:1"),
                role = "container",
                requiredTraits = setOf("horizontal_container"),
            )
        assertEquals("VendorRow", pickedRow?.componentName)
        assertEquals(listOf("children"), pickedRow?.ontology?.paramOrder)

        val pickedButton =
            reasoner.selectComponent(
                catalogIds = listOf("urn:thirdparty:raw:1", "test/basic"),
                role = "action",
                preferredTraits = setOf("primary_action"),
            )
        assertEquals("VendorAltButton", pickedButton?.componentName)
        assertTrue(
            "plain_text" in reasoner.ontologyOf("VendorLabel", "urn:thirdparty:raw:1").traits
        )
    }

    @Test
    fun `ROW_MULTI_TEXT_MISSING_WEIGHT excludes fixed-size siblings and already weighted children`() {
        val sizedRow =
            mapOfComponents(
                component("root", "Row", "children" to ids("left", "right")),
                component(
                    "left",
                    "Text",
                    "text" to JsonPrimitive("Fixed"),
                    "modifier" to json("""[{"type":"size","width":120}]"""),
                ),
                component("right", "Text", "text" to JsonPrimitive("Flexible")),
            )
        val reasoner = OntologyReasoner.fromCatalogs(listOf(basicCatalog))
        assertTrue(
            reasoner.evaluate(sizedRow, "test/basic").none {
                it.code == OntologyReasoner.ROW_MULTI_TEXT_MISSING_WEIGHT
            },
            "Fixed-width sibling + 1 unconstrained child must not trigger ROW_MULTI_TEXT_MISSING_WEIGHT",
        )
    }
}
