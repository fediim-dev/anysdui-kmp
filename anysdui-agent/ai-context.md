# Module Context: anysdui-agent
Kotlin agent SDK for A2UI v1.0.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
class dev.fediim.anysdui.agent.AgentLimits — Bounds the agent SDK applies to untrusted input: model output, renderer capabilities and catalogs. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/AgentLimits.kt:18)
class dev.fediim.anysdui.agent.catalog.A2uiCatalogException — The one refusal the SDK raises for a catalog or for renderer capabilities it cannot use. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/catalog/CatalogProvider.kt:23)
interface dev.fediim.anysdui.agent.catalog.CatalogProvider — Turns a catalog document into an [RcCatalog] the agent can negotiate, prompt with and validate against. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/catalog/CatalogProvider.kt:13-15)
interface dev.fediim.anysdui.agent.catalog.CatalogTransformer — A rule applied to a catalog before it is shown to the model and used for validation, such as pruning to an allow-list. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/catalog/CatalogTransformer.kt:14-16)
class dev.fediim.anysdui.agent.catalog.ComponentPruningTransformer — Keeps only the components named in the allow-list, in the catalog's own order. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/catalog/PruningTransformers.kt:12-27)
class dev.fediim.anysdui.agent.catalog.FileSystemCatalogProvider — Loads a catalog from a UTF-8 JSON file. (anysdui-agent/src/jvmMain/kotlin/dev/fediim/anysdui/agent/catalog/FileSystemCatalogProvider.kt:24-84)
class dev.fediim.anysdui.agent.catalog.FunctionPruningTransformer — Keeps only the functions named in the allow-list, in the catalog's own order. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/catalog/PruningTransformers.kt:35-50)
class dev.fediim.anysdui.agent.catalog.InMemoryCatalogProvider — Loads a catalog from a document the developer already holds in memory. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/catalog/InMemoryCatalogProvider.kt:18-31)
fun dev.fediim.anysdui.agent.cli.main — Lints the A2UI payload in a file against catalog bundles, as `./gradlew :anysdui-agent:lintA2ui --args="<candidate.json> <bundle.json>..."`. (anysdui-agent/src/jvmMain/kotlin/dev/fediim/anysdui/agent/cli/LintCli.kt:35-37)
enum dev.fediim.anysdui.agent.design.DesignGuideCombine — How a custom set and the built-in set combine in a prompt. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/design/DesignGuides.kt:38-43)
class dev.fediim.anysdui.agent.design.DesignGuideSet — One set of design guide texts: a core text for every platform and, optionally, one overlay per platform. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/design/DesignGuides.kt:17-35)
class dev.fediim.anysdui.agent.design.DesignGuides — The design guides a prompt generator may write, chosen by the platform it is given. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/design/DesignGuides.kt:54-64)
fun dev.fediim.anysdui.agent.design.builtInDesignGuides — The guides shipped in the JVM artifact, built once and cached. (anysdui-agent/src/jvmMain/kotlin/dev/fediim/anysdui/agent/design/DesignGuideLoader.kt:33)
fun dev.fediim.anysdui.agent.design.loadDesignGuides — Reads a design guide set from [directory]: `core/SKILL.md` and, for each platform that has one, `<wire value>/SKILL.md`. (anysdui-agent/src/jvmMain/kotlin/dev/fediim/anysdui/agent/design/DesignGuideLoader.kt:17-26)
fun dev.fediim.anysdui.agent.design.section — The design-guide text a prompt writes for [platform]: a leading blank line, `Design guides:`, then each text without its front matter and trimmed, separated by blank lines, ending in one newline. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/design/DesignGuides.kt:76-89)
fun dev.fediim.anysdui.agent.design.withoutFrontMatter — [text] without a leading front-matter block: when it starts with a `---` line and a later `---` line ends in a newline, everything up to and including that line is removed; otherwise [text] as it is. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/design/DesignGuides.kt:96-100)
interface dev.fediim.anysdui.agent.format.InferenceFormat — One way of asking a model for A2UI: the prompt generator that explains the notation and the parser that reads it. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/format/InferenceFormat.kt:13-18)
interface dev.fediim.anysdui.agent.format.InferenceFormatFactory — Builds an [InferenceFormat] for the catalogs negotiated with one renderer. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/format/InferenceFormat.kt:21-33)
class dev.fediim.anysdui.agent.format.directjson.CatalogLookup — Looks up one catalog's components in the text form [DirectJsonPromptGenerator] writes, for an agent that puts only the components a turn needs into its prompt instead of the whole catalog. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/format/directjson/CatalogLookup.kt:30-95)
class dev.fediim.anysdui.agent.format.directjson.DirectJsonFormat — The Direct JSON prompt generator and parser for one set of catalogs; made by [DirectJsonFormatFactory]. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/format/directjson/DirectJsonFormat.kt:53)
class dev.fediim.anysdui.agent.format.directjson.DirectJsonFormatFactory — Builds the Direct JSON format: A2UI v1.0 messages as JSON between `<a2ui-json>` tags. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/format/directjson/DirectJsonFormat.kt:24-47)
class dev.fediim.anysdui.agent.format.directjson.DirectJsonParser — Reads A2UI v1.0 messages a model wrote as JSON between `<a2ui-json>` tags, and writes them back. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/format/directjson/DirectJsonParser.kt:46)
class dev.fediim.anysdui.agent.format.directjson.DirectJsonPromptGenerator — Renders the Direct JSON prompt snippet: how to write `<a2ui-json>` blocks, each catalog in the order given (its `instructions`, components, functions), the types they refer to, and the example turns in the order given. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/format/directjson/DirectJsonPromptGenerator.kt:66)
object dev.fediim.anysdui.agent.format.directjson.protocolReferencedDocuments — The documents the A2UI protocol publishes that a catalog's `$ref` names: `common_types.json` at the wire pin (`contract/a2ui/PROVENANCE.md`), under the exact key `common_types.json`. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/format/directjson/DirectJsonPromptGenerator.kt:30-32)
class dev.fediim.anysdui.agent.parser.A2uiParseException — The one refusal a [Parser] raises for model output it cannot read. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/parser/Parser.kt:114-121)
class dev.fediim.anysdui.agent.parser.A2uiPart — Messages compiled from one payload block. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/parser/ResponsePart.kt:39)
class dev.fediim.anysdui.agent.parser.ErrorPart — A block that was refused, in the place the model wrote it; reading goes on after the block. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/parser/StreamPart.kt:26)
interface dev.fediim.anysdui.agent.parser.Parser — Reads one inference format out of a model response: finds its payload blocks and compiles them into messages. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/parser/Parser.kt:14-104)
class dev.fediim.anysdui.agent.parser.RawA2uiPart — The content of one payload block exactly as the model wrote it, sentinel tags removed. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/parser/ResponsePart.kt:21)
interface dev.fediim.anysdui.agent.parser.RawPart — One piece of a tokenized, not yet compiled response: conversational text or the raw content of a payload block. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/parser/ResponsePart.kt:15)
class dev.fediim.anysdui.agent.parser.RawResponsePart (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/parser/ResponsePart.kt:24)
class dev.fediim.anysdui.agent.parser.ReadPart — A part of the response, as a [Parser] or the request processor would return it. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/parser/StreamPart.kt:16)
interface dev.fediim.anysdui.agent.parser.ResponsePart — One piece of a parsed model response, in the order the model wrote it: conversational text or A2UI messages. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/parser/ResponsePart.kt:9)
interface dev.fediim.anysdui.agent.parser.StreamPart — One result of a continuing stream: a part read from the response, or the refusal of one block. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/parser/StreamPart.kt:9)
class dev.fediim.anysdui.agent.parser.TextPart — Conversational text meant for the user. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/parser/ResponsePart.kt:18)
class dev.fediim.anysdui.agent.processor.A2uiContinuingResponseStream — One streamed response of an [A2uiRequestProcessor] that goes on after a rejected block, from [A2uiRequestProcessor.createContinuingStream]: text as it arrives, each valid A2UI message once it has closed, and an [ErrorPart] in place of each group of messages that cannot be read or that the renderer… (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/processor/A2uiRequestProcessor.kt:235-292)
class dev.fediim.anysdui.agent.processor.A2uiGenerator — What an agent registers once: its catalogs, examples, inference format and limits. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/processor/A2uiGenerator.kt:25)
class dev.fediim.anysdui.agent.processor.A2uiRendererCapabilities — What a renderer said it can render: the catalogs it supports by id, and catalog documents it sent inline. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/processor/A2uiRendererCapabilities.kt:22-89)
class dev.fediim.anysdui.agent.processor.A2uiRequestProcessor — One renderer session: the prompt snippet for its active catalogs, and the model's responses read into text and A2UI messages checked as a STRICT renderer holding those catalogs would check them. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/processor/A2uiRequestProcessor.kt:45-123)
class dev.fediim.anysdui.agent.processor.A2uiResponseStream — One streamed response of an [A2uiRequestProcessor]: text as it arrives, and each A2UI message once it has closed and been validated. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/processor/A2uiRequestProcessor.kt:142-210)
class dev.fediim.anysdui.agent.processor.CatalogConfig — One catalog an agent supports, with the transformers to apply to it before it is negotiated, shown to the model and used for validation. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/processor/CatalogConfig.kt:10-18)
fun dev.fediim.anysdui.agent.processor.resolveCatalogs — Negotiates the catalogs active for one renderer: the registered catalogs it names and, when accepted, the catalogs it sent inline. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/processor/CatalogResolver.kt:45-86)
interface dev.fediim.anysdui.agent.prompt.PromptGenerator — Renders the system prompt snippet of one inference format: its instructions, the active catalogs and the examples. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/prompt/PromptGenerator.kt:10-13)
class dev.fediim.anysdui.agent.skill.SkillGenerator — Renders agent skills (`SKILL.md` files) that teach a coding agent to write A2UI Direct JSON for the catalogs: `a2ui-core` with the format's rules and a pre-return lint checklist, and one `a2ui-<name>` per catalog with its components, functions, types and examples, or one `a2ui` skill with… (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/skill/SkillGenerator.kt:45)
fun dev.fediim.anysdui.agent.skill.exportSkills — Writes [skills] (relative filename to text, as [SkillGenerator.generate] returns) under [outputDirectory], creating it when absent, and returns [skills]. (anysdui-agent/src/jvmMain/kotlin/dev/fediim/anysdui/agent/skill/SkillExport.kt:25-65)
class dev.fediim.anysdui.agent.validation.A2uiValidationException — Messages a renderer would refuse; [errors] are sanitised copies, at most 21 of them, safe to log and to render with [toPromptText]. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/validation/A2uiValidationException.kt:23-45)
class dev.fediim.anysdui.agent.validation.AgentMessageValidator — Checks the messages an agent is about to send as a STRICT renderer holding the same catalogs would: surface lifecycle and limits, each component and function call against the catalog it resolves to, ids, the component graph and a `createSurface` theme. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/validation/AgentMessageValidator.kt:75-644)
class dev.fediim.anysdui.agent.validation.AstCanonicalizer — Fixes three structural slips a model makes in a component list, without a repair turn: a `properties` object wrapping a component's properties, an inline component object where a slot wants an id, and children listed before their parents. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/validation/AstCanonicalizer.kt:39-182)
class dev.fediim.anysdui.agent.validation.LintFinding — One mistake a model tends to make that a renderer would not name, found by [SurfaceLinter]. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/validation/SurfaceLinter.kt:34)
enum dev.fediim.anysdui.agent.validation.LintSeverity — How a [LintFinding] counts: an ERROR fails validation, a WARNING is only advice. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/validation/SurfaceLinter.kt:18-21)
enum dev.fediim.anysdui.agent.validation.ModelErrorKind — What a [ModelReadableError] reports; decides which of its optional fields are set. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/validation/ModelReadableError.kt:13-38)
class dev.fediim.anysdui.agent.validation.ModelReadableError — One validation failure written for a model to repair: where, what was expected, and for a closed set the allowed values. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/validation/ModelReadableError.kt:54)
const dev.fediim.anysdui.agent.validation.REPAIR_FRAME — The frame both `toPromptText` functions write before their lines. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/validation/RepairHints.kt:45)
class dev.fediim.anysdui.agent.validation.SurfaceLinter — Finds mistakes in the messages of one call that the catalog check passes or names badly: a wrapping `properties` object, a missing `root`, `@index` outside a template, a binding to a value of the wrong JSON type, a path nothing writes, a data-model key nothing reads, an unbound form input next to… (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/validation/SurfaceLinter.kt:81-351)
const dev.fediim.anysdui.agent.validation.VALIDATOR_FAULT — `detailCode` of the error [AgentMessageValidator] returns when the runtime's component check threw instead of answering: the message was not judged, is refused all the same and must not be sent; retrying the model with this error teaches it nothing. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/validation/AgentMessageValidator.kt:34)
fun dev.fediim.anysdui.agent.validation.classifyComponentErrors — Classifies [errors], which a runtime validator returned for [components] (paths `/components/<index>/…`), against the node each addresses and the catalog that node resolves to: its own `@catalogId`, else [defaultCatalogId]. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/validation/ModelReadableError.kt:78)
fun dev.fediim.anysdui.agent.validation.toModelReadableError — [this] as a [ModelReadableError] of kind [ModelErrorKind.INVALID_VALUE]: [LintFinding.message] is `expected` and [LintFinding.hint] the hint. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/validation/SurfaceLinter.kt:47-49)
fun dev.fediim.anysdui.agent.validation.toPromptText — Renders validation errors for the model's next turn: a fixed frame, then one line per error, within `limits.maxRepairHintChars` and at most `limits.maxReportedErrors + 1` lines (what [AgentMessageValidator.validate] returns at most, its own count of unlisted errors included); the lines left out… (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/validation/RepairHints.kt:24-38)
fun dev.fediim.anysdui.agent.validation.toPromptText — Renders classified errors for the model's next turn: [frame] as given, then one line per error (`<path>: <kind> "<name>"; expected <expected>; hint: <hint>; allowed: <a>, <b>`; the hint is left out when there is none), lines joined by a line break. (anysdui-agent/src/commonMain/kotlin/dev/fediim/anysdui/agent/validation/RepairHints.kt:63-94)

## L2 — Signatures & Contracts
```kotlin
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.AnysduiPlatform
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.catalog.RcCatalog
import java.io.File
import kotlin.enums.EnumEntries
import kotlinx.serialization.json.JsonObject

// package dev.fediim.anysdui.agent
/**
 * Each entry point that reads untrusted input takes its own instance; what each value bounds is in
 *  RFC-0008 §4.9. Sizes are in characters, not bytes, so a transport's byte limits still apply after
 *  them. [Invariant] Every value is positive and [maxJsonDepth] is at most [MAX_JSON_DEPTH]: the
 *  runtime's depth guard is measured against the stack, so the depth may be lowered and never
 *  raised. [maxDesignGuideChars] bounds one design guide text, in characters.
 * 
 *  @throws IllegalArgumentException naming the field, when a value is not positive or [maxJsonDepth]
 *    is too large.
 */
data class AgentLimits {
    val maxResponseChars: Int
    val maxBlockChars: Int
    val maxMessagesPerResponse: Int
    val maxComponentsPerSurface: Int
    val maxSurfaces: Int
    val maxJsonDepth: Int
    val maxInlineCatalogs: Int
    val maxCapabilitiesChars: Int
    val maxCatalogFileChars: Int
    val maxPromptChars: Int
    val maxReportedErrors: Int
    val maxRepairHintChars: Int
    val maxEchoedValueChars: Int
    val maxDesignGuideChars: Int
}

// package dev.fediim.anysdui.agent.catalog
/**
 * (RFC-0008 §10.2 row 12), so it is safe to log.
 */
// [Invariant] Takes no cause, and its message quotes untrusted text only sanitised and cut
class A2uiCatalogException : IllegalArgumentException {
    constructor(message: String)
}

/**
 * A provider's catalog id and protocol version are each a default and an assertion: used when the
 *  document states none, and required to agree when it states one (upstream agent blueprint §3.F).
 */
// [Invariant] Every failure of [load] is an [A2uiCatalogException], whatever caused it.
fun interface CatalogProvider {
    fun load(): RcCatalog
}

/**
 * can serve several configurations. [Anti-Pattern] Do not build the result from untrusted input: a
 *  catalog made through the [RcCatalog] constructor has skipped the checks `RcCatalog.fromJson`
 *  makes.
 */
// [Invariant] Returns a new catalog and leaves its argument unchanged, so one registered catalog
fun interface CatalogTransformer {
    fun transform(catalog: RcCatalog): RcCatalog
}

/**
 * The allow-list is read literally: an empty one keeps no component, and a name the catalog does
 *  not declare is ignored. Functions, theme, definitions, catalog metadata and identity are
 *  unchanged.
 */
class ComponentPruningTransformer : CatalogTransformer {
    override fun transform(catalog: RcCatalog): RcCatalog
    constructor(allowedComponents: Collection<String>)
}

/**
 * [catalogId] and [protocolVersion] are each a default and an assertion (see [CatalogProvider]).
 *  a model must not choose which file the agent reads. Inline catalogs go through `resolveCatalogs`,
 *  never through a file.
 * 
 *  @param limits `maxCatalogFileChars` and `maxJsonDepth` bound the file; `maxEchoedValueChars` cuts
 *    the path in messages.
 */
class FileSystemCatalogProvider : CatalogProvider {
    override fun load(): RcCatalog
    constructor(path: String, protocolVersion: String?, catalogId: String?, limits: AgentLimits)
}

/**
 * The allow-list is read literally: an empty one keeps no function, and a name the catalog does not
 *  declare is ignored. Components, theme, definitions, catalog metadata and identity are unchanged.
 */
class FunctionPruningTransformer : CatalogTransformer {
    override fun transform(catalog: RcCatalog): RcCatalog
    constructor(allowedFunctions: Collection<String>)
}

/**
 * [catalogId] and [protocolVersion] are each a default and an assertion (see [CatalogProvider]).
 *  size nor its depth. Inline catalogs go through `resolveCatalogs`, which does.
 * 
 *  refused, as `RcCatalog.fromJson` does.
 */
// [Invariant] [load] keeps the document's `$id`. A `$ref` that points outside the document is
class InMemoryCatalogProvider : CatalogProvider {
    override fun load(): RcCatalog
    constructor(catalog: JsonObject, protocolVersion: String?, catalogId: String?)
}

// package dev.fediim.anysdui.agent.cli
/**
 * The candidate is one A2UI message or a list of them, without `<a2ui-json>` tags. It is
 *  canonicalized with [AstCanonicalizer], then validated as [AgentMessageValidator] does.
 * 
 *  Exit code 0: stdout gets the canonical payload as Direct JSON. Exit code 1: stderr gets the
 *  findings, as a repair text. Exit code 2: stderr gets one line for a usage, I/O, parse or catalog
 *  error. Exit codes 0 and 1 also write the warnings to stderr, one line each.
 */
fun main(args: Array<String>): Unit

// package dev.fediim.anysdui.agent.design
enum DesignGuideCombine : Enum<DesignGuideCombine> {
    val entries: EnumEntries<DesignGuideCombine>
}

/**
 * when that holds, and the texts are copied. A text may start with a `---` front-matter block; it
 *  is dropped when the text is written into a prompt.
 * 
 *  @throws IllegalArgumentException naming `core` or the platform's wire value, when a text is
 *    longer than `maxDesignGuideChars`; the text is not echoed.
 */
// [Invariant] Each text is at most `limits.maxDesignGuideChars` characters; the set is built only
class DesignGuideSet {
    val core: String
    val overlays: Map<AnysduiPlatform, String>
    constructor(core: String, overlays: Map<AnysduiPlatform, String>, limits: AgentLimits)
}

/**
 * core text and then its overlay for that platform, when it has one; a platform without an overlay
 *  gets the core only. [Recipe] `DesignGuides(builtIn = builtInDesignGuides())`
 * 
 *  @throws IllegalArgumentException when neither [builtIn] nor [custom] is given.
 */
// [Invariant] For a null platform nothing is written. For a platform, each set used contributes its
class DesignGuides {
    val builtIn: DesignGuideSet?
    val custom: DesignGuideSet?
    val combine: DesignGuideCombine
    constructor(builtIn: DesignGuideSet?, custom: DesignGuideSet?, combine: DesignGuideCombine)
}

// [Invariant] Only JVM targets have it; other targets build a [DesignGuideSet] themselves.
fun builtInDesignGuides(): DesignGuideSet

/**
 * Other entries are ignored; files are read as UTF-8.
 * 
 *  the character cap is applied by [DesignGuideSet].
 * 
 *  @throws IllegalArgumentException when `core/SKILL.md` is missing, or a file is too long.
 *  @throws java.io.IOException when a file cannot be read.
 */
// [Invariant] A file longer than `3 * maxDesignGuideChars` bytes is refused before it is read, and
fun loadDesignGuides(directory: File, limits: AgentLimits): DesignGuideSet

/**
 * Empty for a null platform.
 * 
 *  built-in then the custom set under LAYER; each gives its core and then its overlay for
 *  [platform], when it has one. With two sets a line says that where two rules conflict the later
 *  one wins.
 */
// [Invariant] The sets used are the custom set, else the built-in set, under REPLACE, and the
fun DesignGuides.section(platform: AnysduiPlatform?): String

fun withoutFrontMatter(text: String): String

// package dev.fediim.anysdui.agent.format
interface InferenceFormat {
    val promptGenerator: PromptGenerator
    fun createParser(): Parser
}

interface InferenceFormatFactory {
    fun createFormat(catalogs: List<RcCatalog>, examples: List<List<A2uiMessage>>, limits: AgentLimits): InferenceFormat
}

// package dev.fediim.anysdui.agent.format.directjson
/**
 * Immutable and thread-safe; nothing is cached. Construction copies the catalog's entries and
 *  builds its schema once, linear in the catalog and not counted against `limits`. Each call costs
 *  at most `limits.maxPromptChars` units of its own, counted as the generator counts them; one
 *  component past the bound fails [componentIndex] for the whole catalog. References resolve as in
 *  [DirectJsonPromptGenerator] given the same `referencedDocuments`; this class takes none by
 *  default, so pass [protocolReferencedDocuments] to match the generator's text. [Anti-Pattern] The
 *  text is catalog text: descriptions of a catalog the renderer sent inline are untrusted, and reach
 *  the model as written except that index values and details cannot open or close an `a2ui` tag.
 *  keys as the catalog writes them, not prompt text: only a catalog loaded by `RcCatalog.fromJson`
 *  at v1.0 or later has component and own-property names that are identifiers, and a property of an
 *  included definition is unchecked. [Recipe] `CatalogLookup(catalog).componentDetail("Button")`
 * 
 *  @throws A2uiCatalogException from any call past `maxPromptChars`, for a value nested deeper than
 *    `maxJsonDepth`, and for a component that includes a chain of more than `maxJsonDepth`
 *    definitions.
 */
class CatalogLookup {
    fun componentIndex(): Map<String, String>
    fun componentDetail(name: String): String
    fun childSlotProperties(name: String): Set<String>
    constructor(catalog: RcCatalog, referencedDocuments: Map<String, JsonObject>, limits: AgentLimits)
}

class DirectJsonFormat : InferenceFormat {
    val promptGenerator: PromptGenerator
    override fun createParser(): Parser
}

/**
 * @param allowedMessages the agent messages the prompt describes; null describes all four.
 *  @param progressiveKeys string properties whose unfinished values a streaming parser may return
 *    early as non-final parts; empty turns that off. A processor never returns such parts, so leave
 *    it empty unless a `Parser` is read directly: a non-empty set makes a processor's stream decode
 *    unfinished blocks it then drops.
 *  @param referencedDocuments documents a catalog's `$ref` may resolve in, by the exact text the
 *    reference writes before `#` (see [DirectJsonPromptGenerator]). Defaults to
 *    [protocolReferencedDocuments]; a map passed replaces it.
 */
class DirectJsonFormatFactory : InferenceFormatFactory {
    override fun createFormat(catalogs: List<RcCatalog>, examples: List<List<A2uiMessage>>, limits: AgentLimits): InferenceFormat
    constructor(allowedMessages: List<String>?, progressiveKeys: Set<String>, referencedDocuments: Map<String, JsonObject>)
}

/**
 * `compile` repairs what models commonly get wrong (a trailing comma, one message where a list was
 *  asked for, a backtick at each edge of a block, a line break inside a key or an identifier) and
 *  then decodes with the strict [A2uiJson]; nothing else is tolerated, curly quotes included.
 *  what a validator reads is what `decompile` and a transport send. [Invariant] Bounded by
 *  [AgentLimits]: `maxResponseChars` per call and over all `parseResponse` and `parseChunk` calls,
 *  `maxBlockChars` per block, `maxMessagesPerResponse` over all final messages. Once one of the
 *  three has refused a call, every later call on the instance throws. [Invariant] A message that is
 *  returned final in `parseChunk` is counted once, in the call where it is returned. Turn-scoped and
 *  not thread-safe: create one per model response.
 * 
 *  @param catalogs the active catalogs; unused, since a parser never validates.
 *  @param progressiveKeys property names whose string values `parseChunk` may close early in a block
 *    that is still arriving; empty means `parseChunk` returns final parts only.
 */
// [Invariant] Never validates: its messages are model output until a validator has accepted them.
// [Invariant] A number in a returned message is spelled as the protocol's encoder writes it, so
class DirectJsonParser : Parser {
    val supportsStreaming: Boolean
    val isInBlock: Boolean
    override fun hasFormatContent(content: String, complete: Boolean): Boolean
    override fun wrap(blocks: List<RawResponsePart>): String
    override fun unwrap(content: String): List<RawResponsePart>
    override fun compile(formatContent: String): List<A2uiMessage>
    override fun parseChunk(chunk: String, wrapped: Boolean): List<ResponsePart>
    override fun finishChunks(): List<ResponsePart>
    override fun decompile(a2uiPayload: List<A2uiMessage>): String
    override fun parseResponse(content: String, wrapped: Boolean): List<ResponsePart>
    constructor(catalogs: List<RcCatalog>, progressiveKeys: Set<String>, limits: AgentLimits)
}

/**
 * A `$ref` resolves in two places only: `#/$defs/<key>` in the document it is written in, and
 *  `<name>#/$defs/<key>` when `<name>` is, character for character, a key of `referencedDocuments`
 *  (by default [protocolReferencedDocuments]). Any other reference, a `$ref` into another catalog
 *  included, is named as an external type; nothing is read or fetched. A type referenced by a
 *  property is printed once, under `Types`, as `- "Name": …` with the name quoted and escaped as
 *  JSON; a definition a component includes with `allOf` is listed with that component's properties.
 *  character of catalog text read or of text written, and one per property, reference and JSON node
 *  visited. [Anti-Pattern] Catalog text reaches the model as written, except that it cannot open or
 *  close an `a2ui` tag. `instructions` and descriptions of a catalog the renderer sent inline are
 *  untrusted; admit such catalogs only where that is acceptable. [Recipe]
 *  `DirectJsonPromptGenerator(listOf(catalog), referencedDocuments = mapOf("common_types.json" to
 *  commonTypes)).generate()`
 * 
 *  @param allowedMessages the agent messages the prompt describes; null describes all four.
 *  @param referencedDocuments by the exact text a `$ref` writes before `#` (`common_types.json`).
 *    Defaults to [protocolReferencedDocuments]; a map passed replaces it, so `emptyMap()` names the
 *    basic catalog's `checks` as external, not described.
 *  @param designGuides guide text added after the schema section; null (the default) adds none.
 *    `<a2ui` and `</a2ui` in guide text lose their `<`.
 *  @param platform selects the guide overlay; null adds no guide text.
 *  @throws A2uiCatalogException without a catalog; from `generate` past `maxPromptChars`, for a
 *    value nested deeper than `maxJsonDepth`, when a component includes a chain of more than
 *    `maxJsonDepth` definitions that each reference the next.
 *  @throws IllegalArgumentException for an `allowedMessages` that is empty or names no A2UI v1.0
 *    agent message; from `generate` for an example the protocol's encoder refuses.
 */
// [Invariant] `generate` is deterministic and costs at most `limits.maxPromptChars` units: one per
class DirectJsonPromptGenerator : PromptGenerator {
    override fun generate(): String
    constructor(catalogs: List<RcCatalog>, examples: List<List<A2uiMessage>>, allowedMessages: List<String>?, referencedDocuments: Map<String, JsonObject>, limits: AgentLimits, designGuides: DesignGuides?, platform: AnysduiPlatform?)
}

/**
 * [DirectJsonFormatFactory] and `SkillGenerator`. A map passed in replaces it, never merges with
 *  it: `protocolReferencedDocuments + mapOf("x.json" to x)` adds a document and `emptyMap()` leaves
 *  the protocol's types external. `CatalogLookup` takes no default.
 */
// [Invariant] The default `referencedDocuments` of [DirectJsonPromptGenerator],
val protocolReferencedDocuments: Map<String, JsonObject>

// package dev.fediim.anysdui.agent.parser
/**
 * untrusted text only sanitised and cut (RFC-0008 §10.2 row 12). [Invariant] [partialResults] is
 *  parser output and unvalidated; only the request processor returns validated parts, and its
 *  exceptions carry none.
 */
// [Invariant] Takes no cause, because a decoder exception quotes its input; its message quotes
class A2uiParseException : IllegalArgumentException {
    var partialResults: List<ResponsePart>
    constructor(message: String)
}

/**
 * validated parts.
 * 
 *  A stream may return the messages of one block over several parts, each message in the call where
 *  it closes.
 * 
 *  @property isFinal False when a streaming parser read the messages from a block that is not closed
 *    yet and healed it so that it decodes; such a part holds the messages not yet returned final,
 *    and may be re-emitted, longer, as the block grows. Not in the upstream blueprint.
 */
// [Invariant] Unvalidated when it comes from a [Parser]; only the request processor returns
data class A2uiPart : ResponsePart {
    val a2ui: List<A2uiMessage>
    val isFinal: Boolean
}

/**
 * The [error] is an [A2uiParseException] (the block cannot be read, or the response ended inside
 *  it) or a `A2uiValidationException` (the renderer would refuse it); the type is [Throwable].
 *  the processor's state.
 */
// [Invariant] It never carries partial results and never a cause. The refused block left nothing in
data class ErrorPart : StreamPart {
    val error: Throwable
}

/**
 * A parser knows only its own sentinel tags; anything else in a response, another format's block
 *  included, is text. [Invariant] Parts are unvalidated model output, final or not. Send to a
 *  renderer only what the request processor returned (RFC-0008 §10.2 row 5). [Invariant] An instance
 *  serves one model turn and is not thread-safe: [parseChunk] keeps the unread tail of the stream.
 */
interface Parser {
    val supportsStreaming: Boolean
    val isInBlock: Boolean
    fun hasFormatContent(content: String, complete: Boolean): Boolean
    fun wrap(blocks: List<RawResponsePart>): String
    fun unwrap(content: String): List<RawResponsePart>
    fun compile(formatContent: String): List<A2uiMessage>
    fun decompile(a2uiPayload: List<A2uiMessage>): String
    fun parseResponse(content: String, wrapped: Boolean): List<ResponsePart>
    fun parseChunk(chunk: String, wrapped: Boolean): List<ResponsePart>
    fun finishChunks(): List<ResponsePart>
}

data class RawA2uiPart : RawPart {
    val a2uiRaw: String
}

sealed interface RawPart {
}

/**
 * @property isFinal False when the part was cut off by the end of a stream that is still open.
 */
data class RawResponsePart {
    val part: RawPart
    val isFinal: Boolean
}

// [Invariant] Validated when it comes from the request processor, unvalidated from a `Parser`.
data class ReadPart : StreamPart {
    val part: ResponsePart
}

sealed interface ResponsePart {
}

/**
 * [ErrorPart]; every other reader throws instead.
 */
// [Invariant] Only a continuing stream (`A2uiRequestProcessor.createContinuingStream`) returns an
sealed interface StreamPart {
}

data class TextPart : ResponsePart, RawPart {
    val text: String
}

// package dev.fediim.anysdui.agent.processor
/**
 * One streamed response of an [A2uiRequestProcessor] that goes on after a rejected block, from
 *  [A2uiRequestProcessor.createContinuingStream]: text as it arrives, each valid A2UI message once
 *  it has closed, and an [ErrorPart] in place of each group of messages that cannot be read or that
 *  the renderer would refuse. A message still open is never returned.
 * 
 *  The messages of one block may come over several calls, as for [A2uiResponseStream]. A refusal
 *  while the block is open, of a group or of the components a message has closed so far, gives an
 *  [ErrorPart] in its place, and the rest of the block is read to its closing tag and returns
 *  nothing; so does a block that is still open at [finish]. The lint checks the block at its close,
 *  and a refusal there gives an [ErrorPart] too, with the messages returned earlier staying.
 * 
 *  returned stay remembered, and the call commits when it returns and is discarded whole when it
 *  throws (all or nothing per call). Every closed block it rejects counts toward
 *  `maxMessagesPerResponse`: one the renderer would refuse with its messages, one that cannot be
 *  read as one message. A block refused while it is open counts the messages decoded up to the
 *  refused group, or one message for a component refusal; the skipped rest is not decoded or
 *  counted. A block still open at [finish] ends the stream and is not counted. A limit is not a
 *  rejected block: it throws and closes the stream. [Invariant] After [finish], or after a call that
 *  threw, both functions throw `IllegalStateException`. A thrown exception carries no partial
 *  results. [Invariant] Not thread-safe.
 */
// [Invariant] A refused group leaves the processor's state as it was; the messages an earlier call
class A2uiContinuingResponseStream {
    val isInBlock: Boolean
    fun accept(chunk: String): List<StreamPart>
    fun finish(): List<StreamPart>
}

/**
 * For each renderer it negotiates the active catalogs and hands back an [A2uiRequestProcessor] for that session.
 * 
 * 
 *  ```
 *  val generator = A2uiGenerator(listOf(CatalogConfig(catalog)))
 *  val processor = generator.createProcessor(A2uiRendererCapabilities.fromJson(capabilitiesText))
 *  val system = "$instructions\n${processor.promptSnippet}"
 *  val parts = processor.parseResponse(modelOutput)   // text and validated A2UI, in the model's order
 *  ```
 * 
 *  @param acceptsInlineCatalogs see [resolveCatalogs]: true lets the renderer write into the system
 *    prompt.
 */
// [Invariant] Immutable and thread-safe; creating a processor changes nothing here. [Recipe]
class A2uiGenerator {
    fun createProcessor(rendererCapabilities: A2uiRendererCapabilities, inferenceFormatFactory: InferenceFormatFactory?): A2uiRequestProcessor
    constructor(catalogs: List<CatalogConfig>, examples: List<List<A2uiMessage>>, inferenceFormatFactory: InferenceFormatFactory, acceptsInlineCatalogs: Boolean, limits: AgentLimits)
}

/**
 * The A2UI v1.0 shape only, not upstream's multi-version union. [Invariant] Everything here is
 *  untrusted input from the renderer. [Anti-Pattern] Do not build an instance from text you decoded
 *  yourself without a size limit; use [fromJson], which bounds the text before decoding. The
 *  constructor exists for capabilities that arrive already decoded (A2A metadata); `resolveCatalogs`
 *  bounds inline catalogs again for that path.
 */
class A2uiRendererCapabilities {
    val supportedCatalogIds: List<String>
    val inlineCatalogs: List<JsonObject>
    constructor(supportedCatalogIds: List<String>, inlineCatalogs: List<JsonObject>)
}

/**
 * It remembers the surfaces its accepted responses created, so later responses are checked against
 *  them. An update to a surface it does not hold passes on its own merits (see
 *  [AgentMessageValidator]); a renderer that does not hold it either refuses it. [Invariant] An A2UI
 *  part is returned only after validation, never a non-final one, and nothing of a call that fails:
 *  surfaces are remembered only when [parseResponse], [A2uiResponseStream.accept] or
 *  [A2uiResponseStream.finish] returns. [Invariant] Session-scoped and not thread-safe. A stream and
 *  [parseResponse] on one processor see the same remembered surfaces; each call is all or nothing on
 *  its own.
 * 
 *  @param catalogs the active catalogs, as [resolveCatalogs] returns them.
 *  @param examples each checked on its own, against no surface; they leave none behind.
 *  @throws dev.fediim.anysdui.agent.catalog.A2uiCatalogException without a catalog, for two with one
 *    id, for a catalog whose `$ref`s form a cycle or too long a chain, or when the prompt would pass
 *    `maxPromptChars`.
 *  @throws A2uiValidationException when an example does not fit the catalogs.
 */
class A2uiRequestProcessor {
    val activeCatalogs: List<RcCatalog>
    val examples: List<List<A2uiMessage>>
    val promptSnippet: String
    fun parseResponse(content: String): List<ResponsePart>
    fun createStream(): A2uiResponseStream
    fun createContinuingStream(): A2uiContinuingResponseStream
    constructor(catalogs: List<RcCatalog>, examples: List<List<A2uiMessage>>, formatFactory: InferenceFormatFactory, limits: AgentLimits)
}

/**
 * A message still open is never returned; a caller that wants it uses a `Parser` and owns the consequence.
 * 
 *  The messages of one block may come over several calls, each message in the call where it closes
 *  and the others at the block's closing tag. Each group is validated when it is returned, without
 *  the lint; at the block's close the lint checks all of its messages against the surfaces held
 *  then, as for [A2uiRequestProcessor.parseResponse]. That lint is not a gate on messages already
 *  returned, and a block that is cut or cannot be read at its close is never linted. A call that
 *  returns is final: its messages' surfaces are remembered even when a later call throws, also the
 *  messages of a block whose closing tag then throws, so send the renderer what each call returned,
 *  or drop the processor with the response. [Invariant] After [finish], or after any call that
 *  threw, the stream is closed: both functions throw `IllegalStateException`. A call that throws
 *  returns nothing and the surfaces of its messages are not remembered, and the exception carries no
 *  partial results, since the parser's are unvalidated. [Invariant] Not thread-safe.
 */
class A2uiResponseStream {
    val isInBlock: Boolean
    fun accept(chunk: String): List<ResponsePart>
    fun finish(): List<ResponsePart>
}

class CatalogConfig {
    val catalog: RcCatalog
    val transformers: List<CatalogTransformer>
    val transformedCatalog: RcCatalog
    constructor(catalog: RcCatalog, transformers: List<CatalogTransformer>)
}

/**
 * - No capabilities at all activates every registered catalog, in registration order; with none
 *    registered that is an empty list.
 *  - Otherwise the result is in the renderer's order: registered catalogs it names (each once,
 *    unknown ids ignored), then accepted inline catalogs. An empty result is refused, because the
 *    session would have nothing to render.
 *  - Registered catalogs are the transformed ones; inline catalogs carry no transformers.
 *    has been built from it once, so a later validator build cannot fail or overflow the stack.
 *    false: a malformed one, or one holding a local `$ref` that resolves neither inside itself nor
 *    to a common-types definition, is refused in both modes. The registered catalogs are not
 *    modified.
 *  - An accepted inline catalog whose id is already active (a registered catalog the renderer named,
 *    or an earlier inline catalog) is dropped; one whose id is a registered catalog the renderer did
 *    not name is refused.
 * 
 *  @param rendererCapabilities null only when the request carried no capabilities object.
 *  @param acceptsInlineCatalogs True lets the renderer add catalogs of its own. Their `instructions`
 *    and every `description` in them then reach the system prompt, so turn it on only for renderers
 *    trusted to write there.
 *  @throws A2uiCatalogException for two registered catalogs with one id, an inline catalog over a
 *    limit, malformed, holding an unresolvable local `$ref` or taking the id of a registered catalog
 *    the renderer did not name, an empty result or an active catalog a validator cannot be built
 *    from.
 */
// [Invariant] Every catalog returned has passed the `$ref` chain check and a `CatalogValidator`
// [Invariant] Inline catalogs are bounded and shape-checked even when [acceptsInlineCatalogs] is
fun resolveCatalogs(catalogs: List<CatalogConfig>, rendererCapabilities: A2uiRendererCapabilities?, acceptsInlineCatalogs: Boolean, limits: AgentLimits): List<RcCatalog>

// package dev.fediim.anysdui.agent.prompt
/**
 * What a generator is built from belongs to its format's constructor; application code only renders
 *  it.
 */
fun interface PromptGenerator {
    fun generate(): String
}

// package dev.fediim.anysdui.agent.skill
/**
 * Renders agent skills (`SKILL.md` files) that teach a coding agent to write A2UI Direct JSON for
 *  the catalogs: `a2ui-core` with the format's rules and a pre-return lint checklist, and one
 *  `a2ui-<name>` per catalog with its components, functions, types and examples, or one `a2ui` skill
 *  with everything.
 * 
 *  A catalog's name is the last segment of its id that is neither `catalog` nor a version (`v1`),
 *  without `.json`, reduced to lower-case ASCII letters, digits and `._-` and cut so that the
 *  directory has at most 64 characters. An example turn goes to the catalog its first
 *  `createSurface` names, else to the first catalog. [Invariant] Every key is `<directory>/SKILL.md`
 *  with a directory made by this class; no catalog id can add a path separator or a `..` segment.
 *  This class writes nothing: the caller chooses the destination, and on the JVM `exportSkills`
 *  writes the result there. [Anti-Pattern] Pass registered catalogs only, never a catalog a renderer
 *  sent: `instructions` and descriptions become instructions for a coding agent as they are written
 *  (only `a2ui` tags are neutralised). Example turns are the developer's own and are written as they
 *  are, tags included. [Recipe] `exportSkills(SkillGenerator(listOf(catalog)).generate(),
 *  skillsDir)`
 * 
 *  @param referencedDocuments as for [DirectJsonPromptGenerator]: the protocol's `common_types.json`
 *    by default, replaced by a map passed.
 *  @param monolithic one skill at `a2ui/SKILL.md`; catalog ids then name no directory and none is
 *    refused for its name.
 *  @throws A2uiCatalogException without a catalog; for two catalogs with one id; for a catalog whose
 *    `$ref` chain is cyclic or too long; and, unless [monolithic], for an id that leaves no name,
 *    two ids that leave the same name and the name `core`. From `generate` under the conditions of
 *    [DirectJsonPromptGenerator.generate], per catalog.
 *  @throws A2uiValidationException for an example a renderer would refuse; each is checked against
 *    no surface.
 *  @throws IllegalArgumentException from `generate` for an example the protocol's encoder refuses.
 */
class SkillGenerator {
    fun generate(): Map<String, String>
    constructor(catalogs: List<RcCatalog>, examples: List<List<A2uiMessage>>, referencedDocuments: Map<String, JsonObject>, monolithic: Boolean, limits: AgentLimits)
}

/**
 * A key with a `/` has a skill directory, its text before the last `/`. That directory alone is
 *  wiped first: never its ancestors, its siblings or [outputDirectory]. A flat key wipes nothing.
 *  All wipes run before any write. A symbolic link or file at a skill directory's path is removed as
 *  itself and never followed; so is a link at a file's path, a dangling one included.
 * 
 *  Refused before anything is removed or written: a key that is empty, absolute, holds `:`, `\` or a
 *  control character, or has an empty, `.` or `..` segment; and a key whose skill directory sits
 *  under a symbolic link that resolves outside [outputDirectory].
 * 
 *  @throws IllegalArgumentException for a refused key or location; nothing is removed or written,
 *    though [outputDirectory] may have been created.
 *  @throws IOException when the filesystem fails or an entry cannot be deleted.
 */
fun exportSkills(skills: Map<String, String>, outputDirectory: File): Map<String, String>

// package dev.fediim.anysdui.agent.validation
/**
 * The message names how many errors there were and the first one; there is no cause.
 * 
 *  [readable] is the same refusal classified for a model ([AgentMessageValidator.validateReadable]):
 *  sanitised copies, at most 20, each string bounded as [ModelReadableError] says; the length of an
 *  `allowed` list is kept as given, and entries that list the same closed set share one copy of it.
 *  Empty when the thrower passed none.
 */
class A2uiValidationException : IllegalArgumentException {
    val errors: List<A2uiError>
    val readable: List<ModelReadableError>
    constructor(errors: List<A2uiError>, readable: List<ModelReadableError>)
}

/**
 * Checks `createSurface`, `updateComponents`, `updateDataModel`, `deleteSurface` and `callRendererFunction` (surface, catalog, function, `allowedCallers`, user activation, undeclared arguments, and the bindings and calls nested in the arguments); any other message passes.
 * 
 *  Keep one instance for one session: it remembers the surfaces its accepted messages created, so
 *  later updates are checked against the whole surface. An update to a surface it does not hold
 *  (never created here, deleted, or refused) is checked on its own, without the graph rules, and is
 *  not remembered; a renderer would refuse it. A component with no `catalogId` resolves to its
 *  surface's, as created; on a surface not held there is none to resolve to, so such a component is
 *  a catalog error, as the blueprint says (else `A2uiCatalogError`; PROVENANCE step 4). [Invariant]
 *  Not thread-safe, and never shared between sessions: one session's surfaces would validate
 *  another's messages. [Invariant] An error whose `detailCode` is [VALIDATOR_FAULT] says the
 *  runtime's component check threw: the message was not judged, is refused all the same, and must
 *  not be sent. [Invariant] Returned errors are sanitised copies (no control or format characters,
 *  no sentinel tag, `message` and `path` at most 512 characters, ids at most
 *  `limits.maxEchoedValueChars`). Nothing is logged. [Invariant] One call's work is bounded by the
 *  limits and the size of its messages: the message count and each surface's component count are
 *  checked before anything is walked, and a message whose values sit under keys long enough to make
 *  the runtime's walks quadratic is refused. The refusal for long keys scales with `maxBlockChars`
 *  (eight path characters per character of a block), so a very small `maxBlockChars` also refuses
 *  ordinary components. [Invariant] The surfaces held are bounded in number (`maxSurfaces` of
 *  `maxComponentsPerSurface` components), not in characters: a component is kept as it was sent.
 *  object, a missing `root` on an update, `@index` outside a template, a binding to a value of the
 *  wrong JSON type) refuse the call and come first in `validate` and `validateReadable`, the latter
 *  with a `hint`; its WARNING findings are in [advisories] and never refuse. A call with a message
 *  over `maxComponentsPerSurface` components is not linted. A `root` sent only in a later call does
 *  not count. [Anti-Pattern] Not checked here, because only the renderer can: which functions the
 *  registry lets an agent call, argument kinds, data-model size and transport limits. A catalog
 *  built by hand for a protocol before 1.0 is not refused either. [Recipe] `val errors =
 *  validator.validate(messages); if (errors.isNotEmpty()) retryWith(errors.toPromptText())`
 * 
 *  @throws A2uiCatalogException without a catalog, for two catalogs with one id, for a catalog whose
 *    `$ref`s form a cycle or too long a chain, or one the runtime's validator cannot be built from.
 */
// [Invariant] A [SurfaceLinter] runs over every call: its ERROR findings (a wrapping `properties`
class AgentMessageValidator {
    var advisories: List<LintFinding>
    // [Invariant] All or nothing: surfaces are remembered only when the result is empty.
    fun validate(messages: List<A2uiMessage>): List<A2uiError>
    fun validateReadable(messages: List<A2uiMessage>): List<ModelReadableError>
    constructor(catalogs: List<RcCatalog>, limits: AgentLimits)
}

/**
 * The step is explicit: nothing in the SDK calls it for you, so [AgentMessageValidator] and
 *  `DirectJsonParser` keep refusing the raw forms. It works on parsed [JsonObject]s only; it never
 *  parses a string and reads a string's content only for `id`, `component`, `@catalogId` and the ids
 *  in a slot. A string that looks like JSON stays a string.
 * 
 *  [AgentLimits.maxComponentsPerSurface] is returned unchanged, and hoisting stops at that size.
 *  Only the transforms below are applied, to components whose catalog and name are known:
 *  - Unwrap: a `properties` object the definition does not declare is removed and its entries are
 *    added after the existing keys. Any collision (an inner key that the component already has, or
 *    `id`, `component`, `catalogId`, `@catalogId`, `properties`) leaves the wrapper in place.
 *  - Hoist: in a top-level property whose type is `Child`, `ChildList` or `ComponentId`, an object
 *    with a string `id` and `component` whose id is not yet in the list is appended to the list and
 *    replaced by its id. Hoisted objects are processed in turn. Templates and nested slots such as
 *    `tabs[].child` are left as they are.
 *  - Order: root first, then a stable topological order, parents before children. A cycle keeps its
 *    relative order after the acyclic part. A list with a missing or repeated id is not reordered.
 * 
 *  @param catalogs the validators components are resolved against; a component whose catalog is not
 *    among them is not unwrapped or hoisted.
 */
// [Invariant] Deterministic and idempotent; never throws. A list over
class AstCanonicalizer {
    fun canonicalize(components: List<JsonObject>, catalogId: String?, reservedIds: Set<String>): List<JsonObject>
    fun canonicalize(messages: List<A2uiMessage>): List<A2uiMessage>
    constructor(catalogs: List<CatalogValidator>, limits: AgentLimits)
}

/**
 * [code] is one of the `SurfaceLinter` code constants. [jsonPointer] is an RFC 6901 pointer into
 *  the checked messages, `/<messageIndex>/<createSurface|updateComponents|updateDataModel>/…`.
 *  [message] says what is wrong and [hint] what to write instead.
 * 
 *  character, no line break, no `a2ui` tag; [message] and [hint] at most 200 characters,
 *  [jsonPointer] at most 1024.
 */
// [Invariant] From [SurfaceLinter], every string is sanitised for a prompt: no control or format
data class LintFinding {
    val code: String
    val severity: LintSeverity
    val jsonPointer: String
    val message: String
    val hint: String
}

enum LintSeverity : Enum<LintSeverity> {
    val entries: EnumEntries<LintSeverity>
}

enum ModelErrorKind : Enum<ModelErrorKind> {
    val entries: EnumEntries<ModelErrorKind>
}

/**
 * is an RFC 6901 pointer into the refused message's body (a component fault is under
 *  `/components/<index>`), and every string is sanitised for a prompt: no control or format
 *  character, no line break, no `a2ui` tag; names, path segments and [allowed] values at most
 *  `maxEchoedValueChars` and an ellipsis, [expected] at most 200. A cut [allowed] value is no longer
 *  a value the model can write. [hint] is advice for the repair, sanitised like [expected]: a
 *  closest name (`Did you mean 'Text'?`) or, for lint findings, what to write instead; null when
 *  there is none. [Anti-Pattern] An instance built elsewhere carries whatever it was given;
 *  [toPromptText] sanitises again.
 */
// [Invariant] From [classifyComponentErrors] and [AgentMessageValidator.validateReadable], [path]
data class ModelReadableError {
    val path: String
    val kind: ModelErrorKind
    val expected: String
    val allowed: List<String>?
    val unknownName: String?
    val hint: String?
}

/**
 * It asks for the whole A2UI again; a caller whose prompt asks for something else (a patch) passes its own frame, or an empty one.
 */
const val REPAIR_FRAME: String

/**
 * Finds mistakes in the messages of one call that the catalog check passes or names badly: a
 *  wrapping `properties` object, a missing `root`, `@index` outside a template, a binding to a value
 *  of the wrong JSON type, a path nothing writes, a data-model key nothing reads, an unbound form
 *  input next to an event, a Modal trigger that sends an event, raw Markdown in a plain text, a
 *  placeholder URL, and padding on both a card and its only layout child. Pure and deterministic: no
 *  I/O, no model.
 * 
 *  "One call" is the list given to [lint]; a surface, its components and its data-model writes are
 *  judged together, whatever the order of the messages. Components of a surface held from earlier
 *  calls count where [AgentMessageValidator] has them. A `deleteSurface` forgets the surface for the
 *  messages after it.
 * 
 *  WARNING findings never make a message invalid. Each severity holds at most `maxReportedErrors`
 *  findings, the first in message order. Work is linear in the size of the messages. Every id, key,
 *  path and value a finding quotes is sanitised. [Anti-Pattern] Not a replacement for the catalog
 *  check: it does not judge a component against its catalog beyond the rules above.
 * 
 *  @param catalogs the validators the components are resolved against; a component whose catalog is
 *    not among them is not judged by the rules that need its definition.
 */
// [Invariant] ERROR findings are mistakes a renderer or the model's next turn would trip on;
class SurfaceLinter {
    fun lint(messages: List<A2uiMessage>): List<LintFinding>
    constructor(catalogs: List<CatalogValidator>, limits: AgentLimits)
}

/**
 * Set only by [AgentMessageValidator], never by the runtime or a renderer, and only on `errors`:
 *  the classified form (`validateReadable`) and the prompt text do not carry it. Nothing of the
 *  exception is in the error.
 */
const val VALIDATOR_FAULT: String

/**
 * The paths are RFC 6901 pointers, as the validator reports them: a key's `~` is `~0` and its `/`
 *  is `~1`. Each segment is decoded, checked against the node where it names a property, and escaped
 *  again with the names capped; a path that cannot be resolved degrades to the deepest pointer known
 *  to exist. An error whose path addresses no node of [components] is [ModelErrorKind.INVALID_VALUE]
 *  at its sanitised path. [Invariant] Every error given is classified; the caller bounds their
 *  number. The cost is the paths' lengths plus, once per call, the size of each closed set listed.
 * 
 *  @param catalogs the validators the tree was checked with; the first with a node's catalog id owns
 *    the node.
 */
fun classifyComponentErrors(errors: List<A2uiError.Validation>, components: List<JsonObject>, catalogs: List<CatalogValidator>, defaultCatalogId: String?, limits: AgentLimits): List<ModelReadableError>

/**
 * The path is the pointer into the message body, without the `/<messageIndex>/<messageKind>` prefix (`/` when there is none).
 */
fun LintFinding.toModelReadableError(): ModelReadableError

/**
 * Renders validation errors for the model's next turn: a fixed frame, then one line per error,
 *  within `limits.maxRepairHintChars` and at most `limits.maxReportedErrors + 1` lines (what
 *  [AgentMessageValidator.validate] returns at most, its own count of unlisted errors included); the
 *  lines left out here are counted in a last line (one of them may be the validator's own count).
 *  Empty for an empty list. A limit too short for the frame and the count line cuts the text at the
 *  limit.
 * 
 *  Every field is sanitised here again, so errors that did not come from [AgentMessageValidator] are
 *  safe too: no line break, no sentinel tag, and a value the line quotes cannot close its quote.
 *  frame says so.
 */
// [Invariant] An error is one line. Text of the model's or a catalog's inside a line is data; the
fun List<A2uiError>.toPromptText(limits: AgentLimits): String

/**
 * At most `limits.maxReportedErrors` lines within `limits.maxRepairHintChars` characters; the errors left out are counted in a last line, `… and <n> more errors`. Empty for an empty list, whatever the frame.
 * 
 *  An `allowed` list that does not fit the characters left is cut where it stops fitting and its
 *  rest counted in the line, so one long closed set (icon tokens) cannot push every error out of the
 *  text. Every field is sanitised here again, so an error built by hand is safe too: no line break,
 *  no `a2ui` tag, and a name cannot close its quote. [frame] is the caller's text and is not
 *  sanitised; it counts against the limit. [Invariant] An error is one line. Text of the model's or
 *  a catalog's inside a line is data.
 */
fun List<ModelReadableError>.toPromptText(limits: AgentLimits, frame: String): String

```

## L3 — Guardrails
- [Anti-Pattern]: Do not pass a document received from a renderer: this provider bounds neither its
size nor its depth. Inline catalogs go through `resolveCatalogs`, which does.
- [Anti-Pattern]: The keys of [componentIndex] and the names from [childSlotProperties] are lookup
keys as the catalog writes them, not prompt text: only a catalog loaded by `RcCatalog.fromJson`
at v1.0 or later has component and own-property names that are identifiers, and a property of an
included definition is unchecked. [Recipe] `CatalogLookup(catalog).componentDetail("Button")`
- [Anti-Pattern]: [path] is developer configuration. Never build it from request data: a renderer or
a model must not choose which file the agent reads. Inline catalogs go through `resolveCatalogs`,
never through a file.

## L3 — Design Tokens
None.

## L3 — Recipes
None.
