package dev.fediim.anysdui.compose.mcp

import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// The two HTML documents of the double-iframe sandbox (spec §2, §3.1, §5): the proxy that every
// platform loads, and the inner document the proxy puts the app in. Both are built from strings the
// agent chose, so each value is validated and escaped here, never in the web view.

/**
 * What the sandbox proxy needs to run one app.
 *
 * [html] is the complete inner document (CSP first, then the app); [csp] is the policy it carries;
 * [allow] is the Permissions Policy for the inner frame; [domains] are the validated `csp` origins
 * (without `https://`), which a native web view also enforces on the requests it makes; [frameSrc]
 * is the `frame-src` the proxy applies to its own frames: the validated `frameDomains`, else
 * `'none'`.
 */
internal class McpSandbox(
    val html: String,
    val csp: String,
    val allow: String,
    val domains: List<String> = emptyList(),
    val frameSrc: String = "'none'",
)

/** The policy of spec §5.3 when the agent sends no `csp`. */
internal const val DEFAULT_CSP =
    "default-src 'self' 'unsafe-inline' 'unsafe-eval' data:; connect-src 'none'; form-action 'none';"

private const val DEFAULT_SOURCES = "'self' 'unsafe-inline' 'unsafe-eval' data:"

private val CSP_DOMAIN = Regex("https://(\\*\\.)?[a-z0-9-]+(\\.[a-z0-9-]+)*(:\\d{1,5})?")

private const val URL_ENCODED_PREFIX = "url_encoded:"

/**
 * Builds the Content Security Policy of the inner frame from the agent's `csp` object.
 *
 * With no domain the result equals [DEFAULT_CSP]. `connectDomains` replace `connect-src 'none'`;
 * `resourceDomains` extend `script-src`, `style-src`, `img-src`, `font-src` and `media-src`;
 * `frameDomains` become `frame-src` and `baseUriDomains` `base-uri`.
 *
 * [Invariant] A domain is kept only when it is `https://`, optionally `*.`-prefixed, lowercase
 * letters, digits, dots and hyphens, an optional port, and at most [MAX_CSP_ENTRY_CHARS]
 * characters; at most [MAX_CSP_ENTRIES] of each list are read. Nothing else reaches the policy, so
 * no entry can carry `;`, a quote, a space or another scheme. One diagnostic reports how many were
 * dropped. [Anti-Pattern] Do not widen the pattern to `http:`, `data:` or bare keywords.
 */
internal fun cspContent(csp: JsonObject?): String = cspParts(csp).policy

/** The validated domains of every list of [csp], without the `https://` prefix, in order. */
private class CspParts(val policy: String, val domains: List<String>, val frameSrc: String)

private fun cspParts(csp: JsonObject?): CspParts {
    var dropped = 0

    fun domains(key: String): List<String> {
        val entries = stringEntries(csp?.get(key))
        val rawCount = (csp?.get(key) as? JsonArray)?.size ?: 0
        val kept =
            entries
                .take(MAX_CSP_ENTRIES)
                .filter { it.length <= MAX_CSP_ENTRY_CHARS && CSP_DOMAIN.matches(it) }
                .distinct()
        dropped += rawCount - kept.size
        return kept
    }

    val connect = domains("connectDomains")
    val resource = domains("resourceDomains")
    val frame = domains("frameDomains")
    val baseUri = domains("baseUriDomains")
    if (dropped > 0) {
        SduiDiagnostics.report(
            "AnySDUI: McpApp csp: dropped $dropped entries that are not https origins of at most $MAX_CSP_ENTRY_CHARS characters."
        )
    }
    val parts = mutableListOf("default-src $DEFAULT_SOURCES")
    parts +=
        if (connect.isEmpty()) "connect-src 'none'" else "connect-src ${connect.joinToString(" ")}"
    parts += "form-action 'none'"
    if (resource.isNotEmpty()) {
        val list = resource.joinToString(" ")
        parts += "script-src $DEFAULT_SOURCES $list"
        parts += "style-src $DEFAULT_SOURCES $list"
        parts += "img-src $DEFAULT_SOURCES $list"
        parts += "font-src $DEFAULT_SOURCES $list"
        parts += "media-src $DEFAULT_SOURCES $list"
    }
    if (frame.isNotEmpty()) parts += "frame-src ${frame.joinToString(" ")}"
    if (baseUri.isNotEmpty()) parts += "base-uri ${baseUri.joinToString(" ")}"
    val domains =
        (connect + resource + frame + baseUri).map { it.removePrefix("https://") }.distinct()
    val frameSrc = if (frame.isEmpty()) "'none'" else frame.joinToString(" ")
    return CspParts(parts.joinToString("; ") + ";", domains, frameSrc)
}

private val POLICY_FEATURES =
    listOf(
        "camera" to "camera",
        "microphone" to "microphone",
        "geolocation" to "geolocation",
        "clipboard-read" to null,
        "clipboard-write" to "clipboardWrite",
    )

/**
 * Builds the `allow` attribute of the inner frame from the agent's `permissions` object (spec
 * §5.3).
 *
 * With none the result denies every feature: `camera 'none'; microphone 'none'; …`. A feature whose
 * value is `true` or an object is granted and written without `'none'`; `false`, any other value
 * and an absent key leave it denied. `clipboard-read` is never grantable.
 */
internal fun allowAttribute(permissions: JsonObject?): String =
    POLICY_FEATURES.joinToString("; ", postfix = ";") { (feature, key) ->
        val value = key?.let { permissions?.get(it) }
        val granted = value is JsonObject || (value as? JsonPrimitive)?.booleanOrNull == true
        if (granted) feature else "$feature 'none'"
    }

/**
 * Escapes [text] for HTML text and double- or single-quoted attribute values: `&`, `<`, `>`, `"`
 * and `'`.
 */
internal fun escapeHtml(text: String): String = buildString {
    for (c in text) {
        when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&#39;")
            else -> append(c)
        }
    }
}

/**
 * Decodes `htmlContent` as spec §5.1 says: a value starting with `url_encoded:` is percent-decoded
 * as UTF-8 (`decodeURIComponent`), any other value is the HTML. Returns null when the percent
 * encoding is malformed or the text is longer than [MAX_HTML_CHARS] before or after decoding.
 *
 * [Invariant] Cost is linear in the length, and the length is checked first.
 */
internal fun decodeHtmlContent(raw: String): String? {
    if (!raw.startsWith(URL_ENCODED_PREFIX)) return raw.takeIf { it.length <= MAX_HTML_CHARS }
    val encoded = raw.substring(URL_ENCODED_PREFIX.length)
    if (encoded.length > MAX_HTML_CHARS * 3) return null
    val out = StringBuilder()
    val run = ByteArray(encoded.length / 3 + 1)
    var runLength = 0

    fun flush(): Boolean {
        if (runLength == 0) return true
        val text =
            try {
                run.decodeToString(0, runLength, throwOnInvalidSequence = true)
            } catch (_: Exception) {
                return false
            }
        out.append(text)
        runLength = 0
        return true
    }

    var i = 0
    while (i < encoded.length) {
        val c = encoded[i]
        if (c == '%') {
            val hi = encoded.getOrNull(i + 1)?.digitToIntOrNull(16)
            val lo = encoded.getOrNull(i + 2)?.digitToIntOrNull(16)
            if (hi == null || lo == null) return null
            run[runLength++] = (hi * 16 + lo).toByte()
            i += 3
        } else {
            if (!flush()) return null
            out.append(c)
            i++
        }
        if (out.length > MAX_HTML_CHARS) return null
    }
    if (!flush() || out.length > MAX_HTML_CHARS) return null
    return out.toString()
}

private const val CLICK_GUARD =
    // Best effort: a page that runs first can still reach WebRTC through another frame (see
    // DEVIATIONS §5).
    "<script>['RTCPeerConnection','webkitRTCPeerConnection'].forEach(function(n){try{" +
        "Object.defineProperty(window,n,{value:undefined,configurable:false})}catch(e){}});" +
        "document.addEventListener('click',function(e){var n=e.target;" +
        "while(n&&n.nodeType===1){if(n.tagName==='A'||n.tagName==='AREA'){e.preventDefault();return}" +
        "n=n.parentNode}},true)</script>"

/**
 * Builds the sandbox for one app: the inner document and its policies.
 *
 * [appHtml] is the decoded `htmlContent`. The document starts with the CSP `<meta>` as the first
 * element of `<head>`, then the title, then a capture-phase click guard that cancels anchor
 * navigation (spec §5.3), then the app.
 */
internal fun buildSandbox(
    appHtml: String,
    title: String?,
    csp: JsonObject?,
    permissions: JsonObject?,
): McpSandbox {
    val parts = cspParts(csp)
    val policy = parts.policy
    val document = buildString {
        append("<!doctype html><html><head>")
        append("<meta http-equiv=\"Content-Security-Policy\" content=\"")
        append(escapeHtml(policy))
        append("\">")
        if (!title.isNullOrEmpty()) append("<title>").append(escapeHtml(title)).append("</title>")
        append(CLICK_GUARD)
        append(appHtml)
    }
    return McpSandbox(document, policy, allowAttribute(permissions), parts.domains, parts.frameSrc)
}

/**
 * The `ui/notifications/sandbox-resource-ready` notification for [sandbox] (spec §3.1): the inner
 * document in `html`, the fixed sandbox tokens in `sandbox`, the Permissions Policy in `allow` and
 * the frame's accessible name in `title`.
 */
internal fun resourceReadyMessage(sandbox: McpSandbox, title: String?): String = buildJsonObject {
    put("jsonrpc", "2.0")
    put("method", "ui/notifications/sandbox-resource-ready")
    put(
        "params",
        buildJsonObject {
            put("html", sandbox.html)
            put("sandbox", SANDBOX_TOKENS)
            put("allow", sandbox.allow)
            put("frameSrc", sandbox.frameSrc)
            if (!title.isNullOrEmpty()) put("title", title)
        },
    )
}
    .toString()

/** The `sandbox` attribute of the inner frame: scripts only, so its origin stays opaque (L11). */
internal const val SANDBOX_TOKENS = "allow-scripts"

/**
 * The text of the notification the proxy sends once it can receive (spec §3.1 phase A). A view
 * recognises it by equality and sends `sandbox-resource-ready` in answer.
 */
internal const val PROXY_READY_MESSAGE =
    """{"jsonrpc":"2.0","method":"ui/notifications/sandbox-proxy-ready","params":{}}"""

/**
 * The sandbox proxy page every platform loads (spec §2).
 *
 * It waits for the host's connection (the web parent window, an Android message port, or the iOS
 * script handler), sends `sandbox-proxy-ready`, and on `sandbox-resource-ready` creates the inner
 * iframe with `sandbox="allow-scripts"` and the given `allow` and `srcdoc`, then posts it
 * `sandbox-init`. Every other host message is forwarded to the app as parsed JSON. Only strings
 * reach the host: a string from the app is passed on, an object is stringified, anything else is
 * dropped, and nothing longer than 65,536 characters is passed.
 *
 * [Invariant] Messages from the app are accepted only when `event.source` is the inner window. On
 * the web the host's messages are accepted only when `event.source` is the parent window. On
 * Android the first message carrying one port, before an app exists, becomes the host channel.
 */
internal const val SANDBOX_PROXY_HTML =
    """<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>MCP sandbox</title><style>html,body{margin:0;height:100%;overflow:hidden}iframe{border:0;width:100%;height:100%;display:block}</style></head><body><script>
(function () {
  'use strict';
  var MAX_CHARS = 65536;
  var inner = null;
  var port = null;
  var webMode = window.parent !== window;
  var iosHandler = window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.mcp;
  var toHost = null;

  function ready() {
    toHost('""" +
        PROXY_READY_MESSAGE +
        """');
  }

  var DENY_ALL = "camera 'none'; microphone 'none'; geolocation 'none'; clipboard-read 'none'; clipboard-write 'none';";
  var frameMeta = false;

  // The proxy's own frame-src: the validated frameDomains, else 'none'. Added once, before the
  // first frame; it also limits where the app can navigate itself.
  function limitFrames(value) {
    if (frameMeta) return;
    frameMeta = true;
    if (typeof value !== 'string' || !/^[A-Za-z0-9 .:*'-]+$/.test(value)) value = "'none'";
    var meta = document.createElement('meta');
    meta.setAttribute('http-equiv', 'Content-Security-Policy');
    meta.setAttribute('content', 'frame-src ' + value);
    document.head.appendChild(meta);
  }

  // A second load of the inner frame is the app navigating itself away: the frame is dropped and
  // nothing is forwarded either way.
  function dropInner() {
    if (inner && inner.parentNode) inner.parentNode.removeChild(inner);
    inner = null;
  }

  function load(p) {
    if (typeof p.html !== 'string') return;
    dropInner();
    limitFrames(p.frameSrc);
    var frame = document.createElement('iframe');
    frame.setAttribute('sandbox', 'allow-scripts');
    // Only the web view of a browser delegates features; a native web view denies them all.
    frame.setAttribute('allow', webMode && typeof p.allow === 'string' ? p.allow : DENY_ALL);
    if (typeof p.title === 'string') frame.setAttribute('title', p.title);
    var loads = 0;
    frame.addEventListener('load', function () {
      if (inner !== frame) return;
      if (++loads > 1) { dropInner(); return; }
      if (frame.contentWindow) frame.contentWindow.postMessage('sandbox-init', '*');
    });
    frame.srcdoc = p.html;
    inner = frame;
    document.body.appendChild(frame);
  }

  function fromHost(text) {
    if (typeof text !== 'string') return;
    var message;
    try { message = JSON.parse(text); } catch (e) { return; }
    if (!message || typeof message !== 'object') return;
    if (message.method === 'ui/notifications/sandbox-resource-ready') {
      load(message.params || {});
      return;
    }
    if (inner && inner.contentWindow) inner.contentWindow.postMessage(message, '*');
  }

  window.addEventListener('message', function (event) {
    if (inner && event.source === inner.contentWindow) {
      var data = event.data;
      if (typeof data !== 'string') {
        try { data = JSON.stringify(data); } catch (e) { return; }
      }
      if (typeof data === 'string' && data.length <= MAX_CHARS && toHost) toHost(data);
      return;
    }
    if (webMode) {
      if (event.source === window.parent) fromHost(event.data);
      return;
    }
    if (!iosHandler && !port && !inner && event.ports && event.ports.length === 1) {
      port = event.ports[0];
      port.onmessage = function (e) { fromHost(e.data); };
      toHost = function (text) { port.postMessage(text); };
      ready();
    }
  });

  if (iosHandler) {
    toHost = function (text) { iosHandler.postMessage(text); };
    window.__mcpFromHost = fromHost;
    ready();
  } else if (webMode) {
    toHost = function (text) { window.parent.postMessage(text, '*'); };
    ready();
  }
})();
</script></body></html>"""
