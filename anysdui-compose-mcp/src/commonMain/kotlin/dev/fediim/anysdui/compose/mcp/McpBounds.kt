package dev.fediim.anysdui.compose.mcp

// The bounds of the MCP app bridge (plan #1209 I6). An app and the agent that sent its properties
// are both untrusted, so every size, count and rate is limited before the value is parsed, stored
// or sent on.

/** Most characters in one message from the app; checked before the bytes and before parsing. */
internal const val MAX_MESSAGE_CHARS = 65_536

/** Most UTF-8 bytes in one message from the app. */
internal const val MAX_MESSAGE_BYTES = 65_536

/** Most JSON arrays and objects open at once in a message from the app (spec §5.3). */
internal const val MAX_MESSAGE_DEPTH = 10

/** Most messages the bridge accepts from the app in one second. */
internal const val MAX_MESSAGES_PER_SECOND = 50

/** Most `tools/call` and `ui/message` requests the bridge dispatches in one second. */
internal const val MAX_DISPATCHES_PER_SECOND = 5

/** Most characters in `htmlContent`, after `url_encoded:` decoding. */
internal const val MAX_HTML_CHARS = 1_048_576

/** Most names in `allowedTools`. */
internal const val MAX_ALLOWED_TOOLS = 256

/** Most characters in one tool name: the A2A `maxActionNameChars`. */
internal const val MAX_TOOL_NAME_CHARS = 64

/** Most entries in `allowedFunctions`. */
internal const val MAX_ALLOWED_FUNCTIONS = 64

/** Most entries in `data.paths`. */
internal const val MAX_BOUND_PATHS = 32

/** Most characters in a bound path or in a `subpath` of `data-model-change`. */
internal const val MAX_PATH_CHARS = 1_024

/** Most entries in one `csp` domain list. */
internal const val MAX_CSP_ENTRIES = 32

/** Most characters in one `csp` domain. */
internal const val MAX_CSP_ENTRY_CHARS = 253

/** Most encoded bytes the bridge pushes to the app for one data-model change. */
internal const val MAX_PUSH_BYTES = 1_048_576L

/** Most encoded bytes one placement's app may write to the data model over its lifetime. */
internal const val MAX_APP_WRITE_BYTES_TOTAL = 4L * 1_048_576L

/** Most encoded bytes the app may write to the data model in one second. */
internal const val MAX_APP_WRITE_BYTES_PER_SECOND = 524_288L
