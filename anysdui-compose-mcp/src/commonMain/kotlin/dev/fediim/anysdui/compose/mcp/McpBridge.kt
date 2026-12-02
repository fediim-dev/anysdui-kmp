package dev.fediim.anysdui.compose.mcp

import dev.fediim.anysdui.runtime.encodedBytes
import dev.fediim.anysdui.validation.EvalContext
import dev.fediim.anysdui.validation.ExpressionFunction
import dev.fediim.anysdui.validation.ExpressionFunctions
import dev.fediim.anysdui.validation.RegexStepBudget
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.exceedsJsonDepth
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/**
 * What the bridge needs from the surface an `McpApp` sits in, so the protocol logic runs without a
 * UI.
 *
 * [Invariant] The bridge calls it only from the thread that composes the surface.
 */
internal interface McpBridgeHost {
    /** Sends the A2UI action [name] with [context] as given: nothing in it is evaluated. */
    fun dispatch(name: String, context: JsonObject)

    /** Writes [value] at the data-model [path]; false when the data model refuses the write. */
    fun write(path: String, value: JsonElement): Boolean

    /** The value at the data-model [path], or null when there is none. */
    fun read(path: String): JsonElement?

    /** Applies a size the app asked for, already clamped; a null side is unchanged. */
    fun resize(width: Int?, height: Int?)

    /**
     * The regex step bucket of the surface host this app sits in. [Invariant] One bucket for every
     * app view of the host: a new bridge never starts with a fresh burst.
     */
    val regexBudget: RegexStepBudget
}

private const val ERROR_PARSE_PARAMS = -32602
private const val ERROR_NOT_FOUND = -32601
private const val ERROR_REFUSED = -32000

/** Fixed-window counter: at most [limit] acquisitions in each second of [nowMs]. */
private class RateWindow(private val limit: Int, private val nowMs: () -> Long) {
    private var start = 0L
    private var count = 0
    private var open = false

    fun tryAcquire(): Boolean {
        val now = nowMs()
        if (!open || now - start >= 1000L || now < start) {
            open = true
            start = now
            count = 0
        }
        return ++count <= limit
    }
}

/** Fixed-window byte counter: at most [limit] bytes added in each second of [nowMs]. */
private class ByteWindow(private val limit: Long, private val nowMs: () -> Long) {
    private var start = 0L
    private var bytes = 0L
    private var open = false

    fun tryAdd(size: Long): Boolean {
        val now = nowMs()
        if (!open || now - start >= 1000L || now < start) {
            open = true
            start = now
            bytes = 0
        }
        if (bytes + size > limit) return false
        bytes += size
        return true
    }
}

/**
 * The length of [text] in UTF-8 bytes, counted without encoding it; a lone surrogate counts 3 (as
 * U+FFFD). Stops once the count is above [MAX_MESSAGE_BYTES].
 */
private fun utf8Length(text: String): Int {
    var bytes = 0
    var i = 0
    while (i < text.length) {
        val c = text[i]
        bytes +=
            when {
                c.code < 0x80 -> 1
                c.code < 0x800 -> 2
                c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate() -> {
                    i++
                    4
                }
                else -> 3
            }
        if (bytes > MAX_MESSAGE_BYTES) return bytes
        i++
    }
    return bytes
}

/** The functions an app may run through `ui/requests/function-call` (L8): pure, no side effect. */
private val PURE_FUNCTIONS: Set<String> =
    setOf(
        "formatNumber",
        "formatCurrency",
        "formatDate",
        "pluralize",
        "required",
        "regex",
        "length",
        "numeric",
        "email",
        "and",
        "or",
        "not",
    )

private val FORBIDDEN_KEYS = setOf("__proto__", "constructor", "prototype")

/**
 * The JSON-RPC 2.0 bridge between one `McpApp` placement and its app (spec §3).
 *
 * [onMessage] takes the text of one message from the app and returns the text of the reply, or null
 * when there is none. [push] builds a host-to-app notification for a bound value; the owner sends
 * the strings it returns, and the bridge itself sends through [send] the notifications it starts
 * (the current values after `ui/notifications/initialized`).
 *
 * [Invariant] A message is dropped without a reply, in this order, when it has more than
 * [MAX_MESSAGE_CHARS] characters, arrives past [MAX_MESSAGES_PER_SECOND] in one second (every
 * message within the length bound counts), has more than [MAX_MESSAGE_BYTES] UTF-8 bytes, nests
 * deeper than [MAX_MESSAGE_DEPTH], is not a JSON-RPC 2.0 object, or has the key `__proto__`,
 * `constructor` or `prototype` at any depth. The length check is O(1) and the rate check comes
 * before any scan, so a flood costs no scanning and no parsing. [Invariant] The app's writes to the
 * data model are bounded: [MAX_APP_WRITE_BYTES_TOTAL] bytes in all and
 * [MAX_APP_WRITE_BYTES_PER_SECOND] a second, over and above the host's own limit that
 * [ScopeBridgeHost] passes on. [Invariant] A `tools/call` runs only for a name in the policy's
 * `allowedTools`; its arguments reach [McpBridgeHost.dispatch] as the literal object the app sent.
 * [Invariant] A write goes only to a path the policy binds, extended by a subpath that is a pointer
 * without an `@index` segment. [Invariant] No method outside the table in the spec runs: a request
 * gets `-32601`, a notification is dropped silently. [Invariant] Echo suppression covers writes
 * without a subpath: the value an app wrote is not pushed back to it; a write with a subpath may
 * echo.
 */
internal class McpBridge(
    private val policy: McpAppPolicy,
    private val host: McpBridgeHost,
    private val nowMs: () -> Long,
) {
    /** Where the notifications the bridge starts go; null until the view is mounted. */
    var send: ((String) -> Unit)? = null

    private var initialized = false
    private val inbound = RateWindow(MAX_MESSAGES_PER_SECOND, nowMs)
    private val dispatches = RateWindow(MAX_DISPATCHES_PER_SECOND, nowMs)
    private val logs = RateWindow(1, nowMs)
    private val lastAppWrite = HashMap<String, JsonElement>()
    private val lastPushed = HashMap<String, JsonElement>()
    private var overBudgetReported = false
    private var lastResizeAt: Long? = null
    private var writtenTotal = 0L
    private val writtenPerSecond = ByteWindow(MAX_APP_WRITE_BYTES_PER_SECOND, nowMs)

    /** How many messages passed the length and rate checks and reached the byte scan. */
    internal var scanned = 0
        private set

    private var lastWidth: Int? = null
    private var lastHeight: Int? = null

    /** Handles one message from the app; returns the reply text, or null for none. */
    fun onMessage(text: String): String? {
        if (text.length > MAX_MESSAGE_CHARS) return null
        // Every message counts, however it fails the later checks.
        if (!inbound.tryAcquire()) return null
        scanned++
        if (utf8Length(text) > MAX_MESSAGE_BYTES) return null
        if (exceedsJsonDepth(text, MAX_MESSAGE_DEPTH)) return null
        val root =
            try {
                Json.parseToJsonElement(text) as? JsonObject
            } catch (_: Exception) {
                null
            } ?: return null
        if (hasForbiddenKey(root)) return null
        if ((root["jsonrpc"] as? JsonPrimitive)?.takeIf { it.isString }?.content != "2.0") {
            return null
        }
        val method =
            (root["method"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        val params = root["params"] as? JsonObject ?: JsonObject(emptyMap())
        if (!root.containsKey("id")) {
            handleNotification(method, params)
            return null
        }
        val id = root["id"] as? JsonPrimitive ?: return null
        if (id is JsonNull) return null
        return handleRequest(id, method, params)
    }

    private fun handleRequest(id: JsonPrimitive, method: String, params: JsonObject): String =
        when (method) {
            "ui/initialize" ->
                result(
                    id,
                    buildJsonObject {
                        put("protocolVersion", "2026-01-26")
                        put(
                            "hostInfo",
                            buildJsonObject {
                                put("name", "AnySDUI")
                                put("version", "1.0.0")
                            },
                        )
                        put(
                            "hostCapabilities",
                            buildJsonObject {
                                put(
                                    "updateModelContext",
                                    buildJsonObject {
                                        put("text", JsonObject(emptyMap()))
                                        put("structuredContent", JsonObject(emptyMap()))
                                    },
                                )
                                put(
                                    "message",
                                    buildJsonObject { put("text", JsonObject(emptyMap())) },
                                )
                            },
                        )
                        put(
                            "hostContext",
                            buildJsonObject {
                                put("displayMode", "inline")
                                put(
                                    "availableDisplayModes",
                                    JsonArray(listOf(JsonPrimitive("inline"))),
                                )
                            },
                        )
                    },
                )
            "ui/request-display-mode" -> result(id, buildJsonObject { put("mode", "inline") })
            "tools/call" -> toolsCall(id, params)
            "ui/message" -> uiMessage(id, params)
            "ui/update-model-context" -> updateModelContext(id, params)
            "ui/requests/function-call" -> functionCall(id, params)
            "ui/open-link" ->
                error(
                    id,
                    ERROR_REFUSED,
                    "ui/open-link is not supported: there is no user activation",
                )
            else -> error(id, ERROR_NOT_FOUND, "Method not found")
        }

    private fun toolsCall(id: JsonPrimitive, params: JsonObject): String {
        val name =
            (params["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: return error(id, ERROR_PARSE_PARAMS, "tools/call needs a string name")
        if (name !in policy.allowedTools) return error(id, ERROR_NOT_FOUND, "Tool not allowed")
        val arguments =
            when (val raw = params["arguments"]) {
                null,
                JsonNull -> JsonObject(emptyMap())
                is JsonObject -> raw
                else ->
                    return error(id, ERROR_PARSE_PARAMS, "tools/call arguments must be an object")
            }
        if (!dispatches.tryAcquire()) return error(id, ERROR_REFUSED, "Too many calls")
        host.dispatch(name, arguments)
        return result(id, buildJsonObject { put("content", JsonArray(emptyList())) })
    }

    private fun uiMessage(id: JsonPrimitive, params: JsonObject): String {
        if (!dispatches.tryAcquire()) return error(id, ERROR_REFUSED, "Too many calls")
        host.dispatch(
            "ui/message",
            buildJsonObject {
                params["role"]?.let { put("role", it) }
                params["content"]?.let { put("content", it) }
            },
        )
        return result(id, JsonObject(emptyMap()))
    }

    private fun updateModelContext(id: JsonPrimitive, params: JsonObject): String {
        val path =
            policy.paths[KEY_MODEL_CONTEXT]
                ?: return error(id, ERROR_REFUSED, "modelContext is not bound")
        val value =
            params["structuredContent"]?.takeIf { it !is JsonNull }
                ?: params["content"]
                ?: return error(id, ERROR_PARSE_PARAMS, "Nothing to store")
        if (host.read(path) != value && !appWrite(path, value)) {
            return error(id, ERROR_REFUSED, "The write was refused")
        }
        return result(id, JsonObject(emptyMap()))
    }

    private fun functionCall(id: JsonPrimitive, params: JsonObject): String {
        val call =
            (params["call"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                ?: return error(id, ERROR_PARSE_PARAMS, "function-call needs a string call")
        val schema =
            policy.allowedFunctions[call]
                ?: return error(id, ERROR_NOT_FOUND, "Function not allowed")
        if (schema.isNotEmpty()) {
            return error(id, ERROR_REFUSED, "Only functions listed with an empty schema can run")
        }
        val function: ExpressionFunction =
            ExpressionFunctions.DEFAULT[call]?.takeIf { call in PURE_FUNCTIONS }
                ?: return error(id, ERROR_NOT_FOUND, "Function not available")
        val args =
            when (val raw = params["args"]) {
                null,
                JsonNull -> JsonObject(emptyMap())
                is JsonObject -> raw
                else -> return error(id, ERROR_PARSE_PARAMS, "args must be an object")
            }
        val value =
            try {
                function.invoke(
                    args,
                    EvalContext(resolvePath = { null }, regexBudget = host.regexBudget),
                )
            } catch (_: Exception) {
                return error(id, ERROR_PARSE_PARAMS, "The function refused its arguments")
            }
        return result(
            id,
            buildJsonObject {
                put("status", "success")
                put("result", value)
            },
        )
    }

    private fun handleNotification(method: String, params: JsonObject) {
        when (method) {
            "ui/notifications/initialized" -> {
                if (initialized) return
                initialized = true
                pushValues(policy.paths.mapValues { (_, path) -> host.read(path) })
            }
            "ui/notifications/data-model-change" -> dataModelChange(params)
            "ui/notifications/size-changed" -> sizeChanged(params)
            "notifications/message" -> {
                if (!logs.tryAcquire()) return
                val data = params["data"]
                val shown =
                    (data as? JsonPrimitive)?.takeIf { it.isString }?.content ?: data.toString()
                SduiDiagnostics.report("AnySDUI: MCP app log: ${shown.take(256)}")
            }
            else -> {}
        }
    }

    private fun dataModelChange(params: JsonObject) {
        val key = (params["key"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return
        val root = policy.paths[key] ?: return
        val subpath =
            when (val raw = params["subpath"]) {
                null,
                JsonNull -> ""
                is JsonPrimitive -> raw.takeIf { it.isString }?.content ?: return
                else -> return
            }
        if (subpath.isNotEmpty() && !validSubpath(subpath)) return
        val value = params["value"] ?: return
        val path = root + subpath
        if (host.read(path) == value) return
        if (appWrite(path, value) && subpath.isEmpty()) lastAppWrite[key] = value
    }

    /**
     * Writes for the app, within its budget: at most [MAX_APP_WRITE_BYTES_TOTAL] encoded bytes over
     * the placement's life and [MAX_APP_WRITE_BYTES_PER_SECOND] in one second. A refused write
     * changes nothing. A write the host refuses still counts, so refused floods run out too.
     */
    private fun appWrite(path: String, value: JsonElement): Boolean {
        if (value !is JsonNull && padsList(path)) return false
        val size = encodedBytes(value, stopAbove = MAX_APP_WRITE_BYTES_TOTAL)
        if (writtenTotal + size > MAX_APP_WRITE_BYTES_TOTAL) return false
        if (!writtenPerSecond.tryAdd(size)) return false
        writtenTotal += size
        return host.write(path, value)
    }

    private fun sizeChanged(params: JsonObject) {
        val width = (params["width"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
        val height = (params["height"] as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
        val w = width?.coerceIn(MIN_WIDTH, MAX_WIDTH)?.toInt()
        val h = height?.coerceIn(MIN_HEIGHT, MAX_HEIGHT)?.toInt()
        if (w == null && h == null) return
        fun moved(new: Int?, old: Int?): Boolean =
            new != null && (old == null || abs(new - old) >= MIN_DELTA)
        if (!moved(w, lastWidth) && !moved(h, lastHeight)) return
        val now = nowMs()
        val last = lastResizeAt
        if (last != null && now - last < RESIZE_INTERVAL_MS) return
        lastResizeAt = now
        if (w != null) lastWidth = w
        if (h != null) lastHeight = h
        host.resize(w, h)
    }

    /**
     * Builds the notification that tells the app a bound value changed, or null when there is
     * nothing to send.
     *
     * Null before `ui/notifications/initialized`, for [KEY_MODEL_CONTEXT], for a null [value], for
     * a [KEY_TOOL_INPUT] value that is not an object, and when [value] equals the one the app wrote
     * last without a subpath (that entry is then forgotten, so the next distinct value is sent).
     * `toolInput` becomes `ui/notifications/tool-input`, `toolResult` a `CallToolResult` in
     * `ui/notifications/tool-result` (text content, plus `structuredContent` for an object), and
     * any other key `ui/notifications/data-model-update`.
     */
    fun push(key: String, value: JsonElement?): String? {
        if (!initialized || key == KEY_MODEL_CONTEXT || value == null) return null
        if (lastAppWrite[key] == value) {
            lastAppWrite.remove(key)
            return null
        }
        return when (key) {
            KEY_TOOL_INPUT -> {
                if (value !is JsonObject) return null
                notification(
                    "ui/notifications/tool-input",
                    buildJsonObject { put("arguments", value) },
                )
            }
            KEY_TOOL_RESULT ->
                notification(
                    "ui/notifications/tool-result",
                    buildJsonObject {
                        val text =
                            (value as? JsonPrimitive)?.takeIf { it.isString }?.content
                                ?: value.toString()
                        put(
                            "content",
                            JsonArray(
                                listOf(
                                    buildJsonObject {
                                        put("type", "text")
                                        put("text", text)
                                    }
                                )
                            ),
                        )
                        if (value is JsonObject) put("structuredContent", value)
                    },
                )
            else ->
                notification(
                    "ui/notifications/data-model-update",
                    buildJsonObject {
                        put("key", key)
                        put("value", value)
                    },
                )
        }
    }

    /**
     * Sends the values of the bound paths that changed since the last call, through [send].
     *
     * [values] maps each `data.paths` key to its current value. A value that is the same object as
     * the last one sent is skipped without being read; the others are measured with [encodedBytes]
     * against [MAX_PUSH_BYTES] shared by the whole call, and one that does not fit is skipped, with
     * one diagnostic per bridge. Does nothing before `initialized`.
     */
    fun pushValues(values: Map<String, JsonElement?>) {
        if (!initialized) return
        var remaining = MAX_PUSH_BYTES
        for ((key, value) in values) {
            if (key == KEY_MODEL_CONTEXT) continue
            if (value == null) {
                lastPushed.remove(key)
                continue
            }
            if (lastPushed[key] === value) continue
            val size = encodedBytes(value, stopAbove = remaining)
            if (size > remaining) {
                if (!overBudgetReported) {
                    overBudgetReported = true
                    SduiDiagnostics.report(
                        "AnySDUI: McpApp did not send a bound value over the $MAX_PUSH_BYTES-byte budget for one change."
                    )
                }
                continue
            }
            remaining -= size
            lastPushed[key] = value
            push(key, value)?.let { send?.invoke(it) }
        }
    }

    /**
     * Whether a write to [path] would pad a list with nulls: a segment that is an index above the
     * size of the list it falls in, or a number above 0 where no container exists yet (the data
     * model would create a list for it). An index equal to the size appends and is allowed.
     */
    private fun padsList(path: String): Boolean {
        val segments = path.split("/").drop(1)
        var prefix = ""
        for (segment in segments) {
            val index =
                segment.takeIf { s -> s.isNotEmpty() && s.all { it in '0'..'9' } }?.toLongOrNull()
            if (index != null && index > 0) {
                when (val container = host.read(prefix)) {
                    is JsonArray -> if (index > container.size) return true
                    is JsonObject -> {}
                    else -> return true
                }
            }
            prefix += "/$segment"
        }
        return false
    }

    private fun hasForbiddenKey(element: JsonElement): Boolean =
        when (element) {
            is JsonObject ->
                element.any { (key, value) -> key in FORBIDDEN_KEYS || hasForbiddenKey(value) }
            is JsonArray -> element.any { hasForbiddenKey(it) }
            else -> false
        }

    private fun validSubpath(subpath: String): Boolean =
        subpath.length <= MAX_PATH_CHARS &&
            subpath.startsWith("/") &&
            subpath.split("/").none { it == "@index" }

    private fun notification(method: String, params: JsonObject): String = buildJsonObject {
        put("jsonrpc", "2.0")
        put("method", method)
        put("params", params)
    }
        .toString()

    private fun result(id: JsonPrimitive, result: JsonElement): String = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put("result", result)
    }
        .toString()

    private fun error(id: JsonPrimitive, code: Int, message: String): String = buildJsonObject {
        put("jsonrpc", "2.0")
        put("id", id)
        put(
            "error",
            buildJsonObject {
                put("code", code)
                put("message", message)
            },
        )
    }
        .toString()

    private companion object {
        const val MIN_WIDTH = 200.0
        const val MAX_WIDTH = 3000.0
        const val MIN_HEIGHT = 100.0
        const val MAX_HEIGHT = 2000.0
        const val MIN_DELTA = 5
        const val RESIZE_INTERVAL_MS = 100L
    }
}
