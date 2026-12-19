# Kotlin Agent SDK

`dev.fediim:anysdui-agent` is the agent side of A2UI v1.0 in Kotlin: it tells a model how to write UI for the catalogs a renderer supports, reads the model's response, and checks the surface messages in it with the validators the AnySDUI renderer itself runs before returning them. It is specified by RFC-0008 and follows upstream's agent blueprint; where it differs, the RFC's "As built" section says how.

The SDK does not call a model and has no transport. You bring the model client and the connection to the renderer; the SDK sits between them:

1. **Catalogs** you register, narrowed per session to the ones the renderer supports.
2. **A prompt snippet** you put into your system prompt.
3. **A parser and a validator** that turn the response into text parts and checked `A2uiMessage`s.

It is a Kotlin Multiplatform library (Android, JVM, JS, WasmJs, iOS). Reading a catalog from a file (`FileSystemCatalogProvider`) is JVM only.

## Dependency

```
val anysduiBom = project.dependencies.platform("dev.fediim:anysdui-bom:1.0.0-alpha06")

dependencies {
    implementation(anysduiBom)
    implementation("dev.fediim:anysdui-agent")
}
```

Resolve `1.0.0-alpha06` directly from `mavenCentral()` with zero GitHub PATs required. *(Optional)* To test unreleased `-SNAPSHOT` CI builds from GitHub Packages (`read:packages` token) or local builds via `./gradlew publishToMavenLocal`, see [Publishing & Consuming the Libraries](../guides/release/publishing.md). Which module fits your stack, including agents written in other languages, is in [Integrating agents with your infrastructure](integration.md). The SDK exposes `anysdui-protocol` (the message types) and `anysdui-validation` (the catalog type and the validators; their Kotlin packages are `dev.fediim.anysdui.validation` and below). Neither Compose nor Ktor comes with the SDK. **Earlier releases of the SDK brought `anysdui-runtime`:** if your agent uses a runtime type it reached that way (`SurfaceHost`, `SduiTransport`), declare `dev.fediim:anysdui-runtime` yourself.

## Quick start: a whole response

Load each catalog once and build one generator for the agent. The catalog document is the `catalog.json` of the catalog the renderer was built with; the ones this repository ships are under `contract/catalogs/`. For a catalog with its own `@SduiTheme` tokens, load its `catalog.bundle.json`: with `catalog.json` such a token is refused.

```kotlin
// For catalog text you wrote or ship with the agent; it is decoded without a size limit.
fun loadCatalog(catalogJson: String): RcCatalog =
    InMemoryCatalogProvider(Json.parseToJsonElement(catalogJson) as JsonObject).load()

// Once per agent: immutable and safe to share between sessions.
fun generatorFor(catalog: RcCatalog, limits: AgentLimits = AgentLimits()): A2uiGenerator =
    A2uiGenerator(catalogs = listOf(CatalogConfig(catalog)), limits = limits)
```

When a renderer connects, create one processor from the capabilities it sent and keep it for the whole session. For each turn, add its prompt snippet to your system prompt and give it the model's response:

```kotlin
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
```

### Renderer capabilities

`capabilitiesJson` is the renderer capabilities object of A2UI v1.0, keyed by protocol version. `A2uiRendererCapabilities.fromJson` reads only the `v1.0` entry:

```json
{"1.0": {"supportedCatalogIds": ["urn:anysdui:compose-material3:1.13.0"], "inlineCatalogs": []}}
```

`supportedCatalogIds` is required; `inlineCatalogs` is optional and ignored unless the generator accepts inline catalogs ([trust](#trust-what-the-sdk-checks-and-what-it-leaves-to-you)). How it reaches the agent depends on the transport: the `a2uiRendererCapabilities` member of the `hello` frame on AnySDUI's WebSocket binding ([below](#behind-anysduis-websocket-binding)), `message.metadata` over A2A ([below](#over-a2a)), or a field of your own envelope, as in the [chatbot tutorial](../tutorials/design-system-chatbot.md#8-the-agent). The processor offers the model only the registered catalogs whose ids the renderer listed; when it lists none of them, `createProcessor` throws `A2uiCatalogException`.

### Connecting a model client

The SDK takes the model's reply as text, so any client works: a provider SDK (Anthropic, OpenAI, Gemini), an agent framework (Koog, LangChain4j, Spring AI), a local model server (Ollama), or plain HTTP. Wire it like this:

- Put `promptSnippet` into the **system prompt**, next to your own instructions. It is built per session, because it names only the catalogs that renderer supports.
- Let the model answer in **plain text**. The snippet asks for prose and A2UI JSON between `<a2ui-json>` and `</a2ui-json>` tags in one reply. Do not force JSON mode or a structured-output schema, and do not ask for the UI as a tool call: the parser reads the tags in the text.
- For streaming, pass each text delta to `A2uiResponseStream.accept` as it arrives ([below](#a-streamed-response)); skip deltas that are not text, such as tool-use or thinking blocks.
- Give each repair hint to the model as a **user or tool turn** ([below](#repairing-a-refused-response)), and keep the refused reply in the history as the assistant turn before it.
- Keep provider keys in the environment or a secrets manager, and call the provider through your own retry and timeout policy. The SDK makes no request and holds no key.

The [chatbot tutorial](../tutorials/design-system-chatbot.md#8-the-agent) calls Claude's Messages API with the Ktor client in a few lines, and falls back to a scripted model so the conversation can be tested offline.

A `TextPart` is prose for the user; it is model output and has not been checked, so escape it as you would any model text. An `A2uiPart` holds messages of one `<a2ui-json>` block, all of them from `parseResponse` and, from a stream, those that closed in one call; send them to the renderer in order.

`parseResponse` also reads a block whose opening tag is missing (a payload line that starts with `[`, `{` or a markdown fence, and the closing tag on a line of its own after it; at most one per response), backticks around the tags or around a block, and line breaks inside a key or an identifier such as `surfaceId`, `id` or `child`. A stream does not recover a missing opening tag: it needs `<a2ui-json>`, and text before it is returned as text. A text run made only of backticks is dropped; a backtick run at the very end of a stream comes back from `finishChunks`.

`parseResponse` throws instead of returning a partial result:

- `A2uiParseException` when a block is not A2UI JSON, or a limit of `AgentLimits` is passed;
- `A2uiValidationException` when a message would be refused by the renderer (an unknown component, a missing required property, a child that does not exist, a component not reachable from the root, an invalid theme), and for the mistakes `SurfaceLinter` finds: a `properties` object wrapping the component's properties, an `updateComponents` to a surface that has no `root`, `@index` outside a list template, and a binding to a value of the wrong JSON type (`LINT_*` codes, as `detailCode` in lower case).

After either, the processor remembers nothing of that response, so the next attempt is checked against the surfaces the renderer really has.

One refusal is not about the model's output: when the runtime's component check itself fails, `errors` holds a single error whose `detailCode` is `VALIDATOR_FAULT` (`"validator_fault"`; `readable` and the prompt text do not carry it). The message was not judged, but it is refused all the same and must not be sent. Report it as a fault of your service instead of asking the model to repair it; an input can cause it, so deduplicate the alert and do not retry the same output.

## Repairing a refused response

`A2uiValidationException` carries the refusal in two forms, and `toPromptText` renders either as a short, bounded list without control characters or `a2ui` tags. `errors` are the validator's own sentences. `readable` is the same refusal classified for a model: a pointer to the faulty node, the kind of fault (unknown component, unknown property, invalid enum, missing required, invalid value) and, for a closed set, the allowed values, so the model does not have to guess a component or property name twice. A `hint` says what to write instead: the closest name (`Did you mean 'Text'?`), or for a lint finding how to repair it. `toPromptText` writes it as `; hint: …`. The list still quotes text the model chose (a component name, a path), so give it to the model in a user or tool turn, not inside the system prompt.

The default frame asks for the whole A2UI again. An agent whose prompt asks for something else passes its own frame, or an empty one: `refused.readable.toPromptText(limits, frame = "")`. Without the facade, `AgentMessageValidator.validateReadable` returns the same list.

```kotlin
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
```

Bound the number of repair turns yourself with `parseResponse`, or use the opt-in bounded helper `session.parseResponseWithRepair(content, maxRepairRounds = 2) { attempt -> ... }` (`maxRepairRounds` in `0..A2uiRequestProcessor.MAX_REPAIR_ROUNDS`, `reversible · confirm at the tag gate`). On each `A2uiValidationException` (excluding `VALIDATOR_FAULT`) or `A2uiParseException`, it passes a sanitized `A2uiRepairAttempt` (`round`, `maxRepairRounds`, `failedResponse`, `readableErrors`, `promptText`, `failure`) to your `suspend` repair callback, sends `attempt.promptText` (rendered from `readable.toPromptText(limits)` or the sanitized parse error) in a user/tool turn, and rolls back session state atomically on every failed attempt and on exhaustion.

## Canonicalizing before validation

`AstCanonicalizer` fixes three structural slips of a model without a repair turn. It is a separate step: the parser and the validator never call it, so they keep refusing the raw forms. Call it on the parsed messages (or on a `components` list) before you validate.

- A `properties` object that wraps a component's properties is unwrapped, unless the catalog declares `properties` or an inner key collides with one the component has already.
- An inline component object in a `Child`, `ChildList` or `ComponentId` property is moved into the component list and replaced by its id. Nested slots such as `tabs[].child` and templates are left as they are, and stay refused.
- The list is ordered with `root` first and parents before their children. A cycle keeps its relative order after the rest.

It works on the parsed JSON only: it never parses a string, and it reads a string's content only for `id`, `component`, `catalogId` and the ids in a slot. A list over `maxComponentsPerSurface` is returned unchanged.

To lint a payload file against catalog bundles from the repository, run the command below. It exits 0 and prints the canonical payload, exits 1 and prints the findings, or exits 2 for a usage, I/O, parse or catalog error.

```shell
./gradlew :anysdui-agent:lintA2ui --args="payload.json contract/catalogs/compose-foundation-catalog.bundle.json"
```

## A streamed response

`createStream` reads the response chunk by chunk. Text is returned as it arrives. An A2UI part is returned when a message has closed and has passed the checks, in the call where it closes, so the messages of one block may come over several parts; a message still being written is never returned.

```kotlin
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
```

Once `accept` or `finish` throws, the stream is closed and takes no more input. Parts that earlier calls returned have already been checked and may have been sent; the call that threw returned nothing, so the messages that closed in it never reach you, while the messages of the same block that earlier calls returned stay returned. The surfaces of the parts already returned exist in the renderer and in the processor: before asking the model for the whole response again, delete those surfaces or start a new session, or the retry is refused for creating a surface twice. A new session holds no surfaces, so until it has created them again its updates are checked without the graph rules.

To read on past a block that is rejected, use `session.createContinuingStream()` (Direct JSON only): its `accept` and `finish` return `StreamPart`s, a `ReadPart` for text and for each valid A2UI part, and an `ErrorPart` in the place of messages that cannot be read or that the renderer would refuse, or of a block that is still open at `finish`. A refusal that comes while the block is open gives an `ErrorPart`, and the rest of the block is read to its closing tag and returns nothing (a block skipped that way and still open at `finish` adds no `ErrorPart`). A refused group leaves the processor's state as it was while the messages earlier calls returned stay, and a closed block counts toward `maxMessagesPerResponse` (one that cannot be read as one message), the call's other blocks still count, and the call is all or nothing as before (a limit still throws and closes the stream). `isInBlock`, on both streams and on a `Parser`, tells whether the response read so far ends inside a block, for a caller that adds its own text between resumed chunks. The `partialResults` of a `Parser`'s `A2uiParseException` hold the parts that call read before it failed, and they are unvalidated; the processor's streams and `parseResponse` throw without them.

## Trust: what the SDK checks and what it leaves to you

- **Use the processor, not a raw parser.** `A2uiRequestProcessor.parseResponse` and `A2uiResponseStream` return an A2UI part only after `AgentMessageValidator` accepted it with the renderer's strict checks. A `Parser` taken from an `InferenceFormat` validates nothing: its parts, including the unfinished ones `parseChunk` can return, are model output. Do not send them to a renderer.
- **What is not checked.** The SDK cannot run every check a renderer runs. A missing `root` is checked only on an `updateComponents` to a surface that was created in the same call or is held; if you stream leaves first, send `root` in the first `<a2ui-json>` block, because the lint checks the block at its close (it is not a gate on messages already returned, and a block that is cut or unreadable at its close is never linted), and a `root` that arrives in a later block of the response does not count. `AgentMessageValidator.advisories` holds the WARNING findings of the last call (a data path no `dataModel`/`updateDataModel` of the same call writes, a data-model key nothing reads, an input with no data binding next to an event, a `Modal` trigger that sends an event, raw Markdown in a plain text component, a placeholder host (`example.com`, `example.org`, `placeholder.com`, `localhost`) in a `url`, `imageUrl`, `src`, `iconUrl` or `modelUrl`, padding on both a card and its only layout child, a `padding` op ahead of a shadow, clip, background or border op in a `modifier` array); they never refuse a message. It does not check which functions the renderer's registry lets an agent call, argument kinds, the size of the data model, or the transport's byte, frame and rate limits. It checks `createSurface`, `updateComponents`, `updateDataModel`, `deleteSurface` and `callRendererFunction`; another message kind passes. A `callRendererFunction` is refused when its surface was deleted earlier in the block or is created in it, when its catalog is not held or does not declare the function, when the function is `rendererOnly`, needs a user activation or gets an argument its closed schema does not declare, and when a binding or call nested in its arguments is malformed or is not one the agent may make: a nested call runs under the agent caller boundary, so a `rendererOnly` function or one that needs a user activation is refused and an `agentOnly` one is accepted. An update to a surface the processor does not hold is checked component by component, without the graph rules, which is why a processor is kept per session; there, a component with no `catalogId` is a catalog error (A2UI v1.0 has no sole-catalog fallback). The SDK is a first line: run the renderer with `ValidationMode.STRICT` as well (`SurfaceHost`'s default is `STRICT`).
- **Inline catalogs are off by default.** A renderer may send a whole catalog with its request. With `A2uiGenerator(acceptsInlineCatalogs = true)` that catalog's `instructions` and descriptions go into your system prompt as they are, so whoever controls the renderer writes into the prompt. Turn it on only when you trust every renderer that can reach the agent. When it is off, inline catalogs are ignored (a malformed or oversized one, or one with a local `$ref` that resolves neither inside it nor to a protocol common type, is still refused), and a renderer that names none of your registered catalogs gets `A2uiCatalogException`. When it is on, an inline catalog whose id is already active (a registered catalog the renderer named, or an earlier inline catalog) is dropped, and one that takes the id of a registered catalog the renderer did not name is refused.
- **Catalog text is prompt text.** The same holds for a catalog you register: its `instructions` and descriptions reach the model (and, through `SkillGenerator`, a coding agent) as written. Only `a2ui` tags are neutralised; invisible and bidirectional characters are kept (RFC-0008 Q7), so reading a catalog on screen does not show everything in it. Register catalogs from a source you trust.
- **Examples are yours.** Example turns passed to `A2uiGenerator` are validated against the negotiated catalogs and then written into the prompt as they are.
- **Limits.** `AgentLimits` bounds response size, block size, messages per response, components and surfaces, JSON depth, the capabilities text and the prompt. Each entry point that reads untrusted text takes the instance itself: pass the same one to `A2uiGenerator`, to `A2uiRendererCapabilities.fromJson` and to `toPromptText`, as the snippets do. The defaults follow the renderer's own limits. Limits count characters.
- **Errors.** Exception messages and `A2uiValidationException.errors` carry no control characters and cut echoed values, so they cannot forge log lines. They do quote model output, which can repeat what a user wrote: treat them as user content when you store them.

## Which catalogs work today

- Register the catalogs of `contract/catalogs/` (or one generated by `anysdui-processor` for your own components). They are written for this renderer.
- The basic catalog refers to shared types in the protocol's `common_types.json`. The SDK ships that file at the wire pin and uses it as the default `referencedDocuments` of `DirectJsonFormatFactory`, `DirectJsonPromptGenerator` and `SkillGenerator`. A map you pass replaces it: `protocolReferencedDocuments + mapOf("x.json" to x)` adds a document, and `emptyMap()` omits it, so the prompt names those types as external and does not describe them (which mostly affects the `checks` of the six components that carry them). Type headings under `Types` are written `- "Name": …`.
- Upstream's newer basic catalog (the one vendored under `contract/a2ui-agent/` for the conformance suites) writes a function call as `@call` and a binding as `@path`, and since the `@path`/`@call` re-pin so does this renderer: that catalog and its examples match the renderer's wire.

## Over A2A

`anysdui-agent-a2a` (an open-source companion module in this repository, wired from source rather than published to Maven Central) converts between the SDK and the A2A wire model of `anysdui-a2a`: `rendererCapabilitiesFromA2aMetadata` reads what the renderer sent in `message.metadata`, and `toA2aPartsV10` / `toA2aPartsV03` turn the processor's parts into message parts. It holds no session and makes no request; task state and HTTP stay with your agent.

```kotlin
// Once per A2A context. Throws A2uiCatalogException when the message carries no A2UI capabilities:
// answer such a client in text, and never fall back to all registered catalogs.
fun sessionForA2a(
    generator: A2uiGenerator,
    firstMessage: MessageV10,
    limits: AgentLimits = AgentLimits(),
): A2uiRequestProcessor =
    generator.createProcessor(rendererCapabilitiesFromA2aMetadata(firstMessage.metadata, limits))

fun replyOverA2a(
    session: A2uiRequestProcessor,
    modelResponse: String,
    messageId: String,
): MessageV10 =
    MessageV10(
        messageId = messageId,
        role = RoleV10.ROLE_AGENT,
        // Parsed and checked first; then text parts and one data part per A2UI block, in order.
        parts = session.parseResponse(modelResponse).toA2aPartsV10(),
    )
```

A message without capabilities did not ask for A2UI: the reader throws, and the agent answers in text. Keep one processor per A2A context, but note that a `contextId` is chosen by the client: key your sessions by the authenticated caller together with the context, and bound or expire them. Text parts carry the model's text unescaped, as everywhere in the SDK. A 1.0 data part holds all messages of a block; in 0.3 each message is its own data part. Through `anysdui-a2a` this module brings the Ktor client onto the classpath, which is why it is separate from the core SDK.

The renderer may also send `anysduiPlatform` in `message.metadata`, one of `android`, `ios`, `desktop` or `web`. Read it with `AnysduiPlatform.fromJson` (`anysdui-protocol`). It is an untrusted hint: anything else gives no platform, so never refuse a message for it and never echo its value.

## Behind AnySDUI's WebSocket binding

A renderer built on `SurfaceHost` and `WebSocketTransport` (`anysdui-transport-ktor`) speaks AnySDUI's own WebSocket binding ([handshake](../reference/protocol/handshake.md), [messages](../reference/protocol/messages.md)). An agent in any WebSocket server (Ktor, Spring, Vert.x) can serve it with the SDK:

1. Read the first text frame as the `hello` and open the session from its `a2uiRendererCapabilities`.
2. Answer with a `helloAck` frame, `{"type":"helloAck","catalogId":"<a catalog the session negotiated>"}`; the transport reports itself connected only after it. On a refusal, send `{"type":"helloErr","message":"..."}` and close with code 4000.
3. Send each message of every `A2uiPart` as its own text frame, in order.
4. Read every later frame as one A2UI message (`A2uiJson.decodeFromString(A2uiMessageSerializer, text)`): an `Action` is a user event to answer, an `A2uiError` is the renderer refusing something you sent.

```kotlin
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
```

The binding has no message for prose: show `TextPart`s through another channel, or ask the model for UI only. Set a frame-size limit on the server's WebSocket before the first frame is read, and keep one processor per connection. AnySDUI's commercial **Self-Hosted Studio Pro** server speaks this same `hello` handshake on `/a2ui`.

The `hello` may carry a top-level `anysduiPlatform` key, one of `android`, `ios`, `desktop` or `web`. Read it with `AnysduiPlatform.fromJson` (`anysdui-protocol`). It is an untrusted hint: anything else gives no platform, so never refuse the `hello` for it and never echo its value.

## Scope and threading

| Object | Lifetime | Thread-safe |
|---|---|---|
| `A2uiGenerator` | the agent | yes, immutable |
| `A2uiRequestProcessor` | one session with one renderer; it remembers the surfaces its accepted responses created | no |
| `A2uiResponseStream` | one response | no |

Do not share a processor between sessions: one session's surfaces would validate another's updates.

## One component at a time

`generate()` describes every component of every catalog. An agent with a large catalog can instead write its own prompt from `CatalogLookup`: a one-line index of all components, and the full text of the ones a turn uses, in the form the prompt generator writes. Types are named in that text and not printed. `CatalogLookup` takes no document by default; pass `protocolReferencedDocuments` (or the map you gave the generator) to get the generator's text. The text is catalog text, so the [trust](#trust-what-the-sdk-checks-and-what-it-leaves-to-you) notes apply, and each call is bounded by `maxPromptChars`.

```kotlin
fun componentsForPrompt(catalog: RcCatalog, used: List<String>): String {
    val lookup = CatalogLookup(catalog)
    // Every component in one line each, then the full text of the few this turn uses.
    val index = lookup.componentIndex().entries.joinToString("\n") { "- ${it.key}: ${it.value}" }
    return index + "\n\n" + used.joinToString("\n\n") { lookup.componentDetail(it) }
}
```

## Skills for coding agents

`SkillGenerator` renders the same instructions as `SKILL.md` files, one core skill and one per catalog. It returns the content and writes nothing. On the JVM, `exportSkills(generate(), dir)` writes the map: it wipes each skill's own directory first and refuses paths that leave the output directory.

The core skill ends with a short lint checklist: a flat adjacency list, no `properties` wrapper, `@path` bindings of the right type, and bound form inputs.

```kotlin
fun skillFiles(catalog: RcCatalog): Map<String, String> =
    // Relative path ("a2ui-core/SKILL.md") to file content; the caller writes the files.
    SkillGenerator(listOf(catalog)).generate()
```

## Declarative Structure IR and `compileA2ui`

`DirectJsonFormatFactory` remains `A2uiGenerator`'s default format. When you want the model to emit nested Structure IR (`<a2ui-ir>` blocks with inline children and `$bind`, `$event`, `$role`, `$composite` directives) instead of flat wire JSON, opt into `StructureIrFormatFactory` or invoke `StructureCompiler` directly (and from the CLI with `./gradlew :anysdui-agent:compileA2ui --args="--format=ir <input.json> <catalog.bundle.json>"`, or pass `StructureIrFormatFactory()` to `SkillGenerator`):

```kotlin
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
```

For TypeScript-assisted authoring, each KSP catalog also emits `<slug>.d.ts` beside its catalog bundle (`contract/catalogs/<slug>.d.ts`), and `compileA2ui` accepts static `.tsx` files directly via `--format=tsx` (with optional `--typecheck` running `tsc --noEmit`):

```bash
./gradlew :anysdui-agent:compileA2ui --args="--format=tsx --typecheck <input.tsx> <catalog.bundle.json>"
```

## Multi-format authoring & on-device models

Beyond `DirectJsonFormatFactory`, `StructureIrFormatFactory`, and `TsxFormatFactory`, `anysdui-agent` ships three additional KMP-pure authoring formats and an on-device helper package (`dev.fediim.anysdui.agent.edge`):

| Format / Package | Entry Points | Best For |
|---|---|---|
| Semantic Screen Ontology | `SemanticSpecFormatFactory`, `SemanticSpecSchema`, `SemanticSpecPromptGenerator`, `SemanticSpecParser` | High-reliability constrained JSON decoding on both cloud and small on-device models; statically synthesizes flat, `STRICT`-valid A2UI layouts. |
| Compose-style Call Syntax | `CallSyntaxFormatFactory`, `CallSyntaxPromptGenerator`, `CallSyntaxParser` | Compact, KSP-driven Kotlin/Compose-like call notation using catalog `paramOrder` and semantic traits (`OntologyOverlay`). |
| Express DSL | `ExpressFormatFactory` | Ultra-compact line-per-component DSL for low-latency text streaming. |
| Streaming Partials & Recovery | `PartialJsonSnapshot`, `FormatBridge`, `SurfaceNormalizer`, `OntologyReasoner` | Progressive UI previews while tokens stream, plus deterministic ontology-driven recovery before any repair round. |
| On-Device Edge AI (`dev.fediim.anysdui.agent.edge`) | `OnDevicePromptBuilder`, `OnDeviceConstrainedSchema`, `OnDeviceFormat`, `OnDevicePromptBudget`, `OnDevicePromptBundle`, `OnDeviceFlatPayloadAdapter` | Small local models (e.g., Gemma 4 on LiteRT-LM / Tensor NPU): BM25 catalog shortlisting, compact token budgets, flat constrained JSON schemas (`children` as `array<string>`, `child` as `string`), and flat-to-A2UI message adaptation without bundling model weights or runtime engines. |

## What is not here

- Protocol versions before 1.0 and upstream's framework adapters (RFC-0008 §3).
- Upstream agent conformance cases outside Direct JSON. The SDK runs the top-level `conformance/agent/*.yaml` suites and `direct_json/` at the agent pin; `streamed_answer.yaml` is vendored and listed, because the SDK has no `StreamedAnswer`, and the `direct_json/scaling.yaml` timing cases run in `jvmTest`; `skill.yaml` holds 16 Express cases, which are known failures under AGT-12, and 2 monolithic, 1 skill-set and 4 export cases that run and pass. `express/`, `builder/`, `macros/` and `legacy/` are not vendored: they are non-goals (RFC-0008 AD-12) and apply only if the RFC adopts them. The pin and file list are in [`contract/a2ui-agent/PROVENANCE.md`](https://github.com/fediim-dev/anysdui-kmp/blob/main/contract/a2ui-agent/PROVENANCE.md); every case that fails, with its reason and issue, is in [`known-failures/`](https://github.com/fediim-dev/anysdui-kmp/tree/main/contract/a2ui-agent/known-failures).
- An A2A server: `anysdui-agent-a2a` converts capabilities and parts only (above).
- Differences from upstream's blueprint that you may notice when comparing behaviour (the stream returns a message when it closes, the messages of one block that close in one call together, instead of a message per chunk, and heals nothing in the processor's streams; curly quotes are not read as JSON quotes; numbers are respelled as the protocol's encoder writes them) are listed in RFC-0008, "As built".

The Kotlin blocks on this page are compiled and run by the SDK's tests (`GuideSnippets.kt`, `A2aGuideSnippet.kt`).
