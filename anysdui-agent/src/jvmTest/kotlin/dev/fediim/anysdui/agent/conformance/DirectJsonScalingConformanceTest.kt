package dev.fediim.anysdui.agent.conformance

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.format.directjson.DirectJsonFormatFactory
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.fail
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int

/**
 * Upstream `direct_json/scaling.yaml`: how the cost of the parser grows with the size of the
 * payload. The 7 cases are timed, so they depend on the machine.
 *
 * A timing case that turns red later, locally or in CI, is rerun alone on a quiet machine. It is
 * never listed and never retuned; if it is red again alone it is escalated as a finding. On CI
 * (`CI=true`) every `max_ratio` is doubled ([CI_RATIO_SLACK]): the shared runners are noisy enough
 * to put a linear case above 8 even alone; local runs keep the suite's ratios. A listed
 * case that passes later is rerun alone too; if it passes alone it is intermittent and escalated,
 * and it is never deleted or relisted to get back to green (contract/a2ui-agent/PROVENANCE.md).
 *
 * The case for protocol 0.9 reports the protocol cause and never a ratio.
 */
class DirectJsonScalingConformanceTest {
    @Test
    fun directJsonScalingSuite() =
        CatalogConformance.runSuite(
            "direct_json/scaling",
            mapOf(
                "top" to
                    setOf(
                        "name",
                        "action",
                        "args",
                        "operation",
                        "baseline",
                        "chunk_size",
                        "payload",
                        "size",
                        "sizes",
                        "max_ratio",
                    ),
                "args" to setOf("format", "catalog", "progressive_keys"),
            ),
            ::scalingCase,
        )

    @Test
    fun payloadOfWritesRepeatsAndSeparators() {
        val template =
            Json.parseToJsonElement("""["a", {"repeat":"x{i}{i}","separator":","}, "b"]""")
        assertEquals("ax00,x11,x22b", payloadOf(template as JsonArray, 3))
        val joined = Json.parseToJsonElement("""[{"repeat":"y{i}"}]""") as JsonArray
        assertEquals("y0y1", payloadOf(joined, 2))
    }

    @Test
    fun payloadOfRefusesWhatItDoesNotRead() {
        for ((element, named) in
            listOf(
                """{"repeat":"x","bogus":1}""" to "bogus",
                """{"repeat":1}""" to "repeat",
                """{"repeat":"x","separator":2}""" to "separator",
                "5" to "5",
            )) {
            val template = Json.parseToJsonElement("[$element]") as JsonArray
            assertContains(
                assertFailsWith<AssertionError> { payloadOf(template, 2) }.message!!,
                named,
            )
        }
    }

    @Test
    fun alternatingMediansRunsEveryWarmUpFirstThenAlternates() {
        val log = ArrayList<String>()
        val medians = alternatingMedians(2, 3, listOf({ log += "a" }, { log += "b" }))
        assertEquals(2, medians.size)
        assertEquals(listOf("a", "a", "b", "b") + List(3) { listOf("a", "b") }.flatten(), log)
    }

    @Test
    fun theGrowthCaseThatGrowsFasterThanItsLimitFailsOnTheRatio() =
        assertFails(
            "above max_ratio",
            GROWTH.replace("[50, 200]", "[50, 2000]").replace("1000", "2"),
        )

    @Test
    fun anOperationThatIsNotMeasuredFailsNamingIt() =
        assertFails("process_messages", GROWTH.replace("\"compile\"", "\"process_messages\""))

    @Test
    fun parseChunkWithoutAChunkSizeFailsNamingIt() =
        assertFails("chunk_size", PARSE.replace("\"chunk_size\": 16,", ""))

    @Test
    fun anEmptyPayloadFailsTheWorkCheckForCompileAndParseChunk() {
        assertFails("work check", GROWTH.replace(PAYLOAD, """["[]"]"""))
        assertFails("work check", PARSE.replace(PAYLOAD, """["[]"]"""))
    }

    @Test
    fun theExpressFormatFailsNamingIt() =
        assertFails("express", GROWTH.replace("\"direct_json\"", "\"express\""))

    @Test
    fun aPayloadWithNoRepeatFailsTheWorkCheck() =
        assertFails(
            "work check",
            GROWTH.replace(
                PAYLOAD,
                """["[{\"version\": \"1.0\", \"createSurface\": {\"surfaceId\": \"s1\", \"catalogId\": \"conformance/simplified\"}}]"]""",
            ),
        )

    @Test
    fun streamingMoreThanItCostsToCompileFailsOnTheRatio() =
        assertFails(
            "above max_ratio",
            PARSE.replace("measure_growth", "measure_overhead")
                .replace("\"sizes\": [50, 200]", "\"baseline\": \"compile\", \"size\": 2000")
                .replace("\"chunk_size\": 16", "\"chunk_size\": 1")
                .replace("1000", "1.01"),
        )

    @Test
    fun sizesThatShrinkFailNamingThem() =
        assertFails("sizes", GROWTH.replace("[50, 200]", "[400, 100]"))

    @Test fun aGrowthCaseWithinItsLimitPasses() = scalingCase(inlineCase(GROWTH))

    @Test
    fun protocol09FailsOnTheProtocolBeforeAnyTiming() =
        assertFails(
            "protocol 0.9",
            GROWTH.replace("simplified_catalog_v1_0", "streaming_catalog_v0_9")
                .replace(PAYLOAD, """["[]"]"""),
        )

    private fun assertFails(cause: String, case: String) =
        assertContains(
            assertFailsWith<AssertionError> { scalingCase(inlineCase(case)) }.message!!,
            cause,
            ignoreCase = true,
        )

    private companion object {
        const val PAYLOAD =
            """["[{\"version\": \"1.0\", \"createSurface\": {\"surfaceId\": \"s1\", \"catalogId\": \"conformance/simplified\"}}, {\"version\": \"1.0\", \"updateComponents\": {\"surfaceId\": \"s1\", \"components\": [", {"repeat": "{\"id\": \"item_{i}\", \"component\": \"Text\", \"text\": \"Item number {i}\"}", "separator": ", "}, "]}}]"]"""

        /** Case (a) with sizes and ratio that (f) passes. */
        val GROWTH =
            """{"name": "inline", "action": "measure_growth", "args": {"format": "direct_json", "catalog": "test_data/catalogs/simplified_catalog_v1_0.json"}, "operation": "compile", "payload": $PAYLOAD, "sizes": [50, 200], "max_ratio": 1000}"""

        val PARSE = GROWTH.replace("\"compile\"", "\"parse_chunk\", \"chunk_size\": 16")

        fun inlineCase(text: String) =
            AgentCase("direct_json/scaling", Json.parseToJsonElement(text) as JsonObject)
    }
}

/** The factor on every `max_ratio` when `CI=true`, as GitHub Actions sets it. */
internal const val CI_RATIO_SLACK = 2.0

/**
 * Writes the template of a `payload` at size [n]: a string element is copied, and `{repeat,
 * separator}` writes `repeat` [n] times with each `{i}` replaced by 0..n-1 and `separator` between
 * copies.
 *
 * @throws AssertionError naming an element kind, key or value it does not read.
 */
internal fun payloadOf(template: JsonArray, n: Int): String = buildString {
    for (element in template) {
        if (element is JsonPrimitive && element.isString) {
            append(element.content)
            continue
        }
        if (element !is JsonObject)
            fail("payload element $element is neither a string nor an object")
        element.keys
            .firstOrNull { it != "repeat" && it != "separator" }
            ?.let {
                fail("payload element has the key $it, which is not read")
            }
        val repeat =
            CatalogConformance.text(element, "repeat") ?: fail("repeat is missing or not a string")
        val separator =
            if ("separator" in element)
                CatalogConformance.text(element, "separator") ?: fail("separator is not a string")
            else ""
        append((0 until n).joinToString(separator) { repeat.replace("{i}", it.toString()) })
    }
}

/**
 * Runs every block `warmups` times, block after block, then `runs` rounds that time each block once
 * in turn with `System.nanoTime`, and returns each block's median in nanoseconds.
 */
internal fun alternatingMedians(warmups: Int, runs: Int, blocks: List<() -> Unit>): List<Long> {
    for (block in blocks) repeat(warmups) { block() }
    val times = blocks.map { ArrayList<Long>() }
    repeat(runs) {
        blocks.forEachIndexed { index, block ->
            val start = System.nanoTime()
            block()
            times[index] += System.nanoTime() - start
        }
    }
    return times.map { it.sorted()[it.size / 2] }
}

/**
 * Runs one `measure_growth` or `measure_overhead` case and fails, in this order, on: a field it
 * does not read (RFC-0008 AD-12 for a format other than Direct JSON), a catalog of protocol 0.9, a
 * payload whose work check fails, or a ratio above `max_ratio`.
 *
 * The work check (lesson benchmark-result-flat) holds at every size: the payload compiles to at
 * least one message, the chunked parse ends with the same messages, and the larger size compiles to
 * a longer encoding. Timing follows `scaling.yaml`: the format is built once, each block runs once
 * untimed, then 5 alternating rounds are timed and their medians compared. The case prints both
 * medians and the ratio.
 *
 * `maxMessagesPerResponse` is raised to the larger payload's message count when that is over 64
 * (L4); the other limits stay at their defaults, so healing stays on.
 */
internal fun scalingCase(case: AgentCase) {
    val args = CatalogConformance.args(case)
    FacadeConformance.requireDirectJson(args)
    val overhead =
        when (case.action) {
            "measure_growth" -> false
            "measure_overhead" -> true
            else -> fail("action ${case.action} is not measure_growth or measure_overhead")
        }
    val operation = CatalogConformance.text(case.raw, "operation")
    if (operation != "parse_chunk" && operation != "compile")
        fail("operation $operation is not parse_chunk or compile")
    val chunkSize = (case.raw["chunk_size"] as? JsonPrimitive)?.int
    if (operation == "parse_chunk" && chunkSize == null) fail("parse_chunk has no chunk_size")
    val sizes: List<Int>
    if (overhead) {
        if (CatalogConformance.text(case.raw, "baseline") != "compile")
            fail("overhead has no baseline: compile")
        sizes = listOf((case.raw["size"] as? JsonPrimitive)?.int ?: fail("overhead has no size"))
    } else {
        sizes = (case.raw["sizes"] as? JsonArray)?.map { (it as JsonPrimitive).int }.orEmpty()
        if (sizes.size != 2 || sizes[0] >= sizes[1])
            fail("sizes $sizes are not two sizes with the smaller first")
    }
    val maxRatio =
        ((case.raw["max_ratio"] as? JsonPrimitive)?.double ?: fail("max_ratio is missing")) *
            (if (System.getenv("CI") == "true") CI_RATIO_SLACK else 1.0)
    val template = case.raw["payload"] as? JsonArray ?: fail("payload is missing")

    val catalogPath = CatalogConformance.text(args, "catalog") ?: fail("catalog is missing")
    val document =
        Json.parseToJsonElement(
            (AgentConformanceSuite.resolveUpstreamPath(catalogPath)
                    ?: fail("no vendored file for $catalogPath"))
                .readText()
        ) as JsonObject
    val protocol = CatalogConformance.text(document, "protocolVersion") ?: "1.0"
    if (protocol.removePrefix("v") != "1.0")
        fail("protocol $protocol is out of scope (RFC-0008 AD-12)")

    val payloads = sizes.associateWith { payloadOf(template, it) }
    val messageCount = Regex(""""version"\s*:""").findAll(payloads.getValue(sizes.last())).count()
    val limits = AgentLimits(maxMessagesPerResponse = maxOf(64, messageCount))
    val format =
        DirectJsonFormatFactory(
                progressiveKeys = CatalogConformance.names(args["progressive_keys"]).toSet()
            )
            .createFormat(DirectJsonConformance.catalogs(case), emptyList(), limits)

    fun compile(payload: String): List<A2uiMessage> = format.createParser().compile(payload)
    fun streamed(payload: String): List<A2uiMessage> {
        val parser = format.createParser()
        val parts = ArrayList<ResponsePart>()
        "<a2ui-json>$payload</a2ui-json>".chunked(chunkSize!!).forEach {
            parts += parser.parseChunk(it)
        }
        parts += parser.finishChunks()
        return parts.filterIsInstance<A2uiPart>().filter { it.isFinal }.flatMap { it.a2ui }
    }
    fun encoded(messages: List<A2uiMessage>): Int =
        A2uiJson.encodeToString(ListSerializer(A2uiMessageSerializer), messages).length

    val compiled = payloads.mapValues { compile(it.value) }
    for ((size, messages) in compiled) if (messages.isEmpty())
        fail("work check: size $size compiles to no message")
    if (operation == "parse_chunk" || overhead)
        for ((size, payload) in payloads) if (streamed(payload) != compiled.getValue(size))
            fail("work check: size $size streams to other messages than it compiles to")
    if (!overhead && encoded(compiled.getValue(sizes[1])) <= encoded(compiled.getValue(sizes[0])))
        fail("work check: the larger size compiles to no more than the smaller")

    val run: (String) -> () -> Unit =
        if (operation == "parse_chunk") { payload -> { streamed(payload) } }
        else { payload -> { compile(payload) } }
    val ratio: Double
    if (overhead) {
        val payload = payloads.getValue(sizes[0])
        val (streaming, compiling) =
            alternatingMedians(1, 5, listOf({ streamed(payload) }, { compile(payload) }))
        ratio = streaming.toDouble() / maxOf(compiling, 1)
        println(
            "${case.key}: parse_chunk $streaming ns, compile $compiling ns, ratio $ratio, " +
                "max $maxRatio"
        )
    } else {
        val (small, large) = alternatingMedians(1, 5, sizes.map { run(payloads.getValue(it)) })
        ratio = large.toDouble() / maxOf(small, 1)
        println(
            "${case.key}: $small ns at ${sizes[0]}, $large ns at ${sizes[1]}, ratio $ratio, " +
                "max $maxRatio"
        )
    }
    if (ratio > maxRatio) fail("ratio $ratio is above max_ratio $maxRatio")
}
