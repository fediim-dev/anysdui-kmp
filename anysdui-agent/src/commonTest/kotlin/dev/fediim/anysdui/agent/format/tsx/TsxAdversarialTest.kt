package dev.fediim.anysdui.agent.format.tsx

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.StructureCompileException
import dev.fediim.anysdui.agent.compile.TsxToIrCompiler
import dev.fediim.anysdui.agent.parser.A2uiParseException
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

private val adversarialCatalog: RcCatalog =
    RcCatalog.fromJson(
        Json.parseToJsonElement(
            """
            {
              "catalogId": "urn:test:tsx-adv:1.0",
              "protocolVersion": "1.0",
              "components": {
                "M3Text": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "M3Text"},
                    "text": {"${'$'}ref": "common_types.json#/${'$'}defs/DynamicString"}
                  },
                  "required": ["component", "text"]
                },
                "M3Column": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "M3Column"},
                    "content": {"${'$'}ref": "common_types.json#/${'$'}defs/ChildList"}
                  },
                  "required": ["component", "content"]
                }
              }
            }
            """
                .trimIndent()
        ) as JsonObject
    )

/**
 * RG-09 T4: adversarial security, injection, string-literal close-tag safety, and resource-bound
 * tests for TsxToIrCompiler and TsxParser.
 */
class TsxAdversarialTest {

    private fun wrapSurface(body: String): String =
        """<Surface surfaceId="adv" catalogId="urn:test:tsx-adv:1.0">$body</Surface>"""

    @Test
    fun `refuses js eval, arrow functions, template interpolation, binary ops, spreads, imports, and script tags`() {
        val compiler = TsxToIrCompiler(listOf(adversarialCatalog))
        val payloads =
            listOf(
                wrapSurface("""<M3Text text={eval("1+1")} />"""),
                wrapSurface("""<M3Text text={(() => "x")()} />"""),
                wrapSurface("""<M3Text text={`hello ${'$'}{name}`} />"""),
                wrapSurface("""<M3Text text={"a" + "b"} />"""),
                wrapSurface("""<M3Text {...evilProps} text="hi" />"""),
                """import React from "react"; ${wrapSurface("""<M3Text text="hi" />""")}""",
                wrapSurface("""<M3Column><script>alert(1)</script></M3Column>"""),
            )

        for (payload in payloads) {
            val ex =
                assertFailsWith<StructureCompileException>(
                    "Expected fail-closed refusal for: $payload"
                ) {
                    compiler.compile(payload)
                }
            assertNull(ex.cause, "Refusal must be cause-free")
            assertTrue(ex.errors.isNotEmpty())
        }

        assertFailsWith<StructureCompileException> {
            compiler.toStructureIr(wrapSurface("""<M3Column><script /></M3Column>"""))
        }
    }

    @Test
    fun `string literals and comments containing closing tags do not truncate blocks`() {
        val parser = TsxParser(listOf(adversarialCatalog))
        val response =
            """
            <a2ui-tsx>
            // comment mentioning </a2ui-tsx> and </M3Text>
            /* block comment with </a2ui-tsx> */
            <Surface surfaceId="safe_lit" catalogId="urn:test:tsx-adv:1.0">
              <M3Column>
                <M3Text id="t1" text="</M3Text>" />
                <M3Text id="t2" text="literal </a2ui-tsx> inside string" />
              </M3Column>
            </Surface>
            </a2ui-tsx>
            """
                .trimIndent()

        val parts = parser.parseResponse(response)
        val a2ui = assertIs<A2uiPart>(parts.single()).a2ui
        val comps = a2ui.filterIsInstance<UpdateComponents>().single().components
        val t1 = comps.first { it["id"]?.jsonPrimitive?.content == "t1" }
        val t2 = comps.first { it["id"]?.jsonPrimitive?.content == "t2" }
        assertEquals("</M3Text>", t1["text"]?.jsonPrimitive?.content)
        assertEquals("literal </a2ui-tsx> inside string", t2["text"]?.jsonPrimitive?.content)
    }

    @Test
    fun `spoofed closing tag in unquoted jsx attribute or text fails closed`() {
        val parser = TsxParser(listOf(adversarialCatalog))
        val spoofed =
            """
            <a2ui-tsx>
            <Surface surfaceId="spoof" catalogId="urn:test:tsx-adv:1.0">
              <M3Column>
                <M3Text text="ok" />
              </M3Column>
            </Surface>
            </a2ui-tsx>
            trailing <a2ui-tsx>unclosed
            """
                .trimIndent()
        val ex = assertFailsWith<A2uiParseException> { parser.parseResponse(spoofed) }
        assertNull(ex.cause)
    }

    @Test
    fun `enforces maxJsonDepth, maxBlockChars, and maxComponentsPerSurface iteratively`() {
        val limits =
            AgentLimits(maxJsonDepth = 8, maxBlockChars = 1_024, maxComponentsPerSurface = 5)
        val compiler = TsxToIrCompiler(listOf(adversarialCatalog), limits = limits)

        // Over-depth (deeply nested fragments > maxJsonDepth while keeping componentCount = 1)
        val depthCompiler =
            TsxToIrCompiler(
                listOf(adversarialCatalog),
                limits = AgentLimits(maxJsonDepth = 8, maxComponentsPerSurface = 200),
            )
        val openDepth = "<>".repeat(12)
        val closeDepth = "</>".repeat(12)
        val depthTsx = wrapSurface("""$openDepth<M3Text text="deep" />$closeDepth""")
        val depthEx =
            assertFailsWith<StructureCompileException> { depthCompiler.toStructureIr(depthTsx) }
        assertNull(depthEx.cause)
        assertFailsWith<StructureCompileException> { depthCompiler.compile(depthTsx) }

        // Over-size (> maxBlockChars)
        val hugeText = "x".repeat(limits.maxBlockChars + 50)
        val sizeTsx = wrapSurface("""<M3Text text="$hugeText" />""")
        val sizeEx = assertFailsWith<StructureCompileException> { compiler.compile(sizeTsx) }
        assertNull(sizeEx.cause)

        // Over-component (> maxComponentsPerSurface)
        val manyChildren =
            (1..(limits.maxComponentsPerSurface + 2)).joinToString("\n") {
                """<M3Text text="item $it" />"""
            }
        val countTsx = wrapSurface("""<M3Column>$manyChildren</M3Column>""")
        val countEx = assertFailsWith<StructureCompileException> { compiler.compile(countTsx) }
        assertNull(countEx.cause)

        // Parser also bounds block size via A2uiParseException (both unwrap and pre-strip compile)
        val parser = TsxParser(listOf(adversarialCatalog), limits = limits)
        val parseEx =
            assertFailsWith<A2uiParseException> {
                parser.parseResponse("<a2ui-tsx>$sizeTsx</a2ui-tsx>")
            }
        assertNull(parseEx.cause)

        val overhead = wrapSurface("""<M3Text text="" />""").length
        val innerOk =
            wrapSurface("""<M3Text text="${"x".repeat(limits.maxBlockChars - overhead - 2)}" />""")
        val fencedOverLimit = "```tsx\n$innerOk\n```"
        assertTrue(
            innerOk.length <= limits.maxBlockChars && fencedOverLimit.length > limits.maxBlockChars
        )
        assertFailsWith<A2uiParseException> { parser.compile(fencedOverLimit) }
    }

    @Test
    fun `rejects chained const depth bomb and exponential DAG expansion iteratively`() {
        val limits =
            AgentLimits(maxJsonDepth = 6, maxBlockChars = 512, maxComponentsPerSurface = 50)
        val compiler = TsxToIrCompiler(listOf(adversarialCatalog), limits = limits)

        // Chained const objects bypassing naive brace-depth counting
        val chainConsts =
            buildString {
                appendLine("const c0 = {k: 1};")
                for (i in 1..10) {
                    appendLine("const c$i = {k: c${i - 1}};")
                }
            } +
                """<Surface surfaceId="adv" catalogId="urn:test:tsx-adv:1.0" dataModel={{root: c10}}><M3Text text="ok" /></Surface>"""
        val depthEx = assertFailsWith<StructureCompileException> { compiler.compile(chainConsts) }
        assertNull(depthEx.cause)

        // Exponential DAG via repeated const references within small TSX character length
        val dagConsts =
            """
            const a0 = [1, 1, 1, 1, 1, 1];
            const a1 = [a0, a0, a0, a0, a0, a0];
            const a2 = [a1, a1, a1, a1, a1, a1];
            const a3 = [a2, a2, a2, a2, a2, a2];
            <Surface surfaceId="dag" catalogId="urn:test:tsx-adv:1.0" dataModel={{a: a3}}><M3Text text="ok" /></Surface>
            """
                .trimIndent()
        val dagEx = assertFailsWith<StructureCompileException> { compiler.compile(dagConsts) }
        assertNull(dagEx.cause)

        // Const before <Surface> with baseMessages stays CREATE rather than treating as EDIT
        val parser =
            TsxParser(
                listOf(adversarialCatalog),
                baseMessages =
                    listOf(CreateSurface(surfaceId = "prev", catalogId = "urn:test:tsx-adv:1.0")),
            )
        val surfaceWithConst =
            """
            const greeting = "Fresh surface";
            <Surface surfaceId="next" catalogId="urn:test:tsx-adv:1.0">
              <M3Text text={greeting} />
            </Surface>
            """
                .trimIndent()
        val msgs = parser.compile(surfaceWithConst)
        val created = assertIs<CreateSurface>(msgs.first())
        assertEquals("next", created.surfaceId)

        // Unexpected TsxExprChild in <Surface> and <Edit> is rejected
        assertFailsWith<StructureCompileException> {
            compiler.compile(
                """<Surface surfaceId="bad" catalogId="urn:test:tsx-adv:1.0">{data("/x")}<M3Text text="ok" /></Surface>"""
            )
        }
        assertFailsWith<StructureCompileException> {
            compiler.compile(
                """<Edit surfaceId="bad">{data("/x")}<M3Text id="t" text="ok" /></Edit>"""
            )
        }
    }
}
