# Module Context: anysdui-protocol
A2UI message envelopes and serializers.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
const dev.fediim.anysdui.protocol.A2UI_MEDIA_TYPE — Media type of an A2UI v1.0 message, for transports that label their payloads (for example an A2A data part). (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiJson.kt:9)
class dev.fediim.anysdui.protocol.A2uiDecodeException — An A2UI envelope that cannot be decoded because one field is missing or mistyped. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessageSerializer.kt:31)
interface dev.fediim.anysdui.protocol.A2uiError — Reports a renderer-side failure to the agent. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:287-515)
object dev.fediim.anysdui.protocol.A2uiJson — Shared, canonical [Json] configuration for A2UI v1.0 wire encoding and decoding. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiJson.kt:23-28)
interface dev.fediim.anysdui.protocol.A2uiMessage — Envelope model representing all A2UI v1.0 messages exchanged between client and server. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:23-25)
object dev.fediim.anysdui.protocol.A2uiMessageSerializer — Handles custom JSON serialization and deserialization for the A2UI message envelope. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessageSerializer.kt:52-510)
class dev.fediim.anysdui.protocol.A2uiMetadata — Optional `metadata` object of a `createSurface` or `action` body, and the `metadata` of a component (`ComponentCommon.metadata`). (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:136)
object dev.fediim.anysdui.protocol.A2uiPrettyJson — Human-readable, pretty-printing variant of [A2uiJson] for test fixtures, debugging, and file export. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiJson.kt:34-39)
class dev.fediim.anysdui.protocol.Action — Emitted by the client when a user performs an interaction that triggers a remote handler. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:170)
class dev.fediim.anysdui.protocol.AgentFunctionResponse — Returns the agent's answer to a renderer's [CallAgentFunction], correlated by [functionCallId] (agent → renderer). (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:250-255)
enum dev.fediim.anysdui.protocol.AnysduiPlatform — The renderer platform a client names in the `anysduiPlatform` hint: a top-level key of the WebSocket `hello` frame and of an A2A `message.metadata`. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/AnysduiPlatform.kt:11-34)
interface dev.fediim.anysdui.protocol.BrushRef — Brush reference for rendering solid colors, linear/radial/sweep gradients, and visual effects. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/ValueRefs.kt:482-632)
object dev.fediim.anysdui.protocol.BrushRefSerializer — Serializer for [BrushRef] polymorphic hierarchy based on the 'type' discriminator. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/ValueRefs.kt:635-686)
class dev.fediim.anysdui.protocol.CallAgentFunction — Asks the agent to run an agent-side function for the surface [surfaceId] (renderer → agent). (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:258-264)
class dev.fediim.anysdui.protocol.CallRendererFunction — Asks the renderer to run a renderer-side function on the agent's behalf (agent → renderer). (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:232-244)
class dev.fediim.anysdui.protocol.ColorRef — Color value reference representing either a palette token name or a direct hex color literal. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/ValueRefs.kt:32-48)
interface dev.fediim.anysdui.protocol.ComponentAction — Component-level action definition declared in component properties per A2UI v1.0. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:140-161)
class dev.fediim.anysdui.protocol.CreateSurface — Tells the client to create a new UI surface and render its initial component tree. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:40)
class dev.fediim.anysdui.protocol.DeleteSurface — Destroys a surface, clearing its components and data model. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:122-124)
interface dev.fediim.anysdui.protocol.DimenRef — Dimension reference resolving either from a raw dp number or a spacing token name. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/ValueRefs.kt:106-138)
object dev.fediim.anysdui.protocol.DimenRefSerializer — Serializer for [DimenRef] supporting raw numeric dp literals and typed token objects. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/ValueRefs.kt:141-206)
interface dev.fediim.anysdui.protocol.ElevationRef — Elevation reference defining shadow depth in dp or via a catalog elevation token. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/ValueRefs.kt:359-391)
object dev.fediim.anysdui.protocol.ElevationRefSerializer — Serializer for [ElevationRef] supporting raw numeric dp literals and typed token objects. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/ValueRefs.kt:394-463)
class dev.fediim.anysdui.protocol.FunctionInvocation — The `callFunction` object of a function-call message: which function to run, from which catalog, with which arguments. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:191)
interface dev.fediim.anysdui.protocol.FunctionResult — Outcome carried by a function response ([AgentFunctionResponse], [RendererFunctionResponse]). (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:203-216)
class dev.fediim.anysdui.protocol.IconRef — Icon token reference resolving to a catalog-declared symbol name. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/ValueRefs.kt:83-90)
class dev.fediim.anysdui.protocol.RendererFunctionResponse — Returns the renderer's answer to an agent's [CallRendererFunction], correlated by [functionCallId] (renderer → agent). (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:270-275)
enum dev.fediim.anysdui.protocol.ReservedKeyFault — How a DynamicValue object breaks the reserved-key grammar; see [reservedKeyFault]. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/ReservedKeys.kt:28-33)
enum dev.fediim.anysdui.protocol.SduiState — Closed vocabulary of interactive and model component states per RFC-0002 §4.3. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/SduiState.kt:21-66)
interface dev.fediim.anysdui.protocol.ShapeRef — Shape reference defining geometry via a design system token or direct geometric primitive. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/ValueRefs.kt:224-290)
object dev.fediim.anysdui.protocol.ShapeRefSerializer — Serializer for [ShapeRef] polymorphic hierarchy based on the 'type' discriminator. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/ValueRefs.kt:293-343)
class dev.fediim.anysdui.protocol.TextStyleOverride — Typography override model allowing fine-grained text styling adjustments over an optional base token. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/ValueRefs.kt:709)
class dev.fediim.anysdui.protocol.TypographyRef — Typography token reference resolving to a design system style scale entry. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/ValueRefs.kt:62-69)
class dev.fediim.anysdui.protocol.UpdateComponents — Replaces or updates the list of components on an existing active surface. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:77-82)
class dev.fediim.anysdui.protocol.UpdateDataModel — Writes [value] into the data model of an active surface at [path]. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt:105-118)
fun dev.fediim.anysdui.protocol.isUnknownReservedKey — True when [key] is a single-`@` key other than `@path` and `@call` (`^@([^@]|$)`: `@`, `@x`, never `@@x`). (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/ReservedKeys.kt:10)
fun dev.fediim.anysdui.protocol.reservedKeyFault — The first rule [value] breaks, or null when it is a well-formed binding, call or literal. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/ReservedKeys.kt:41-56)
fun dev.fediim.anysdui.protocol.unescapeReservedKeys — Unescapes one level of `@@` in the top-level keys of a literal DynamicValue object: `@@x` becomes `@x`. (anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/ReservedKeys.kt:20-25)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.protocol

import kotlin.enums.EnumEntries
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

const val A2UI_MEDIA_TYPE: String

/**
 * [path] is a JSON Pointer into the envelope (`/version`, `/createSurface/surfaceId`); [detailCode]
 *  is [A2uiError.MISSING_FIELD] or [A2uiError.TYPE_MISMATCH]. In-process only: nothing here is
 *  encoded. [Invariant] Only those two envelope faults throw this type, including a missing
 *  `surfaceId` in `createSurface`, `updateComponents`, `updateDataModel` and `deleteSurface`; every
 *  other decode failure stays a plain [SerializationException], so catch that supertype to handle
 *  them all.
 */
class A2uiDecodeException : SerializationException {
    val path: String
    val detailCode: String
    constructor(message: String, path: String, detailCode: String)
}

/**
 * server must not send one; close the transport or reply in-band instead.
 * 
 *  The subtypes exist because the spec requires `surfaceId` **exclusive-or** `functionCallId`, and
 *  `VALIDATION_FAILED` additionally requires `path`. Modelling that as one class with nullable
 *  fields makes the illegal combinations representable; these make them unconstructible.
 */
// [Invariant] Renderer → agent only. A2UI v1.0 defines no agent → renderer `error` message, so a
sealed interface A2uiError : A2uiMessage {
    val code: String
    val message: String
}

/**
 * Configured with:
 *  - `explicitNulls = false`: omits `null` fields (e.g. `dataModel = null`, `userMessage = null`,
 *    `components = null`) to conform to A2UI v1.0 schemas where nulls are rejected.
 *  - `ignoreUnknownKeys = false`: rejects unrecognized keys on decoding to enforce protocol
 *    conformance.
 *  - `encodeDefaults = true`: encodes default values (e.g. `sendDataModel = false`, an empty
 *    `action.context`).
 *  - `prettyPrint = false`: compact wire format.
 */
val A2uiJson: Json

/**
 * Serialized representation wraps the payload object inside a single type-specific key alongside
 *  "version". [Invariant] All messages belong to A2UI version "1.0".
 */
sealed interface A2uiMessage {
    val version: String
}

/**
 * Every message wraps its payload in a single type-specific key next to `"version"`: `{"version":
 *  "1.0", "<typeKey>": { ... }}`. No message has envelope-level siblings; the function-call messages
 *  carry `functionCallId` inside their payload.
 * 
 *  or the `actionId`/`wantResponse` siblings) fails decoding with an error naming it: rejected,
 *  never dropped. Top-level keys are rejected regardless; keys inside a payload body only when
 *  decoded with [A2uiJson].
 * 
 *  Envelope faults throw [SerializationException] with upstream's texts, listed in
 *  `docs/reference/protocol/messages.md` ("Envelope errors").
 * 
 *  "type" inside the payload.
 */
// [Invariant] A July-draft key (`actionResponse`, `functionResponse`, a top-level `callFunction`,
object A2uiMessageSerializer : KSerializer<A2uiMessage> {
    val KEY_VERSION: String
    val VALUE_VERSION: String
    val KEY_CREATE_SURFACE: String
    val KEY_UPDATE_COMPONENTS: String
    val KEY_UPDATE_DATA_MODEL: String
    val KEY_DELETE_SURFACE: String
    val KEY_ACTION: String
    val KEY_CALL_FUNCTION: String
    val KEY_ERROR: String
    val KEY_CALL_RENDERER_FUNCTION: String
    val KEY_AGENT_FUNCTION_RESPONSE: String
    val KEY_CALL_AGENT_FUNCTION: String
    val KEY_RENDERER_FUNCTION_RESPONSE: String
    val KEY_FUNCTION_CALL_ID: String
    val KEY_BINDING_PATH: String
    val KEY_CALL: String
    val KEY_CATALOG_ID: String
    val KEY_ARGS: String
    val KEY_VALUE: String
    val KEY_SURFACE_ID: String
    val descriptor: SerialDescriptor
    override fun serialize(encoder: Encoder, value: A2uiMessage): Unit
    override fun deserialize(decoder: Decoder): A2uiMessage
    // [Invariant] A July-draft key (`actionResponse`, `functionResponse`, a top-level `callFunction`,
    constructor()
}

/**
 * each key to be a UAX #31 identifier that does not start with `@` (`a2ui:experimental` is not
 *  one), so a host refuses a `createSurface` or a component whose key is not (see
 *  `SurfaceHost.apply`); a decoder has no identifier tables. Any key besides `extensions` fails
 *  decoding, matching the schema's `additionalProperties: false`.
 */
// [Invariant] Decoding carries [extensions] verbatim and does not check its keys. The spec requires
data class A2uiMetadata {
    val extensions: JsonObject?
}

val A2uiPrettyJson: Json

/**
 * if at all, with ordinary messages such as [UpdateDataModel].
 */
// [Invariant] Fire-and-forget (A2UI v1.0): no reply is correlated to an action. The agent answers,
data class Action : A2uiMessage {
    val name: String
    val surfaceId: String
    val sourceComponentId: String
    val timestamp: String
    val context: JsonObject
    val userMessage: String?
    val metadata: A2uiMetadata?
    val version: String
    operator override fun component6(): String?
    operator override fun component7(): A2uiMetadata?
    constructor(name: String, surfaceId: String, sourceComponentId: String, timestamp: String, context: JsonObject, userMessage: String?, metadata: A2uiMetadata?)
}

data class AgentFunctionResponse : A2uiMessage {
    val functionCallId: String
    val result: FunctionResult
    val version: String
    constructor(functionCallId: String, result: FunctionResult)
}

/**
 * [wireValue] is the exact lowercase string on the wire.
 */
enum AnysduiPlatform : Enum<AnysduiPlatform> {
    val wireValue: String
    val entries: EnumEntries<AnysduiPlatform>
}

/**
 * colors.size` with finite values in `0.0..1.0`. Coordinates and angles must be finite.
 */
// [Invariant] Gradients require at least 2 colors. Optional [stops] must have `stops.size ==
sealed interface BrushRef {
    val type: String
    val colors: List<ColorRef>
    val stops: List<Double>?
}

object BrushRefSerializer : KSerializer<BrushRef> {
    val descriptor: SerialDescriptor
    override fun serialize(encoder: Encoder, value: BrushRef): Unit
    override fun deserialize(decoder: Decoder): BrushRef
    constructor()
}

data class CallAgentFunction : A2uiMessage {
    val surfaceId: String
    val functionCallId: String
    val callFunction: FunctionInvocation
    val version: String
    constructor(surfaceId: String, functionCallId: String, callFunction: FunctionInvocation)
}

/**
 * [functionCallId], a failure included, except that a validating renderer reports a `catalogId` it
 *  does not hold as a top-level [A2uiError.FunctionCall] instead (RFC-0004 A.4).
 * 
 *  [surfaceId] names, or against an empty data model when it is null, so a `{"@path"}` argument
 *  reads nothing without a [surfaceId].
 * 
 *  @throws IllegalArgumentException if [callFunction] has no `catalogId`, which the spec requires
 *    here.
 */
// [Invariant] The renderer answers every call with a [RendererFunctionResponse] carrying the same
// [Invariant] The arguments in [callFunction] are evaluated against the data model of the surface
data class CallRendererFunction : A2uiMessage {
    val functionCallId: String
    val callFunction: FunctionInvocation
    val surfaceId: String?
    val version: String
    constructor(functionCallId: String, callFunction: FunctionInvocation, surfaceId: String?)
}

// [Invariant] [type] is always "color". [alpha] is an optional multiplier in the range `0.0..1.0`.
data class ColorRef {
    val type: String
    val value: String
    val alpha: Double?
}

sealed interface ComponentAction {
}

/**
 * [catalogId] is the surface's default catalog; null (omitted on the wire) means the surface names
 *  none, and per-component resolution comes from each component's own `@catalogId`.
 */
data class CreateSurface : A2uiMessage {
    val surfaceId: String
    val catalogId: String?
    val sendDataModel: Boolean
    val components: List<JsonObject>?
    val dataModel: JsonObject?
    // [Invariant] The removed July-draft `surfaceProperties` key fails decoding rather than being
    val metadata: A2uiMetadata?
    val version: String
    // [Invariant] The removed July-draft `surfaceProperties` key fails decoding rather than being
    operator override fun component6(): A2uiMetadata?
    constructor(surfaceId: String, catalogId: String?, sendDataModel: Boolean, components: List<JsonObject>?, dataModel: JsonObject?, metadata: A2uiMetadata?)
}

data class DeleteSurface : A2uiMessage {
    val surfaceId: String
    val version: String
    constructor(surfaceId: String)
}

/**
 * "value": ...}` for [Token].
 */
// [Invariant] Encodes as a bare number for [Literal] and as a typed object `{"type": "dimen",
sealed interface DimenRef {
}

object DimenRefSerializer : KSerializer<DimenRef> {
    val descriptor: SerialDescriptor
    override fun serialize(encoder: Encoder, value: DimenRef): Unit
    override fun deserialize(decoder: Decoder): DimenRef
    constructor()
}

/**
 * "value": ...}` for [Token].
 */
// [Invariant] Encodes as a bare number for [Literal] and as a typed object `{"type": "elevation",
sealed interface ElevationRef {
}

object ElevationRefSerializer : KSerializer<ElevationRef> {
    val descriptor: SerialDescriptor
    override fun serialize(encoder: Encoder, value: ElevationRef): Unit
    override fun deserialize(decoder: Decoder): ElevationRef
    constructor()
}

/**
 * [catalogId] null means the call names no catalog; [CallRendererFunction] requires one, while
 *  [CallAgentFunction] leaves it optional. An empty [args] is omitted on the wire.
 */
data class FunctionInvocation {
    val call: String
    val catalogId: String?
    val args: JsonObject
}

/**
 * Two types because the wire body is a `oneOf`: it carries `value` or `error`, never both and never
 *  neither.
 */
sealed interface FunctionResult {
}

// [Invariant] [type] is always "icon".
data class IconRef {
    val type: String
    val value: String
}

data class RendererFunctionResponse : A2uiMessage {
    val functionCallId: String
    val result: FunctionResult
    val version: String
    constructor(functionCallId: String, result: FunctionResult)
}

enum ReservedKeyFault : Enum<ReservedKeyFault> {
    val entries: EnumEntries<ReservedKeyFault>
}

/**
 * Captures transient input states (`pressed`, `hovered`, `focused`, `dragged`) and model states
 *  (`disabled`, `selected`, `checked`, `expanded`, `readOnly`, `loading`, `error`).
 * 
 *  Transient states are owned locally by input systems and never serialized back to the agent.
 */
// [Invariant] Closed 11-state enum conforming strictly to RFC-0002 §4.3 wire names. [Invariant]
enum SduiState : Enum<SduiState> {
    val wireName: String
    // [Invariant] Closed 11-state enum conforming strictly to RFC-0002 §4.3 wire names. [Invariant]
    val entries: EnumEntries<SduiState>
}

/**
 * "rectangle".
 */
// [Invariant] [type] discriminator must be one of "shape", "roundedCorner", "circle", or
sealed interface ShapeRef {
    val type: String
}

object ShapeRefSerializer : KSerializer<ShapeRef> {
    val descriptor: SerialDescriptor
    override fun serialize(encoder: Encoder, value: ShapeRef): Unit
    override fun deserialize(decoder: Decoder): ShapeRef
    constructor()
}

/**
 * `100..900`, [fontSize] > 0.0, [lineHeight] > 0.0, and [maxLines] >= 1.
 */
// [Invariant] fontSize, lineHeight, and letterSpacing are in sp. [fontWeight] must be in
data class TextStyleOverride {
    val base: TypographyRef?
    val color: ColorRef?
    val fontSize: Double?
    val fontWeight: Int?
    val lineHeight: Double?
    val letterSpacing: Double?
    val fontFamily: String?
    val textAlign: String?
    val textDecoration: String?
    val maxLines: Int?
    val overflow: String?
}

// [Invariant] [type] is always "typography".
data class TypographyRef {
    val type: String
    val value: String
}

data class UpdateComponents : A2uiMessage {
    val surfaceId: String
    val components: List<JsonObject>
    val version: String
    constructor(surfaceId: String, components: List<JsonObject>)
}

/**
 * One message carries exactly one path — A2UI v1.0 defines no batch form, so several paths mean
 *  several messages, applied by the renderer in arrival order.
 * 
 *  [path] is an RFC 6901 JSON Pointer (e.g. "/user/name"). `"/"` — the default — addresses the whole
 *  data model, so a [value] there replaces it entirely. A STRICT `SurfaceHost` refuses a [path] that
 *  is not pointer syntax (empty, or `/`-led with `~` only as `~0` or `~1`); a LENIENT one still
 *  applies it.
 * 
 *  at an index of a list the slot is kept and holds null, so later items keep their indices.
 */
// [Invariant] A `JsonNull` [value] **deletes** the object key at [path] rather than storing a null;
data class UpdateDataModel : A2uiMessage {
    val surfaceId: String
    val path: String
    val value: JsonElement
    val version: String
    constructor(surfaceId: String, path: String, value: JsonElement)
}

/**
 * A literal DynamicValue object must not carry one; `@@x` is the escape for a literal `@x` key.
 */
fun isUnknownReservedKey(key: String): Boolean

/**
 * The rules, in order: `@path` and `@call` together, an [isUnknownReservedKey] key, `@path` beside any other key, `@call` beside a key other than `args` and `catalogId`. [Invariant] Ingress validation rejects an object with a fault; evaluation reads it as a literal, never as a binding or a call.
 */
fun reservedKeyFault(value: JsonObject): ReservedKeyFault?

/**
 * Nested objects are untouched. Returns [value] itself when no key changes.
 */
fun unescapeReservedKeys(value: JsonObject): JsonObject

```

## L3 — Guardrails
- [Anti-Pattern]: Never serialize A2uiMessage using generic polymorphic serialization, which places
"type" inside the payload.

## L3 — Design Tokens
None.

## L3 — Recipes
### Clearing one field
```kotlin
UpdateDataModel("surf_1", "/form/email", JsonNull)
```

### Decoding an SDUI state token
```kotlin
val state = SduiState.fromWireName("pressed") // SduiState.PRESSED
```

### Decoding an SDUI state token
```kotlin
val state = SduiState.fromWireName("pressed") // SduiState.PRESSED
```

### Decoding an SDUI state token
```kotlin
val state = SduiState.fromWireName("pressed") // SduiState.PRESSED
```

### Instantiating a linear gradient brush
```kotlin
val brush = BrushRef.LinearGradient(
colors = listOf(ColorRef(value = "primary"), ColorRef(value = "surface")),
angleDegrees = 90.0
)
val solidBrush = BrushRef.Solid(color = ColorRef(value = "primary"))
```

### Instantiating a surface
```kotlin
val msg = CreateSurface("surf_1", "urn:catalog:1", components = listOf(buttonJson))
```

### Instantiating color references
```kotlin
val tokenColor = ColorRef(value = "primary", alpha = 0.8)
val hexColor = ColorRef(value = "#FF6750A4")
```

### Instantiating dimension references
```kotlin
val dpDimen = DimenRef.Literal(16.0)
val tokenDimen = DimenRef.Token("lg")
```

### Instantiating elevation references
```kotlin
val dpElevation = ElevationRef.Literal(4.0)
val tokenElevation = ElevationRef.Token("level2")
```

### Instantiating icon reference
```kotlin
val iconRef = IconRef(value = "settings")
```

### Instantiating shape references
```kotlin
val tokenShape = ShapeRef.Token("medium")
val roundedShape = ShapeRef.RoundedCorner(all = 12.0)
val circleShape = ShapeRef.Circle()
val rectShape = ShapeRef.Rectangle()
```

### Instantiating text style override
```kotlin
val override = TextStyleOverride(
base = TypographyRef(value = "title"),
color = ColorRef(value = "primary"),
fontSize = 18.0,
fontWeight = 700,
fontFamily = "brandSans",
maxLines = 2
)
```

### Instantiating typography reference
```kotlin
val typeRef = TypographyRef(value = "title")
```

