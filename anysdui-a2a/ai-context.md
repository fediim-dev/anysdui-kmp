# Module Context: anysdui-a2a
A2A wire models and client.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
class dev.fediim.anysdui.a2a.A2aAgentConnection — Connects a renderer to the A2A agent at [agentOrigin] (`https://host[:port]`, no path). (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/A2aDiscovery.kt:95)
interface dev.fediim.anysdui.a2a.A2aAuthScheme — A way to authenticate that an agent card names and the SDK can send as a header. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/A2aCredentials.kt:45-56)
interface dev.fediim.anysdui.a2a.A2aCredentials — The app's source of A2A credentials (RFC-0004 B.7). (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/A2aCredentials.kt:33-36)
class dev.fediim.anysdui.a2a.A2aError — A failure with its [kind]; [rpcCode] is the agent's JSON-RPC error code for `RPC_ERROR`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/A2aSession.kt:118)
enum dev.fediim.anysdui.a2a.A2aErrorKind — Why an A2A call or stream failed. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/A2aSession.kt:89-109)
class dev.fediim.anysdui.a2a.A2aException — Thrown by [A2aAgentConnection.connect]; a session reports failures as [A2aSessionEvent.Failed] instead. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/A2aSession.kt:124-130)
class dev.fediim.anysdui.a2a.A2aLimits — Ingress and egress bounds for one A2A agent connection (RFC-0004 B.8); the defaults are the RFC's values. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/A2aLimits.kt:13)
class dev.fediim.anysdui.a2a.A2aSession — One conversation with an A2A agent over JSON-RPC and SSE, created by [A2aAgentConnection.connect]. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/A2aSession.kt:143)
interface dev.fediim.anysdui.a2a.A2aSessionEvent — What an [A2aSession] reports, in the order the agent sent it. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/A2aSession.kt:61-86)
enum dev.fediim.anysdui.a2a.A2aTaskState — A task's state as the session reports it, the same for both A2A versions. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/A2aSession.kt:48-58)
class dev.fediim.anysdui.a2a.A2aTransport — An [SduiTransport] over one [A2aSession], so a `SurfaceHost` renders an A2A agent. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/A2aTransport.kt:30-32)
enum dev.fediim.anysdui.a2a.A2aVersion — The A2A protocol version a session speaks, chosen from the agent card (RFC-0004 B.1). (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/A2aSession.kt:42-45)
const dev.fediim.anysdui.a2a.model.A2A_METADATA_MIME_TYPE_KEY — `metadata` key holding a part's media type: where the A2UI extension spec places it, in A2A 0.3 and 1.0 alike. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiParts.kt:26)
const dev.fediim.anysdui.a2a.model.A2UI_DEPRECATED_MEDIA_TYPE — Deprecated A2UI media type that upstream's agent SDK still stamps on v1.0 parts; accepted, never sent. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiParts.kt:20)
const dev.fediim.anysdui.a2a.model.A2UI_EXTENSION_BASE_URI — Prefix of every A2UI extension URI; the version follows as `/v<version>`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiExtension.kt:11)
const dev.fediim.anysdui.a2a.model.A2UI_RENDERER_CAPABILITIES_KEY — `message.metadata` key carrying [a2uiRendererCapabilities] on every message while A2UI is in use. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiExtension.kt:19)
const dev.fediim.anysdui.a2a.model.A2UI_RENDERER_DATA_MODEL_KEY — `message.metadata` key carrying [a2uiRendererDataModel] while any surface has `sendDataModel: true`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiExtension.kt:25)
const dev.fediim.anysdui.a2a.model.A2UI_VERSION — The A2UI protocol version this SDK speaks, and the key its capability objects are wrapped in. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiExtension.kt:14)
object dev.fediim.anysdui.a2a.model.A2aErrorCodes — JSON-RPC error codes of A2A 0.3 and 1.0. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/JsonRpc.kt:89-104)
object dev.fediim.anysdui.a2a.model.A2aJson — The one [Json] configuration for A2A payloads of both wire versions. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aCommon.kt:22-26)
object dev.fediim.anysdui.a2a.model.A2aMethodsV03 — The A2A 0.3 JSON-RPC methods this SDK calls; push-notification config methods are not modelled. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/JsonRpc.kt:61-68)
object dev.fediim.anysdui.a2a.model.A2aMethodsV10 — The A2A 1.0 JSON-RPC methods this SDK calls (spec §9.1); `ListTasks` and push-config methods are not modelled. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/JsonRpc.kt:74-81)
class dev.fediim.anysdui.a2a.model.A2uiAgentParams — What an agent's A2UI extension entry declares; both fields default as upstream does when absent. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiExtension.kt:88)
class dev.fediim.anysdui.a2a.model.AgentCapabilitiesV03 — `AgentCard.capabilities` in A2A 0.3. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:56)
class dev.fediim.anysdui.a2a.model.AgentCapabilitiesV10 — `AgentCard.capabilities` in A2A 1.0; [extendedAgentCard] replaces 0.3's `supportsAuthenticatedExtendedCard`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:64)
class dev.fediim.anysdui.a2a.model.AgentCardSignature — A JWS signature over an agent card (`AgentCard.signatures`), identical in A2A 0.3 and 1.0. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aCommon.kt:51)
class dev.fediim.anysdui.a2a.model.AgentCardV03 — An A2A 0.3 agent card, served at `/.well-known/agent-card.json`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:33)
class dev.fediim.anysdui.a2a.model.AgentCardV10 — An A2A 1.0 agent card, served at `/.well-known/agent-card.json`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:27)
class dev.fediim.anysdui.a2a.model.AgentExtension — One entry of an agent card's `capabilities.extensions`, identical in A2A 0.3 and 1.0. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aCommon.kt:34)
class dev.fediim.anysdui.a2a.model.AgentInterfaceV03 — An additional transport of an A2A 0.3 agent: [transport] served at [url]. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:64)
class dev.fediim.anysdui.a2a.model.AgentInterfaceV10 — One way to reach an A2A 1.0 agent: [protocolBinding] (`JSONRPC`, `GRPC`, `HTTP+JSON`, or another string) at [url], speaking [protocolVersion] (`Major.Minor`, such as `1.0`). (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:52)
class dev.fediim.anysdui.a2a.model.AgentProvider — The organisation behind an agent (`AgentCard.provider`), identical in A2A 0.3 and 1.0. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aCommon.kt:42)
class dev.fediim.anysdui.a2a.model.AgentSkillV03 — One skill an A2A 0.3 agent advertises. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:68)
class dev.fediim.anysdui.a2a.model.AgentSkillV10 — One skill an A2A 1.0 agent advertises. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:73)
class dev.fediim.anysdui.a2a.model.ApiKeySecuritySchemeV10 — An API key sent in the header, query parameter or cookie named [name]; [location] is 0.3's `in`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:108)
class dev.fediim.anysdui.a2a.model.ArtifactV03 — An output of an A2A 0.3 task. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:253)
class dev.fediim.anysdui.a2a.model.ArtifactV10 — An output of an A2A 1.0 task. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:231)
class dev.fediim.anysdui.a2a.model.CancelTaskRequestV10 — `params` of `CancelTask`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:312)
class dev.fediim.anysdui.a2a.model.FileV03 — The file of an A2A 0.3 file part: inline [bytes] (base64) or a [uri], never both. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:187)
class dev.fediim.anysdui.a2a.model.GetTaskRequestV10 — `params` of `GetTask`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:304)
class dev.fediim.anysdui.a2a.model.HttpAuthSecuritySchemeV10 — An HTTP authentication [scheme] such as `bearer`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:116)
const dev.fediim.anysdui.a2a.model.JSON_RPC_VERSION — The JSON-RPC version string both A2A versions send. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/JsonRpc.kt:56)
class dev.fediim.anysdui.a2a.model.JsonRpcError — A JSON-RPC error; [code] is one of [A2aErrorCodes] or a JSON-RPC standard code. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/JsonRpc.kt:53)
class dev.fediim.anysdui.a2a.model.JsonRpcRequest — A JSON-RPC 2.0 request, as A2A 0.3 and 1.0 both send it; [params] is the method's params object (for example [MessageSendParamsV03] or [SendMessageRequestV10], encoded with [A2aJson]). (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/JsonRpc.kt:22)
class dev.fediim.anysdui.a2a.model.JsonRpcResponse — A JSON-RPC 2.0 response: exactly one of [result] and [error] is set, which decoding does not enforce. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/JsonRpc.kt:39)
class dev.fediim.anysdui.a2a.model.MessageSendConfigurationV03 — `MessageSendParams.configuration` in A2A 0.3; push notifications are carried, never acted on. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:295)
class dev.fediim.anysdui.a2a.model.MessageSendParamsV03 — `params` of `message/send` and `message/stream`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:287)
class dev.fediim.anysdui.a2a.model.MessageV03 — An A2A 0.3 message. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:205)
class dev.fediim.anysdui.a2a.model.MessageV10 — An A2A 1.0 message. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:166)
class dev.fediim.anysdui.a2a.model.MtlsSecuritySchemeV10 — Mutual TLS. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:151)
class dev.fediim.anysdui.a2a.model.OAuth2SecuritySchemeV10 — OAuth 2.0; unlike 0.3, [flows] holds exactly one flow. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:124)
class dev.fediim.anysdui.a2a.model.OAuthFlow — One OAuth 2.0 flow of a security scheme, shared by every flow type in both versions. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aCommon.kt:66)
class dev.fediim.anysdui.a2a.model.OAuthFlowsV03 — The flows of an A2A 0.3 OAuth 2.0 scheme; unlike 1.0, several may be set together. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:132)
class dev.fediim.anysdui.a2a.model.OAuthFlowsV10 — The single flow of an A2A 1.0 OAuth 2.0 scheme: a oneof. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:135)
class dev.fediim.anysdui.a2a.model.OpenIdConnectSecuritySchemeV10 — OpenID Connect discovery at [openIdConnectUrl]. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:145)
interface dev.fediim.anysdui.a2a.model.PartV03 — An A2A 0.3 part, discriminated by `kind`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:148-179)
class dev.fediim.anysdui.a2a.model.PartV10 — An A2A 1.0 part: a flat object whose content is exactly one of [text], [raw] (base64 bytes), [url] or [data] (any JSON value). (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:186)
interface dev.fediim.anysdui.a2a.model.ResultV03 — A result that A2A 0.3 tells apart by its inline `kind`: `message/send` answers with a [TaskV03] or a [MessageV03], and each `message/stream` or `tasks/resubscribe` event is any of the four. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:198)
enum dev.fediim.anysdui.a2a.model.RoleV03 — Message author in A2A 0.3. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:141-144)
enum dev.fediim.anysdui.a2a.model.RoleV10 — Message author in A2A 1.0. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:155-159)
class dev.fediim.anysdui.a2a.model.SecurityRequirementV10 — Security schemes that must all be satisfied, each with its required scopes. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:89)
interface dev.fediim.anysdui.a2a.model.SecuritySchemeV03 — A security scheme on an A2A 0.3 card, discriminated by `type`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:81-128)
class dev.fediim.anysdui.a2a.model.SecuritySchemeV10 — A security scheme on an A2A 1.0 card: a oneof, so exactly one member is set. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:96)
class dev.fediim.anysdui.a2a.model.SendMessageConfigurationV10 — `SendMessageRequest.configuration`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:279)
class dev.fediim.anysdui.a2a.model.SendMessageRequestV10 — `params` of `SendMessage` and `SendStreamingMessage`; [tenant] comes from the selected interface. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:267)
class dev.fediim.anysdui.a2a.model.SendMessageResponseV10 — `result` of `SendMessage`: a oneof, exactly one of [task] and [message]. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:288)
class dev.fediim.anysdui.a2a.model.StreamResponseV10 — One `SendStreamingMessage` or `SubscribeToTask` event's `result`: a oneof, exactly one member set. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:295)
class dev.fediim.anysdui.a2a.model.StringListV10 — A proto `StringList`, which ProtoJSON writes as `{"list": [...]}`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:92)
class dev.fediim.anysdui.a2a.model.SubscribeToTaskRequestV10 — `params` of `SubscribeToTask`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:319)
class dev.fediim.anysdui.a2a.model.TaskArtifactUpdateEventV03 — `kind: artifact-update`; [append] adds to an artifact already sent, [lastChunk] ends it. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:275)
class dev.fediim.anysdui.a2a.model.TaskArtifactUpdateEventV10 — An artifact chunk; [append] adds to an artifact already sent, [lastChunk] ends it. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:254)
class dev.fediim.anysdui.a2a.model.TaskIdParamsV03 — `params` of `tasks/cancel` and `tasks/resubscribe`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:311)
class dev.fediim.anysdui.a2a.model.TaskQueryParamsV03 — `params` of `tasks/get`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:304)
enum dev.fediim.anysdui.a2a.model.TaskStateV03 — A2A 0.3 task states, spelled as on the wire. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:239-249)
enum dev.fediim.anysdui.a2a.model.TaskStateV10 — A2A 1.0 task states, spelled as on the wire. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:217-227)
class dev.fediim.anysdui.a2a.model.TaskStatusUpdateEventV03 — `kind: status-update`; [final] marks the last event of the stream. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:264)
class dev.fediim.anysdui.a2a.model.TaskStatusUpdateEventV10 — A task status change. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:245)
class dev.fediim.anysdui.a2a.model.TaskStatusV03 — A task's state at [timestamp] (ISO 8601), with an optional agent [message]. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:231)
class dev.fediim.anysdui.a2a.model.TaskStatusV10 — A task's state at [timestamp] (ISO 8601 UTC), with an optional agent [message]. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:209)
class dev.fediim.anysdui.a2a.model.TaskV03 — An A2A 0.3 task. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV03.kt:219)
class dev.fediim.anysdui.a2a.model.TaskV10 — An A2A 1.0 task. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2aV10.kt:198)
fun dev.fediim.anysdui.a2a.model.a2uiAgentExtension — An agent card's A2UI extension entry for this SDK's A2UI version. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiExtension.kt:68-83)
fun dev.fediim.anysdui.a2a.model.a2uiAgentParams — Reads the A2UI [extension]'s `params`, flat (what [a2uiAgentExtension] writes, as upstream's agent SDK does) or wrapped in `"1.0"` (older cards). (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiExtension.kt:100-112)
fun dev.fediim.anysdui.a2a.model.a2uiExtensionUri — The A2UI extension URI for [version], given with or without its leading `v` (`1.0` → `…/a2ui/v1.0`). (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiExtension.kt:31)
fun dev.fediim.anysdui.a2a.model.a2uiExtensionVersion — The version in an A2UI extension [uri] without its `v` (`…/a2ui/v1.0` → `1.0`), or null for any other URI. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiExtension.kt:38-39)
fun dev.fediim.anysdui.a2a.model.a2uiPartV10 — A2UI [messages] as one A2A 1.0 part whose `data` is an array of them, as the A2UI extension spec requires. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiParts.kt:82)
fun dev.fediim.anysdui.a2a.model.a2uiPartsV03 — A2UI [messages] as A2A 0.3 data parts: one part per message, each `data` an object, as the 0.3 schema requires (RFC-0004 B.3). (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiParts.kt:71-73)
fun dev.fediim.anysdui.a2a.model.a2uiRendererCapabilities — The renderer capabilities object for `message.metadata[`[A2UI_RENDERER_CAPABILITIES_KEY]`]`: `{"1.0": {supportedCatalogIds, inlineCatalogs?}}`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiExtension.kt:121-132)
fun dev.fediim.anysdui.a2a.model.a2uiRendererDataModel — The data model object for `message.metadata[`[A2UI_RENDERER_DATA_MODEL_KEY]`]`: `{version: "1.0", surfaces: {surfaceId: dataModel}}`, one entry per surface with `sendDataModel: true`. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiExtension.kt:138-141)
fun dev.fediim.anysdui.a2a.model.decodeA2uiPayload — Decodes an A2UI part's `data` into A2UI messages, one [Result] per message in order. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiParts.kt:53-65)
fun dev.fediim.anysdui.a2a.model.isA2uiPart — Whether this 0.3 part is a data part whose `metadata.mimeType` is either A2UI media type. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiParts.kt:31)
fun dev.fediim.anysdui.a2a.model.isA2uiPart — Whether this 1.0 part carries `data` of either A2UI media type. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiParts.kt:40)
fun dev.fediim.anysdui.a2a.model.selectNewestA2uiExtension — The newest A2UI extension URI that is both [requested] and [advertised], or null when they share none. (anysdui-a2a/src/commonMain/kotlin/dev/fediim/anysdui/a2a/model/A2uiExtension.kt:49)

## L2 — Signatures & Contracts
```kotlin
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.AnysduiPlatform
import dev.fediim.anysdui.runtime.SduiTransport
import io.ktor.client.engine.HttpClientEngine
import kotlin.enums.EnumEntries
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// package dev.fediim.anysdui.a2a
/**
 * [connect] reads the origin's agent card, picks the first JSON-RPC interface at A2A 1.0 or 0.3
 *  (RFC-0004 B.1) and returns an [A2aSession]; [engine] stays the caller's, to close after the
 *  session. [Invariant] The SDK builds its own Ktor client over [engine] with redirects off, and
 *  dereferences only the card and the selected interface URL, both on [agentOrigin] (RFC-0004 B.7,
 *  B.8). `http` is refused except to a loopback host with [allowInsecureLoopback], a development
 *  flag that defaults to off. [Anti-Pattern] Do not pass an engine that follows redirects, keeps
 *  cookies or adds credentials (a `preconfigured` OkHttp client, a custom `NSURLSession`): those act
 *  below the SDK's guarantees. An engine that logs headers (a logging interceptor) logs
 *  [credentials] too, which is below the SDK's guarantee that it never logs a secret.
 * 
 *  [credentials] supplies the secrets for the card's bearer and API-key requirements (RFC-0004 B.7).
 *  [allowInsecureLoopback]), are asked per request and never kept; null sends no auth header. When
 *  the card advertises an extended card and a request would carry a credential, `connect` fetches it
 *  once and uses it in place of the public card.
 * 
 *  [inlineCatalogs] maps a catalog id, as advertised in [supportedCatalogIds], to that catalog's
 *  definition (for example its bundle). [Invariant] `connect` reads it once. A catalog goes on every
 *  message of the session only when the selected card's A2UI extension says `acceptsInlineCatalogs:
 *  true`, and only for an advertised id the card does not list (RFC-0004 B.3). `connect` throws
 *  [A2aErrorKind.OUTBOUND_TOO_LARGE] before any message is sent when more than 8 catalogs, or more
 *  than 256 KiB in total (compact JSON, UTF-8), would be sent; each message stays bounded by
 *  [A2aLimits.maxOutboundBytes].
 * 
 *  [platform] goes as the `anysduiPlatform` hint in every message's `metadata`, beside
 *  `a2uiRendererCapabilities`, to every agent, third-party ones included; it defaults to
 *  [detectedAnysduiPlatform], and null sends no hint.
 */
// [Invariant] They go only to the origin the checks above accepted (TLS, or loopback with
class A2aAgentConnection {
    suspend fun connect(): A2aSession
    constructor(agentOrigin: String, supportedCatalogIds: List<String>, engine: HttpClientEngine, limits: A2aLimits, allowInsecureLoopback: Boolean, credentials: A2aCredentials?, inlineCatalogs: Map<String, JsonObject>, platform: AnysduiPlatform?)
}

/**
 * together with the connection's origin, and never build a path, command or log line from it
 *  without sanitising it.
 */
// [Invariant] [name] is the agent's own, untrusted `securitySchemes` key: pick a secret by it only
sealed interface A2aAuthScheme {
    val name: String
}

/**
 * The SDK runs no OAuth flow: the app obtains, refreshes and stores its secrets, and the SDK only places them in a request header.
 * 
 *  card request, never for the public card fetch, and only after the origin and TLS checks. It never
 *  stores, logs or `toString`s a value. Each call is bounded by the connection's read timeout per
 *  call; a timeout or an exception ends that turn (or `connect`) with [A2aErrorKind.CREDENTIALS],
 *  and the exception's message is never read. A value must be non-empty visible ASCII (0x21 to
 *  0x7E), otherwise the request fails with [A2aErrorKind.INVALID_HEADER]. The time limit holds only
 *  for a provider that suspends: do blocking keystore or network work in
 *  `withContext(Dispatchers.IO)`, never on the calling thread.
 * 
 *  alone: the name is the agent's choice, so a hostile agent can name another agent's key and
 *  receive its token. Build one provider per connection and key the lookup by that connection's
 *  origin as well.
 */
// [Invariant] The SDK asks before every request to the selected interface and before the extended
fun interface A2aCredentials {
    suspend fun secretFor(scheme: A2aAuthScheme): String?
}

/**
 * sanitised echo in which an agent's echo of the request's own secret is redacted. `CREDENTIALS`
 *  means the app's [A2aCredentials] gave no secret for any requirement of the card, or failed.
 */
// [Invariant] [message] never carries credentials, and quotes agent text only through a bounded,
data class A2aError {
    val kind: A2aErrorKind
    val message: String
    val rpcCode: Int?
}

enum A2aErrorKind : Enum<A2aErrorKind> {
    val entries: EnumEntries<A2aErrorKind>
}

class A2aException : Exception {
    val error: A2aError
    constructor(error: A2aError)
}

/**
 * binary units (1 MiB = 1 048 576 bytes), as the WebSocket transport's caps are. [Anti-Pattern] Do
 *  not raise these to make a misbehaving agent work: every A2A payload is untrusted (C6).
 */
// [Invariant] Every byte cap is enforced while reading, never from `Content-Length`. Sizes are
data class A2aLimits {
    val maxEventBytes: Int
    val maxLineBytes: Int
    val maxBodyBytes: Int
    val maxCardBytes: Int
    val maxA2uiMessageBytes: Int
    val maxJsonDepth: Int
    val maxPartsPerMessage: Int
    val maxMessagesPerSecond: Int
    val maxBytesPerSecond: Int
    val maxOutboundBytes: Int
    val connectTimeoutMs: Long
    val readTimeoutMs: Long
    val sseIdleTimeoutMs: Long
    val maxResubscribeAttempts: Int
    val maxQueuedOutbound: Int
    operator override fun component1(): Int
    operator override fun component2(): Int
    operator override fun component3(): Int
    operator override fun component4(): Int
    operator override fun component5(): Int
    operator override fun component6(): Int
    operator override fun component7(): Int
    operator override fun component8(): Int
    operator override fun component9(): Int
    operator override fun component10(): Int
    operator override fun component12(): Long
    operator override fun component13(): Long
    operator override fun component14(): Int
    operator override fun component15(): Int
}

/**
 * Turns run one at a time, and sends queued during a turn go out together as the next; ids are the agent's, in memory only (C3). [Invariant] Every agent payload is bounded by [A2aLimits] before it is parsed; one oversized or undecodable A2UI message is reported and skipped, while a protocol violation fails the turn (RFC-0004 B.8). [Invariant] Incoming messages are never deduplicated or correlated by `messageId`, which an agent may omit. agent (B.4).
 */
class A2aSession {
    val negotiatedVersion: A2aVersion
    // [Invariant] Taken, like [agentCatalogIds], from the card the session selected (an extended
    val a2uiExtensionUri: String?
    // [Invariant] The ids are the agent's untrusted strings: a caller sanitises them before
    val agentCatalogIds: List<String>
    val events: Flow<A2aSessionEvent>
    fun sendText(text: String, dataModel: Map<String, JsonObject>): Unit
    fun sendA2ui(messages: List<A2uiMessage>, dataModel: Map<String, JsonObject>): Unit
    // [Invariant] On a closed session it returns without effect: no request, no event, no throw. A
    suspend fun cancel(): Unit
    fun close(): Unit
}

sealed interface A2aSessionEvent {
}

enum A2aTaskState : Enum<A2aTaskState> {
    val entries: EnumEntries<A2aTaskState>
}

/**
 * [dataModel] maps each `sendDataModel` surface id to its data model; a local `A2uiError` goes to [onEvent], never to the agent, as does every non-A2UI event. [Invariant] The `SurfaceHost` fed from [incoming] must validate STRICT with the registered catalogs: this module cannot see them, and A2A has no AnySDUI server validating in between (RFC-0004 B.3, C6). Such a host refuses an `updateComponents` that carries a component its root does not reach, and one that leaves a dangling child unless it is given a turn signal: wire [onTurnStart] to the host's `beginTurn()` and [onTurnEnd] to its `endTurn()`. [onTurnStart] runs before the first A2UI message of each event, so it must be idempotent; [onTurnEnd] runs on [A2aSessionEvent.TurnEnded] before the event reaches [onEvent], and from [close]. A child may then arrive in a later message of the same turn and is reported only if the turn ends without it. With neither, the host rejects a dangling child at once. An app that only closes the session or stops collecting leaves the host's turn open. Give it `SurfaceHostLimits.A2A` as well: the surface, component, data model and repaint bounds of B.8 need the host's state. [Anti-Pattern] Do not collect [incoming] twice, or share the session or its host with another agent (B.4).
 */
class A2aTransport : SduiTransport, AutoCloseable {
    val incoming: Flow<A2uiMessage>
    override fun send(message: A2uiMessage): Unit
    fun sendText(text: String): Unit
    override fun close(): Unit
    constructor(session: A2aSession, dataModel: Function0<Map<String, JsonObject>>, onEvent: Function1<A2aSessionEvent, Unit>, onTurnStart: Function0<Unit>, onTurnEnd: Function0<Unit>)
}

enum A2aVersion : Enum<A2aVersion> {
    val entries: EnumEntries<A2aVersion>
}

// package dev.fediim.anysdui.a2a.model
/**
 * Parts this SDK sends on 1.0 also set `mediaType`.
 */
const val A2A_METADATA_MIME_TYPE_KEY: String

const val A2UI_DEPRECATED_MEDIA_TYPE: String

const val A2UI_EXTENSION_BASE_URI: String

const val A2UI_RENDERER_CAPABILITIES_KEY: String

const val A2UI_RENDERER_DATA_MODEL_KEY: String

const val A2UI_VERSION: String

/**
 * `ExtendedAgentCardNotConfiguredError` in 1.0; -32008 and -32009 exist only in 1.0.
 */
// [Invariant] -32007 is `AuthenticatedExtendedCardNotConfiguredError` in 0.3 and
object A2aErrorCodes {
    val PARSE_ERROR: Int
    val INVALID_REQUEST: Int
    val METHOD_NOT_FOUND: Int
    val INVALID_PARAMS: Int
    val INTERNAL_ERROR: Int
    val TASK_NOT_FOUND: Int
    val TASK_NOT_CANCELABLE: Int
    val PUSH_NOTIFICATION_NOT_SUPPORTED: Int
    val UNSUPPORTED_OPERATION: Int
    val CONTENT_TYPE_NOT_SUPPORTED: Int
    val INVALID_AGENT_RESPONSE: Int
    val EXTENDED_AGENT_CARD_NOT_CONFIGURED: Int
    val EXTENSION_SUPPORT_REQUIRED: Int
    val VERSION_NOT_SUPPORTED: Int
    // [Invariant] -32007 is `AuthenticatedExtendedCardNotConfiguredError` in 0.3 and
    constructor()
}

/**
 * spec does not name, and a renderer must still read the fields it knows. Enum values stay closed,
 *  so an unknown `TaskState` or `Role` fails the payload that carries it. [Invariant] Encoding omits
 *  nulls and defaults, except fields marked `@EncodeDefault` (0.3 `kind` and `type` discriminators,
 *  `protocolVersion`, `jsonrpc`, OAuth `scopes`), which are always written. [Anti-Pattern] Do not
 *  decode A2UI messages with this instance; a data part's payload goes through [decodeA2uiPayload],
 *  which uses the strict `A2uiJson`.
 */
// [Invariant] `ignoreUnknownKeys = true`, unlike `A2uiJson`: A2A agents may add fields the pinned
val A2aJson: Json

object A2aMethodsV03 {
    val SEND_MESSAGE: String
    val STREAM_MESSAGE: String
    val GET_TASK: String
    val CANCEL_TASK: String
    val RESUBSCRIBE: String
    val GET_AUTHENTICATED_EXTENDED_CARD: String
    constructor()
}

object A2aMethodsV10 {
    val SEND_MESSAGE: String
    val SEND_STREAMING_MESSAGE: String
    val GET_TASK: String
    val CANCEL_TASK: String
    val SUBSCRIBE_TO_TASK: String
    val GET_EXTENDED_AGENT_CARD: String
    constructor()
}

data class A2uiAgentParams {
    val supportedCatalogIds: List<String>
    val acceptsInlineCatalogs: Boolean
}

data class AgentCapabilitiesV03 {
    val streaming: Boolean?
    val pushNotifications: Boolean?
    val stateTransitionHistory: Boolean?
    val extensions: List<AgentExtension>?
}

data class AgentCapabilitiesV10 {
    val streaming: Boolean?
    val pushNotifications: Boolean?
    val extensions: List<AgentExtension>?
    val extendedAgentCard: Boolean?
}

/**
 * Phase 1).
 */
// [Invariant] Carried only; this module never verifies it (RFC-0004 B.7 leaves signed cards out of
data class AgentCardSignature {
    val protected: String
    val signature: String
    val header: JsonObject?
}

/**
 * [url] serves [preferredTransport] (`JSONRPC`, `GRPC` or `HTTP+JSON`); [additionalInterfaces]
 *  lists other transports. The A2UI extension, when offered, is one of `capabilities.extensions`.
 *  pass its origin check (RFC-0004 B.8).
 */
// [Invariant] Every URL on the card is untrusted; the client may fetch only interface URLs that
data class AgentCardV03 {
    val name: String
    val description: String
    val url: String
    val version: String
    val protocolVersion: String
    val capabilities: AgentCapabilitiesV03
    val defaultInputModes: List<String>
    val defaultOutputModes: List<String>
    val skills: List<AgentSkillV03>
    val preferredTransport: String?
    val additionalInterfaces: List<AgentInterfaceV03>?
    val provider: AgentProvider?
    val documentationUrl: String?
    val iconUrl: String?
    val securitySchemes: Map<String, SecuritySchemeV03>?
    val security: List<Map<String, List<String>>>?
    val signatures: List<AgentCardSignature>?
    val supportsAuthenticatedExtendedCard: Boolean?
}

/**
 * [supportedInterfaces] is ordered by the agent's preference; a client takes the first entry whose
 *  `protocolBinding` and `protocolVersion` it supports (RFC-0004 B.1). [Invariant] Every URL on the
 *  card is untrusted; the client may fetch only interface URLs that pass its origin check (RFC-0004
 *  B.8).
 */
data class AgentCardV10 {
    val name: String
    val description: String
    val supportedInterfaces: List<AgentInterfaceV10>
    val version: String
    val capabilities: AgentCapabilitiesV10
    val defaultInputModes: List<String>
    val defaultOutputModes: List<String>
    val skills: List<AgentSkillV10>
    val provider: AgentProvider?
    val documentationUrl: String?
    val iconUrl: String?
    val securitySchemes: Map<String, SecuritySchemeV10>?
    val securityRequirements: List<SecurityRequirementV10>?
    val signatures: List<AgentCardSignature>?
}

/**
 * [params] is extension-defined; for the A2UI extension read it with [a2uiAgentParams].
 */
data class AgentExtension {
    val uri: String
    val description: String?
    val required: Boolean?
    val params: JsonObject?
}

data class AgentInterfaceV03 {
    val url: String
    val transport: String
}

/**
 * interface.
 */
// [Invariant] When [tenant] is set, the client sends it on every request made through this
data class AgentInterfaceV10 {
    val url: String
    val protocolBinding: String
    val protocolVersion: String
    val tenant: String?
}

data class AgentProvider {
    val organization: String
    val url: String
}

data class AgentSkillV03 {
    val id: String
    val name: String
    val description: String
    val tags: List<String>
    val examples: List<String>?
    val inputModes: List<String>?
    val outputModes: List<String>?
    val security: List<Map<String, List<String>>>?
}

data class AgentSkillV10 {
    val id: String
    val name: String
    val description: String
    val tags: List<String>
    val examples: List<String>?
    val inputModes: List<String>?
    val outputModes: List<String>?
    val securityRequirements: List<SecurityRequirementV10>?
}

data class ApiKeySecuritySchemeV10 {
    val location: String
    val name: String
    val description: String?
}

data class ArtifactV03 {
    val artifactId: String
    val parts: List<PartV03>
    val name: String?
    val description: String?
    val metadata: JsonObject?
    val extensions: List<String>?
}

data class ArtifactV10 {
    val artifactId: String
    val parts: List<PartV10>
    val name: String?
    val description: String?
    val metadata: JsonObject?
    val extensions: List<String>?
}

data class CancelTaskRequestV10 {
    val id: String
    val metadata: JsonObject?
    val tenant: String?
}

// [Invariant] [uri] is untrusted and never dereferenced by this SDK (RFC-0004 B.8).
data class FileV03 {
    val bytes: String?
    val uri: String?
    val mimeType: String?
    val name: String?
}

data class GetTaskRequestV10 {
    val id: String
    val historyLength: Int?
    val tenant: String?
}

data class HttpAuthSecuritySchemeV10 {
    val scheme: String
    val bearerFormat: String?
    val description: String?
}

const val JSON_RPC_VERSION: String

/**
 * In 0.3 [data] is any value. In 1.0 it is an array of objects that each carry an `@type`.
 */
// [Invariant] [message] and [data] come from the agent and are untrusted text.
data class JsonRpcError {
    val code: Int
    val message: String
    val data: JsonElement?
}

data class JsonRpcRequest {
    val id: JsonPrimitive
    val method: String
    val params: JsonElement?
    val jsonrpc: String
}

/**
 * Each SSE event of a streaming call is one of these.
 * 
 *  [result] decodes per version and method: 0.3 as [ResultV03] (or [AgentCardV03] for
 *  `agent/getAuthenticatedExtendedCard`); 1.0 as [SendMessageResponseV10], [StreamResponseV10],
 *  [TaskV10] or [AgentCardV10]. [Invariant] [id] is null only on an error for a request whose id
 *  could not be read.
 */
data class JsonRpcResponse {
    val id: JsonPrimitive?
    val result: JsonElement?
    val error: JsonRpcError?
    val jsonrpc: String
}

data class MessageSendConfigurationV03 {
    val acceptedOutputModes: List<String>?
    val blocking: Boolean?
    val historyLength: Int?
    val pushNotificationConfig: JsonObject?
}

data class MessageSendParamsV03 {
    val message: MessageV03
    val configuration: MessageSendConfigurationV03?
    val metadata: JsonObject?
}

/**
 * [contextId] and [taskId] are the agent's opaque ids, echoed back, never generated.
 */
data class MessageV03 : ResultV03 {
    val messageId: String
    val role: RoleV03
    val parts: List<PartV03>
    val contextId: String?
    val taskId: String?
    val referenceTaskIds: List<String>?
    val extensions: List<String>?
    val metadata: JsonObject?
    val kind: String
}

/**
 * [contextId] and [taskId] are the agent's opaque ids, echoed back, never generated.
 */
data class MessageV10 {
    val messageId: String
    val role: RoleV10
    val parts: List<PartV10>
    val contextId: String?
    val taskId: String?
    val metadata: JsonObject?
    val extensions: List<String>?
    val referenceTaskIds: List<String>?
}

data class MtlsSecuritySchemeV10 {
    val description: String?
}

data class OAuth2SecuritySchemeV10 {
    val flows: OAuthFlowsV10
    val oauth2MetadataUrl: String?
    val description: String?
}

/**
 * Each flow type sets the URLs it needs: authorization code sets [authorizationUrl] and [tokenUrl],
 *  client credentials and password set [tokenUrl], implicit sets [authorizationUrl], and the 1.0
 *  device code flow sets [deviceAuthorizationUrl] and [tokenUrl]. [Invariant] Every URL is an
 *  untrusted string for the app to show; this module never dereferences one (RFC-0004 B.8).
 */
data class OAuthFlow {
    val authorizationUrl: String?
    val tokenUrl: String?
    val refreshUrl: String?
    val deviceAuthorizationUrl: String?
    val scopes: Map<String, String>
    val pkceRequired: Boolean?
}

data class OAuthFlowsV03 {
    val authorizationCode: OAuthFlow?
    val clientCredentials: OAuthFlow?
    val implicit: OAuthFlow?
    val password: OAuthFlow?
}

/**
 * `implicit` and `password` are deprecated upstream.
 */
data class OAuthFlowsV10 {
    val authorizationCode: OAuthFlow?
    val clientCredentials: OAuthFlow?
    val deviceCode: OAuthFlow?
    val implicit: OAuthFlow?
    val password: OAuthFlow?
}

data class OpenIdConnectSecuritySchemeV10 {
    val openIdConnectUrl: String
    val description: String?
}

sealed interface PartV03 {
    val metadata: JsonObject?
}

/**
 * [mediaType] is 0.3's `mimeType` and applies to every content member; an A2UI part is recognised
 *  by [isA2uiPart]. [Invariant] [url] is untrusted and never dereferenced by this SDK (RFC-0004
 *  B.8).
 */
data class PartV10 {
    val text: String?
    val raw: String?
    val url: String?
    val data: JsonElement?
    val metadata: JsonObject?
    val filename: String?
    val mediaType: String?
}

sealed interface ResultV03 {
}

enum RoleV03 : Enum<RoleV03> {
    val entries: EnumEntries<RoleV03>
}

enum RoleV10 : Enum<RoleV10> {
    val entries: EnumEntries<RoleV10>
}

data class SecurityRequirementV10 {
    val schemes: Map<String, StringListV10>
}

sealed interface SecuritySchemeV03 {
    val description: String?
}

data class SecuritySchemeV10 {
    val apiKeySecurityScheme: ApiKeySecuritySchemeV10?
    val httpAuthSecurityScheme: HttpAuthSecuritySchemeV10?
    val oauth2SecurityScheme: OAuth2SecuritySchemeV10?
    val openIdConnectSecurityScheme: OpenIdConnectSecuritySchemeV10?
    val mtlsSecurityScheme: MtlsSecuritySchemeV10?
}

/**
 * [returnImmediately] inverts 0.3's `blocking`; push notifications are carried, never acted on.
 */
data class SendMessageConfigurationV10 {
    val acceptedOutputModes: List<String>?
    val historyLength: Int?
    val returnImmediately: Boolean?
    val taskPushNotificationConfig: JsonObject?
}

data class SendMessageRequestV10 {
    val message: MessageV10
    val configuration: SendMessageConfigurationV10?
    val metadata: JsonObject?
    val tenant: String?
}

data class SendMessageResponseV10 {
    val task: TaskV10?
    val message: MessageV10?
}

data class StreamResponseV10 {
    val task: TaskV10?
    val message: MessageV10?
    val statusUpdate: TaskStatusUpdateEventV10?
    val artifactUpdate: TaskArtifactUpdateEventV10?
}

data class StringListV10 {
    val list: List<String>
}

data class SubscribeToTaskRequestV10 {
    val id: String
    val tenant: String?
}

data class TaskArtifactUpdateEventV03 : ResultV03 {
    val taskId: String
    val contextId: String
    val artifact: ArtifactV03
    val append: Boolean?
    val lastChunk: Boolean?
    val metadata: JsonObject?
    val kind: String
}

data class TaskArtifactUpdateEventV10 {
    val taskId: String
    val contextId: String
    val artifact: ArtifactV10
    val append: Boolean?
    val lastChunk: Boolean?
    val metadata: JsonObject?
}

data class TaskIdParamsV03 {
    val id: String
    val metadata: JsonObject?
}

data class TaskQueryParamsV03 {
    val id: String
    val historyLength: Int?
    val metadata: JsonObject?
}

enum TaskStateV03 : Enum<TaskStateV03> {
    val entries: EnumEntries<TaskStateV03>
}

enum TaskStateV10 : Enum<TaskStateV10> {
    val entries: EnumEntries<TaskStateV10>
}

data class TaskStatusUpdateEventV03 : ResultV03 {
    val taskId: String
    val contextId: String
    val status: TaskStatusV03
    val final: Boolean
    val metadata: JsonObject?
    val kind: String
}

/**
 * Unlike 0.3 there is no `final`: the stream ends when the task reaches a terminal state.
 */
data class TaskStatusUpdateEventV10 {
    val taskId: String
    val contextId: String
    val status: TaskStatusV10
    val metadata: JsonObject?
}

data class TaskStatusV03 {
    val state: TaskStateV03
    val message: MessageV03?
    val timestamp: String?
}

data class TaskStatusV10 {
    val state: TaskStateV10
    val message: MessageV10?
    val timestamp: String?
}

data class TaskV03 : ResultV03 {
    val id: String
    val contextId: String
    val status: TaskStatusV03
    val artifacts: List<ArtifactV03>?
    val history: List<MessageV03>?
    val metadata: JsonObject?
    val kind: String
}

data class TaskV10 {
    val id: String
    val status: TaskStatusV10
    val contextId: String?
    val artifacts: List<ArtifactV10>?
    val history: List<MessageV10>?
    val metadata: JsonObject?
}

/**
 * `params` is the `"1.0"` object of the pinned `agent_capabilities.json`, written flat as the A2UI
 *  extension spec says it corresponds to: `supportedCatalogIds` when non-empty, and
 *  `acceptsInlineCatalogs` only when true. `params` is omitted when both are absent. [Invariant]
 *  Older cards wrapped these fields in `"1.0"`; [a2uiAgentParams] still reads that form.
 */
fun a2uiAgentExtension(supportedCatalogIds: List<String>, acceptsInlineCatalogs: Boolean, description: String?): AgentExtension

/**
 * their defaults.
 */
// [Invariant] Returns null when [extension] is not an A2UI extension; malformed fields read as
fun a2uiAgentParams(extension: AgentExtension): A2uiAgentParams?

fun a2uiExtensionUri(version: String): String

fun a2uiExtensionVersion(uri: String): String?

/**
 * `application/a2ui+json`, so a receiver reading either place recognises it.
 */
// [Invariant] Sets `metadata.mimeType`, which the A2UI extension spec defines, and `mediaType`, to
fun a2uiPartV10(messages: List<A2uiMessage>): PartV10

fun a2uiPartsV03(messages: List<A2uiMessage>): List<PartV03.Data>

/**
 * [inlineCatalogs] only when the agent's card accepts them (RFC-0004 B.3).
 */
// [Invariant] Send it on every message: omitting it withdraws A2UI support for that turn. Send
fun a2uiRendererCapabilities(supportedCatalogIds: List<String>, inlineCatalogs: List<JsonObject>?): JsonObject

fun a2uiRendererDataModel(surfaces: Map<String, JsonObject>): JsonObject

/**
 * Accepts one message object or an array of messages (RFC-0004 B.3). [Invariant] Each message decodes on its own with the strict `A2uiJson`, so one bad message is a failure at its index and the others still decode. Any other JSON value is a single failure. [Anti-Pattern] Do not decode before enforcing RFC-0004 B.8's bounds (each A2UI message ≤ 256 KB, nesting ≤ 32), and do not apply the results before C6 validation: they are untrusted agent output, bound for `SurfaceHost.apply` like any `/a2ui` frame.
 */
fun decodeA2uiPayload(data: JsonElement): List<Result<A2uiMessage>>

fun PartV03.isA2uiPart(): Boolean

/**
 * extension spec's placement (RFC-0004 B.3); either is recognised when the other is absent.
 */
// [Invariant] The media type is read from `mediaType` first, then `metadata.mimeType`, the A2UI
fun PartV10.isA2uiPart(): Boolean

/**
 * Mirrors upstream's `_select_newest_a2ui_extension`: versions compare as dotted numbers, missing
 *  components count as zero, so `v1.10.0` beats `v1.2.0` and `v1.0` equals `v1.0.0`. [Invariant]
 *  Non-A2UI URIs and versions with a non-numeric component are skipped, never an error.
 */
fun selectNewestA2uiExtension(requested: Collection<String>, advertised: Collection<String>): String?

```

## L3 — Guardrails
- [Anti-Pattern]: Do not feed two sessions into one `SurfaceHost`: a surface host belongs to one
agent (B.4).
- [Anti-Pattern]: One provider shared across agents that looks a secret up by [A2aAuthScheme.name]
alone: the name is the agent's choice, so a hostile agent can name another agent's key and
receive its token. Build one provider per connection and key the lookup by that connection's
origin as well.

## L3 — Design Tokens
None.

## L3 — Recipes
### A 1.0 streaming call
```kotlin
JsonRpcRequest(JsonPrimitive("1"), A2aMethodsV10.SEND_STREAMING_MESSAGE, A2aJson.encodeToJsonElement(request))
```

### Authenticate with the app's token
```kotlin
val credentials = A2aCredentials { scheme -> tokenStore.accessTokenFor(origin, scheme.name) } // null: none
val session = A2aAgentConnection(origin, catalogIds, engine, credentials = credentials).connect()
```

### Connect and render
```kotlin
val engine = OkHttp.create() // the caller's: close it after session.close()
val session = A2aAgentConnection("https://agent.example.com", catalogIds, engine).connect()
lateinit var host: SurfaceHost
val transport = A2aTransport(session, dataModel = ::sendDataModelSurfaces, // surfaceId -> dataModel.root
onTurnStart = { host.beginTurn() }, onTurnEnd = { host.endTurn() })
host = SurfaceHost(registrations, transport, validationMode = ValidationMode.STRICT, limits = SurfaceHostLimits.A2A) // one per session (B.4)
transport.incoming.collect { host.apply(it) }
```

### Send a catalog the agent lacks
```kotlin
val bundle = Json.parseToJsonElement(Res.readBytes("files/bundle-acme.json").decodeToString()).jsonObject
val session = A2aAgentConnection(origin, catalogIds, engine, inlineCatalogs = mapOf(acmeCatalogId to bundle)).connect()
```

