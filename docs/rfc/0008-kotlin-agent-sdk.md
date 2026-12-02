# RFC-0008 — Kotlin agent SDK

| | |
|---|---|
| **Status** | **Accepted for `anysdui-agent` — the reversible decisions bind the implementation issues; AD-10 was accepted by the operator on 2026-10-10 (acceptance on AGT-01); AD-11, the publication of `anysdui-agent-a2a`, is open.** The operator ordered the work on 2026-10-10 (decision record on AGT-01). What was built, where it differs from the text below, is in §16. |
| **Date** | 2026-10-10 |
| **Affects** | new module `anysdui-agent` (later `anysdui-agent-a2a`) · new `contract/a2ui-agent/` · new `docs/agent-sdk/` · `anysdui-runtime` (visibility of `RcCatalog` only) · `.fediim/guards.json` · `CONSTRAINTS.md` Seams, C1 rationale and, on acceptance, C7 · `server` (one last issue) |
| **Supersedes** | the "park" verdict of the AGT-00 spike; its findings and sizing stay valid |
| **Related** | [Roadmap](../roadmap.md) · [RFC-0004](0004-a2ui-v1-conformance-and-a2a.md) · [A2UI conformance](../reference/a2ui-conformance.md) · [Publishing](../guides/release/publishing.md) |
| **Tracking issues** | AGT-01 (this RFC). Implemented by AGT-02…AGT-14. Every issue carries the `kotlin-agent-sdk` label. |

---

## 1. Summary

AnySDUI builds a Kotlin SDK that lets any Kotlin agent produce A2UI v1.0 for any catalog: it loads and negotiates catalogs, renders the system prompt snippet, parses the model's response (whole or streamed), validates it, and generates skills. It implements upstream's agent blueprint, which is still changing, so the SDK pins the blueprint separately from the wire schemas and re-pins on purpose.

The work is laid out so that it rarely meets other work in a merge:

- all code lives in one new module, `anysdui-agent`, in packages that mirror the blueprint, so each implementation issue owns a directory;
- upstream material lives in a new `contract/a2ui-agent/`, documentation in a new `docs/agent-sdk/`;
- existing code is reused by dependency or copied forward, never moved, until one last issue switches `server` over;
- the files outside those folders that the work must touch are a closed list, and each change to one of them is assigned to exactly one issue (§5.4).

Tags are those of RFC-0004: **reversible** (work proceeds), **irreversible** (changes a published contract), **gated** (dependency, auth, publication or CI toolchain; a human gate). No release tag exists in this repository, so every public API this RFC adds is *reversible · confirm at the tag gate* under the operator rule of 2026-09-30.

### 1.1 Decisions at a glance

| ID | Decision | Section | Tag | Status |
|---|---|---|---|---|
| AD-1 | Build the SDK now, against the moving blueprint | §2 | — | decided by the operator, 2026-10-10 |
| AD-2 | One module `anysdui-agent`, Kotlin Multiplatform, code in `commonMain` | §5.1 | reversible | binding |
| AD-3 | Packages and type names mirror the blueprint | §4, §5.2 | reversible · confirm at the tag gate | binding |
| AD-4 | The catalog type is the runtime's `RcCatalog`, made public; `TypedBasicCatalog` stays internal | §4.1, §6.3 | reversible · confirm at the tag gate | binding |
| AD-5 | Validation is the runtime's validators; repair hints are an AnySDUI addition | §4.5 | reversible | binding |
| AD-6 | Dependency rule in both directions, encoded as `forbiddenImports` | §6.1, §6.2 | reversible | binding |
| AD-7 | Reuse by copy-forward; `server` switches in one last issue | §6.3 | reversible | binding |
| AD-8 | ~~The SDK inherits Compose at runtime scope through `anysdui-runtime`, for now~~ **Superseded:** the SDK depends on `anysdui-validation` and an agent's classpath has neither Compose nor Ktor | §6.4 | reversible · confirm at the tag gate | resolved by [RFC-0009](0009-runtime-logic-ui-separation.md) D4 (a); Q1 closed |
| AD-9 | A second upstream pin for the agent blueprint and suites, `contract/a2ui-agent/PROVENANCE.md`; C2 and its wire pin are not amended | §7 | reversible | binding |
| AD-10 | Publish `com.fediim:anysdui-agent` (C7 amendment) | §9, §12.1 | **gated**, irreversible once released | **accepted** 2026-10-10 (operator); applied by AGT-12 |
| AD-11 | Transport packaging in a second module `anysdui-agent-a2a` (built by AGT-13); publishing it | §4.7, §9 | module: reversible · publication: **gated** | module binding; publication **open** |
| AD-12 | Direct JSON only; Express, the typesafe builder and macros are non-goals | §3 | reversible | binding |
| AD-13 | Bounds on model output and catalogs (`AgentLimits`, given once to the generator), and STRICT validation before the facade returns anything | §10 | reversible | binding |

No decision adds a runtime dependency to the build: the module's dependencies are two project modules and kotlinx-serialization-json, which every module it depends on already exports.

## 2. Motivation

The spike found that no v1.0 agent SDK exists for Kotlin (upstream's `kotlin/agent_sdk_legacy` stops at 0.9.1 and the earlier interface), that AnySDUI already holds a v1.0 validator, and that the blueprint was still moving. It recommended waiting. The operator decided to build now and accept the rework a moving specification causes, on two conditions that shape this RFC: the SDK's issues are labelled `kotlin-agent-sdk`, and the development is as independent of the rest of the repository as possible.

Since the spike, the two prerequisites it named have merged: the runtime loads and serializes RC-format catalogs, and the published modules export kotlinx-serialization-json as `api`.

## 3. Sources and scope

Upstream is `a2ui-project/a2ui` (formerly `google/A2UI`). Two commits matter:

- **the wire pin** `780bb6f080` (C2, `contract/a2ui/PROVENANCE.md`, since the 2026-12-01 re-pin; `c2d84268` when this RFC was written): the messages the SDK emits;
- **the agent pin** `780bb6f080` (`main`, 2026-11-30, equal to the wire pin since the 2026-12-02 re-pin; re-pinned from `07aa6a72f9`, before that from `ba4c47ba` by the A2UI 1.0 re-pin, and before that from `ce03d005` by the cross-catalog `$ref` work): the blueprint and suites the SDK implements (§7).

*Amended 2026-11-08.* The agent pin moved to `07aa6a72f9`, which writes the bare `"1.0"`. Where this RFC says "at the agent pin" it means that commit; the `ba4c47ba` mentions in §§3, 6 and 16 recorded the first adapters, and a line number cited from the blueprint was read at that commit.

*Amended 2026-12-02.* The agent pin moved to `780bb6f080`, the wire pin set on 2026-12-01. "At the agent pin" now means that commit; the `07aa6a72f9` mentions below record the 2026-11-08 re-pin.

Read at the agent pin:

| Path | What it fixes |
|---|---|
| `blueprints/modules/a2ui_agent.blueprint.md` | six responsibilities (lines 13–18), the package layout (§2), the interfaces (§3), the Direct JSON format (§4.A), the suite table (§6) |
| `blueprints/features/skill_generator.blueprint.md` | skill generation |
| `blueprints/modules/a2ui_framework_adapter.blueprint.md` | vendored for transport packaging (AD-11); read by AGT-13, it specifies a renderer adapter and says nothing about transports (§4.7) |
| `conformance/agent/catalog_provider.yaml`, `catalog_resolution.yaml`, `catalog_transformer.yaml`, `request_processor.yaml`, `multi_catalog_formats.yaml`, `skill.yaml` | the format-independent suites |
| `conformance/agent/direct_json/compiler.yaml`, `decompiler.yaml`, `prompt_generator.yaml`, `response_parser.yaml`, `response_streaming.yaml` | the Direct JSON suites |

**Non-goals (AD-12).** The Express format (`conformance/agent/express/`; upstream's Kotlin implementation needs ANTLR, a new runtime dependency and so a gate of its own), the typesafe builder API and macros (`conformance/agent/builder/`, `macros/`), the legacy interface (`conformance/agent/legacy/`), the Atom and Elemental formats (`conformance/agent/atom/`, `elemental/`, added upstream after the first pin), protocol versions before 1.0, and adapters for ADK Java or a2a-java. An LLM client is out of scope for good: the SDK produces a prompt and consumes text, and the agent owns the model call (Seam 6's reasoning).

## 4. Architecture

```mermaid
graph TD
    Facade["processor<br/>A2uiGenerator · A2uiRequestProcessor · resolveCatalogs"]
    Catalog["catalog<br/>providers · transformers"]
    Format["format · format.directjson<br/>InferenceFormat · DirectJsonFormat"]
    Prompt["prompt<br/>PromptGenerator"]
    Parser["parser<br/>Parser · ResponsePart"]
    Validation["validation<br/>AgentMessageValidator · repair hints"]
    Skill["skill<br/>SkillGenerator"]
    Runtime["anysdui-validation<br/>RcCatalog · SduiValidator · strict checks"]
    Protocol["anysdui-protocol<br/>A2uiMessage"]

    Facade --> Catalog
    Facade --> Format
    Facade --> Validation
    Format --> Prompt
    Format --> Parser
    Skill --> Catalog
    Catalog --> Runtime
    Validation --> Runtime
    Parser --> Protocol
    Runtime --> Protocol
```

Root package: `org.example.anysdui.agent`. Upstream's type names are kept (AD-3) so that the blueprint, the suites and the Kotlin code can be read side by side; functions take Kotlin casing (`parse_chunk` → `parseChunk`).

| Responsibility | Source blueprint | Kotlin entry points | Package | Suite at `780bb6f080` (`conformance/agent/…`) |
|---|---|---|---|---|
| Catalog management | agent §3.A, §3.F | `CatalogProvider`, `InMemoryCatalogProvider`, `FileSystemCatalogProvider`, `CatalogTransformer`, `ComponentPruningTransformer`, `FunctionPruningTransformer`, `CatalogConfig` | `catalog`, `processor` | `catalog_provider.yaml`, `catalog_transformer.yaml` |
| Capability negotiation | agent §3.G | `resolveCatalogs`, `A2uiRendererCapabilities` | `processor` | `catalog_resolution.yaml`, `request_processor.yaml` |
| Prompt generation | agent §3.B, §4.A | `PromptGenerator`, `DirectJsonPromptGenerator` | `prompt`, `format.directjson` | `direct_json/prompt_generator.yaml` |
| Response parsing | agent §3.C, §4.A | `Parser`, `ResponsePart`, `DirectJsonParser` | `parser`, `format.directjson` | `direct_json/compiler.yaml`, `decompiler.yaml`, `response_parser.yaml`, `response_streaming.yaml` |
| Payload validation | agent §3.D | `AgentMessageValidator`; repair hints (`toPromptText`) | `validation` | none of its own; exercised through `request_processor.yaml` and the parser suites |
| Facade | agent §3.E, §3.F | `InferenceFormat`, `InferenceFormatFactory`, `DirectJsonFormat`, `A2uiGenerator`, `A2uiRequestProcessor`, `A2uiResponseStream` | `format`, `processor` | `request_processor.yaml`, `multi_catalog_formats.yaml` |
| Transport packaging | none (§4.7) | `rendererCapabilitiesFromA2aMetadata`, `toA2aPartsV10`, `toA2aPartsV03` in `anysdui-agent-a2a` | `org.example.anysdui.agent.a2a` | — |
| Skill generation | skill generator | `SkillGenerator` | `skill` | `skill.yaml` |

The signatures below are the contract. The scaffold issue lands the interfaces, the part types, `A2uiCatalogException`, `A2uiParseException` and `AgentLimits`; each class is created by the issue that implements it (§11), with this signature. Bodies, private helpers and KDoc belong to the implementation issues.

Deviations from the blueprint are stated where they occur. Three are general: `AgentLimits` is an AnySDUI addition and is threaded through every entry point that reads untrusted input; `A2uiPart` carries `isFinal`; and the facade offers a validated stream (§4.6).

### 4.1 Catalogs (`catalog`)

The blueprint's `CatalogApi` is `RcCatalog` (package `org.example.anysdui.runtime.catalog`; in `anysdui-validation` since RFC-0009, in `anysdui-runtime` when this was written), which already holds `catalogId`, `protocolVersion`, `components`, `functions`, `theme`, `definitions` and `instructions`, loads an RC-format document with the id and identifier checks, and writes one back (`toSchema()`). It is `internal` today makes it and `RcCatalogException` public (§6.3).

```kotlin
fun interface CatalogProvider {
    fun load(): RcCatalog                       // throws A2uiCatalogException
}

class InMemoryCatalogProvider(
    catalog: JsonObject,
    protocolVersion: String? = null,
    catalogId: String? = null,
) : CatalogProvider

// jvmMain
class FileSystemCatalogProvider(
    path: String,
    protocolVersion: String? = null,
    catalogId: String? = null,
    limits: AgentLimits = AgentLimits(),          // maxCatalogFileChars, maxJsonDepth; part of the limits deviation
) : CatalogProvider

fun interface CatalogTransformer {
    fun transform(catalog: RcCatalog): RcCatalog
}

class ComponentPruningTransformer(allowedComponents: Collection<String>) : CatalogTransformer
class FunctionPruningTransformer(allowedFunctions: Collection<String>) : CatalogTransformer

class A2uiCatalogException(message: String) : IllegalArgumentException(message)     // no cause, §10.2 row 12
```

`RcCatalog`'s constructor becomes public so that a transformer can build a pruned copy. A catalog built that way has skipped `fromJson`'s checks; that is acceptable because providers and transformers are developer code (§10.1). `RcCatalog.functionMetadata` returns an internal runtime type and stays internal.

Upstream's `CatalogConfig.from_path` has no counterpart: file access is JVM-only here, so a JVM caller writes `CatalogConfig(FileSystemCatalogProvider(path).load())`.

Upstream's transformers are generic over the component and function types so that they can also prune catalogs carrying implementations. An agent never holds implementations, so the Kotlin interface is not generic.

### 4.2 Prompt generation (`prompt`)

```kotlin
fun interface PromptGenerator {
    fun generate(): String
}
```

### 4.3 Response parsing (`parser`)

```kotlin
sealed interface ResponsePart
sealed interface RawPart

data class TextPart(val text: String) : ResponsePart, RawPart
data class RawA2uiPart(val a2uiRaw: String) : RawPart
data class RawResponsePart(val part: RawPart, val isFinal: Boolean = true)
data class A2uiPart(val a2ui: List<A2uiMessage>, val isFinal: Boolean = true) : ResponsePart

sealed interface StreamPart                                         // amendment
data class ReadPart(val part: ResponsePart) : StreamPart
data class ErrorPart(val error: Throwable) : StreamPart   // A2uiParseException or A2uiValidationException; only a continuing stream returns one

interface Parser {
    fun hasFormatContent(content: String, complete: Boolean = false): Boolean
    fun wrap(blocks: List<RawResponsePart>): String
    fun unwrap(content: String): List<RawResponsePart>
    fun compile(formatContent: String): List<A2uiMessage>          // throws A2uiParseException
    fun decompile(a2uiPayload: List<A2uiMessage>): String
    fun parseResponse(content: String, wrapped: Boolean = true): List<ResponsePart>     // default: unwrap, then compile each block
    val supportsStreaming: Boolean get() = false
    fun parseChunk(chunk: String, wrapped: Boolean = true): List<ResponsePart>   // throws UnsupportedOperationException by default
    fun finishChunks(): List<ResponsePart> = emptyList()           // end of a streamed response; added by AGT-10 (§16)
    val isInBlock: Boolean get() = false                           // amendment
}

class A2uiParseException(message: String) : IllegalArgumentException(message) {
    var partialResults: List<ResponsePart>                         // amendment; read-only in public
}
```

`A2uiMessage` is `org.example.anysdui.protocol.A2uiMessage`.

- **`A2uiPart.isFinal` (deviation).** `parseChunk` may return a part read from a block that is not closed yet, healed so that it decodes. Such a part has `isFinal = false` and holds the messages of the block not yet returned final; the blueprint's `A2uiPart` cannot tell the two apart. `parseResponse` returns final parts only, one per block.
- **A message as it closes (amendment part 3).** By operator decision of 2026-11-09, a stream returns a message in the call where it closes, as upstream's does, with a final part per call:
    - A message is a top-level object, or an object element of a top-level list whose first non-blank character is `[` or `{`, each element following the `[` or one comma. The boundaries are structural closers outside strings, so text inside a value never ends a message. A fenced or backtick-opened block, an untrackable one, one with a non-object element, and the unwrapped stream keep one final part at the closing tag.
    - The messages of one block that close in one call come as one final part, judged together. A block that arrives whole in one call comes as one part at its closing tag. A group stops at a `callRendererFunction`: the call and the rest of the block come at the closing tag, where the call is checked against the surfaces the block creates and deletes.
    - At the closing tag the block is decoded whole and the messages not returned yet are returned; when there are none, the close returns nothing. A block that cannot be read there throws (or gives an `ErrorPart`), the messages returned earlier stay returned, and the messages that closed in the failing call are neither returned nor in `partialResults`.
    - Each message counts once toward `maxMessagesPerResponse`, in the call where it is returned. A healed part holds only the messages not returned final yet.
- **Unvalidated.** A `Parser` never validates. Its parts, final or not, are model output until `A2uiRequestProcessor` has checked them (§4.6).
- **Scope.** A parser instance is turn-scoped and not thread-safe: `parseChunk` keeps the unread tail of the stream.
- **No cause.** `A2uiParseException` carries no `cause`: a decoder exception quotes its input (§10.2 row 12).
- **`partialResults` (amendment, [).** A `Parser` that throws from `parseChunk` or `finishChunks` puts the parts that call read before the failure into `partialResults`, empty by default. They are unvalidated (§10.2 row 5) and the exception still carries no cause. The processor's streams and `parseResponse` rethrow without them.

### 4.4 Inference formats (`format`, `format.directjson`)

```kotlin
interface InferenceFormat {
    val promptGenerator: PromptGenerator
    fun createParser(): Parser
}

interface InferenceFormatFactory {
    fun createFormat(
        catalogs: List<RcCatalog>,
        examples: List<List<A2uiMessage>> = emptyList(),
        limits: AgentLimits = AgentLimits(),
    ): InferenceFormat
}

class DirectJsonFormatFactory(
    allowedMessages: List<String>? = null,
    progressiveKeys: Set<String> = emptySet(),
    referencedDocuments: Map<String, JsonObject> = protocolReferencedDocuments, // by the text a `$ref` writes before `#`; added by AGT-08, default changed by the cross-catalog `$ref` work (§16)
) : InferenceFormatFactory

class DirectJsonFormat(/* catalogs, examples, limits, the factory's options */) : InferenceFormat
class DirectJsonPromptGenerator(/* catalogs, examples, allowedMessages, referencedDocuments, limits, designGuides, platform */) : PromptGenerator // designGuides and platform added later
class DirectJsonParser(/* catalogs, progressiveKeys, limits */) : Parser      // supportsStreaming = true

// Added by AGT-14 (§16): one catalog's components in the generator's text form.
class CatalogLookup(catalog: RcCatalog, referencedDocuments: Map<String, JsonObject> = emptyMap(), limits: AgentLimits = AgentLimits()) {
    fun componentIndex(): Map<String, String>
    fun componentDetail(name: String): String
    fun childSlotProperties(name: String): Set<String>
}
```

The `limits` parameter of `createFormat` is the deviation that carries `AgentLimits` to the parser and the prompt generator. With `progressiveKeys` empty, `DirectJsonParser.parseChunk` returns only final parts.

### 4.5 Validation (`validation`)

The blueprint delegates validation to `a2ui_core`'s `MessageProcessor`. Here that role is played by the runtime's validators, so an agent runs the renderer's component, function-call, graph and theme checks (C6); the few host-only checks it cannot run are listed in §10.2 row 13.

```kotlin
class AgentMessageValidator(catalogs: List<RcCatalog>, limits: AgentLimits = AgentLimits()) {
    fun validate(messages: List<A2uiMessage>): List<A2uiError>     // empty when valid
}

fun List<A2uiError>.toPromptText(limits: AgentLimits = AgentLimits()): String

class A2uiValidationException(val errors: List<A2uiError>) : IllegalArgumentException(/* sanitised summary */)
```

- **Checks.** One `CatalogValidator` per active catalog from `RcCatalog.toSchema()`, routed through `CompositeCatalogValidator` in `STRICT` mode; `strictMessageErrors` and `strictGraphErrors` for the cross-component checks; `validateThemeSpec` for a `createSurface` theme. Data-model size and the transport's frame limits are not checked here: they belong to the transport and the renderer (§10.2 row 13).
- **State.** An instance kept across a session sees the surfaces its own earlier messages created (blueprint §3.D); a fresh one checks a payload on its own. `validate` commits surface state only when it returns no error. It holds at most `maxSurfaces` surfaces of `maxComponentsPerSurface` components and reports an error past either.
- **Output bound and sanitising.** `validate` returns at most `maxReportedErrors` errors plus one that counts the rest. The runtime validators echo model-chosen text into `message` and `path` without a cap (a whole JSON subtree after "got:"), so `validate` returns copies in which every string field (`message`, `path`, `surfaceId`, `functionCallId`, `code`) is sanitised as §10.2 row 10 says; an echoed value is cut to `maxEchoedValueChars` and a whole field to 512 characters. `A2uiValidationException.errors` holds those copies.
- **Atomic per call.** The facade validates all parts of one `parseResponse` or `A2uiResponseStream.accept` call against tentative state and commits it only if the whole call returns. A call that throws leaves the validator as it was, so the agent's view never includes a surface the renderer did not receive. The same holds for `A2uiResponseStream.finish`. A continuing stream (§4.6) that refuses a block leaves the state as it was for that block and commits the rest of the call. A block's messages may commit over several calls (amendment part 3): each group is checked, without the lint, in the call where it closes, and the lint ERRORs are judged over the whole block, against the surfaces held, at its close. A refusal there throws (plain stream) or gives an `ErrorPart` (continuing stream), and the messages that earlier calls returned stay committed. The component check of the continuing stream (§4.6) reads the surface's catalog and changes no state. Examples are validated on a fresh validator each, so a new processor starts with no surfaces. The hook the facade uses for tentative state is `internal`.
- **Scope.** Session-scoped and not thread-safe. Sharing one instance across sessions would let one session's surfaces validate another's messages.
- **Repair hints.** `toPromptText` renders validation errors for the model's next turn, within `maxRepairHintChars`. It is outside the blueprint. It renders the validator's own sentences as a flat list; the classified form that generalises `server/.../ai/ModelReadableErrors.kt` is the amendment below.

#### Classified errors (amendment)

Added after the sections above were built, by operator decision. `toPromptText` on `A2uiError` gives a model the validator's sentence; a classified error also says what kind of fault it is and, for a closed set, what the allowed values are. It generalises `ErrorClassifier` of `server/.../ai/ModelReadableErrors.kt`, which `server` then drops.

```kotlin
enum class ModelErrorKind { UNKNOWN_COMPONENT, UNKNOWN_PROPERTY, INVALID_ENUM, MISSING_REQUIRED, INVALID_VALUE }

data class ModelReadableError(
    val path: String,                    // RFC 6901 pointer into the refused message's body; a component fault is under /components/<index>
    val kind: ModelErrorKind,
    val expected: String,
    val allowed: List<String>? = null,   // the closed set, when there is one
    val unknownName: String? = null,
    val hint: String? = null,            // advice for the repair: a closest name, or what to write instead
)

// Pure: classifies the errors a runtime validator returned for `components`.
fun classifyComponentErrors(
    errors: List<A2uiError.Validation>,
    components: List<JsonObject>,
    catalogs: List<CatalogValidator>,
    defaultCatalogId: String?,
    limits: AgentLimits = AgentLimits(),
): List<ModelReadableError>

const val REPAIR_FRAME: String           // the frame toPromptText(List<A2uiError>) writes
fun List<ModelReadableError>.toPromptText(limits: AgentLimits = AgentLimits(), frame: String = REPAIR_FRAME): String

class AgentMessageValidator {
    fun validateReadable(messages: List<A2uiMessage>): List<ModelReadableError>   // as validate, classified
}
class A2uiValidationException(errors: List<A2uiError>, readable: List<ModelReadableError> = emptyList()) {
    val readable: List<ModelReadableError>   // sanitised copies, at most maxReportedErrors of the default limits
}
```

- **Kinds.** `UNKNOWN_COMPONENT`: `unknownName` is the name, `allowed` the components of the catalog the node resolves to (its own `catalogId`, else `defaultCatalogId`); when another catalog of `catalogs` declares the name, `expected` names that catalog's id as the `catalogId` to put on the node. `UNKNOWN_PROPERTY`: `unknownName` is the key, `allowed` the declared properties without `component` and `id`. `INVALID_ENUM`: `allowed` is the enum's values. `MISSING_REQUIRED`: a missing `id`, `component` or required property. `INVALID_VALUE`: everything else, with the validator's message as `expected`; `allowed` lists the colour, typography or icon tokens for a token reference and the catalog ids for a `catalogId` that is not held.
- **Pointer.** The validator escapes tree keys in its paths (RFC 6901: `~0`, `~1`); the classifier decodes each segment and writes it escaped again with the name capped, and no longer re-splits the path against the node. A path it cannot resolve degrades to the deepest pointer known to exist. A path that does not address a node of `components` is `INVALID_VALUE` at the sanitised path.
- **From the validator.** `validateReadable` is `validate` with the same state rule. It takes the first `maxReportedErrors` errors of the refused message and classifies those; it adds no entry that counts the rest (`validate` does; the text below counts what it is given). Only the errors of the runtime's tree check (`validateTree`) of a `createSurface` or `updateComponents` go through the classifier, against that message's components and the catalog id they were checked with. `SurfaceLinter` ERROR findings come first, as `INVALID_VALUE` with a `hint`, and are not given to the classifier; a tree error for the same `properties` wrapper is left out. A mistyped component or property name carries a `Did you mean` `hint`. Every other error is `INVALID_VALUE`: an `A2uiError.Validation` (message rules such as ids, the long-key refusal, graph, theme, limits, pointer) keeps its path, which points into the message body, with its message as `expected`; an `A2uiError.Surface` or `FunctionCall` has no path and gets `/`, with `<code>: <message>` as `expected`.
- **The exception.** The facade and `SkillGenerator` throw `A2uiValidationException` with both forms, taken from one check; discarding the validator's tentative state does not lose them. The constructor is public, so it treats `readable` as it treats `errors`: at most `maxReportedErrors` (of the default limits) sanitised copies, strings bounded as below. The length of an `allowed` list is the caller's; entries that list the same closed set share one sanitised copy of it.
- **Sanitising and bounds (§10.2 row 10).** Every string of a classified error is sanitised with the SDK's prompt sanitiser: names, path segments and each `allowed` value at `maxEchoedValueChars`, `expected` at 200 characters. A value of a closed set longer than that is cut with an ellipsis and is then not a value the model can write; catalogs with such names are outside what the hint can express. The path walk makes a constant number of lookups in the node and stops rebuilding a tail of several segments longer than 256 characters, and each closed set is sanitised once per call, so `classifyComponentErrors` costs the errors' path lengths plus the size of the catalogs' closed sets; it classifies every error it is given, and the caller bounds their number (`validateReadable` cuts first). A rebuilt pointer is sanitised once more as a whole, since two segments can spell a tag that neither holds. `toPromptText` sanitises every field again (an `allowed` list value by value, as far as it is written) and writes one line per error (`<path>: <kind> "<name>"; expected <expected>; hint: <hint>; allowed: <a>, <b>`; `; hint:` is left out when there is none), lines joined by a line break: at most `maxReportedErrors` lines within `maxRepairHintChars` characters, then `… and <n> more errors` for the errors of the list it left out. An `allowed` list that does not fit the characters left is cut where it stops fitting, with `… and <n> more` in the line, so one long closed set (icon tokens) does not push every error out of the text. An empty list gives an empty text whatever the frame. `frame` is written first and as given: it is the caller's text. An empty frame leaves it out, for a caller whose prompt has its own (the playground's patch pipeline cannot ask for "the whole corrected A2UI again").
- **Not in the model.** A component cap, catalog stamping and patch errors are the playground's and stay in `server`, which builds its own `ModelReadableError`s for them.

### 4.6 Facade (`processor`)

```kotlin
class CatalogConfig(val catalog: RcCatalog, val transformers: List<CatalogTransformer> = emptyList()) {
    val transformedCatalog: RcCatalog
}

class A2uiRendererCapabilities(
    val supportedCatalogIds: List<String>,
    val inlineCatalogs: List<JsonObject> = emptyList(),
) {
    companion object {
        fun fromJson(capabilities: String, limits: AgentLimits = AgentLimits()): A2uiRendererCapabilities   // throws A2uiCatalogException
    }
}

fun resolveCatalogs(
    catalogs: List<CatalogConfig>,
    rendererCapabilities: A2uiRendererCapabilities?,
    acceptsInlineCatalogs: Boolean = false,
    limits: AgentLimits = AgentLimits(),
): List<RcCatalog>

class A2uiGenerator(
    catalogs: List<CatalogConfig>,
    examples: List<List<A2uiMessage>> = emptyList(),
    inferenceFormatFactory: InferenceFormatFactory = DirectJsonFormatFactory(),
    acceptsInlineCatalogs: Boolean = false,
    limits: AgentLimits = AgentLimits(),
) {
    fun createProcessor(
        rendererCapabilities: A2uiRendererCapabilities,
        inferenceFormatFactory: InferenceFormatFactory? = null,
    ): A2uiRequestProcessor
}

class A2uiRequestProcessor(
    catalogs: List<RcCatalog>,
    examples: List<List<A2uiMessage>> = emptyList(),
    formatFactory: InferenceFormatFactory = DirectJsonFormatFactory(),
    limits: AgentLimits = AgentLimits(),
) {
    val activeCatalogs: List<RcCatalog>
    val examples: List<List<A2uiMessage>>
    val promptSnippet: String
    fun parseResponse(content: String): List<ResponsePart>         // parsed and validated; throws A2uiParseException, A2uiValidationException
    fun createStream(): A2uiResponseStream                         // AnySDUI addition; throws UnsupportedOperationException when the format cannot stream
    fun createContinuingStream(): A2uiContinuingResponseStream     // amendment; throws UnsupportedOperationException unless the format is Direct JSON
}

class A2uiResponseStream {
    fun accept(chunk: String): List<ResponsePart>                  // text parts, and A2UI parts that are final and validated
    fun finish(): List<ResponsePart>                               // throws A2uiParseException when a block is left open
    val isInBlock: Boolean                                         // amendment
}

class A2uiContinuingResponseStream {                               // amendment
    fun accept(chunk: String): List<StreamPart>
    fun finish(): List<StreamPart>
    val isInBlock: Boolean
}
```

- **`A2uiRendererCapabilities`** keeps upstream's name but is the v1.0 shape only, not upstream's multi-version union (AD-12). `fromJson` takes text, so that size and depth are bounded before anything is decoded. The constructor takes decoded objects, which is how A2A metadata arrives; for that path `resolveCatalogs` itself enforces `maxInlineCatalogs` and walks each inline catalog iteratively, before anything calls `equals`, `hashCode` or `toString` on it, refusing one deeper than `maxJsonDepth` or larger than `maxCapabilitiesChars` counted as nodes plus key and string lengths. The bounds therefore hold whatever the origin.
- **`AgentLimits` is given once**, to `A2uiGenerator`, which passes it to `resolveCatalogs`, to every processor it creates, and through the processor to the format factory and the validator. `acceptsInlineCatalogs` is likewise stated once, on the generator (a deviation: upstream's generator has no such parameter, and its `resolve_catalogs` takes it per call).
- **Examples** are developer configuration. `createProcessor` validates them against the negotiated catalogs and throws `A2uiValidationException` if one does not fit, as the blueprint requires.
- **`createStream` (deviation).** The blueprint's facade has no streaming entry, which would leave a streaming caller to combine a parser and a validator by hand. The stream feeds chunks to one parser, drops parts with `isFinal = false`, validates each final `A2uiPart` with the processor's validator, and returns it only if valid; on the first invalid part it throws `A2uiValidationException` and refuses further input, and the valid parts of that same call are discarded with it (§4.5, atomic per call). It returns a message in the call where it closes (§4.3 part 3); a group of an open block is validated without the lint, and the block's closing group is linted with the block's earlier messages, as `parseResponse` lints the block. Nothing is healed in the processor's streams. A caller that wants progressive rendering of unfinished blocks uses a `Parser` directly and owns the consequence (§10.2 row 5).
- **`createContinuingStream` (amendment).** Reads a wrapped Direct JSON response and goes on after a rejected block, as upstream's stream opened with continue does: a block that is unreadable, that the validator refuses, or that is still open at `finish` comes back as an `ErrorPart` in its place, and the text and blocks after it are read as usual. Each group of messages is judged inside the read, in the call where it closes; a refusal while the block is open gives an `ErrorPart` and the rest of the block is read to its closing tag (string-aware) and returns nothing, and a block still open at `finish` that was skipped adds no `ErrorPart`. The messages returned before the refusal stay returned and committed, as upstream's stream keeps the messages it emitted before a rejection. A component the open message has closed is checked against its surface's catalog on the heal schedule (one check at once, then one per 4,096 characters), with no lint and no graph rules, and counts as one message toward the limit when it refuses; lint ERRORs are judged at the block's close. A block refused while it is open counts the messages decoded up to the refused group, or one message for a component refusal; the skipped rest is not decoded or counted. A refused group leaves the validator as it was; the call's other blocks commit with it (§4.5). Every closed block it rejects counts toward `maxMessagesPerResponse`, one that cannot be read as one message, so a response of unreadable blocks ends at that limit; a block still open at `finish` ends the stream and is not counted. A limit is not a rejected block: it throws and closes the stream, with no partial results.
- **Scope.** `A2uiGenerator` is immutable and thread-safe. `A2uiRequestProcessor` and `A2uiResponseStream` are session-scoped and not thread-safe.

### 4.7 Transport packaging (`anysdui-agent-a2a`)

Wrapping `ResponsePart`s into A2A message parts and reading renderer capabilities out of A2A metadata needs the wire model of `anysdui-a2a`, which exports the Ktor client. That must not reach the core module, so it is a second module, `anysdui-agent-a2a`, with `api` on `anysdui-agent` and `anysdui-a2a`. Its signatures were deferred to a follow-up issue, which read the framework-adapter blueprint at the agent pin: that blueprint specifies a renderer adapter (`Surface`, `ComponentImplementation`, node dispatch) and neither it nor the agent blueprint mentions A2A, so no upstream text specifies this module. It is three conversions over the wire model of `anysdui-a2a` (RFC-0004 B.3):

```kotlin
fun rendererCapabilitiesFromA2aMetadata(metadata: JsonObject?, limits: AgentLimits = AgentLimits()): A2uiRendererCapabilities
    // throws A2uiCatalogException when the metadata carries no capabilities object, or one too deep, too large or not v1.0
fun List<ResponsePart>.toA2aPartsV10(): List<PartV10>      // text → a text part; an A2UI block → one data part
fun List<ResponsePart>.toA2aPartsV03(): List<PartV03>      // text → a text part; an A2UI block → one data part per message
    // both skip an A2UI part with no message and refuse a non-final one (IllegalArgumentException)
```

The module holds no session, no task state and no HTTP. A request without capabilities is refused by the reader and never resolved against every registered catalog. The module is unpublished; its publication is AD-11 and open.

### 4.8 Skill generation (`skill`)

```kotlin
class SkillGenerator(
    catalogs: List<RcCatalog>,
    examples: List<List<A2uiMessage>> = emptyList(),
    referencedDocuments: Map<String, JsonObject> = protocolReferencedDocuments, // changed by the cross-catalog `$ref` work (§16)
    monolithic: Boolean = false,
    limits: AgentLimits = AgentLimits(),
) {
    fun generate(): Map<String, String>        // relative path → file content
}
```

The generator returns content and writes nothing: the module has no file output, which keeps it in `commonMain` and leaves the destination to the caller (§10). On the JVM, `fun exportSkills(skills: Map<String, String>, outputDirectory: java.io.File): Map<String, String>` (`jvmMain`, `skill/SkillExport.kt`, `java.io` only per AD-6) writes the map: it wipes only the directory of each key, writes after all wipes, and refuses a bad key or a path that leaves the output directory with `IllegalArgumentException` (§10.2 row 14). It takes registered catalogs only: a skill is a file a coding agent later reads as instructions, so an inline catalog never reaches it. AGT-11 fixed the options above. The result is `a2ui-core/SKILL.md` and one `a2ui-<name>/SKILL.md` per catalog, or `a2ui/SKILL.md` alone when `monolithic`; `<name>` is the catalog id's last segment that is neither `catalog` nor a version, in lower-case ASCII, and the directory has at most 64 characters (§16).

### 4.9 Limits

```kotlin
data class AgentLimits(
    val maxResponseChars: Int = 1_048_576,
    val maxBlockChars: Int = 262_144,
    val maxMessagesPerResponse: Int = 64,
    val maxComponentsPerSurface: Int = 200,
    val maxSurfaces: Int = 16,
    val maxJsonDepth: Int = MAX_JSON_DEPTH,
    val maxInlineCatalogs: Int = 8,
    val maxCapabilitiesChars: Int = 1_048_576,
    val maxCatalogFileChars: Int = 4_194_304,
    val maxPromptChars: Int = 2_097_152,
    val maxReportedErrors: Int = 20,
    val maxRepairHintChars: Int = 4_096,
    val maxEchoedValueChars: Int = 64,
    val maxDesignGuideChars: Int = 16_000, // added later
)
```

Construction fails unless every value is positive and `maxJsonDepth <= MAX_JSON_DEPTH`: the runtime's 64 is measured against a stack that overflows between 96 and 128 levels, so it may be lowered and never raised.

| Limit | Why this value |
|---|---|
| `maxResponseChars` | 1 MB of text per turn, the size of C6's frame limit; counted over all `parseChunk` calls of one parser |
| `maxBlockChars` | one payload block; the same number as C6's 256 KB payload limit but in characters, so the transport's byte limit still applies after it |
| `maxMessagesPerResponse` | no catalog example in the repository uses more than a handful of messages per turn; 64 leaves room and stops a flood of small blocks |
| `maxComponentsPerSurface`, `maxSurfaces` | the runtime's `SurfaceHostLimits.A2A` (200 and 16) and C6's 200 components |
| `maxJsonDepth` | the runtime's `MAX_JSON_DEPTH` |
| `maxInlineCatalogs`, `maxCapabilitiesChars` | the renderer's capabilities text, inline catalogs included, is bounded as one document before it is decoded |
| `maxCatalogFileChars` | a developer's catalog file; larger than any catalog in `contract/catalogs/` by an order of magnitude |
| `maxPromptChars` | the prompt snippet; past it the generator throws `A2uiCatalogException` instead of returning a prompt no model accepts |
| `maxReportedErrors`, `maxRepairHintChars`, `maxEchoedValueChars` | a repair hint must stay small beside the prompt; 64 characters per echoed value is the runtime's own cut (`validateThemeSpec`) |
| `maxDesignGuideChars` | one design guide text (`DesignGuideSet`), checked when a set is built or loaded; the cap the guides in `contract/design-guides/` are written to |

## 5. Module and folder structure

### 5.1 The module (AD-2)

`anysdui-agent` is a Kotlin Multiplatform library with the targets of `anysdui-protocol` (Android, JVM, iOS, JS, WasmJs). All code is in `commonMain` except `FileSystemCatalogProvider`, which needs `java.io.File` and lives in `jvmMain`. It applies no Compose plugin and no KSP.

```kotlin
commonMain.dependencies {
    api(project(":anysdui-protocol"))
    api(project(":anysdui-validation"))
    api(libs.kotlinx.serialization.json)
}
commonTest.dependencies { implementation(libs.kotlin.test) }
// jvmTest: implementation(libs.json.schema.validator)   — test-only YAML reader, as in anysdui-runtime
```

`anysdui-validation` is `api` because `RcCatalog` is on the SDK's public surface (C7's `api` rule). Until AGT-25 this line named `anysdui-runtime`, where those types were before RFC-0009. The module was created unpublished; it publishes since AD-10 was accepted.

### 5.2 Folder tree

```
anysdui-agent/
├── build.gradle.kts
└── src/
    ├── commonMain/kotlin/dev/fediim/anysdui/agent/
    │   ├── AgentLimits.kt
    │   ├── catalog/
    │   │   ├── CatalogProvider.kt            # CatalogProvider, A2uiCatalogException
    │   │   ├── InMemoryCatalogProvider.kt
    │   │   ├── CatalogTransformer.kt
    │   │   └── PruningTransformers.kt
    │   ├── prompt/
    │   │   └── PromptGenerator.kt
    │   ├── parser/
    │   │   ├── Parser.kt                     # Parser, A2uiParseException
    │   │   └── ResponsePart.kt
    │   ├── format/
    │   │   ├── InferenceFormat.kt            # InferenceFormat, InferenceFormatFactory
    │   │   └── directjson/
    │   │       ├── DirectJsonFormat.kt       # DirectJsonFormat, DirectJsonFormatFactory
    │   │       ├── DirectJsonParser.kt
    │   │       ├── DirectJsonStreamingReader.kt
    │   │       └── DirectJsonPromptGenerator.kt
    │   ├── validation/
    │   │   ├── AgentMessageValidator.kt      # + A2uiValidationException
    │   │   └── RepairHints.kt
    │   ├── processor/
    │   │   ├── CatalogConfig.kt
    │   │   ├── A2uiRendererCapabilities.kt
    │   │   ├── CatalogResolver.kt            # resolveCatalogs
    │   │   ├── A2uiGenerator.kt
    │   │   └── A2uiRequestProcessor.kt     # + A2uiResponseStream
    │   └── skill/
    │       └── SkillGenerator.kt
    ├── jvmMain/kotlin/dev/fediim/anysdui/agent/catalog/
    │   └── FileSystemCatalogProvider.kt
    ├── jvmMain/kotlin/dev/fediim/anysdui/agent/skill/
    │   └── SkillExport.kt                # exportSkills (java.io)
    ├── commonTest/kotlin/dev/fediim/anysdui/agent/<package>/      # unit tests beside their package
    └── jvmTest/kotlin/dev/fediim/anysdui/agent/conformance/
        ├── AgentConformanceSuite.kt          # loads contract/a2ui-agent/conformance/agent/**.yaml
        ├── AgentKnownFailures.kt             # reads known-failures/<suite>.json; a listed case that passes fails the build
        └── <Suite>ConformanceTest.kt         # one file per suite, added by the issue that implements the suite

contract/a2ui-agent/
├── PROVENANCE.md                             # the agent pin, the file list, the re-pin procedure
├── NOTICE.md                                 # upstream licence notice
├── blueprints/                               # a2ui_agent, skill_generator, a2ui_framework_adapter (byte-for-byte)
├── conformance/agent/                        # the in-scope suites and the files they reference (byte-for-byte)
└── known-failures/<suite>.json               # one file per suite

docs/agent-sdk/
└── index.md                                  # the user guide, written with the publication issue
```

### 5.3 Why this shape keeps issues apart

- One directory per responsibility, one issue per directory: two issues that run in parallel never edit the same Kotlin file.
- The contracts of §4 (interfaces, data classes, exceptions, `AgentLimits`) land with the scaffold, so no two later issues both create `Parser.kt` or `InferenceFormat.kt`.
- One conformance test file and one known-failures file **per suite**. A single shared known-failures file would be edited by every issue and conflict on every merge.
- `DirectJsonFormat.kt`, which pairs the generator and the parser, is written by the facade issue after both exist.

### 5.4 Files outside the SDK folders (closed list)

| File | Change | Issue |
|---|---|---|
| `settings.gradle.kts` | `include(":anysdui-agent")` | |
| `.fediim/guards.json` | the entries of §6.2 | AGT-02 (the `server/` entry is removed by AGT-14) |
| `CONSTRAINTS.md` | Seams sentence and C1 rationale list (§12.2) | |
| `.github/workflows/build.yml` | run `:anysdui-agent:jvmTest` and its web test compiles | |
| `anysdui-runtime/.../runtime/catalog/RcCatalog.kt` | `internal` → `public` for `RcCatalog`, its constructor and `RcCatalogException` (`functionMetadata` stays internal); KDoc, including the sentence that says the class is not used by message ingress | |
| `CONSTRAINTS.md` C7, `build.gradle.kts` of the module (publishing), `tools/verify-publication.sh`, `docs/guides/release/publishing.md`, `contract/publishing-smoke/`, `mkdocs.yml` (the guide's nav entry), this RFC's status line | publication (§9) | the publication task |
| `settings.gradle.kts`, `.fediim/guards.json` | the second module | |
| `server/**`, `server/build.gradle.kts` | adopt the SDK, delete the copies | |

Anything else outside `anysdui-agent/`, `contract/a2ui-agent/` and `docs/agent-sdk/` is out of bounds for a `kotlin-agent-sdk` issue. An issue that finds it needs another shared file says so on the issue before editing it.

## 6. Independence

### 6.1 The rule (AD-6)

- **What the SDK may use:** the Kotlin standard library, kotlinx-serialization-json, `org.example.anysdui.protocol`, and the public API of `anysdui-validation`, whose packages are `org.example.anysdui.runtime…` (§6.2).
- **What the SDK may not use:** Compose, Ktor, any LLM framework, network and file packages other than `java.io` (`java.net`, `javax.net`, `java.nio`, `kotlinx.io`, `kotlinx.browser`, `okio`, `org.w3c`, Kotlin/Native `platform.*`), `org.example.anysdui.server`, `org.example.anysdui.compose.*`, `org.example.anysdui.a2a`.
- **What may use the SDK:** `anysdui-agent-a2a`, an agent's own code, and `server` since AGT-14 switched its catalog lookup. Nothing else in this repository.

### 6.2 `forbiddenImports` text for `.fediim/guards.json`

Forward direction:

```json
{
  "file": "anysdui-agent/",
  "pattern": "^import\\s+(androidx\\.compose|org\\.jetbrains\\.compose|io\\.ktor|ai\\.koog|dev\\.langchain4j|java\\.net|javax\\.net|java\\.nio|kotlinx\\.io|kotlinx\\.browser|okio|org\\.w3c|platform\\.|org\\.example\\.anysdui\\.(compose|server|a2a)\\b|org\\.example\\.anysdui\\.runtime\\.AnysduiInternalApi\\b)"
},
{
  "file": "anysdui-agent/build.gradle.kts",
  "pattern": "project\\([^)]*\":anysdui-runtime\"|projects\\.anysduiRuntime\\b|com\\.fediim:anysdui-runtime\\b|libs\\.[A-Za-z.]*[cC]ompose|org\\.jetbrains\\.compose|androidx\\.compose"
}
```

Since AGT-25 the first entry has no allow-list of runtime names: the SDK depends on `anysdui-validation`, every public name of which is Compose-free API it may use, and the runtime is not on its classpath. Two things replace the list. The first entry forbids importing `AnysduiInternalApi`, so the SDK cannot opt in to what AnySDUI's modules share (the typed basic catalog, the expression evaluator). The second is an entry of `forbiddenImports` scoped to the build file (the guard applies `forbiddenDeps` to non-Gradle manifests only). It exists because an import guard cannot tell the two modules apart: they share a package. It forbids the runtime as a dependency there (`project(":anysdui-runtime")`, the typesafe accessor, the published coordinate) and Compose's dependency forms. It is a tripwire for the direct line, not a classpath check: a dependency on another module that brings the runtime (`anysdui-a2a`, a catalog) passes it, and is for review and the `jvmRuntimeClasspath` listing to catch.

The prefix `anysdui-agent/` does not match `anysdui-agent-a2a/`. `FileSystemCatalogProvider` uses `java.io.File`, which the pattern allows. The guard reads `import` lines, so a fully-qualified use slips past it, as does anything in `java.lang` (`ProcessBuilder`, `Runtime`, `System.getenv`), which needs no import; reviewers watch for both.

Reverse direction, for the four directories the SDK builds on or will be adopted by (the `server/` row is no longer in `.fediim/guards.json`, see below):

```json
{ "file": "anysdui-protocol/", "pattern": "^import\\s+org\\.example\\.anysdui\\.agent\\b" },
{ "file": "anysdui-runtime/",  "pattern": "^import\\s+org\\.example\\.anysdui\\.agent\\b" },
{ "file": "anysdui-a2a/",      "pattern": "^import\\s+org\\.example\\.anysdui\\.agent\\b" },
{ "file": "server/",           "pattern": "^import\\s+org\\.example\\.anysdui\\.agent\\b" }
```

The `server/` entry was the one planned exception: AGT-14 removed it when `server` adopted the SDK's lookup. Every other module is kept out by Gradle, since none declares the dependency and adding it is a `build.gradle.kts` change a reviewer sees.

### 6.3 Reuse without churn (AD-4, AD-7)

| Existing code | How the SDK uses it | Change to the existing module |
|---|---|---|
| `CatalogValidator`, `CompositeCatalogValidator`, `SduiValidator`, the strict checks, `exceedsJsonDepth` (public; in `anysdui-validation` since RFC-0009, before in `anysdui-runtime`) | as a dependency | none |
| `RcCatalog`, `RcCatalogException` (now in `anysdui-validation`; internal when this RFC was written) | as a dependency | visibility only, one issue |
| `TypedBasicCatalog` (now in `anysdui-validation`, behind `@AnysduiInternalApi`) | not used | none; the guard of §6.2 keeps the SDK from opting in to it. An agent needs the basic catalog as a document, loaded through a provider like any other; the typed catalog serves the runtime's conformance cases, and its C5 reading is still open with the operator |
| `ModelReadableErrors.kt` (`server`, 375 lines) | `ErrorClassifier` and the line rendering **moved** to `validation/ModelReadableError.kt` and `RepairHints.kt` (AGT-17, §4.5 "Classified errors") | AGT-17 deleted them; the file keeps the component cap, catalog stamping, `integrityErrors` and `sanitize` |
| The lookup half of `CatalogFunctions.kt` (`server`, 288 lines) | **copied forward** into `DirectJsonPromptGenerator.kt`, generalised to resolve `$ref` parts | AGT-14 deleted it: `CatalogFunctions` delegates to the SDK's `CatalogLookup` |
| `LayoutPipeline.kt` and the playground patch model | not used (the spike's reuse map) | none |

Copy-forward means two implementations exist for a while. That is the price of independence: a move would edit `server` in the first SDK issues and make every later `server` change conflict with them. AGT-14 ended the duplication of the lookup; AGT-17 did the same for the error model. They are the only SDK issues that touch `server`.

### 6.4 Compose on an agent's classpath (AD-8)

`anysdui-runtime` declares Compose runtime, Compose foundation and the Ktor client as `implementation`, so a consumer of `anysdui-agent` gets them at runtime scope. `server` and `anysdui-a2a` accept the same today. The SDK accepts it too, for now:

- the validation and catalog files the SDK uses import neither Compose nor Ktor, so the SDK itself stays free of both (the guard of §6.2 keeps it so);
- extracting those files into a Compose-free module would move twenty or more files of the repository's most-edited module (the count is an estimate: `ComponentIntegrity.kt`, for one, reads a constant from `SurfaceHost`, which imports Compose) while other work is in it;
- an extraction keeps package names, so the SDK's source and its consumers' source would not change. The decision stays open until the first release tag (Q1).

Amended by AGT-18 (operator, on AGT-15): the Ktor half is resolved. `WebSocketTransport` moved to `anysdui-transport-ktor` and `ModelAssetLoader` to `anysdui-compose-3d`, `anysdui-runtime` declares no Ktor dependency, and the publication check fails if one returns to any publication of the runtime, the protocol module or the SDK. What an SDK consumer still inherits is Compose runtime and foundation; the logic/UI separation that would remove them gets its own RFC.

**Resolved (RFC-0009 D4 (a)).** The three paragraphs above are the position this RFC took; they no longer describe the build. The extraction was done: the validation and catalog files are the module `anysdui-validation`, and `anysdui-agent` depends on it and not on `anysdui-runtime`. A consumer of `anysdui-agent` gets `anysdui-protocol`, `anysdui-validation`, kotlinx-serialization-json and the Kotlin standard library, and no Compose. `anysdui-agent-a2a` is not covered: it depends on `anysdui-a2a`, which exposes the runtime for `SduiTransport`, so that unpublished module still has Compose at runtime scope.

## 7. Moving spec (AD-9)

- **Two pins.** The wire stays at C2's pin (`contract/a2ui/PROVENANCE.md`); C2 is not amended. The agent blueprint and suites are vendored at their own pin, `ce03d005` to start, recorded in `contract/a2ui-agent/PROVENANCE.md`.
- **What is vendored**, byte-for-byte, never hand-edited: the three blueprints of §3, the in-scope suites of §3, and every file those suites reference. Out-of-scope suites are not vendored.
- **Cases ahead of the wire pin.** A case that needs wire behaviour newer than C2's pin goes into that suite's known-failures file with the reason `needs wire re-pin`. It is not worked around in the SDK.
- **Known failures only shrink by passing.** As in the renderer harness, a listed case that passes fails the build until it is removed from the list, and a case may be added only with a reason.
- **Re-pin.** One PR, labelled `kotlin-agent-sdk`, that updates the vendored files, `PROVENANCE.md` and the known-failures files, and lists the blueprint sections that changed. A small interface change is adapted in the same PR; a larger one lands as known failures plus a new issue. At most one re-pin is open at a time, and none starts while an implementation issue is in review, so that a re-pin never lands under a running issue.
- **When upstream changes an interface the SDK already ships.** Before the first release tag the SDK follows upstream and breaks its own API. After it, the break policy is decided at the tag gate (Q2).
- **Drift watch.** `.github/workflows/a2ui-drift.yml` watches the wire pin. This RFC does not extend it.

## 8. Test strategy

- Unit tests in `commonTest`, beside their package, run on every target the module compiles for.
- The upstream suites run in `jvmTest` from the vendored YAML, read with the test-only Jackson YAML mapper the renderer harness already uses.
- Verification per issue: `./gradlew :anysdui-agent:jvmTest`, the JS and Wasm test compiles of the module, and `assembleDebug`; never an all-variant task.
- Round-trip: `compile(decompile(messages)) == messages` over the catalog examples in `contract/catalogs/*/examples/`.

## 9. Publication (AD-10, AD-11)

- **Coordinates:** `com.fediim:anysdui-agent`, later `com.fediim:anysdui-agent-a2a`; Apache-2.0; mavenLocal and GitHub Packages only, as C7 says for every module.
- **Dependencies in the POM:** `anysdui-protocol`, `anysdui-validation` (`anysdui-runtime`) and kotlinx-serialization-json at compile scope. None is new to the build. `anysdui-agent-a2a` adds `anysdui-a2a`, also not new.
- **Gate.** A new published coordinate amends C7 and is a human gate. The operator accepted it for `anysdui-agent` on 2026-10-10 on AGT-01; until then the module was built and tested unpublished. `anysdui-agent-a2a` still waits for its own acceptance.
- **What the publication task does on acceptance:** applies §12.1, adds the publishing configuration, adds the module to `verify-publication.sh` (`EXPECTED_MODULES` and the POM scope list) and to the publishing smoke build, updates `docs/guides/release/publishing.md`, and writes `docs/agent-sdk/index.md`.

## 10. Security (AD-13)

### 10.1 Definitions

- **Model output:** the text an LLM returns. Untrusted: a model can be steered by its user or by content it read.
- **Renderer capabilities:** what the client sent, including inline catalogs. Untrusted. An inline catalog's `instructions` and every `description` in it are text the prompt generator would hand to the model, which makes them the carriers of a prompt injection.
- **Registered catalog, examples, providers, transformers, limits:** what the agent's developer passed to `A2uiGenerator`. Trusted as configuration; examples are still validated against the active catalogs.

### 10.2 Threats and mitigations

Each mitigation is a testable statement; the owning issue lands a test that fails without it.

| # | Threat | Mitigation | Issue |
|---|---|---|---|
| 1 | A huge or endless response exhausts memory, whole or streamed | `maxResponseChars` bounds the total characters one parser instance accepts, over `parseResponse` or over all `parseChunk` calls; `maxBlockChars` bounds one block; `maxMessagesPerResponse` bounds the final messages one instance returns (a non-final part re-emitted while its block grows is not counted again). Past any of them the parser throws `A2uiParseException`, and every later call on that instance throws too | |
| 2 | Deeply nested JSON overflows the stack | `exceedsJsonDepth` on every block, healed or not, before it is decoded; blocks are decoded with the strict `A2uiJson`, never a lenient `Json` (the depth guard is only valid in front of a strict decoder) | |
| 3 | Scanning costs: a backtracking regex on crafted input; re-reading a growing block on every chunk (quadratic) | sentinel tags are found by linear scan, no regex over model output; the streaming reader keeps its scan position and container stack between chunks, so work per chunk is proportional to the chunk, and an unfinished block is healed and re-decoded at most once per 4,096 new characters; each message is decoded once as it closes and the block once at its close. Test: a 262,144-character block fed one character at a time decodes at most 9,100,000 characters in total (one decode per 4,096 characters received is 4,096 × (1 + … + 64) = 8,519,680, each message once and the block once add at most 2 × 262,144 = 524,288, plus an allowance for the closers healing adds) | |
| 4 | Healing a truncated block invents content | healing only closes an open string that is the value of a `progressiveKeys` property and the open containers; it never adds a key or a value; a healed part has `isFinal = false` | |
| 5 | Parts reach a renderer before validation | `A2uiRequestProcessor.parseResponse` and `A2uiResponseStream` return an `A2uiPart` only after `AgentMessageValidator` accepted it in `STRICT` mode, never a non-final part, and nothing after the first failure (C6). A raw `Parser` is unvalidated by contract: the KDoc of `Parser`, `parseChunk` and `InferenceFormat.createParser` says so | |
| 6 | A payload that parses but would crash or mislead a renderer | the checks of §4.5, with `maxSurfaces` and `maxComponentsPerSurface`; state is committed only on success | |
| 7 | Inline catalogs: huge, malformed, impersonating, or carrying prompt text | off by default (`acceptsInlineCatalogs = false`), and the KDoc of that parameter states that turning it on lets the renderer write into the system prompt. When on: the capabilities text is bounded by `maxCapabilitiesChars` and `exceedsJsonDepth` before decoding; at most `maxInlineCatalogs`; the text is decoded with a strict `Json` (never `isLenient` or `allowComments`, for which the depth guard is not valid); the bounds are enforced again in `resolveCatalogs` for capabilities built from decoded objects (§4.6); each is loaded through `RcCatalog.fromJson` with `protocolVersion` forced to `"1.0"`, so that the identifier checks cannot be switched off by the document; an inline catalog whose `catalogId` is already active (a registered catalog the renderer named, or an earlier inline catalog) is dropped, one whose `catalogId` is a registered catalog the renderer did not name is refused with `A2uiCatalogException`, and a registered catalog is never replaced; an inline catalog with a local `$ref` that resolves neither inside it nor to a `common_types.json` definition is refused, accepted or not (amended 2026-12-02) | |
| 8 | A catalog's `$ref`s form a cycle, a long chain, or expand exponentially (`CatalogValidator.inspectSchema` recurses once per link with no visited set today; a flat chain of 10,000 links fits in 300 KB and is invisible to the JSON depth guard) | one internal helper in `catalog/` (AGT-05) follows, without recursion, the `$ref` chain of every component, `allOf` item and definition and refuses, with `A2uiCatalogException`, a chain that returns to a definition already on it or is longer than `maxJsonDepth` links (two components may share a definition; only the chain is counted). It runs over the exact document handed to `CatalogValidator.fromJsonObject`, that is `RcCatalog.toSchema()` after transformers, which also holds the theme and each entry's own `$defs`, and it resolves `#/$defs/<key>` as the runtime does, by the raw remainder after the prefix. It is called by every provider (`InMemoryCatalogProvider`, which takes no limits, uses `MAX_JSON_DEPTH`), by `resolveCatalogs`, and by the public constructors that take catalogs (`AgentMessageValidator`, `A2uiRequestProcessor`, `SkillGenerator`), always before a `CatalogValidator` is built: a stack overflow cannot be caught and mapped, so the check must come first; `resolveCatalogs` builds each active catalog's `CatalogValidator` eagerly and maps any failure to `A2uiCatalogException`; the prompt generator renders a definition once and refers to it by name afterwards, and its output is bounded by `maxPromptChars` | |
| 9 | `$ref` in a catalog makes the SDK read a file or fetch a URL | a reference resolves only inside the catalog document or inside a document the developer supplied at registration (AGT-08 fixes the parameter); any other target is left unresolved and named in the prompt as an external type. No network and no file access follows from catalog content; the guard of §6.2 forbids the network packages | |
| 10 | Repair hints carry model- or renderer-chosen text into the next prompt | every string taken from model output, a catalog or a validator message is sanitised and cut to `maxEchoedValueChars` before it enters a hint. Sanitising is done in `commonMain` with `Char.category`, in the order sanitise, neutralise sentinel tags, cut: control, format, private-use and unassigned characters, line and paragraph separators and the variation selectors U+FE00–FE0F are dropped, other space separators become U+0020, and every surrogate unit is replaced by `?`, which also removes the invisible supplementary-plane characters (the Unicode Tags block, U+E0000–E007F) that a per-unit category test lets through. The lists of allowed names a hint quotes from a catalog are sanitised the same way. Tests use U+E0041 and a lone surrogate; the format's sentinel tags are neutralised in echoed values; at most `maxReportedErrors` errors within `maxRepairHintChars`; the hint's fixed frame tells the model that the quoted values are data | |
| 11 | Duplicate JSON keys make the validator and the renderer see different trees | the SDK returns typed `A2uiMessage`s decoded once; what is validated is what is re-encoded for the renderer. One test pins the decoder's behaviour on a duplicate key | |
| 12 | Exception messages carry untrusted text into the caller's logs | every SDK exception message is built from sanitised text cut to `maxEchoedValueChars` per echoed value; no SDK exception takes a `cause`; the errors `validate` returns and `A2uiValidationException.errors` are sanitised copies (§4.5); the SDK itself logs nothing | |
| 13 | A valid block exceeds the transport's limits (bytes, data-model size, rate) | out of the SDK's reach and stated as such: `maxBlockChars` counts characters, and the frame, payload and rate limits of C6 and RFC-0004 B.8 are enforced by the transport and the renderer. Two renderer checks are not reachable from the SDK either and stay with the renderer: the index-scope check and the root-presence check; the `allowedCallers` check on an agent's `callRendererFunction` is reached by the SDK since the `callRendererFunction` validation work | — |
| 14 | A catalog id or component name becomes a file path in generated skills; catalog text becomes instructions for a coding agent | `SkillGenerator` takes registered catalogs only and writes nothing; `exportSkills` (JVM) refuses, before any removal or write, a key that is empty, absolute, holds `:`, `\` or a control character, or has an empty, `.` or `..` segment, and a skill directory under a symbolic link that leaves the output directory; it wipes only the key's own directory, unlinks a link or file there without following it, and never wipes the output root; path segments are names reduced to `[A-Za-z0-9._-]`, non-empty, not starting with a dot, at most 64 characters, and two names that reduce to the same segment (also when compared without case) are refused rather than merged; front-matter values are escaped | |
| 15 | `FileSystemCatalogProvider` reads an attacker-chosen or oversized file | the path is developer configuration and the KDoc forbids passing request data to it; the file is bounded by `maxCatalogFileChars` and `exceedsJsonDepth` (the provider's `limits`) before decoding with a strict `Json`; an I/O failure becomes an `A2uiCatalogException` naming the sanitised path, without `cause`; inline catalogs never go through it | |
| 16 | Limits raised past what the runtime can bear | `AgentLimits` refuses non-positive values and a `maxJsonDepth` above `MAX_JSON_DEPTH` | |
| 17 | One session's state leaks into another's | the thread-safety and scope statements of §4.3, §4.5 and §4.6, repeated in KDoc | |
| 18 | Secrets | the SDK holds no credentials and makes no network call; nothing to leak | — |

The SDK is a library: it has no listener, no authentication and no persistence. Transport security belongs to the agent and, for A2A, to `anysdui-a2a` and RFC-0004 B.7 and B.8.

## 11. Delivery plan

Sizes are agent-hours, from the spike's per-capability ranges split per issue; no measured actuals exist. Every issue is labelled `kotlin-agent-sdk` and depends on this RFC being merged.

| Seq | Issue | Delivers | Files Affected | Depends on | Parallel with | Size |
|---|---|---|---|---|---|---|
| AGT-03 | | `RcCatalog` and `RcCatalogException` public | `anysdui-runtime/.../catalog/RcCatalog.kt` | — | — | 1–2 |
| AGT-02 | | Module scaffold; the interfaces, part types, exceptions and `AgentLimits` of §4; guards; Seams sentence | `anysdui-agent/build.gradle.kts`, the contract files of §5.2, and the AGT-02 rows of §5.4 | 03 | — | 3–5 |
| AGT-04 | | Vendored blueprint and suites, harness, known failures listing every case | `contract/a2ui-agent/**`, `anysdui-agent/src/jvmTest/.../conformance/AgentConformanceSuite.kt`, `AgentKnownFailures.kt`, `AgentConformanceSuiteTest.kt`, `anysdui-agent/build.gradle.kts` (test inputs only) | 02 | — | 5–8 |
| AGT-05 | | Providers, transformers, `CatalogConfig`, `A2uiRendererCapabilities`, `resolveCatalogs`, the `$ref` chain check | `catalog/**`, `jvmMain/**`, `processor/CatalogConfig.kt`, `A2uiRendererCapabilities.kt`, `CatalogResolver.kt`, their tests and three suites | 02, 03, 04 | AGT-06 | 6–10 |
| AGT-06 | | Direct JSON parser without streaming | `format/directjson/DirectJsonParser.kt`, its tests, three suites | 02, 04 | AGT-05 | 6–10 |
| AGT-07 | | Streaming (`parseChunk`) | `format/directjson/DirectJsonStreamingReader.kt`, `DirectJsonParser.kt`, tests, `response_streaming` | 06 | AGT-08, AGT-09 | 8–14 |
| AGT-08 | | Direct JSON prompt generator | `format/directjson/DirectJsonPromptGenerator.kt`, tests, `prompt_generator` | 05 | AGT-07, AGT-09 | 6–10 |
| AGT-09 | | `AgentMessageValidator`, repair hints | `validation/**`, tests | 05 | AGT-07, AGT-08 | 4–8 |
| AGT-10 | | `DirectJsonFormat`, `A2uiGenerator`, `A2uiRequestProcessor`, `A2uiResponseStream` | `format/directjson/DirectJsonFormat.kt`, `processor/A2uiGenerator.kt`, `A2uiRequestProcessor.kt`, tests, `request_processor`, `multi_catalog_formats` | 06, 08, 09 | AGT-11 | 4–6 |
| AGT-11 | | Skill generator | `skill/**`, tests, `skill` | 05 | AGT-10 | 5–8 |
| AGT-12 | | Publication and the user guide (§12.1 accepted 2026-10-10) | the AGT-12 row of §5.4, `docs/agent-sdk/**` | 10, operator | AGT-13 or AGT-14 | 5–8 |
| AGT-13 | | `anysdui-agent-a2a` (unpublished until accepted) | `anysdui-agent-a2a/**`, the AGT-13 row of §5.4 | 10 | AGT-12 | 3–6 |
| AGT-14 | | `server` adopts the SDK | the AGT-14 rows of §5.4 | 09, 10 | AGT-12 | 3–5 |

Total: 59–100 agent-hours, against the spike's 52–88. The difference is the three items the spike did not count: the runtime visibility change, the per-suite harness split, and the `server` switch.

Order of work: AGT-03, then AGT-02 (its contracts name `RcCatalog`, which must be public first), then AGT-04, then the pairs and triples in the "parallel with" column. AGT-07 edits `DirectJsonParser.kt`, which is why it follows AGT-06 instead of running beside it. AGT-13 and AGT-14 both edit `.fediim/guards.json`, so they run one after the other; either may run beside AGT-12.

## 12. Amendments on acceptance

### 12.1 `CONSTRAINTS.md` C7 — AD-10 (accepted) and AD-11 (open; a human gate)

Replace the first sentence of the constraint with:

> The libraries `anysdui-annotations`, `anysdui-protocol`, `anysdui-runtime`, `anysdui-processor`, `anysdui-compose-foundation`, `anysdui-compose-material`, `anysdui-compose-material3`, `anysdui-compose-3d`, `anysdui-compose-basic`, `anysdui-a2a` and `anysdui-agent` publish as `com.fediim:<module directory name>` under the Apache License 2.0.

and append to the rationale: "`anysdui-agent` (the Kotlin agent SDK) was added by RFC-0008 (operator acceptance: *permalink*)." `anysdui-agent-a2a` joins the same sentence when AGT-13's publication is accepted.

### 12.2 `CONSTRAINTS.md` Seams and C1 rationale — applied by AGT-02

New seam:

```markdown
7. `anysdui-agent` is the agent-side SDK: it is free of Compose, Ktor and LLM framework imports and reaches `anysdui-runtime` only through its validation and catalog types. See [RFC-0008 §6](#6-independence).
```

This is the seam as AGT-02 applied it. AGT-25 reworded it: the SDK depends on `anysdui-validation` and `anysdui-protocol`, never on `anysdui-runtime` (§6.4).

C1 rationale: add `anysdui-agent` to the list of KMP library modules that declare a `js { browser() }` target.

### 12.3 `.fediim/guards.json` — applied by AGT-02

The entries of §6.2.

### 12.4 Roadmap

`docs/roadmap.md` option C and its Phase 5 row change from "parked" to "in progress under RFC-0008", in this PR.

## 13. Open questions

| # | Question | Decided when |
|---|---|---|
| Q1 | Keep Compose at runtime scope for SDK consumers, or extract a Compose-free validation module (§6.4)? The Ktor client is resolved by AGT-18. [RFC-0009](0009-runtime-logic-ui-separation.md), accepted on 2026-10-11, sets out the extraction. **Closed:** extracted (AGT-15) and the SDK moved onto it (AGT-25); an agent's classpath has no Compose. | closed 2026-10-11 |
| Q2 | API break policy toward upstream interface changes after the first release (§7) | first release tag |
| Q3 | Accept §12.1 (publish `anysdui-agent`)? | **accepted** by the operator, 2026-10-10 (comment) |
| Q4 | Express format: add it, with ANTLR as a new dependency? | after AGT-10, if wanted |
| Q5 | Should the validator's per-catalog entry bound (65,536, an internal constant) become an `AgentLimits` field? A developer with a very large registered catalog cannot raise it today (§16) | first release tag |
| Q6 | Should the encoder escape `<` in example turns, so that an example's own text cannot close its `<a2ui-json>` block in a prompt or a skill? Today examples are the developer's and written as they are (§16) | first release tag |
| Q7 | Should catalog text lose invisible and bidirectional format characters before it enters a prompt or a skill? Today only `a2ui` tags are neutralised (§16) | first release tag |
| Q8 | Should `AgentLimits` bound characters where today only counts are bounded: the validator's held surfaces (`maxSurfaces` × `maxComponentsPerSurface` components, each as sent) and the total decoded over the blocks of one response (§16)? | first release tag |

## 14. Alternatives considered

- **Put the SDK in `server` or `server-ai-api`.** Neither publishes, `server` is where most parallel work lands, and Seam 6 keeps `server-ai-api` library-free for another purpose.
- **Extract a Compose-free validation module first.** The cleanest classpath for agents, at the cost of moving about twenty files of `anysdui-runtime` during parallel work. Deferred, not rejected (Q1); done later by RFC-0009.
- **One module per blueprint layer.** The strongest isolation between issues, but ten coordinates for one feature; packages already give disjoint directories.
- **Use C2's wire pin for the blueprint too.** One pin to maintain, but at `c2d84268` the blueprint is a version upstream has already replaced (17 commits to `blueprints/` in the following two weeks).
- **Move the reusable `server` files instead of copying forward.** No duplication, but `server` would be edited by the first SDK issues and conflict with everything after.
- **Contribute to upstream's Kotlin SDK instead.** Still the spike's answer if upstream starts porting `kotlin/agent_sdk_legacy` itself; asking upstream is an operator decision.

## 15. Decision record

| Date | Decision | Source |
|---|---|---|
| 2026-10-09 | Spike verdict: park | spike report |
| 2026-10-10 | Build now against the moving spec first, then this RFC; the RFC defines architecture and folder structure; every SDK issue is labelled `kotlin-agent-sdk`; keep the development independent to minimise merge conflicts (AD-1) | operator, recorded |
| 2026-10-10 | AD-10 accepted: publish `com.fediim:anysdui-agent` (§12.1) | operator, |
| 2026-10-11 | Ktor leaves `anysdui-runtime` in two homes (`anysdui-transport-ktor`, `anysdui-compose-3d`); then an RFC for the logic/UI separation, one seam per PR | operator, |
| 2026-10-11 | RFC-0009 D4 (a): `anysdui-agent` depends on `anysdui-validation`, not on `anysdui-runtime`; Q1 closed, AD-8 superseded | operator, recorded on AGT-19 |
| — | AD-11 (publication of `anysdui-agent-a2a`) | **open** |

## 16. As built

What the implementation issues built where the text above says less, or something else. Each line was recorded on AGT-12 by the issue named; the sections above are otherwise as reviewed. Known-failure entries under `contract/a2ui-agent/known-failures/` that name AGT-12 are these standing deviations: no issue is expected to make them pass.

**Out of scope by AD-12 (listed, not run):** the Express cases of `skill` (6), `request_processor` (9, including the default-format case `test_generator_defaults_to_express_format`: this SDK's default format is Direct JSON) and `multi_catalog_formats` (20); the protocol 0.8 and 0.9 cases of `direct_json/response_streaming` (38 and 43).

**Parsing**
- Curly quotes are not read as JSON string delimiters (upstream normalises them; one `direct_json/compiler` case). The deviation is deliberate: if they were delimiters, a model could not escape one inside a value, and text echoed into such a value could add keys of its own. A block written with curly quotes is a parse error.
- Numbers in compiled messages are respelled as the protocol's encoder writes them; a number too large for a double is refused.
- A block whose envelope carries another protocol version, or none that decodes, is a parse error where two upstream cases ask for a validation error.
- `parseResponse` removes one markdown fence per block.
- Direct JSON output repair (part 1): a block loses one inline-code backtick at each edge; text made only of backticks is dropped; carriage returns and line feeds are removed from the keys of an envelope, a message body and each component, and from the identifiers `surfaceId`, `catalogId`, `id`, `component`, `child` and the items of `children` (never under `dataModel`, `value` or `args`), and two keys that become equal are refused; and a response with no opening tag recovers at most one block, from the first payload line to a closing tag outside a string that starts its own line. Recovery is one-shot only: a stream needs the opening tag, and an unwrapped `` `[…]` `` that `parseResponse(wrapped = false)` accepts is still refused by the unwrapped stream. A trailing backtick run in a stream is held and returned by `finishChunks`.

**Streaming**
- The stream is this RFC's (§4.3, §4.6), not upstream's: a message is returned in the call where it closes, the messages of a block that close in one call as one final part, or earlier only as a non-final part for `progressiveKeys`; 9 v1.0 cases of `direct_json/response_streaming` stay listed, for healing and the harness: the closed components of a message still open (6), an `updateDataModel` that has no `path` yet (2) and a case routed through the processor that states `progressive_keys` (1).
- Healing (§10.2 row 4) waits in more states than the row names: inside an open component, inside any message body other than `updateComponents` and `updateDataModel`, before `path`, beneath a key written with an escape, in a bare token, in an escape or after half a character, and in a string that may be a URL or starts with an escape.
- The decode bound of §10.2 row 3 is per block: a response of four full blocks can decode about 34 million characters (Q8).
- `Parser.finishChunks()` ends a streamed response: it returns text held back as a possible tag start and throws for an open block (§4.3).
- Stream error parts (part of the stream work): `A2uiParseException.partialResults` and `Parser.isInBlock` (§4.3), and `A2uiRequestProcessor.createContinuingStream` (§4.6). The processor's streams stay validated-only and all or nothing per call, so only a `Parser`'s exception carries partial results. The four cases listed under the output-repair issue (L2) were delivered by part 3 below.
- Messages as they close (part 3): the operator reversed the stream model on 2026-11-09, so 10 entries of AGT-12 were unlisted along with the four of L2. At the closing tag the block is decoded whole and returns the messages not returned earlier (L4); upstream (`response_streaming.yaml:96-98`) applies the partial results of a failing chunk, and here the messages that closed in the failing call are discarded, so they are neither returned nor in `partialResults`. A non-lint refusal (surface, catalog, graph) is raised in the call where its message's group closes, where upstream raises it when the block closes; the messages before the refused one stay committed (L14), and the outcome differs only for a `callRendererFunction`, which waits for the closing tag (L19). Lint is judged over the whole block at its close, and a response cut inside a block, or a block that cannot be read at its close, is never linted: the lint checks the block at its close and is not a gate on messages already returned. A `callRendererFunction` is never returned early: it and the rest of its block are checked whole at the closing tag, against the surfaces the block creates and deletes (L19).

**Prompt**
- `referencedDocuments` (§4.4) is the developer-supplied document set of §10.2 row 9. The SDK ships the protocol's `common_types.json` at the wire pin as `protocolReferencedDocuments`; it is the default `referencedDocuments` of `DirectJsonPromptGenerator`, `DirectJsonFormatFactory` and `SkillGenerator`. A map passed replaces it, never merges with it: `emptyMap()` omits it and the basic catalog's shared types are then named as external and not described. `CatalogLookup` takes none by default (§4.4). Nothing is fetched (row 9). Source: operator decision 2026-10-20.
- `Types` headings are written `- "Name": …`, the name escaped as JSON. A `$ref` into another catalog is no longer supported: catalog loading refuses it, and the peer description of the cross-catalog `$ref` work was removed (A2UI upstream drift).
- The 13 `direct_json/prompt_generator` cases that compare the prompt verbatim to an upstream golden (`expect_file`, vendored at the agent pin) and the one `expect_contains` case that depends on upstream's spaced example layout (`test_snippet_preserves_supplied_example_order`: the SDK writes examples compactly, and `DirectJsonPromptGeneratorTest.partsComeInTheOrderGiven` pins their order) are listed under AGT-12 as a standing deviation: the prompt's format is this SDK's own, and its content is pinned by the SDK's prompt tests and by `request_processor`'s `prompt_snippet_contains` (operator decision 2026-10-20).
- "Rendered once" (§10.2 row 8) holds for a definition referenced at property position. A definition a component includes with `allOf` is listed with each component that includes it.
- The validator visits and copies at most 65,536 entries per catalog (`MAX_VALIDATOR_ENTRIES`), the second bound of row 8; it is not an `AgentLimits` field (Q5).
- Peer linking and its `MAX_PEER_LINK_UNITS` bound were removed: a catalog with a `$ref` into another document other than `common_types.json`, `catalog.json` or `anysdui_types.<slug>.json` is refused when it loads.
- A `$ref` on a walk longer than 1,024 characters is refused (`MAX_VALIDATOR_REF_CHARS`): the length at which the runtime's loader refuses one, so the validator the SDK builds from the same schema (`RcCatalog.toSchema()`) does not refuse for a reference's length what the walk accepted. The walk also refuses a property or `required` name longer than 256 characters in a definition it copies (`MAX_VALIDATOR_PROPERTY_NAME_CHARS`), the length at which the runtime's loader refuses one there. The runtime's loader and the walk both refuse a `$ref` over that length anywhere in the document, including in a definition no component reaches and in `default`, `examples` or `const` data. Because `toSchema()` generates the `#/components/<name>` and `#/functions/<name>` references of the `anyComponent` and `anyFunction` unions, the walk also refuses a catalog with a component or function name over about 1,010 characters (L18 of the plan for quadratic validation). A renderer that loads the raw document can still differ, as for the other refusals of row 8: `toSchema()` writes `$defs.anyComponent` and `$defs.theme` itself.
- Example turns are written as encoded, tags included; catalog text keeps invisible and bidirectional characters (Q6, Q7; security reviews recorded).

**Validation**
- Held state is bounded in number (`maxSurfaces` × `maxComponentsPerSurface`), not in characters; `AgentLimits` has no field for the latter (Q8).
- A message whose values, weighed by pointer length, exceed eight times `maxBlockChars` is refused: a guard for the runtime cost described in the quadratic-validation issue, not named in §4.5 or §4.9.
- An update to a surface the validator does not hold passes its own checks and is not remembered (blueprint §3.D). A component without a `catalogId` on a surface created without one is refused, as the renderer refuses it.
- `toPromptText` renders up to `maxReportedErrors + 1` lines.

**Facade and catalogs**
- Capabilities without a v1.0 entry are a catalog error where one `catalog_resolution` case asks for a validation error.
- A request without capabilities cannot reach `createProcessor`, whose parameter is not nullable; over A2A the reader of `anysdui-agent-a2a` refuses it (AGT-13). The `request_processor` case `test_absent_capabilities_is_an_error` stays listed under AGT-13: the suite's adapter cannot depend on that module.
- The agent pin writes a function call as `{"@call": …}` and a binding as `{"@path": …}` (its basic catalog, its examples, two `multi_catalog_formats` cases), and since the `@path`/`@call` re-pin the wire pin reads `@call` and `@path` too, so those cases pass. The SDK validates as the renderer does (C6). Agents register the catalogs of `contract/catalogs/`.
- Peers per session (A2UI [pull 3230](https://github.com/google/A2UI/pull/3230)): removed. Upstream dropped `$ref` across catalogs in `c824c5b897`, so `resolveCatalogs` and `AgentMessageValidator` link nothing and an inline or registered catalog with such a `$ref` is an `A2uiCatalogException`. `test_snippet_with_cross_referencing_catalogs_and_pruning` and the peer cases of `multi_catalog_formats` and `request_processor` stay listed until the agent pin moves.

**Skills**
- Not implemented from `features/skill_generator.blueprint.md`: `Skill`, `SkillSet`, per-skill name and description arguments, and its three methods on the public `PromptGenerator` (§4.2 stays `generate()` alone).
- An id that leaves no name is refused where the blueprint falls back to `basic`; a URN id reduces whole.

**The server adopts the lookup**
- By operator decision the issue moved the lookup half only; the error model is AGT-17 (§4.5, §6.3).
- `CatalogLookup` (§4.4) is public API that the RFC as reviewed did not have. `server` passes it no referenced documents, so the playground's component text gained an `Includes:` line, ` (external type)` after shared type names, and a `schema:` line on four basic components; nothing else changed for the six vendored catalogs (86 components compared).
- `server`'s `CatalogFunctions` now loads catalogs through `RcCatalog.fromJson` as v1.0 when they declare no version, so it refuses a name that is not an identifier.

**Classified errors**
- Built as §4.5 "Classified errors" says. The types keep the server's names (`ModelReadableError`, `ModelErrorKind`), so `server` changed imports; its `TOO_MANY_COMPONENTS` kind is gone and its component cap is an `INVALID_VALUE` error it builds itself.
- `server` renders its repair lines with the SDK's `toPromptText`, an empty frame, 50 lines and 65,536 characters. Against the server's former classifier, on the vendored catalogs: names are cut at 64 characters and an ellipsis (80 including it before), `expected` at 200 and an ellipsis; an emoji is written `??`, a private-use character is dropped, a no-break space becomes a space, and `<a2ui` loses its `<`. The same character rules now apply to the lines `server` builds itself (integrity and patch errors), because the text sanitises every field again.
- `validateReadable` and `A2uiValidationException.readable` carry at most `maxReportedErrors` entries and do not say whether there were more; `errors` still does.

**Ktor out of the runtime**
- `anysdui-runtime` has no Ktor dependency; `WebSocketTransport` is in the new published `anysdui-transport-ktor` (same Kotlin package) and `ModelAssetLoader` in `anysdui-compose-3d` (package `org.example.anysdui.compose.threed`), which therefore exports `ktor-client-core`.
- Four runtime symbols became public for transports in other modules: `SentMessageLog`, `diagnosticText`, `MAX_DIAGNOSTIC_ERROR_CHARS` and `SduiDiagnostics.reportOnce`.

**The SDK on `anysdui-validation`**
- `anysdui-agent` declares `api(project(":anysdui-validation"))` in place of the runtime. No source file of the SDK changed: the eleven names it imports kept their packages when they moved.
- Its runtime classpath is `anysdui-protocol`, `anysdui-validation`, kotlinx-serialization-json and the Kotlin standard library. `verify-publication.sh` fails if a publication of the SDK lists a Compose group or `anysdui-runtime`.
- The guard's allow-list of runtime names is gone (§6.2); `CONSTRAINTS.md` Seams items 4, 7 and 8 and its module diagram were reworded.
- A consumer that used a runtime type it reached through the SDK (`SurfaceHost`, `SduiTransport`) now declares `anysdui-runtime` itself.

**The re-pin to `07aa6a72f9`**
- The 51 cases that failed only on the bare `"1.0"` pass, and the 10 cases upstream removed (6 under AGT-12, 4 under A2UI upstream drift) are gone. The suites hold 363 cases; 212 are listed: AGT-12 153, Direct JSON output repair and stream recovery 35, `callRendererFunction` validation 19, skill export 4 and AGT-13 1.
- `Atom` and `Elemental` (`conformance/agent/atom/`, `elemental/`) are non-goals with Express (AD-12). `agent_functions`, `renderer_function_calls` and `renderer_state` test features no RFC-0008 issue covers; `streamed_answer` and `direct_json/scaling` are Direct JSON and in scope, and a later Agent SDK issue vendors them with adapters. None of the other three is vendored.
- The conformance harness fails a case that states a key its suite's adapter does not read (`CatalogConformance.runSuite`), so a new upstream expectation key can no longer pass vacuously. `expect_error.message` is not compared: the SDK words its own errors.
- Adapters were added for `has_format_content`, the multi-catalog `decompile`, `create_format` and `parse_response` actions, inline catalogs in `request_processor`, `then_stream`, and the Direct JSON `monolithic_skill_equals_prompt_snippet` skill cases. `create_format` with two catalogs of one id is checked through `A2uiRequestProcessor`, the entry that refuses them.

**Skill export**
- The 4 `export_to_directory` cases pass; 189 cases are listed. `exportSkills` is JVM-only and uses `java.io` only (AD-6); no dependency was added.
- A refusal is `IllegalArgumentException`, not `A2uiValidationException`, which carries renderer errors; the harness maps `ValidationError` to it for this action. Stricter than the blueprint: `\`, `:` and control characters are refused, and a link at a file path is replaced, never followed.

**Streamed answer and scaling**
- Both suites are vendored at the pin. The 6 `streamed_answer` cases are listed under AGT-12 as a standing deviation: they test upstream's `StreamedAnswer` (`agent_renderer_app`), which applies messages to a renderer processor the SDK may not depend on (AD-6). Of the 7 `direct_json/scaling` cases, 6 run as timing cases in `:anysdui-agent:jvmTest` and pass; `test_scaling_stream_components_healed_v09` is protocol 0.9 and listed under AGT-12 (AD-12). 165 cases are listed.
- The timing cases time a format built once, warm both sizes first and compare medians of alternating runs. `stream_data_model_v10` (progressive keys) measured 5.31, 5.10 and 6.60 against `max_ratio` 8; the operator chose to merge with that margin (2026-11-09). A timing case that turns red later is rerun alone and never listed or retuned (`contract/a2ui-agent/PROVENANCE.md`).

**The re-pin to `780bb6f080`**
- 26 of the 39 files of the table changed and the three `test_data/skills/express_*.skill.md` goldens were removed; `test_data/catalogs/allowed_callers_catalog_v1_0.json` is newly vendored. The suites hold 395 cases (`catalog_resolution` 28, `direct_json/compiler` 39, `direct_json/response_streaming` 140, `multi_catalog_formats` 36, `skill` 23); 161 are listed, the 10 new ones all Express skill cases under AGT-12.
- Every case carries upstream's `features` list (feature-coverage tags). It states no expectation, so the harness allows it at the top of every case, as it allows `description`.
- Inline catalogs (upstream `ba6a5822`): an inline catalog whose id is already active is dropped where it was refused; one that takes the id of a registered catalog the renderer did not name is still refused, where upstream activates it (§10.2 row 7); upstream logs each drop and the SDK, which has no logger, does not. An unresolvable local `$ref` is refused in both modes. The walk treats any string `$ref` starting with `#` as a reference, inside schema maps too, where upstream skips map keys; only an invalid schema can differ.
- Nested calls in `callRendererFunction` (upstream `1dbe86a9`, wire `call-401c`–`call-401f`): a call nested in the arguments runs under the agent caller boundary, like the call itself. A `rendererOnly` function (absent or unknown `allowedCallers` included) and one that requires a user activation are refused; an `agentOnly` one is accepted.
- Skills (upstream `6330c21713`): only the Express cases state `expected_frontmatter`, `expected_filename`, `expect_contains`, `expect_absent` and `expected_lookups`; they stay listed (AD-12). The Direct JSON `skill_set` case runs against `SkillGenerator.generate()`'s filenames and passes. `Skill`, `SkillSet`, per-skill names and descriptions, and lookups remain not implemented (Skills above).
- Blueprint sections changed: `a2ui_agent.blueprint.md` `resolve_catalogs` inline rules (adapted above), `read_renderer_capabilities` module path, the Express factory and the suite list (informational); `a2ui_framework_adapter.blueprint.md` diagrams, accessibility and basic-catalog notes and the conformance paragraph (renderer side, informational); `skill_generator.blueprint.md` `Skill` and `SkillGenerator` name and description options, catalog naming and the parity note (not implemented, as above).
