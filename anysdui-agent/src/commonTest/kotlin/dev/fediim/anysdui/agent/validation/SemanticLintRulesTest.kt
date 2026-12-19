package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.compile.StructureCompileOptions
import dev.fediim.anysdui.agent.compile.StructureCompiler
import dev.fediim.anysdui.agent.composite.BuiltInComposites
import dev.fediim.anysdui.agent.composite.BuiltInCompositesDefs
import dev.fediim.anysdui.agent.composite.CompositeExpander
import dev.fediim.anysdui.agent.composite.CompositeExpansionResult
import dev.fediim.anysdui.agent.format.callsyntax.CallSyntaxPromptGenerator
import dev.fediim.anysdui.agent.format.semantic.SemanticSpecPromptGenerator
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.measureTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private fun prop(type: String) = """{"REF": "common_types.json#/DEFS/$type"}"""

private fun def(
    name: String,
    role: String,
    traits: List<String> = emptyList(),
    vararg props: Pair<String, String>,
): String =
    """"$name": {"type": "object", "properties": {"component": {"const": "$name"}, ${
        props.joinToString(", ") { (key, value) -> "\"$key\": $value" }
    }}, "required": ["component"], "metadata": {"extensions": {"anysdui_ontology": {"role": "$role", "traits": [${
        traits.joinToString(", ") { "\"$it\"" }
    }]}}}}"""

/** The slot, text, input and action components the semantic rules read, plus `padding`. */
private val rcCatalog: RcCatalog =
    RcCatalog.fromJson(
        Json.parseToJsonElement(
            """
        {"catalogId": "test/basic", "protocolVersion": "1.0", "components": {
          ${listOf(
                def("TextField", "input", listOf("interactive", "two_way"), "value" to prop("DynamicString")),
                def("CheckBox", "input", listOf("interactive", "two_way", "checkable"), "value" to prop("DynamicBoolean")),
                def("M3OutlinedTextField", "input", listOf("interactive", "two_way"), "value" to prop("DynamicString")),
                def("Button", "action", listOf("has_children", "interactive"), "action" to "{}", "child" to prop("Child")),
                def("Modal", "overlay", listOf("has_children"), "trigger" to prop("Child"), "content" to prop("Child")),
                def("Text", "display", emptyList(), "text" to prop("DynamicString")),
                def("M3Text", "display", listOf("plain_text"), "text" to prop("DynamicString")),
                def("BasicText", "display", listOf("plain_text"), "text" to prop("DynamicString")),
                def("Card", "container", listOf("has_children", "card"), "child" to prop("Child"), "padding" to "{}"),
                def("DsCard", "container", listOf("has_children", "card"), "content" to prop("ChildList"), "padding" to "{}"),
                def("Column", "container", listOf("has_children"), "children" to prop("ChildList"), "padding" to "{}"),
                def("DsColumn", "container", listOf("has_children"), "content" to prop("ChildList"), "padding" to "{}"),
                def("Video", "embed", emptyList(), "url" to prop("DynamicString")),
            ).joinToString(",\n")}
        }}
        """
                .replace("REF", "\$ref")
                .replace("DEFS", "\$defs")
        ) as JsonObject
    )

private fun semanticLinter(limits: AgentLimits = AgentLimits()) =
    SurfaceLinter(listOf(CatalogValidator.fromJsonObject(rcCatalog.toSchema())), limits)

private fun json(text: String): JsonElement = Json.parseToJsonElement(text)

private fun submit(id: String = "submit") =
    component(
        id,
        "Button",
        "action" to json("""{"event":{"name":"save","context":{"x":"y"}}}"""),
    )

private fun JsonObject.plus(entry: Pair<String, String>) =
    JsonObject(this + (entry.first to JsonPrimitive(entry.second)))

private fun bound(path: String) = json("""{"@path":"$path"}""")

private fun tree(vararg components: JsonObject) =
    create("s1", column("root", *components.map { idOf(it)!! }.toTypedArray()), *components)

private fun lintOf(vararg components: JsonObject, limits: AgentLimits = AgentLimits()) =
    semanticLinter(limits).lint(listOf(tree(*components)))

private fun List<LintFinding>.of(code: String) = filter { it.code == code }

class SemanticLintRulesTest {
    // T1
    @Test
    fun anUnboundTextFieldNextToASubmitEventIsAWarningWithABindingHint() {
        val field = component("name", "TextField", "value" to JsonPrimitive("fixed"))
        val findings = lintOf(field, submit())
        val finding = findings.single { it.code == SurfaceLinter.UNBOUND_FORM_INPUTS }
        assertEquals(LintSeverity.WARNING, finding.severity)
        assertEquals("/0/createSurface/components/1/value", finding.jsonPointer)
        assertTrue("@path" in finding.hint, finding.hint)
        assertTrue("@path" in finding.toModelReadableError().hint.orEmpty())

        val messages = listOf(tree(field, submit()))
        val validator = validator(rcCatalog)
        assertTrue(validator.validate(messages).isEmpty())
        assertTrue(validator.advisories.any { it.code == SurfaceLinter.UNBOUND_FORM_INPUTS })
    }

    @Test
    fun aMissingValueIsReportedAtTheComponentAndOtherInputKindsAlsoFire() {
        val missing = findingsFor(component("name", "TextField"))
        assertEquals("/0/createSurface/components/1", missing.single().jsonPointer)
        val outlined =
            findingsFor(component("name", "M3OutlinedTextField", "value" to JsonPrimitive("a")))
        assertEquals("/0/createSurface/components/1/value", outlined.single().jsonPointer)
    }

    @Test
    fun aBoundInputOrASurfaceWithoutAnEventGivesNoUnboundFinding() {
        assertTrue(findingsFor(component("n", "TextField", "value" to bound("/form/n"))).isEmpty())
        assertTrue(findingsFor(component("n", "TextField", "value" to bound("form/n"))).isEmpty())
        // G6: bound, but the event's context does not list it
        assertTrue(findingsFor(component("n", "CheckBox", "value" to bound("/other"))).isEmpty())
        val noEvent = lintOf(component("n", "TextField", "value" to JsonPrimitive("a")))
        assertTrue(noEvent.of(SurfaceLinter.UNBOUND_FORM_INPUTS).isEmpty())
    }

    private fun findingsFor(input: JsonObject) =
        lintOf(input, submit()).of(SurfaceLinter.UNBOUND_FORM_INPUTS)

    // T2
    @Test
    fun aModalTriggerThatAlsoSendsAnEventIsAWarning() {
        val modal = component("modal", "Modal", "trigger" to JsonPrimitive("submit"))
        val content = component("body", "Text", "text" to JsonPrimitive("hi"))
        val found = lintOf(modal.plus("content" to "body"), submit(), content)
        val finding = found.single { it.code == SurfaceLinter.MODAL_TRIGGER_REDUNDANT_ACTION }
        assertEquals(LintSeverity.WARNING, finding.severity)
        assertEquals("/0/createSurface/components/2/action/event", finding.jsonPointer)
        assertTrue("non-interactive trigger such as a Text" in finding.hint, finding.hint)

        val array =
            component("modal", "Modal", "trigger" to JsonArray(listOf(JsonPrimitive("submit"))))
        val viaArray = lintOf(array, submit(), content)
        assertEquals(1, viaArray.of(SurfaceLinter.MODAL_TRIGGER_REDUNDANT_ACTION).size)
    }

    @Test
    fun aPlainTriggerOrAnUnnamedButtonGivesNoModalFinding() {
        val modal = component("modal", "Modal", "trigger" to JsonPrimitive("open"))
        val open = component("open", "Text", "text" to JsonPrimitive("Open"))
        assertTrue(lintOf(modal, open).of(SurfaceLinter.MODAL_TRIGGER_REDUNDANT_ACTION).isEmpty())
        assertTrue(
            lintOf(modal, open, submit()).of(SurfaceLinter.MODAL_TRIGGER_REDUNDANT_ACTION).isEmpty()
        )
    }

    // T3
    @Test
    fun rawMarkdownInAPlainTextComponentIsAWarning() {
        val cases =
            listOf(
                "M3Text" to "**Save**",
                "M3Text" to "***x***",
                "M3Text" to "***x**",
                "M3Text" to "see [docs](https://x.dev)",
                "BasicText" to "# Title",
            )
        for ((name, value) in cases) {
            val found = lintOf(component("t", name, "text" to JsonPrimitive(value)))
            val finding = found.single { it.code == SurfaceLinter.RAW_MARKDOWN_IN_TEXT }
            assertEquals(LintSeverity.WARNING, finding.severity, value)
            assertEquals("/0/createSurface/components/1/text", finding.jsonPointer)
            assertTrue("typography" in finding.hint, finding.hint)
        }
    }

    @Test
    fun plainTextOrABasicTextGivesNoMarkdownFinding() {
        for (value in listOf("**Save**", "# Title")) {
            val basic = lintOf(component("t", "Text", "text" to JsonPrimitive(value)))
            assertTrue(basic.of(SurfaceLinter.RAW_MARKDOWN_IN_TEXT).isEmpty(), value)
        }
        for (value in listOf("#hashtag", "a * b", "[x] (y)", "**", "####### seven")) {
            val found = lintOf(component("t", "M3Text", "text" to JsonPrimitive(value)))
            assertTrue(found.of(SurfaceLinter.RAW_MARKDOWN_IN_TEXT).isEmpty(), value)
        }
        val path = lintOf(component("t", "M3Text", "text" to bound("/a")))
        assertTrue(path.of(SurfaceLinter.RAW_MARKDOWN_IN_TEXT).isEmpty())
        val card = lintOf(component("t", "Card", "child" to JsonPrimitive("u")), text("u"))
        assertTrue(card.of(SurfaceLinter.RAW_MARKDOWN_IN_TEXT).isEmpty())
    }

    // T4
    @Test
    fun aPlaceholderHostInAUrlPropertyWarnsWithoutRefusing() {
        val urls =
            listOf(
                "https://example.com/a.png",
                "http://localhost:8080/x",
                "https://cdn.example.org/y",
                "//placeholder.com/z",
                "HTTPS://EXAMPLE.COM",
                " https://example.com/a",
                "https:\\\\example.com\\a",
                "http:example.com/a",
            )
        val compiler = StructureCompiler(listOf(rcCatalog))
        for (url in urls) {
            val video = component("v", "Video", "url" to JsonPrimitive(url))
            val messages = listOf(tree(video))
            val finding = lintOf(video).single { it.code == SurfaceLinter.PLACEHOLDER_URL }
            assertEquals(LintSeverity.WARNING, finding.severity, url)
            assertEquals("/0/createSurface/components/1/url", finding.jsonPointer, url)
            val validator = validator(rcCatalog)
            assertEquals(emptyList(), validator.validate(messages), url)
            val readableValidator = validator(rcCatalog)
            assertEquals(emptyList(), readableValidator.validateReadable(messages), url)
            val advisory = validator.advisories.single { it.code == SurfaceLinter.PLACEHOLDER_URL }
            assertEquals(LintSeverity.WARNING, advisory.severity, url)
            assertTrue("real address" in advisory.hint, url)
            assertEquals(
                LintSeverity.WARNING,
                readableValidator.advisories
                    .single { it.code == SurfaceLinter.PLACEHOLDER_URL }
                    .severity,
                url,
            )
            val ir = buildJsonObject {
                put("surfaceId", "s1")
                put("catalogId", rcCatalog.catalogId)
                put(
                    "root",
                    buildJsonObject {
                        put("id", "root")
                        put("component", "Column")
                        put(
                            "children",
                            JsonArray(
                                listOf(
                                    buildJsonObject {
                                        put("id", "v")
                                        put("component", "Video")
                                        put("url", url)
                                    }
                                )
                            ),
                        )
                    },
                )
            }
            val compiled = compiler.compile(ir, StructureCompileOptions(surfaceId = "s1"))
            assertTrue(compiled.messages.isNotEmpty(), url)
        }
        val open =
            component(
                "b",
                "Button",
                "action" to
                    json(
                        """{"functionCall":{"call":"openUrl","args":{"url":"https://example.com"}}}"""
                    ),
            )
        val found = lintOf(open).single { it.code == SurfaceLinter.PLACEHOLDER_URL }
        assertEquals(LintSeverity.WARNING, found.severity)
        assertEquals(
            "/0/createSurface/components/1/action/functionCall/args/url",
            found.jsonPointer,
        )
    }

    @Test
    fun builtInCompositesHaveNoExampleComAndPromptGeneratorsIncludeUrlRule() {
        val allDefs =
            BuiltInCompositesDefs.basicDefinitions() + BuiltInCompositesDefs.material3Definitions()
        for (def in allDefs) {
            assertFalse("example.com" in def.toString(), "Built-in composite still has example.com")
        }
        for (catalogId in
            listOf(BuiltInComposites.BASIC_CATALOG_ID, BuiltInComposites.MATERIAL3_CATALOG_ID)) {
            val registry = BuiltInComposites.forCatalog(catalogId)
            val expanded =
                CompositeExpander(registry)
                    .expand(
                        listOf(
                            buildJsonObject {
                                put("id", "root")
                                put("\$composite", "MediaPlayerCard")
                            }
                        )
                    )
            val result = assertIs<CompositeExpansionResult.Expanded>(expanded, catalogId)
            assertTrue(result.emittedNodes > 0, "Expected MediaPlayerCard expansion for $catalogId")
            val audioPlayer =
                result.components.firstOrNull {
                    (it["component"] as? JsonPrimitive)?.content == "AudioPlayer"
                }
            assertTrue(
                audioPlayer != null,
                "Expected expanded AudioPlayer in MediaPlayerCard for $catalogId: ${result.components}",
            )
            assertEquals(
                JsonPrimitive("https://media.anysdui.dev/audio/episode-12.mp3"),
                audioPlayer["url"],
                catalogId,
            )
            val mediaFindings =
                semanticLinter().lint(listOf(create("s1", *result.components.toTypedArray())))
            assertTrue(
                mediaFindings.of(SurfaceLinter.PLACEHOLDER_URL).isEmpty(),
                "$catalogId: $mediaFindings",
            )
        }

        val semanticRules = SemanticSpecPromptGenerator(listOf(rcCatalog)).baseRules()
        assertTrue("example.com" in semanticRules && "localhost" in semanticRules, semanticRules)
        val callRules = CallSyntaxPromptGenerator(listOf(rcCatalog)).baseRules()
        assertTrue("example.com" in callRules && "localhost" in callRules, callRules)
    }

    @Test
    fun otherHostsABoundUrlAndADataModelValueGiveNoPlaceholderFinding() {
        for (url in listOf("https://notexample.com/a", "https://example.community/a")) {
            val video = component("v", "Video", "url" to JsonPrimitive(url))
            assertTrue(lintOf(video).of(SurfaceLinter.PLACEHOLDER_URL).isEmpty(), url)
        }
        val bound = component("v", "Video", "url" to bound("/media/url"))
        assertTrue(lintOf(bound).of(SurfaceLinter.PLACEHOLDER_URL).isEmpty())
        val model = json("""{"media":{"url":"https://example.com/a.mp4"}}""") as JsonObject
        val withData =
            create("s1", column("root", "v"), bound.plus("id" to "v")).copy(dataModel = model)
        assertTrue(
            semanticLinter().lint(listOf(withData)).of(SurfaceLinter.PLACEHOLDER_URL).isEmpty()
        )
    }

    // T5
    @Test
    fun aCardAndItsOnlyLayoutChildBothPaddedIsAWarning() {
        for (padding in listOf<JsonElement>(JsonPrimitive(16), json("""{"all":8}"""))) {
            val card =
                component("card", "Card", "child" to JsonPrimitive("col"), "padding" to padding)
            val col =
                component(
                    "col",
                    "Column",
                    "children" to JsonArray(emptyList()),
                    "padding" to padding,
                )
            val finding =
                lintOf(card, col).single { it.code == SurfaceLinter.DOUBLE_CONTAINER_PADDING }
            assertEquals(LintSeverity.WARNING, finding.severity)
            assertEquals("/0/createSurface/components/1/padding", finding.jsonPointer)
        }
        val ds =
            component(
                "card",
                "DsCard",
                "content" to JsonArray(listOf(JsonPrimitive("col"))),
                "padding" to JsonPrimitive(4),
            )
        val dsCol =
            component(
                "col",
                "DsColumn",
                "content" to JsonArray(emptyList()),
                "padding" to JsonPrimitive(4),
            )
        assertEquals(1, lintOf(ds, dsCol).of(SurfaceLinter.DOUBLE_CONTAINER_PADDING).size)
    }

    @Test
    fun oneZeroSideTwoChildrenANonLayoutChildOrAModifierGiveNoPaddingFinding() {
        fun card(vararg more: Pair<String, JsonElement>) =
            component("card", "DsCard", "content" to JsonArray(listOf(JsonPrimitive("col"))), *more)
        fun col(vararg more: Pair<String, JsonElement>) =
            component("col", "DsColumn", "content" to JsonArray(emptyList()), *more)
        val eight = "padding" to JsonPrimitive(8)
        val zero = "padding" to JsonPrimitive(0)
        assertTrue(
            lintOf(card(eight), col(zero)).of(SurfaceLinter.DOUBLE_CONTAINER_PADDING).isEmpty()
        )
        assertTrue(
            lintOf(card(zero), col(eight)).of(SurfaceLinter.DOUBLE_CONTAINER_PADDING).isEmpty()
        )
        val two =
            component(
                "card",
                "DsCard",
                "content" to JsonArray(listOf(JsonPrimitive("col"), JsonPrimitive("t"))),
                eight,
            )
        assertTrue(
            lintOf(two, col(eight), text("t")).of(SurfaceLinter.DOUBLE_CONTAINER_PADDING).isEmpty()
        )
        val textChild =
            component("card", "DsCard", "content" to JsonArray(listOf(JsonPrimitive("t"))), eight)
        assertTrue(
            lintOf(textChild, text("t", eight)).of(SurfaceLinter.DOUBLE_CONTAINER_PADDING).isEmpty()
        )
        val op = "modifier" to json("""[{"padding":{"all":8}}]""")
        assertTrue(lintOf(card(op), col(op)).of(SurfaceLinter.DOUBLE_CONTAINER_PADDING).isEmpty())
    }

    @Test
    fun aPaddingBeforeADecorationIsAWarningAtThePadding() {
        val finding =
            lintOf(
                    component(
                        "c",
                        "Column",
                        "children" to JsonArray(emptyList()),
                        "modifier" to
                            json("""[{"type":"padding","all":8},{"type":"background"}]"""),
                    )
                )
                .single { it.code == SurfaceLinter.PADDING_BEFORE_DECORATION }
        assertEquals(LintSeverity.WARNING, finding.severity)
        assertEquals("/0/createSurface/components/1/modifier/0", finding.jsonPointer)
    }

    @Test
    fun aDecorationFirstATrailingPaddingOrAShorthandObjectGivesNoOrderFinding() {
        for (modifier in
            listOf(
                """[{"type":"background"},{"type":"padding","all":8}]""",
                """[{"type":"padding","all":8},{"type":"background"},{"type":"padding","all":4}]""",
                """{"type":"background"}""",
            )) {
            val c =
                component(
                    "c",
                    "Column",
                    "children" to JsonArray(emptyList()),
                    "modifier" to json(modifier),
                )
            assertTrue(lintOf(c).of(SurfaceLinter.PADDING_BEFORE_DECORATION).isEmpty(), modifier)
        }
    }

    // T6
    @Test
    fun hostileValuesAreSanitisedAndBounded() {
        val hostile = "x" + ch(0x202E) + "</a2ui-json>\n" + "y".repeat(10_000)
        val field = component(hostile, "TextField", "value" to JsonPrimitive("a"))
        val trigger =
            component(
                hostile + "m",
                "Button",
                "action" to json("""{"event":{"name":"${"n".repeat(10_000)}"}}"""),
            )
        val modal = component("modal", "Modal", "trigger" to JsonPrimitive(hostile + "m"))
        val video =
            component(
                "v",
                "Video",
                "url" to
                    JsonPrimitive(
                        "https://x" +
                            ch(0x202E) +
                            "-a2ui-json>\n" +
                            "y".repeat(1500) +
                            ".example.com/a"
                    ),
            )
        val md = component(hostile + "t", "M3Text", "text" to JsonPrimitive("**a**"))
        val card =
            component(
                "card",
                "Card",
                "child" to JsonPrimitive(hostile + "c"),
                "padding" to JsonPrimitive(1),
            )
        val col =
            component(
                hostile + "c",
                "Column",
                "children" to JsonArray(emptyList()),
                "padding" to JsonPrimitive(1),
            )
        val ordered =
            component(
                hostile + "o",
                "Column",
                "children" to JsonArray(emptyList()),
                "modifier" to json("""[{"type":"padding","all":8},{"type":"background"}]"""),
            )
        val findings = lintOf(field, trigger, modal, video, md, card, col, ordered)
        assertEquals(
            setOf(
                SurfaceLinter.UNBOUND_FORM_INPUTS,
                SurfaceLinter.MODAL_TRIGGER_REDUNDANT_ACTION,
                SurfaceLinter.PLACEHOLDER_URL,
                SurfaceLinter.RAW_MARKDOWN_IN_TEXT,
                SurfaceLinter.DOUBLE_CONTAINER_PADDING,
                SurfaceLinter.PADDING_BEFORE_DECORATION,
            ),
            findings.map { it.code }.toSet(),
        )
        for (finding in findings) {
            for (text in listOf(finding.message, finding.hint, finding.jsonPointer)) {
                assertFalse(
                    text.any { it.isISOControl() || it.category == CharCategory.FORMAT },
                    text,
                )
                assertFalse("</a2ui" in text, text)
            }
            assertTrue(finding.message.length <= 200 && finding.hint.length <= 200)
            assertTrue(finding.jsonPointer.length <= 1024)
        }
    }

    @Test
    fun findingsAreCappedAndALongTextLintsFast() {
        val fields = List(300) { component("f$it", "TextField") }
        val capped = lintOf(*fields.toTypedArray(), submit())
        assertEquals(
            AgentLimits().maxReportedErrors,
            capped.of(SurfaceLinter.UNBOUND_FORM_INPUTS).size,
        )

        for (value in listOf("[".repeat(200_000), "*".repeat(200_000), "**a".repeat(70_000))) {
            val long = component("t", "M3Text", "text" to JsonPrimitive(value))
            val took = measureTime { lintOf(long) }
            assertTrue(took.inWholeSeconds < 10, "took $took")
        }
    }
}
