package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * #432: the opt-in [SurfaceHostLimits] of RFC-0004 B.8, each at its limit and one past it, on
 * STRICT and LENIENT hosts.
 */
class SurfaceHostLimitsTest {

    // The preset without its repaint rate: these tests read the host right after `apply`.
    private val a2a = SurfaceHostLimits.A2A.copy(maxRepaintsPerSecond = null)
    private val maxBytes = 256 * 1024

    private fun hosts(limits: SurfaceHostLimits) =
        listOf(ValidationMode.STRICT, ValidationMode.LENIENT).map {
            SurfaceHost(validationMode = it, limits = limits)
        }

    private fun node(id: String, extra: Pair<String, JsonElement>? = null) = buildJsonObject {
        put("id", id)
        put("component", "Leaf")
        extra?.let { put(it.first, it.second) }
    }

    /**
     * `root` and `n - 1` leaves `c1`…, with no edges: nothing but the limits can refuse them on a
     * host with no validator.
     */
    private fun nodes(n: Int) = listOf(node("root")) + (1 until n).map { node("c$it") }

    private fun SurfaceHost.errors() = emittedErrors.toList()

    private fun JsonObject.encodedSize() = toString().encodeToByteArray().size

    /** An object `{"k":"…"}` that encodes to exactly [bytes] bytes. */
    private fun modelOf(bytes: Int) = buildJsonObject {
        put("k", "a".repeat(bytes - 8))
    }
        .also { assertEquals(bytes, it.encodedSize()) }

    @Test
    fun aSurfaceTakesTheComponentLimitAndNotOneMore() {
        for (host in hosts(a2a)) {
            host.apply(CreateSurface("at", components = nodes(200)))
            assertEquals(200, host.surfaces.getValue("at").components.size)
            assertEquals(emptyList(), host.errors())

            host.apply(CreateSurface("over", components = nodes(201)))
            assertTrue("over" !in host.surfaces, "${host.validationMode}")
            val error = assertIs<A2uiError.Validation>(host.errors().single())
            assertEquals("/components", error.path)
            assertTrue("201" in error.message && "200" in error.message, error.message)
        }
    }

    @Test
    fun anUpdateCountsOnlyTheIdsTheSurfaceDoesNotHold() {
        for (host in hosts(a2a)) {
            host.apply(CreateSurface("s", components = nodes(200)))
            host.apply(UpdateComponents("s", listOf(node("extra"))))
            assertEquals(
                200,
                host.surfaces.getValue("s").components.size,
                "one new id is one too many",
            )
            assertEquals(1, host.errors().size)

            val changed =
                listOf("c1", "c2", "c3").map { node(it, "label" to JsonPrimitive("changed")) }
            host.apply(UpdateComponents("s", changed))
            assertEquals(
                1,
                host.errors().size,
                "ids the surface holds are not counted twice: ${host.errors()}",
            )
            assertEquals(
                JsonPrimitive("changed"),
                host.surfaces.getValue("s").components.getValue("c1").props["label"],
            )
        }
    }

    @Test
    fun anIdThatIsNotAStringIsCountedAsItIsStored() {
        // The runtime stores a component under its id's content whatever the JSON type, so the
        // limit counts it too.
        val numbered = buildJsonObject {
            put("id", 7)
            put("component", "Leaf")
        }
        for (host in hosts(a2a)) {
            host.apply(CreateSurface("s", components = nodes(200)))
            host.apply(UpdateComponents("s", listOf(numbered)))
            assertEquals(200, host.surfaces.getValue("s").components.size, "${host.validationMode}")
            val error =
                assertIs<A2uiError.Validation>(
                    host.errors().single(),
                    "the limit's error, in ${host.validationMode}",
                )
            assertEquals("/components", error.path)
        }
    }

    @Test
    fun theComponentLimitIsJudgedBeforeTheMessageIsWalked() {
        var deep: JsonElement = JsonPrimitive("leaf")
        repeat(SurfaceHost.MAX_NESTING_DEPTH) { deep = buildJsonObject { put("k", deep) } }
        for (host in hosts(a2a)) {
            host.apply(
                CreateSurface(
                    "s",
                    components = listOf(node("root", "data" to deep)) + nodes(201).drop(1),
                )
            )
            val error =
                assertIs<A2uiError.Validation>(
                    host.errors().single(),
                    "the limit's error, not the depth rule's",
                )
            assertEquals("/components", error.path)

            // More entries than the limit is refused by the count alone, even when they share one
            // id.
            host.apply(CreateSurface("repeats", components = List(201) { node("root") }))
            assertEquals(2, host.errors().size)
            assertTrue(host.surfaces.isEmpty())
        }
    }

    @Test
    fun aHostTakesTheSurfaceLimitAndNotOneMore() {
        for (host in hosts(a2a)) {
            repeat(16) { host.apply(CreateSurface("s$it")) }
            assertEquals(16, host.surfaces.size)
            assertEquals(emptyList(), host.errors())

            host.apply(CreateSurface("s16"))
            assertEquals(16, host.surfaces.size)
            val error = assertIs<A2uiError.Surface>(host.errors().single())
            assertEquals(SurfaceHost.SURFACE_LIMIT_EXCEEDED, error.code)
            assertEquals("s16", error.surfaceId)

            host.apply(CreateSurface("s0"))
            assertEquals(
                A2uiError.INTEGRITY_ERROR,
                host.errors().last().code,
                "a held id is a duplicate, also at capacity",
            )

            host.apply(DeleteSurface("s0"))
            host.apply(CreateSurface("s16"))
            assertTrue("s16" in host.surfaces, "a deleted surface frees its place")
            assertEquals(2, host.errors().size)
        }
    }

    @Test
    fun aDataModelTakesTheByteLimitAndNotOneMore() {
        for (host in hosts(a2a)) {
            host.apply(CreateSurface("s"))
            val model = host.surfaces.getValue("s").dataModel
            host.apply(UpdateDataModel("s", "/k", JsonPrimitive("a".repeat(maxBytes - 8))))
            assertEquals(maxBytes, model.root.encodedSize())
            assertEquals(emptyList(), host.errors())

            host.apply(UpdateDataModel("s", "/k", JsonPrimitive("a".repeat(maxBytes - 7))))
            assertEquals(maxBytes, model.root.encodedSize(), "the refused write changed nothing")
            val error = assertIs<A2uiError.Validation>(host.errors().single())
            assertEquals("/path", error.path)
            assertEquals("data_write_rejected", error.detailCode)

            host.apply(
                UpdateDataModel("s", "/", buildJsonObject { put("k", "a".repeat(maxBytes - 7)) })
            )
            assertEquals(maxBytes, model.root.encodedSize(), "a root replacement is judged too")
            assertEquals(2, host.errors().size)
        }
    }

    @Test
    fun theDataModelLimitCountsBytesNotCharacters() {
        val text = "\u00e9".repeat(maxBytes / 2 - 3)
        val candidate = buildJsonObject { put("k", text) }
        assertEquals(maxBytes + 2, candidate.encodedSize())
        assertTrue(candidate.toString().length < maxBytes)
        for (host in hosts(a2a)) {
            host.apply(CreateSurface("s"))
            host.apply(UpdateDataModel("s", "/k", JsonPrimitive(text)))
            assertEquals(JsonObject(emptyMap()), host.surfaces.getValue("s").dataModel.root)
            assertEquals(1, host.errors().size)
        }
    }

    @Test
    fun aCreateSurfaceDataModelIsJudgedByTheSameLimit() {
        for (host in hosts(a2a)) {
            host.apply(CreateSurface("at", dataModel = modelOf(maxBytes)))
            assertTrue("at" in host.surfaces)
            assertEquals(emptyList(), host.errors())

            host.apply(CreateSurface("over", dataModel = modelOf(maxBytes + 1)))
            assertTrue("over" !in host.surfaces)
            assertEquals("/dataModel", assertIs<A2uiError.Validation>(host.errors().single()).path)
        }
    }

    // While user input has the model over the limit, the agent may shrink it but not grow it.
    @Test
    fun anOverLimitModelAcceptsOnlyAWriteThatShrinksIt() {
        for (host in hosts(SurfaceHostLimits(maxDataModelBytes = 64))) {
            host.apply(CreateSurface("s"))
            val model = host.surfaces.getValue("s").dataModel
            model.trySet("/user", JsonPrimitive("u".repeat(100)))
            model.trySet("/other", JsonPrimitive("o".repeat(100)))

            host.apply(UpdateDataModel("s", "/agent", JsonPrimitive("x")))
            assertEquals(1, host.errors().size, "a growing write is refused")
            host.apply(UpdateDataModel("s", "/other", JsonPrimitive("o")))
            assertEquals(
                1,
                host.errors().size,
                "a shrinking write is accepted although the model is still over the limit",
            )
            assertEquals(JsonPrimitive("o"), model.root["other"])
        }
    }

    @Test
    fun aHostWithNoLimitsBehavesAsBefore() {
        for (host in hosts(SurfaceHostLimits())) {
            host.apply(CreateSurface("big", components = nodes(201)))
            repeat(17) { host.apply(CreateSurface("s$it")) }
            host.apply(UpdateDataModel("big", "/k", JsonPrimitive("a".repeat(maxBytes))))
            assertEquals(emptyList(), host.errors())
            assertEquals(18, host.surfaces.size)
            assertEquals(201, host.surfaces.getValue("big").components.size)
        }
        assertFailsWith<IllegalArgumentException> { SurfaceHostLimits(maxSurfaces = 0) }
        assertFailsWith<IllegalArgumentException> { SurfaceHostLimits(maxComponentsPerSurface = 0) }
        assertFailsWith<IllegalArgumentException> { SurfaceHostLimits(maxDataModelBytes = -1) }
    }

    @Test
    fun a2aIsTheDefaultLimitsWithTenRepaintsASecond() {
        assertEquals(
            SurfaceHostLimits.DEFAULT.copy(maxRepaintsPerSecond = 10),
            SurfaceHostLimits.A2A,
        )
    }

    /**
     * What `JsonElement.toString().encodeToByteArray()` gives, the size the limit has always meant.
     */
    private fun oracle(element: JsonElement): Long =
        element.toString().encodeToByteArray().size.toLong()

    private fun assertCounts(label: String, element: JsonElement) {
        val size = oracle(element)
        assertEquals(size, encodedBytes(element), label)
        for (limit in listOf(size - 1, size, size + 1)) {
            val counted = encodedBytes(element, stopAbove = limit)
            if (size <= limit) {
                assertEquals(size, counted, "$label, stopAbove $limit")
            } else {
                assertTrue(counted > limit && counted <= size, "$label, stopAbove $limit: $counted")
            }
        }
    }

    private val alphabet =
        listOf(
            "a",
            "b",
            "\"",
            "\\",
            "/",
            Char(0).toString(),
            Char(8).toString(),
            Char(10).toString(),
            Char(0x1F).toString(),
            Char(0x7F).toString(),
            Char(0xE9).toString(),
            Char(0x7FF).toString(),
            Char(0x800).toString(),
            Char(0x4E2D).toString(),
            charArrayOf(Char(0xD83D), Char(0xDE00)).concatToString(),
        )

    private fun randomText(random: Random) = buildString {
        repeat(random.nextInt(6)) { append(alphabet[random.nextInt(alphabet.size)]) }
    }

    private fun randomTree(random: Random, depth: Int): JsonElement =
        when (if (depth <= 0) random.nextInt(5) else random.nextInt(7)) {
            0 -> JsonPrimitive(randomText(random))
            1 -> JsonPrimitive(random.nextInt())
            2 -> JsonPrimitive(random.nextDouble())
            3 -> JsonPrimitive(random.nextBoolean())
            4 -> JsonNull
            5 -> JsonArray(List(random.nextInt(4)) { randomTree(random, depth - 1) })
            else ->
                JsonObject(
                    (0 until random.nextInt(4)).associate {
                        randomText(random) to randomTree(random, depth - 1)
                    }
                )
        }

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun theCounterMatchesTheEncoder() {
        val everyControl = (0..0x1F).map { Char(it) }.joinToString("")
        val pair = charArrayOf(Char(0xD83D), Char(0xDE00)).concatToString()
        val awkward =
            everyControl +
                "\"\\" +
                Char(0x7F) +
                Char(0x2028) +
                Char(0x7FF) +
                Char(0x800) +
                Char(0xFFFF) +
                pair +
                Char(0x4E2D) +
                Char(0x6587)
        var chain: JsonElement = JsonPrimitive(1)
        repeat(64) { chain = JsonObject(mapOf("k" to chain)) }
        val cases =
            mutableListOf<Pair<String, JsonElement>>(
                "ascii" to modelOf(maxBytes),
                "two bytes" to buildJsonObject { put("k", Char(0xE9).toString().repeat(500)) },
                "awkward value" to buildJsonObject { put("k", awkward) },
                "awkward key" to buildJsonObject { put(awkward, 1) },
                "awkward both" to buildJsonObject { put(awkward, awkward) },
                "numbers" to
                    buildJsonObject {
                        put("i", 1)
                        put("l", Long.MAX_VALUE)
                        put("d1", 1.0)
                        put("d2", -0.0)
                        put("d3", 1e300)
                        put("t", true)
                        put("f", false)
                        put("n", JsonNull)
                        put("u", JsonUnquotedLiteral("1e5"))
                    },
                "empty object" to JsonObject(emptyMap()),
                "empty list" to JsonArray(emptyList()),
                "string" to JsonPrimitive("a\"b"),
                "number" to JsonPrimitive(5),
                "null" to JsonNull,
                "lists three deep" to
                    JsonArray(
                        listOf(
                            JsonArray(
                                listOf(
                                    JsonArray(
                                        listOf(JsonPrimitive(1), JsonNull, JsonPrimitive("s"))
                                    )
                                )
                            ),
                            JsonArray(emptyList()),
                            JsonObject(emptyMap()),
                        )
                    ),
                "a thousand items" to JsonArray(List(1000) { JsonPrimitive(it) }),
                "a thousand strings" to JsonArray(List(1000) { JsonPrimitive("item $it") }),
                "64 levels" to chain,
            )
        val random = Random(707)
        repeat(200) { cases += "random $it" to randomTree(random, depth = 5) }
        for ((label, element) in cases) assertCounts(label, element)
    }

    @Test
    fun aLoneSurrogateCountsThreeBytes() {
        // Built from the code, as a literal escape does not survive every tool.
        for (code in listOf(0xD800, 0xDBFF, 0xDC00, 0xDFFF)) {
            val counted = encodedBytes(JsonPrimitive(Char(code).toString()))
            assertEquals(5L, counted, "U+${code.toString(16)}")
            assertTrue(counted >= oracle(JsonPrimitive(Char(code).toString())))
        }
        assertEquals(7L, encodedBytes(JsonPrimitive("a" + Char(0xD800) + "b")))
        // A high surrogate at the end of a string has no pair to complete.
        assertEquals(7L, encodedBytes(JsonPrimitive("a" + Char(0xD83D) + "b")))
        assertEquals(7L, encodedBytes(JsonPrimitive("ab" + Char(0xD83D))))
    }

    @Test
    fun theCounterStopsAtTheFirstBytePastTheLimit() {
        val endlessList = JsonArray(EndlessList())
        val endlessObject = JsonObject(EndlessMap())
        assertTrue(encodedBytes(endlessList, stopAbove = 3) > 3)
        assertTrue(encodedBytes(endlessObject, stopAbove = 3) > 3)
        // Nested, the walk stops inside the endless container too.
        val wrapped = JsonObject(mapOf("a" to JsonArray(listOf(endlessList, endlessObject))))
        assertTrue(encodedBytes(wrapped, stopAbove = 12) > 12)
    }

    // The model is over the limit through a write with no ceiling, as user input can leave it.
    @Test
    fun theShrinkRuleKeepsItsExactBoundary() {
        for (host in hosts(SurfaceHostLimits(maxDataModelBytes = 64))) {
            host.apply(CreateSurface("s"))
            val model = host.surfaces.getValue("s").dataModel
            assertEquals(null, model.trySet("/user", JsonPrimitive("u".repeat(100))))

            host.apply(UpdateDataModel("s", "/user", JsonPrimitive("v".repeat(100))))
            assertEquals(1, host.errors().size, "the same size is refused, ${host.validationMode}")
            assertEquals(JsonPrimitive("u".repeat(100)), model.root["user"])

            host.apply(UpdateDataModel("s", "/user", JsonPrimitive("v".repeat(99))))
            assertEquals(1, host.errors().size, "one byte smaller is accepted")
            assertEquals(JsonPrimitive("v".repeat(99)), model.root["user"])
        }
    }

    private fun pointerOf(segments: List<String>) =
        segments.joinToString("") { "/" + DataModel.encodeSegment(it) }

    /** Applies the write to a model with no ceiling and checks the delta against [size]. */
    private fun assertDelta(
        label: String,
        initial: JsonObject,
        segments: List<String>,
        value: JsonElement?,
        size: (JsonElement) -> Long = ::oracle,
    ) {
        val model = DataModel(initial)
        if (value == null) model.delete(pointerOf(segments))
        else model.trySet(pointerOf(segments), value)
        assertEquals(
            size(model.root) - size(initial),
            encodedSizeDelta(initial, model.root, segments),
            label,
        )
    }

    private fun obj(json: String) =
        kotlinx.serialization.json.Json.parseToJsonElement(json) as JsonObject

    @Test
    fun theSizeDeltaEqualsTheDifferenceOfTheCounts() {
        val random = Random(707)
        val model =
            DataModel(JsonObject(mapOf("a" to randomTree(random, 3), "b" to randomTree(random, 3))))
        repeat(500) { step ->
            val before = model.root
            val segments = mutableListOf<String>()
            var current: JsonElement = before
            repeat(random.nextInt(4)) {
                val next =
                    when (val c = current) {
                        is JsonObject ->
                            c.entries
                                .filter { it.key.isNotEmpty() }
                                .randomOrNull(random)
                                ?.let { it.key to it.value }
                        is JsonArray ->
                            if (c.isEmpty()) null
                            else random.nextInt(c.size).let { it.toString() to c[it] }
                        else -> null
                    }
                if (next != null) {
                    segments += next.first
                    current = next.second
                }
            }
            if (segments.isEmpty() || random.nextInt(5) == 0)
                segments += listOf("n", "x", "5").random(random)
            val value = if (random.nextInt(6) == 0) null else randomTree(random, 2)
            if (value == null) model.delete(pointerOf(segments))
            else model.trySet(pointerOf(segments), value)
            assertEquals(
                oracle(model.root) - oracle(before),
                encodedSizeDelta(before, model.root, segments),
                "step $step at ${pointerOf(segments)}",
            )
        }
    }

    @Test
    fun theSizeDeltaCoversMembersListsAndEscapedText() {
        val base = obj("""{"o":{"a":1,"b":[1,2,3]},"p":5,"e":{},"l":[],"s":"x"}""")
        val one = JsonPrimitive(1)
        val cases =
            listOf(
                listOf("o", "c") to one,
                listOf("o", "a") to null,
                listOf("e", "first") to one,
                listOf("o", "b", "3") to one,
                listOf("o", "b", "4") to one,
                listOf("o", "b", "53") to one,
                listOf("l", "2") to one,
                listOf("o", "b", "1") to JsonNull,
                listOf("o", "b", "1") to null,
                listOf("o", "b", "2") to null,
                listOf("o", "b") to null,
                listOf("o", "b", "0") to JsonArray(listOf(one)),
                listOf("p", "x") to buildJsonObject { put("k", 1) },
                listOf("p") to buildJsonObject { put("k", "v") },
                listOf("q", "r", "s") to one,
                listOf("a\"b", "c\\d") to JsonPrimitive("q\"\\"),
                listOf("k" + Char(1) + Char(0x1F) + "~1/") to JsonPrimitive("\u00e9\u4e2d"),
                listOf("emoji") to
                    JsonPrimitive(charArrayOf(Char(0xD83D), Char(0xDE00)).concatToString()),
            )
        for ((segments, value) in cases) assertDelta(
            "${pointerOf(segments)} $value",
            base,
            segments,
            value,
        )
        assertEquals(0L, encodedSizeDelta(base, base, listOf("o")))
        // A lone surrogate counts 3 bytes, which the oracle's text does not.
        assertDelta(
            "lone surrogate",
            base,
            listOf("s"),
            JsonPrimitive("a" + Char(0xD800) + "b"),
            size = { encodedBytes(it) },
        )
    }

    @Test
    fun aCeilingWriteAfterAWarmUpCountsNothingOfTheRestOfTheModel() {
        var iterated = 0
        val inner = (0 until 50).associate { "k$it" to JsonPrimitive(it) }
        val counting =
            object : AbstractMap<String, JsonElement>() {
                override val entries: Set<Map.Entry<String, JsonElement>>
                    get() {
                        iterated++
                        return inner.entries
                    }
            }
        val items = JsonArray(List(100) { buildJsonObject { put("label", "i$it") } })
        val model = DataModel(JsonObject(mapOf("items" to items, "map" to JsonObject(counting))))
        val limit = 256 * 1024
        assertEquals(null, model.trySet("/items/1/label", JsonPrimitive("w"), limit))
        val warm = iterated
        assertTrue(warm > 0, "the warm-up counted the map")
        assertEquals(null, model.trySet("/items/3/label", JsonPrimitive("z"), limit))
        assertEquals(null, model.trySet("/items/4/label", JsonPrimitive("z"), limit))
        assertEquals(warm, iterated, "a write on a hit never walks the rest of the model")
    }

    @Test
    fun interleavedCeilingAndUnboundedWritesJudgeAsAFreshRecountDoes() {
        val random = Random(11)
        val limit = 150
        val model = DataModel(obj("""{"a":"x","l":[1,2,3],"c":{"d":"y"}}"""))
        val pointers = listOf("/a", "/b", "/c/d", "/l/1", "/l/6", "/c", "")
        repeat(300) { step ->
            val fresh = DataModel(model.root)
            val pointer = pointers.random(random)
            val value = JsonPrimitive("v".repeat(random.nextInt(60)))
            val expected: String?
            when (random.nextInt(8)) {
                0 -> {
                    model.reset(obj("""{"r":"${"r".repeat(random.nextInt(200))}"}"""))
                    fresh.reset(model.root)
                    expected = null
                }
                1 -> {
                    model.delete(pointer)
                    fresh.delete(pointer)
                    expected = null
                }
                2 -> {
                    expected = fresh.trySet(pointer, value, null)
                    assertEquals(expected, model.trySet(pointer, value, null), "step $step")
                }
                else -> {
                    expected = fresh.trySet(pointer, value, limit)
                    assertEquals(expected, model.trySet(pointer, value, limit), "step $step")
                }
            }
            assertEquals(fresh.root, model.root, "step $step $pointer")
        }
    }
}

private class EndlessList : AbstractList<JsonElement>() {
    override val size = 1_000_000

    override fun get(index: Int): JsonElement {
        check(index <= 1) { "the walk reached item $index" }
        return JsonPrimitive("x")
    }
}

private class EndlessMap : AbstractMap<String, JsonElement>() {
    override val entries: Set<Map.Entry<String, JsonElement>> =
        object : AbstractSet<Map.Entry<String, JsonElement>>() {
            override val size = 1_000_000

            override fun iterator() =
                object : Iterator<Map.Entry<String, JsonElement>> {
                    private var position = 0

                    override fun hasNext() = position < size

                    override fun next(): Map.Entry<String, JsonElement> {
                        val index = position++
                        check(index <= 1) { "the walk reached entry $index" }
                        return object : Map.Entry<String, JsonElement> {
                            override val key = "key$index"
                            override val value: JsonElement = JsonPrimitive("x")
                        }
                    }
                }
        }
}
