package dev.fediim.anysdui.compose.mcp

import dev.fediim.anysdui.validation.RegexStepBudget
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The page of `contract/fixtures/mcp-app.json` (`McpFixtureTest` keeps them equal).
 *
 * It posts `ui/initialize`, `ui/notifications/initialized`, `tools/call greet` and `tools/call
 * deleteAll`, and reports what the host answered back through further `greet` calls: `{ready:
 * true}` once `ui/initialize` is answered and `{denied: <code>}` when `deleteAll` is refused. A
 * `tool-result` it receives is shown in the page. Single quotes only, so the text embeds in JSON
 * unchanged.
 */
internal const val FIXTURE_APP_HTML =
    "<!doctype html><html><body><p id='out'>waiting</p><script>" +
        "function s(m){parent.postMessage(JSON.stringify(m),'*')}" +
        "addEventListener('message',function(e){var m=e.data;" +
        "if(typeof m==='string'){try{m=JSON.parse(m)}catch(x){return}}" +
        "if(!m||typeof m!=='object')return;" +
        "if(m.id===1&&m.result){s({jsonrpc:'2.0',id:5,method:'tools/call',params:{name:'greet',arguments:{ready:true}}})}" +
        "if(m.id===3&&m.error){s({jsonrpc:'2.0',id:4,method:'tools/call',params:{name:'greet',arguments:{denied:m.error.code}}})}" +
        "if(m.method==='ui/notifications/tool-result'){document.getElementById('out').textContent=m.params.content[0].text}" +
        "});" +
        "s({jsonrpc:'2.0',id:1,method:'ui/initialize',params:{}});" +
        "s({jsonrpc:'2.0',method:'ui/notifications/initialized',params:{}});" +
        "s({jsonrpc:'2.0',id:2,method:'tools/call',params:{name:'greet',arguments:{who:'world'}}});" +
        "s({jsonrpc:'2.0',id:3,method:'tools/call',params:{name:'deleteAll',arguments:{}}})" +
        "</script></body></html>"

/**
 * A page that tries to fetch `https://example.com` and reports a `securitypolicyviolation` event
 * through `tools/call probe` with the directive in `effective` and `violated`. A refused fetch that
 * raised no such event would not be a CSP block.
 */
internal const val CSP_PROBE_HTML =
    "<!doctype html><html><body><script>" +
        "function s(m){parent.postMessage(JSON.stringify(m),'*')}" +
        "document.addEventListener('securitypolicyviolation',function(e){" +
        "s({jsonrpc:'2.0',id:1,method:'tools/call',params:{name:'probe',arguments:{effective:e.effectiveDirective,violated:e.violatedDirective}}})});" +
        "fetch('https://example.com/').catch(function(){})" +
        "</script></body></html>"

/**
 * A page that reports what it can see of its own sandbox through `tools/call probe`: its origin
 * (`"null"` when sandboxed without same-origin), the content of its CSP `<meta>`, whether the
 * Permissions Policy allows the camera, and the type of `RTCPeerConnection`.
 */
internal const val INTROSPECT_APP_HTML =
    "<!doctype html><html><body><script>" +
        "var m=document.querySelector('meta[http-equiv]');" +
        "var pp=document.permissionsPolicy||document.featurePolicy;" +
        "parent.postMessage(JSON.stringify({jsonrpc:'2.0',id:1,method:'tools/call',params:{name:'probe'," +
        "arguments:{origin:String(location.origin),csp:m?m.getAttribute('content'):'none'," +
        "camera:pp?pp.allowsFeature('camera'):'unknown',rtc:typeof RTCPeerConnection}}}),'*')" +
        "</script></body></html>"

/**
 * A page that waits for `sandbox-init`, reports once (`phase: first`), then navigates itself to a
 * `data:` page. (A page that navigates while it is still loading replaces the first load, so the
 * proxy cannot tell that navigation from the app's own load.) That page reports `phase: second`
 * when it loads and `leak: true` for every message it receives; neither must ever reach the host.
 */
internal const val NAVIGATING_APP_HTML =
    "<!doctype html><html><body><script>" +
        "function s(a){parent.postMessage(JSON.stringify({jsonrpc:'2.0',id:1,method:'tools/call'," +
        "params:{name:'greet',arguments:a}}),'*')}" +
        "addEventListener('message',function(e){if(e.data!=='sandbox-init')return;" +
        "s({phase:'first'});" +
        "location.href='data:text/html,'+encodeURIComponent(\"<script>" +
        "function s(a){parent.postMessage(JSON.stringify({jsonrpc:'2.0',id:1,method:'tools/call'," +
        "params:{name:'greet',arguments:a}}),'*')}" +
        "s({phase:'second'});addEventListener('message',function(){s({leak:true})})" +
        "<\\/script>\")})" +
        "</script></body></html>"

/** The id of the MCP catalog, as upstream writes it. */
internal const val MCP_CATALOG_ID = "https://a2ui.org/specification/v1_0/catalogs/mcp/catalog.json"

/**
 * A small catalog for UI tests: the upstream id, an open `McpApp` that declares the seven
 * properties with no constraint, and `callMcpTool` declaring its two arguments, `name` and
 * `arguments`, with no constraint.
 */
internal val MCP_TEST_CATALOG =
    """{ "catalogId": "$MCP_CATALOG_ID",
      "components": { "McpApp": { "type": "object",
        "properties": { "htmlContent": {}, "title": {}, "allowedTools": {}, "allowedFunctions": {},
          "data": {}, "csp": {}, "permissions": {} },
        "required": ["htmlContent"] } },
      "functions": { "callMcpTool": { "type": "object", "returnType": "any",
        "properties": { "@call": { "const": "callMcpTool" }, "args": { "type": "object",
          "properties": { "name": {}, "arguments": {} } } },
        "required": ["@call", "args"] } } }"""

/** The same catalog with no function: a host holding it routes nothing to the agent. */
internal val MCP_TEST_CATALOG_WITHOUT_FUNCTIONS =
    """{ "catalogId": "$MCP_CATALOG_ID",
      "components": { "McpApp": { "type": "object",
        "properties": { "htmlContent": {}, "title": {} }, "required": ["htmlContent"] } } }"""

/** A [McpBridgeHost] over a map, recording what the bridge asked of it. */
internal class RecordingHost : McpBridgeHost {
    val dispatched = mutableListOf<Pair<String, JsonObject>>()
    val writes = mutableListOf<Pair<String, JsonElement>>()
    val resizes = mutableListOf<Pair<Int?, Int?>>()
    val data = mutableMapOf<String, JsonElement>()
    override var regexBudget = RegexStepBudget()

    override fun dispatch(name: String, context: JsonObject) {
        dispatched += name to context
    }

    override fun write(path: String, value: JsonElement): Boolean {
        writes += path to value
        data[path] = value
        return true
    }

    override fun read(path: String): JsonElement? = data[path]

    override fun resize(width: Int?, height: Int?) {
        resizes += width to height
    }
}
