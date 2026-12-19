package dev.fediim.anysdui.compose.mcp

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.runtime.LocalComponentId
import dev.fediim.anysdui.runtime.LocalRenderScope
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.conflate
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Renders a sandboxed Model Context Protocol application using double-iframe isolation. The
 * application talks to the host over the MCP Apps JSON-RPC bridge; tool calls it is allowed to make
 * are dispatched as A2UI actions.
 *
 * The page runs in a sandbox that blocks every network request unless `csp` lists the origin, and a
 * platform without a web view (Desktop JVM) draws a labelled placeholder instead. A property over
 * its bound refuses the component: the app does not run with a policy different from the one sent.
 *
 * [Invariant] A `tools/call` the app sends reaches the agent only for a name in `allowedTools`, as
 * an action with the tool arguments as a literal context. [Invariant] The app reads and writes the
 * data model only at the paths in `data.paths`.
 *
 * @param htmlContent The HTML content of the app, rendered via srcdoc inside the sandbox. A value
 *   prefixed with `url_encoded:` is decoded with decodeURIComponent before rendering. Required; the
 *   type is nullable only because the generated renderer passes every JsonElement as nullable.
 * @param title The title of the app, used as the accessible title of the frame.
 * @param allowedTools The names of the MCP tools the app is allowed to call.
 * @param allowedFunctions A map of authorized host client function names to JSON Schemas; only an
 *   empty schema is accepted.
 * @param data Data binding configuration: reserved keys `toolInput`, `toolResult` and
 *   `modelContext` map to the MCP Apps messages.
 * @param csp Per-resource Content Security Policy domain allowlists.
 * @param permissions Browser capability permissions delegated to the inner sandboxed iframe.
 */
@SduiExample(
    name = "mcp-app",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "mcp_demo"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "mcp_demo", "components": [
    {"id": "root", "component": "McpApp", "title": "Greeter", "htmlContent": "<button onclick=\"parent.postMessage(JSON.stringify({jsonrpc:'2.0',id:1,method:'tools/call',params:{name:'greet',arguments:{who:'world'}}}),'*')\">Greet</button>", "allowedTools": ["greet"], "data": {"paths": {"toolResult": "/greeting"}}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "mcp_demo", "path": "/greeting", "value": ""}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.EMBED, "mcp_app")
@Composable
fun McpApp(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The HTML content of the app, rendered via srcdoc inside the sandbox. A value prefixed with `url_encoded:` is decoded with decodeURIComponent before rendering."}"""
    )
    htmlContent: JsonElement?,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The title of the app, used as the accessible title of the frame."}"""
    )
    @SduiDefault("null")
    title: JsonElement? = null,
    @SduiSchema(
        """{"type":"array","description":"The names of the MCP tools the app is allowed to call. The host dispatches an authorized `tools/call` request as an A2UI action named after the tool, with the tool arguments as its context, and rejects any other tool call.","items":{"type":"string"}}"""
    )
    @SduiDefault("null")
    allowedTools: JsonArray? = null,
    @SduiSchema(
        """{"type":"object","description":"A map of authorized host client function names to JSON Schemas describing their expected arguments. The host rejects a `ui/requests/function-call` request whose function is not listed or whose arguments fail validation. The functions must exist in the surface's catalog.","additionalProperties":{"type":"object","description":"A JSON Schema. The host validates the matching payload against it before acting on the message; an empty object accepts any value."}}"""
    )
    @SduiDefault("null")
    allowedFunctions: JsonObject? = null,
    @SduiSchema(
        """{"type":"object","description":"Data binding configuration for the component. Reserved keys `toolInput`, `toolResult`, and `modelContext` map to standard MCP Apps `ui/notifications/tool-input`, `ui/notifications/tool-result`, and `ui/update-model-context` messages.","properties":{"paths":{"type":"object","description":"A dictionary mapping custom state keys (or reserved keys `toolInput`, `toolResult`, `modelContext`) to distinct JSON Pointer paths in the data model. The host pushes a `ui/notifications/data-model-update` notification whenever a bound value changes and writes authorized `ui/notifications/data-model-change` notifications back to the path.","additionalProperties":{"type":"string"}}},"required":["paths"],"additionalProperties":false}"""
    )
    @SduiDefault("null")
    data: JsonObject? = null,
    @SduiSchema(
        """{"type":"object","description":"Per-resource Content Security Policy domain allowlists from `_meta.ui.csp`.","properties":{"connectDomains":{"type":"array","description":"Origins allowed in `connect-src` (fetch, XHR, WebSocket).","items":{"type":"string"}},"resourceDomains":{"type":"array","description":"Origins allowed for scripts, styles, images, fonts, and media.","items":{"type":"string"}},"frameDomains":{"type":"array","description":"Origins allowed for nested iframes (`frame-src`).","items":{"type":"string"}},"baseUriDomains":{"type":"array","description":"Origins allowed for document `base-uri`.","items":{"type":"string"}}},"additionalProperties":false}"""
    )
    @SduiDefault("null")
    csp: JsonObject? = null,
    @SduiSchema(
        """{"type":"object","description":"Browser capability permissions delegated to the inner sandboxed iframe from `_meta.ui.permissions`.","properties":{"camera":{"type":["boolean","object"],"description":"Delegates `camera` access via the iframe `allow` attribute."},"microphone":{"type":["boolean","object"],"description":"Delegates `microphone` access via the iframe `allow` attribute."},"geolocation":{"type":["boolean","object"],"description":"Delegates `geolocation` access via the iframe `allow` attribute."},"clipboardWrite":{"type":["boolean","object"],"description":"Delegates `clipboard-write` access via the iframe `allow` attribute."}},"additionalProperties":false}"""
    )
    @SduiDefault("null")
    permissions: JsonObject? = null,
) {
    val scope = LocalRenderScope.current
    val node = scope?.state?.components?.get(LocalComponentId.current)
    if (scope == null || node == null) {
        McpAppRefusal("the component is not inside a surface")
        return
    }
    if (scope.isLeaving) return
    val htmlText = htmlContent?.let { scope.resolveText(it) }
    val titleText = title?.let { scope.resolveText(it) }
    val host = remember(scope, node) { ScopeBridgeHost(scope, node) }
    val prepared =
        remember(
            IdentityKey(htmlContent),
            IdentityKey(title),
            // The resolved text matters only when the raw element is a binding that can change.
            htmlText.takeIf { htmlContent is JsonObject },
            titleText.takeIf { title is JsonObject },
            IdentityKey(allowedTools),
            IdentityKey(allowedFunctions),
            IdentityKey(data),
            IdentityKey(csp),
            IdentityKey(permissions),
            host,
        ) {
            prepare(
                htmlText,
                titleText,
                allowedTools,
                allowedFunctions,
                data,
                csp,
                permissions,
                host,
            )
        }
    when (prepared) {
        is Prepared.Refused -> McpAppRefusal(prepared.reason, scope.modifier(node, emptyList()))
        is Prepared.Ready -> {
            LaunchedEffect(prepared.bridge) {
                snapshotFlow {
                    PathValues(prepared.paths.mapValues { (_, path) -> host.read(path) })
                }
                    .conflate()
                    .collect { prepared.bridge.pushValues(it.values) }
            }
            val width = host.width
            McpAppView(
                sandbox = prepared.sandbox,
                bridge = prepared.bridge,
                title = titleText,
                modifier =
                    scope
                        .modifier(node, emptyList())
                        .then(
                            if (width != null) Modifier.width(width.dp) else Modifier.fillMaxWidth()
                        )
                        .height((host.height ?: DEFAULT_HEIGHT_DP).dp),
            )
        }
    }
}

private const val DEFAULT_HEIGHT_DP = 300

private fun dev.fediim.anysdui.runtime.RenderScope.resolveText(element: JsonElement): String? =
    // A literal is read as it is, so a 1 MB page costs nothing per recomposition.
    ((element as? JsonPrimitive ?: resolveValue(element)) as? JsonPrimitive)
        ?.takeIf { it.isString }
        ?.content

private sealed interface Prepared {
    class Ready(val sandbox: McpSandbox, val bridge: McpBridge, val paths: Map<String, String>) :
        Prepared

    class Refused(val reason: String) : Prepared
}

private fun prepare(
    htmlText: String?,
    titleText: String?,
    allowedTools: JsonArray?,
    allowedFunctions: JsonObject?,
    data: JsonObject?,
    csp: JsonObject?,
    permissions: JsonObject?,
    host: McpBridgeHost,
): Prepared {
    if (htmlText == null) return Prepared.Refused("htmlContent is not a string")
    val html =
        decodeHtmlContent(htmlText)
            ?: return Prepared.Refused(
                "htmlContent is not valid url_encoded text or has more than $MAX_HTML_CHARS characters"
            )
    var reason: String? = null
    val policy =
        McpAppPolicy.from(allowedTools, allowedFunctions, data, csp) { reason = it }
            ?: return Prepared.Refused(reason ?: "a property is over its bound")
    val mark = TimeSource.Monotonic.markNow()
    val bridge = McpBridge(policy, host) { mark.elapsedNow().inWholeMilliseconds }
    return Prepared.Ready(buildSandbox(html, titleText, csp, permissions), bridge, policy.paths)
}

/**
 * Compares by identity, so a `remember` key over a raw property costs O(1) however large the
 * property is: the policy is rebuilt only when the agent sends a new object.
 */
private class IdentityKey(private val value: Any?) {
    override fun equals(other: Any?): Boolean = other is IdentityKey && other.value === value

    override fun hashCode(): Int = 0
}

/**
 * The current values of the bound paths; two snapshots are equal when each value is the same
 * object.
 */
private class PathValues(val values: Map<String, JsonElement?>) {
    override fun equals(other: Any?): Boolean =
        other is PathValues &&
            values.size == other.values.size &&
            values.all { (key, value) -> other.values[key] === value }

    override fun hashCode(): Int = values.size
}
