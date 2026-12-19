package dev.fediim.anysdui.agent.guide

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.catalog.InMemoryCatalogProvider
import dev.fediim.anysdui.agent.compile.StructureCompileResult
import dev.fediim.anysdui.agent.compile.StructureCompiler
import dev.fediim.anysdui.agent.compile.TsxToIrCompiler
import dev.fediim.anysdui.agent.format.directjson.CatalogLookup
import dev.fediim.anysdui.agent.format.structureir.StructureIrFormatFactory
import dev.fediim.anysdui.agent.format.tsx.TsxFormatFactory
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.agent.parser.ResponsePart
import dev.fediim.anysdui.agent.parser.TextPart
import dev.fediim.anysdui.agent.processor.A2uiGenerator
import dev.fediim.anysdui.agent.processor.A2uiRendererCapabilities
import dev.fediim.anysdui.agent.processor.A2uiRequestProcessor
import dev.fediim.anysdui.agent.processor.CatalogConfig
import dev.fediim.anysdui.agent.skill.SkillGenerator
import dev.fediim.anysdui.agent.validation.A2uiValidationException
import dev.fediim.anysdui.agent.validation.toPromptText
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

// The Kotlin blocks of docs/agent-sdk/index.md, compiled and run. GuideSnippetSourceTest fails when
// a block of
// the guide is not in this file line for line, so edit both together.

// For catalog text you wrote or ship with the agent; it is decoded without a size limit.
fun loadCatalog(catalogJson: String): RcCatalog =
    InMemoryCatalogProvider(Json.parseToJsonElement(catalogJson) as JsonObject).load()

// Once per agent: immutable and safe to share between sessions.
fun generatorFor(catalog: RcCatalog, limits: AgentLimits = AgentLimits()): A2uiGenerator =
    A2uiGenerator(catalogs = listOf(CatalogConfig(catalog)), limits = limits)

// Once per session with one renderer. Keep it for every later turn: it remembers the surfaces it
// accepted,
// and an update is checked against the whole surface only when the processor holds that surface.
fun sessionFor(
    generator: A2uiGenerator,
    capabilitiesJson: String,
    limits: AgentLimits = AgentLimits(),
): A2uiRequestProcessor =
    // fromJson reads the renderer's text and takes the limits itself: pass the instance the
    // generator got.
    generator.createProcessor(A2uiRendererCapabilities.fromJson(capabilitiesJson, limits))

fun answer(
    session: A2uiRequestProcessor,
    callModel: (systemPrompt: String) -> String,
): List<ResponsePart> {
    val systemPrompt = "You are a helpful assistant.\n\n" + session.promptSnippet
    // Text parts and A2UI parts in the order the model wrote them; each A2UI part passed the SDK's
    // checks.
    return session.parseResponse(callModel(systemPrompt))
}

fun answerWithOneRepair(
    session: A2uiRequestProcessor,
    callModel: (systemPrompt: String, repairHint: String?) -> String,
    limits: AgentLimits = AgentLimits(),
): List<ResponsePart> {
    val systemPrompt = "You are a helpful assistant.\n\n" + session.promptSnippet
    return try {
        session.parseResponse(callModel(systemPrompt, null))
    } catch (refused: A2uiValidationException) {
        // Nothing of the refused response was returned or remembered. The hint quotes the model's
        // own
        // text: send it as a user or tool turn, not as part of the system prompt.
        // `readable` says for each fault where it is, what kind it is and, for a closed set, the
        // allowed values.
        session.parseResponse(callModel(systemPrompt, refused.readable.toPromptText(limits)))
    }
}

fun answerStreamed(
    session: A2uiRequestProcessor,
    callModel: (systemPrompt: String) -> Sequence<String>,
    send: (ResponsePart) -> Unit,
) {
    val stream = session.createStream()
    for (chunk in callModel("You are a helpful assistant.\n\n" + session.promptSnippet)) {
        // Text as it arrives; an A2UI part for each message once it has closed and passed the
        // checks.
        stream.accept(chunk).forEach(send)
    }
    // Throws when the response ended inside a block.
    stream.finish().forEach(send)
}

// AnySDUI's WebSocket binding: the first frame is a hello. Bound the frame before parsing.
fun capabilitiesFromHello(helloFrame: String, limits: AgentLimits = AgentLimits()): String {
    require(helloFrame.length <= limits.maxCapabilitiesChars) { "The hello is too long" }
    val hello = Json.parseToJsonElement(helloFrame).jsonObject
    require(hello["type"] == JsonPrimitive("hello")) { "The first frame must be a hello" }
    // {"1.0": {"supportedCatalogIds": [...]}}: the text A2uiRendererCapabilities.fromJson reads.
    return hello.getValue("a2uiRendererCapabilities").toString()
}

// One WebSocket text frame per A2UI message, in order. Text parts have no A2UI message.
fun framesFor(parts: List<ResponsePart>): List<String> =
    parts.filterIsInstance<A2uiPart>().flatMap { part ->
        part.a2ui.map { A2uiJson.encodeToString(A2uiMessageSerializer, it) }
    }

fun skillFiles(catalog: RcCatalog): Map<String, String> =
    // Relative path ("a2ui-core/SKILL.md") to file content; the caller writes the files.
    SkillGenerator(listOf(catalog)).generate()

fun compileStructureIr(catalog: RcCatalog, irJson: JsonObject): StructureCompileResult =
    // Lowers nested IR ($bind, $event, $role, $composite) into STRICT-validated A2UI wire messages.
    StructureCompiler(listOf(catalog)).compile(irJson)

fun structureIrGenerator(catalog: RcCatalog): A2uiGenerator =
    // Opt-in Structure IR format; DirectJsonFormatFactory remains the default on A2uiGenerator.
    A2uiGenerator(
        catalogs = listOf(CatalogConfig(catalog)),
        inferenceFormatFactory = StructureIrFormatFactory(),
    )

fun compileTsx(catalog: RcCatalog, tsx: String): StructureCompileResult =
    // Lowers static JSX/TSX (<Surface>, $bind, $event, $role, $composite) into STRICT wire
    // messages.
    TsxToIrCompiler(listOf(catalog)).compile(tsx)

fun tsxGenerator(catalog: RcCatalog): A2uiGenerator =
    // Opt-in TSX format; DirectJsonFormatFactory remains the default on A2uiGenerator.
    A2uiGenerator(
        catalogs = listOf(CatalogConfig(catalog)),
        inferenceFormatFactory = TsxFormatFactory(),
    )

fun componentsForPrompt(catalog: RcCatalog, used: List<String>): String {
    val lookup = CatalogLookup(catalog)
    // Every component in one line each, then the full text of the few this turn uses.
    val index = lookup.componentIndex().entries.joinToString("\n") { "- ${it.key}: ${it.value}" }
    return index + "\n\n" + used.joinToString("\n\n") { lookup.componentDetail(it) }
}

class GuideSnippetsTest {
    private val catalog =
        loadCatalog(
            """
        {"catalogId": "guide/catalog", "protocolVersion": "1.0", "components": {
          "Text": {"type": "object", "properties": {"component": {"const": "Text"}, "text": {"type": "string"}},
            "required": ["component", "text"]},
          "Column": {"type": "object", "properties": {"component": {"const": "Column"},
            "children": {"REF": "common_types.json#/DEFS/ChildList"}}, "required": ["component", "children"]}
        }}
        """
                .replace("REF", "\$ref")
                .replace("DEFS", "\$defs")
        )
    private val capabilities = """{"1.0": {"supportedCatalogIds": ["guide/catalog"]}}"""

    private fun session() = sessionFor(generatorFor(catalog), capabilities)

    private fun response(component: String) =
        "Here you go.\n<a2ui-json>\n" +
            """[{"version":"1.0","createSurface":{"surfaceId":"s1","catalogId":"guide/catalog","components":""" +
            """[{"id":"root","component":"$component","text":"Hello"}]}}]""" +
            "\n</a2ui-json>\nDone."

    /** An update of `s1` whose root names a child that does not exist. */
    private val danglingUpdate =
        "<a2ui-json>" +
            """[{"version":"1.0","updateComponents":{"surfaceId":"s1","components":""" +
            """[{"id":"root","component":"Column","catalogId":"guide/catalog","children":["missing"]}]}}]""" +
            "</a2ui-json>"

    private fun assertGreeting(parts: List<ResponsePart>) {
        assertEquals("Here you go.", (parts.first() as TextPart).text.trim())
        val created = parts.filterIsInstance<A2uiPart>().single().a2ui.single() as CreateSurface
        assertEquals("s1", created.surfaceId)
    }

    @Test
    fun aWholeResponseBecomesTextAndCheckedMessages() {
        val prompts = ArrayList<String>()
        assertGreeting(
            answer(session()) {
                prompts += it
                response("Text")
            }
        )
        assertTrue("<a2ui-json>" in prompts.single() && "guide/catalog" in prompts.single())
    }

    /**
     * Why the guide keeps one processor per session: only the one that holds the surface checks the
     * graph.
     */
    @Test
    fun aLaterTurnIsCheckedAgainstTheSurfaceOnlyByTheSessionThatHoldsIt() {
        val session = session()
        answer(session) { response("Text") }
        assertFailsWith<A2uiValidationException> { answer(session) { danglingUpdate } }
        assertEquals(1, answer(session()) { danglingUpdate }.size)
    }

    @Test
    fun aRefusedResponseIsRepairedOnceWithTheErrorsInTheirOwnTurn() {
        val hints = ArrayList<String?>()
        val parts =
            answerWithOneRepair(
                session(),
                { prompt, hint ->
                    assertTrue("NoSuchComponent" !in prompt)
                    hints += hint
                    response(if (hint == null) "NoSuchComponent" else "Text")
                },
            )
        assertGreeting(parts)
        assertEquals(2, hints.size)
        assertTrue(hints[0] == null && "NoSuchComponent" in hints[1].orEmpty())
        assertFailsWith<A2uiValidationException> {
            answerWithOneRepair(session(), { _, _ -> response("NoSuchComponent") })
        }
    }

    @Test
    fun aStreamedResponseGivesTheSameParts() {
        val sent = ArrayList<ResponsePart>()
        answerStreamed(session(), { response("Text").chunked(7).asSequence() }, sent::add)
        assertEquals(
            answer(session()) { response("Text") }.filterIsInstance<A2uiPart>(),
            sent.filterIsInstance<A2uiPart>(),
        )
        assertFailsWith<IllegalArgumentException> {
            answerStreamed(session(), { sequenceOf("<a2ui-json>[") }, {})
        }
    }

    @Test
    fun capabilitiesAreReadWithTheLimitsPassed() {
        val tight = AgentLimits(maxCapabilitiesChars = 8)
        assertFailsWith<A2uiCatalogException> {
            sessionFor(generatorFor(catalog, tight), capabilities, tight)
        }
    }

    @Test
    fun aPromptCanCarryTheIndexAndOnlyTheComponentsUsed() {
        val text = componentsForPrompt(catalog, listOf("Text"))
        assertTrue(text.startsWith("- Text: "), text)
        assertTrue("\n\nText: " in text, text)
        assertFailsWith<IllegalArgumentException> { componentsForPrompt(catalog, listOf("Nope")) }
    }

    @Test
    fun aHelloOnTheWebSocketBindingOpensASessionAndPartsBecomeOneFramePerMessage() {
        val hello =
            """{"type":"hello","a2uiRendererCapabilities":$capabilities,"assetFormats":["glb"]}"""
        val session = sessionFor(generatorFor(catalog), capabilitiesFromHello(hello))
        val frames = framesFor(answer(session) { response("Text") })
        val decoded = A2uiJson.decodeFromString(A2uiMessageSerializer, frames.single())
        assertEquals("s1", (decoded as CreateSurface).surfaceId)
        assertFailsWith<IllegalArgumentException> {
            capabilitiesFromHello("""{"type":"user","a2uiRendererCapabilities":$capabilities}""")
        }
        assertFailsWith<IllegalArgumentException> {
            capabilitiesFromHello(hello, AgentLimits(maxCapabilitiesChars = 8))
        }
    }

    @Test
    fun skillsAreReturnedNotWritten() {
        assertEquals(setOf("a2ui-core/SKILL.md", "a2ui-guide/SKILL.md"), skillFiles(catalog).keys)
    }

    @Test
    fun structureCompilerAndIrFormatCompileNestedIr() {
        val ir =
            Json.parseToJsonElement(
                    """{"surfaceId":"ir1","catalogId":"guide/catalog","root":{"component":"Column","children":[{"component":"Text","text":"Hi"}]}}"""
                )
                .jsonObject
        val compiled = compileStructureIr(catalog, ir)
        assertTrue(compiled.messages.any { it is CreateSurface && it.surfaceId == "ir1" })
        val irProcessor = sessionFor(structureIrGenerator(catalog), capabilities)
        assertTrue("<a2ui-ir>" in irProcessor.promptSnippet)
    }

    @Test
    fun tsxCompilerAndFormatCompileDeclarativeJsx() {
        val tsx =
            """<Surface surfaceId="tsx1" catalogId="guide/catalog"><Column><Text text="Hi" /></Column></Surface>"""
        val compiled = compileTsx(catalog, tsx)
        assertTrue(compiled.messages.any { it is CreateSurface && it.surfaceId == "tsx1" })
        val tsxProcessor = sessionFor(tsxGenerator(catalog), capabilities)
        assertTrue("<a2ui-tsx>" in tsxProcessor.promptSnippet)
    }
}
