package dev.fediim.anysdui.agent.format.callsyntax

import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.validation.stringOf
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

private val streamingCatalog: RcCatalog =
    RcCatalog.fromJson(
        Json.parseToJsonElement(
            """
            {
              "catalogId": "urn:test:callsyntax:stream",
              "protocolVersion": "1.0",
              "components": {
                "Text": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "Text"},
                    "text": {"${'$'}ref": "common_types.json#/${'$'}defs/DynamicString"}
                  },
                  "required": ["component", "text"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "display", "traits": ["markdown"], "paramOrder": ["text"]}}}
                },
                "Column": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "Column"},
                    "children": {"${'$'}ref": "common_types.json#/${'$'}defs/ChildList"}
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
                }
              }
            }
            """
                .trimIndent()
        ) as JsonObject
    )

class PartialCallSyntaxSnapshotTest {

    @Test
    fun `streaming heals open blocks prunes incomplete trailing calls deduplicates and emits STRICT valid partials`() {
        val parser = CallSyntaxParser(listOf(streamingCatalog))
        assertTrue(parser.supportsStreaming)

        val p1 = parser.parseChunk("<a2ui-call>\nColumn {\n  Text(\"Header\")\n")
        val a1 = p1.filterIsInstance<A2uiPart>().singleOrNull()
        assertFalse(a1?.isFinal ?: true)
        assertTrue(parser.isInBlock)

        // Incomplete trailing Button missing required action must be pruned rather than emitting
        // invalid partial
        val p2 = parser.parseChunk("  Button(\"Pay\", ")
        assertTrue(p2.filterIsInstance<A2uiPart>().isEmpty())

        // Once action finishes, new valid partial is emitted
        val p3 = parser.parseChunk("event(\"pay\"))\n")
        val a3 = p3.filterIsInstance<A2uiPart>().single()
        assertFalse(a3.isFinal)
        val comps3 = a3.a2ui.filterIsInstance<UpdateComponents>().flatMap { it.components }
        assertTrue(comps3.any { stringOf(it["component"]) == "Button" })

        val p4 = parser.parseChunk("}\n</a2ui-call>") + parser.finishChunks()
        val finalPart = p4.filterIsInstance<A2uiPart>().single()
        assertTrue(finalPart.isFinal)
        assertFalse(parser.isInBlock)
    }

    @Test
    fun `unclosed call block fails on finishChunks`() {
        val parser = CallSyntaxParser(listOf(streamingCatalog))
        parser.parseChunk("<a2ui-call>\nColumn {\n  Text(\"Open\")")
        assertFailsWith<A2uiParseException> { parser.finishChunks() }
    }
}
