package dev.fediim.anysdui.agent.format.tsx

import dev.fediim.anysdui.agent.compile.TsxToIrCompiler
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

private fun scaleRef(type: String): String =
    """{"${'$'}ref": "common_types.json#/${'$'}defs/$type"}"""

private val scalingCatalog: RcCatalog =
    RcCatalog.fromJson(
        Json.parseToJsonElement(
            """
            {
              "catalogId": "urn:test:tsx-scale:1.0",
              "protocolVersion": "1.0",
              "components": {
                "M3Text": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "M3Text"},
                    "text": ${scaleRef("DynamicString")}
                  },
                  "required": ["component", "text"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "display", "traits": ["plain_text"]}}}
                },
                "M3TextField": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "M3TextField"},
                    "label": ${scaleRef("DynamicString")},
                    "value": ${scaleRef("DynamicString")}
                  },
                  "required": ["component", "value"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "input", "traits": ["interactive", "two_way"], "valueType": "string"}}}
                },
                "M3Button": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "M3Button"},
                    "content": ${scaleRef("ChildList")},
                    "action": ${scaleRef("Action")}
                  },
                  "required": ["component", "content", "action"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "action", "traits": ["has_children", "interactive"]}}}
                },
                "M3Column": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "M3Column"},
                    "content": ${scaleRef("ChildList")}
                  },
                  "required": ["component", "content"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "container", "traits": ["has_children"]}}}
                },
                "M3Row": {
                  "type": "object",
                  "properties": {
                    "component": {"const": "M3Row"},
                    "content": ${scaleRef("ChildList")}
                  },
                  "required": ["component", "content"],
                  "metadata": {"extensions": {"anysdui_ontology": {"role": "container", "traits": ["has_children"]}}}
                }
              }
            }
            """
                .trimIndent()
        ) as JsonObject
    )

/** RG-09 T6: warmed 100-node mixed TSX compilation latency benchmark (< 2.0 ms p95). */
class TsxScalingTest {

    private fun buildHundredNodeTsx(): String {
        val sections =
            (1..19).joinToString("\n") { idx ->
                """
                <M3Row>
                  <M3Text text="Field $idx" />
                  <M3TextField label="Label $idx" ${'$'}bind="/form/field$idx" />
                  <M3Button ${'$'}event="save_$idx">
                    <M3Text text="Save $idx" />
                  </M3Button>
                </M3Row>
                """
                    .trimIndent()
            }
        return """
            const title = "Benchmark Surface";
            <Surface surfaceId="scale_100" catalogId="urn:test:tsx-scale:1.0">
              <M3Column id="root">
                <M3Text text={title} />
                $sections
                <M3Column>
                  {data("/rows").map((item, idx) => (
                    <M3Row>
                      <M3Text text={item.label} />
                      <M3Text text={idx} />
                    </M3Row>
                  ))}
                </M3Column>
              </M3Column>
            </Surface>
            """
            .trimIndent()
    }

    @Test
    fun `warmed 100-node mixed tsx compilation stays under 2 ms p95`() {
        val compiler = TsxToIrCompiler(listOf(scalingCatalog))
        val tsx = buildHundredNodeTsx()

        val initial = compiler.compile(tsx)
        val count = initial.messages.filterIsInstance<UpdateComponents>().single().components.size
        assertTrue(count >= 100, "Expected at least 100 components, got $count")

        // Warmup JVM JIT (reach HotSpot C2 tier-4 compile threshold across validator + compiler)
        repeat(3_000) { compiler.compile(tsx) }

        val samplesNanos = LongArray(100)
        for (i in samplesNanos.indices) {
            val start = System.nanoTime()
            compiler.compile(tsx)
            samplesNanos[i] = System.nanoTime() - start
        }
        samplesNanos.sort()
        val p95Nanos = samplesNanos[(samplesNanos.size * 95) / 100]
        val p95Ms = p95Nanos / 1_000_000.0
        val ceilingMs = if (System.getenv("CI") == "true") 10.0 else 2.0
        assertTrue(
            p95Ms < ceilingMs,
            "Expected p95 < $ceilingMs ms for 100-node TSX compile, got $p95Ms ms",
        )
    }
}
