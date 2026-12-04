package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class AstCanonicalizerTest {
    private fun obj(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject

    private fun canonicalizer(
        catalog: RcCatalog = basicCatalog,
        limits: AgentLimits = AgentLimits(),
    ) = AstCanonicalizer(listOf(CatalogValidator.fromJsonObject(catalog.toSchema())), limits)

    private fun canonical(vararg components: JsonObject, catalogId: String? = BASIC) =
        canonicalizer().canonicalize(components.toList(), catalogId)

    private fun List<JsonObject>.ids() = map { (it["id"] as JsonPrimitive).content }

    private fun JsonObject.slot(key: String) = getValue(key)

    private fun children(vararg items: JsonElement) = JsonArray(items.toList())

    private fun id(value: String) = JsonPrimitive(value)

    private fun strings(
        element: JsonElement,
        into: MutableList<String> = ArrayList(),
    ): List<String> {
        when (element) {
            is JsonPrimitive -> if (element.isString) into += element.content
            is JsonArray -> element.forEach { strings(it, into) }
            is JsonObject ->
                element.forEach { (key, value) ->
                    into += key
                    strings(value, into)
                }
        }
        return into
    }

    private val propertiesCatalog: RcCatalog =
        RcCatalog.fromJson(
            Json.parseToJsonElement(
                """
            {"catalogId": "test/props", "protocolVersion": "1.0", "components": {
              "Box": {"type": "object", "properties": {"component": {"const": "Box"},
                "properties": {"type": "object"}}, "required": ["component"]}
            }}
            """
            ) as JsonObject
        )

    // --- T1: unwrap

    @Test
    fun aPropertiesWrapperIsUnwrappedAfterTheExistingKeys() {
        val wrapped = obj("""{"id":"t","component":"Text","properties":{"text":"hi"}}""")
        assertEquals(
            obj("""{"id":"t","component":"Text","text":"hi"}"""),
            canonical(wrapped).single(),
        )
    }

    @Test
    fun aWrapperThatCannotBeUnwrappedStaysAsItIs() {
        val kept =
            listOf(
                // an inner key collides with a top-level key
                """{"id":"t","component":"Text","text":"a","properties":{"text":"b"}}""",
                // inner keys that would change what the component is
                """{"id":"t","component":"Text","properties":{"text":"b","id":"other"}}""",
                """{"id":"t","component":"Text","properties":{"text":"b","component":"Card"}}""",
                """{"id":"t","component":"Text","properties":{"text":"b","catalogId":"test/custom"}}""",
                // not an object
                """{"id":"t","component":"Text","text":"a","properties":"{\"text\":\"x\"}"}""",
                """{"id":"t","component":"Text","text":"a","properties":[{"text":"x"}]}""",
                // no definition
                """{"id":"t","component":"Nope","properties":{"text":"b"}}""",
            )
        for (text in kept) assertEquals(listOf(obj(text)), canonical(obj(text)), text)
    }

    @Test
    fun aCatalogThatDeclaresPropertiesKeepsTheWrapper() {
        val box = obj("""{"id":"b","component":"Box","properties":{"x":1}}""")
        assertEquals(
            listOf(box),
            canonicalizer(propertiesCatalog).canonicalize(listOf(box), "test/props"),
        )
    }

    // --- T2: hoist

    @Test
    fun anInlineChildOfAChildListIsHoistedAndReplacedByItsId() {
        val root = component("root", "Column", "children" to children(id("a"), text("b")))
        val out = canonical(text("a"), root)
        assertEquals(listOf("root", "a", "b"), out.ids())
        assertEquals(children(id("a"), id("b")), out.first().slot("children"))
        assertEquals(text("b"), out.last())
    }

    @Test
    fun anInlineChildOfAChildSlotAndItsGrandchildAreHoisted() {
        val inner = component("c", "Card", "child" to text("t"))
        val out = canonical(component("root", "Column", "children" to children(inner)))
        assertEquals(listOf("root", "c", "t"), out.ids())
        assertEquals(children(id("c")), out[0].slot("children"))
        assertEquals(id("t"), out[1].slot("child"))
        val card = canonical(component("root", "Card", "child" to text("b")))
        assertEquals(id("b"), card.first().slot("child"))
    }

    @Test
    fun whatIsNotAnInlineComponentOfASlotStaysWhereItIs() {
        val noId = obj("""{"component":"Text","text":"x"}""")
        val noName = obj("""{"id":"x","text":"x"}""")
        val template = JsonObject(mapOf("componentId" to id("t"), "path" to id("/items")))
        val cases =
            listOf(
                component("root", "Column", "children" to children(noId, noName)),
                component("root", "Column", "children" to template),
                component("root", "Column", "children" to children(text("a"))),
                text("a", "label" to text("inner")),
                component("root", "Card", "child" to JsonArray(emptyList())),
            )
        for (case in cases) assertEquals(case, canonical(case, text("a")).first(), case.toString())
    }

    @Test
    fun anInlineChildWithAReservedIdStaysInline() {
        val root = component("root", "Column", "children" to children(text("held"), text("free")))
        val out = canonicalizer().canonicalize(listOf(root), BASIC, setOf("held"))
        assertEquals(listOf("root", "free"), out.ids())
        assertEquals(children(text("held"), id("free")), out[0].slot("children"))
    }

    @Test
    fun onlyTheFirstOfTwoInlineChildrenWithOneIdIsHoisted() {
        val second = component("x", "Text", "text" to id("second"))
        val out = canonical(component("root", "Column", "children" to children(text("x"), second)))
        assertEquals(listOf("root", "x"), out.ids())
        assertEquals(children(id("x"), second), out[0].slot("children"))
    }

    @Test
    fun hoistingStopsAtTheComponentLimit() {
        val root =
            component(
                "root",
                "Column",
                "children" to children(text("a"), text("b"), text("c"), text("d")),
            )
        val out =
            canonicalizer(limits = AgentLimits(maxComponentsPerSurface = 3))
                .canonicalize(listOf(root), BASIC)
        assertEquals(listOf("root", "a", "b"), out.ids())
        assertEquals(children(id("a"), id("b"), text("c"), text("d")), out[0].slot("children"))
    }

    @Test
    fun aListOverTheLimitIsReturnedUnchanged() {
        val wrapped = obj("""{"id":"t0","component":"Text","properties":{"text":"hi"}}""")
        val input = listOf(wrapped) + (1..200).map { text("t$it") }
        assertEquals(201, input.size)
        assertEquals(input, canonicalizer().canonicalize(input, BASIC))
    }

    // --- T3: order

    @Test
    fun aBottomUpListIsOrderedTopDown() {
        val out = canonical(text("t"), card("c", "t"), column("root", "c"))
        assertEquals(listOf("root", "c", "t"), out.ids())
    }

    @Test
    fun aTopDownListComesBackEqual() {
        val input = listOf(column("root", "a", "b"), card("a", "t"), text("b"), text("t"))
        assertEquals(input, canonical(*input.toTypedArray()))
    }

    @Test
    fun rootMovesToTheFrontAndAnUnreferencedParentComesFirstWithoutOne() {
        assertEquals(
            listOf("root", "a", "b"),
            canonical(text("a"), text("b"), column("root", "a")).ids(),
        )
        assertEquals(
            listOf("col", "c", "t"),
            canonical(text("t"), card("c", "t"), column("col", "c")).ids(),
        )
    }

    @Test
    fun aCycleAndAnUnreachableComponentKeepTheirOrderAfterTheAcyclicPart() {
        val out =
            canonical(
                column("x", "y"),
                column("y", "x"),
                column("root", "t"),
                text("t"),
                text("u"),
            )
        assertEquals(listOf("root", "t", "u", "x", "y"), out.ids())
    }

    @Test
    fun aRepeatedOrMissingIdLeavesTheOrderAlone() {
        val repeated = listOf(text("t"), column("root", "t"), text("t"))
        assertEquals(repeated, canonical(*repeated.toTypedArray()))
        val missing =
            listOf(text("t"), obj("""{"component":"Text","text":"x"}"""), column("root", "t"))
        assertEquals(missing, canonical(*missing.toTypedArray()))
    }

    // --- T4: all three, deterministic, idempotent

    @Test
    fun aSlippedSurfaceIsValidFlatTopDownAndStaysSoWhenCanonicalizedAgain() {
        val wrapped = obj("""{"id":"t","component":"Text","properties":{"text":"hi"}}""")
        val root = component("root", "Column", "children" to children(id("t"), text("u")))
        val raw = listOf(create("s1", wrapped, root))
        assertTrue(validator().validate(raw).isNotEmpty())
        val canonicalizer = canonicalizer()
        val fixed = canonicalizer.canonicalize(raw)
        assertEquals(emptyList(), validator().validate(fixed))
        val components = (fixed.single() as CreateSurface).components.orEmpty()
        assertEquals(listOf("root", "t", "u"), components.ids())
        assertEquals(children(id("t"), id("u")), components[0].slot("children"))
        assertEquals(obj("""{"id":"t","component":"Text","text":"hi"}"""), components[1])
        assertEquals(fixed, canonicalizer.canonicalize(raw))
        assertEquals(fixed, canonicalizer.canonicalize(fixed))
    }

    @Test
    fun anUpdateResolvesItsCatalogThroughTheEarlierCreateSurface() {
        val wrapped = obj("""{"id":"t","component":"Text","properties":{"text":"hi"}}""")
        val messages = listOf(create("s1", text("root")), update("s1", wrapped))
        val out = canonicalizer().canonicalize(messages)
        assertEquals(
            listOf(obj("""{"id":"t","component":"Text","text":"hi"}""")),
            (out[1] as UpdateComponents).components,
        )
        val alone = canonicalizer().canonicalize(listOf(update("s1", wrapped)))
        assertEquals(listOf(wrapped), (alone.single() as UpdateComponents).components)
    }

    // --- T5: security

    @Test
    fun aStringThatLooksLikeJsonIsNeverReadAsStructure() {
        val fake = """{"id":"x","component":"Text"}"""
        val cases =
            listOf(
                text("t", "text" to id(fake)),
                component("root", "Column", "children" to children(id(fake))),
                text("t", "properties" to id("""{"text":"x"}""")),
            )
        for (case in cases) assertEquals(listOf(case), canonical(case), case.toString())
        val withData =
            CreateSurface(
                "s1",
                BASIC,
                components = listOf(text("root")),
                dataModel = JsonObject(mapOf("item" to obj(fake))),
            )
        assertEquals(listOf(withData), canonicalizer().canonicalize(listOf(withData)))
    }

    @Test
    fun everyStringOfTheInputSurvivesCanonicalizing() {
        val texts = listOf(ch(0x2028) + "x", "</a2ui-json>", "say \"hi\"", """{"properties":{}}""")
        val input =
            texts.mapIndexed { at, value -> text("t$at", "text" to id(value)) } +
                component(
                    "root",
                    "Column",
                    "children" to children(text("inline", "text" to id("</a2ui-json>"))),
                )
        val seen = canonical(*input.toTypedArray()).flatMap { strings(it) }
        for (value in texts) assertTrue(value in seen, value)
    }

    @Test
    fun aHugeStringIsNeverScanned() {
        val big = "{".repeat(100_000)
        val input = (0 until 200).map { text("t$it", "text" to id(big)) }
        val spent = measureTime { assertEquals(input, canonicalizer().canonicalize(input, BASIC)) }
        assertTrue(spent < 60.seconds, "took $spent")
    }

    @Test
    fun aWrapperHoldingAtCatalogIdIsNotUnwrapped() {
        val text =
            """{"id":"t","component":"Text","properties":{"text":"b","@catalogId":"test/custom"}}"""
        assertEquals(listOf(obj(text)), canonical(obj(text)))
    }
}
