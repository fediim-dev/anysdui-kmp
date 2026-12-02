package dev.fediim.anysdui.compose.mcp

import dev.fediim.anysdui.validation.RegexStepBudget
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** The bridge's protocol logic (plan #1209 T3): no UI, runs on the JVM and in both browsers. */
class McpBridgeTest {

    private var now = 0L
    private val host = RecordingHost()
    private val sent = mutableListOf<String>()
    private val policy =
        McpAppPolicy(
            allowedTools = setOf("greet"),
            allowedFunctions =
                mapOf(
                    "formatNumber" to JsonObject(emptyMap()),
                    "regex" to JsonObject(emptyMap()),
                    "email" to JsonObject(emptyMap()),
                    "openUrl" to JsonObject(emptyMap()),
                    "setTheme" to JsonObject(emptyMap()),
                    "required" to buildJsonObject { put("type", "object") },
                ),
            paths =
                mapOf(
                    "toolInput" to "/in",
                    "toolResult" to "/out",
                    "modelContext" to "/ctx",
                    "score" to "/game/score",
                ),
        )
    private val bridge = McpBridge(policy, host) { now }.also { it.send = { text -> sent += text } }

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun request(id: Int, method: String, params: String = "{}"): String =
        """{"jsonrpc":"2.0","id":$id,"method":"$method","params":$params}"""

    private fun notification(method: String, params: String = "{}"): String =
        """{"jsonrpc":"2.0","method":"$method","params":$params}"""

    private fun errorCode(reply: String?): Int? = reply?.let {
        json(it)["error"]?.jsonObject?.get("code")?.jsonPrimitive?.int
    }

    private fun initialize() {
        assertNull(bridge.onMessage(notification("ui/notifications/initialized")))
        sent.clear()
    }

    @Test
    fun anAllowedToolDispatchesItsArgumentsLiterally() {
        val reply =
            bridge.onMessage(
                request(7, "tools/call", """{"name":"greet","arguments":{"at":{"@path":"/x"}}}""")
            )
        assertEquals(
            listOf("greet" to json("""{"at":{"@path":"/x"}}""")),
            host.dispatched,
        )
        val parsed = json(assertNotNull(reply))
        assertEquals(JsonPrimitive(7), parsed["id"])
        assertEquals(JsonArray(emptyList()), parsed["result"]!!.jsonObject["content"])
    }

    @Test
    fun aToolOutsideAllowedToolsIsRefusedAndNothingIsDispatched() {
        val reply =
            bridge.onMessage(request(1, "tools/call", """{"name":"deleteAll","arguments":{}}"""))
        assertEquals(-32601, errorCode(reply))
        assertTrue(host.dispatched.isEmpty())
    }

    @Test
    fun unknownRequestsGetMethodNotFoundAndUnknownNotificationsNoReply() {
        assertEquals(-32601, errorCode(bridge.onMessage(request(2, "resources/list"))))
        assertNull(bridge.onMessage(notification("something/else")))
        assertTrue(host.dispatched.isEmpty() && host.writes.isEmpty())
    }

    @Test
    fun initializeAnswersAndInitializedHasNoReplyButStartsPushes() {
        host.data["/out"] = JsonPrimitive("hello")
        val reply = json(assertNotNull(bridge.onMessage(request(1, "ui/initialize"))))
        assertEquals(
            "2026-01-26",
            reply["result"]!!.jsonObject["protocolVersion"]!!.jsonPrimitive.content,
        )
        assertTrue(sent.isEmpty())
        assertNull(bridge.onMessage(notification("ui/notifications/initialized")))
        assertEquals(1, sent.size)
        assertEquals(
            "ui/notifications/tool-result",
            json(sent[0])["method"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun displayModeIsInline() {
        val reply = json(assertNotNull(bridge.onMessage(request(3, "ui/request-display-mode"))))
        assertEquals("inline", reply["result"]!!.jsonObject["mode"]!!.jsonPrimitive.content)
    }

    @Test
    fun messagesOverTheBoundsAreDropped() {
        val big =
            request(
                1,
                "tools/call",
                """{"name":"greet","arguments":{"a":"${"x".repeat(70_000)}"}}""",
            )
        assertNull(bridge.onMessage(big))
        // 25,000 characters of 3 bytes each: under the character bound, over the byte bound.
        val multibyte =
            request(
                2,
                "tools/call",
                """{"name":"greet","arguments":{"a":"${"€".repeat(25_000)}"}}""",
            )
        assertTrue(multibyte.length < MAX_MESSAGE_CHARS)
        assertNull(bridge.onMessage(multibyte))
        // Depth 11: the envelope, params and nine more.
        val deep =
            request(
                3,
                "tools/call",
                """{"name":"greet","arguments":${"[".repeat(9)}${"]".repeat(9)}}""",
            )
        assertNull(bridge.onMessage(deep))
        val proto =
            request(
                4,
                "tools/call",
                """{"name":"greet","arguments":{"a":{"b":{"c":{"__proto__":{"x":1}}}}}}""",
            )
        assertNull(bridge.onMessage(proto))
        assertTrue(host.dispatched.isEmpty())
        // The same messages without the fault go through.
        assertNotNull(
            bridge.onMessage(
                request(5, "tools/call", """{"name":"greet","arguments":{"a":{"b":1}}}""")
            )
        )
        assertEquals(1, host.dispatched.size)
    }

    @Test
    fun theFiftyFirstMessageInOneSecondIsDropped() {
        repeat(50) { assertNotNull(bridge.onMessage(request(it, "ui/request-display-mode"))) }
        assertNull(bridge.onMessage(request(51, "ui/request-display-mode")))
        now += 1000
        assertNotNull(bridge.onMessage(request(52, "ui/request-display-mode")))
    }

    @Test
    fun theSixthToolCallInOneSecondErrors() {
        repeat(5) {
            now += 100
            assertNotNull(bridge.onMessage(request(it, "tools/call", """{"name":"greet"}""")))
        }
        now += 100
        assertEquals(
            -32000,
            errorCode(bridge.onMessage(request(6, "tools/call", """{"name":"greet"}"""))),
        )
        assertEquals(5, host.dispatched.size)
    }

    @Test
    fun dataModelChangeWritesTheBoundPathPlusSubpath() {
        bridge.onMessage(
            notification("ui/notifications/data-model-change", """{"key":"score","value":5}""")
        )
        bridge.onMessage(
            notification(
                "ui/notifications/data-model-change",
                """{"key":"score","subpath":"/best","value":9}""",
            )
        )
        assertEquals(
            listOf<Pair<String, JsonElement>>(
                "/game/score" to JsonPrimitive(5),
                "/game/score/best" to JsonPrimitive(9),
            ),
            host.writes,
        )
    }

    @Test
    fun unknownKeysBadSubpathsIndexAndEqualValuesWriteNothing() {
        fun change(params: String) =
            bridge.onMessage(notification("ui/notifications/data-model-change", params))
        change("""{"key":"nope","value":1}""")
        change("""{"key":"score","subpath":"best","value":1}""")
        change("""{"key":"score","subpath":"/@index","value":1}""")
        change("""{"key":"score","subpath":"/a/@index/b","value":1}""")
        change("""{"key":"score","subpath":"/${"p".repeat(MAX_PATH_CHARS)}","value":1}""")
        change("""{"key":"score","subpath":7,"value":1}""")
        assertTrue(host.writes.isEmpty())
        host.data["/game/score"] = JsonPrimitive(5)
        change("""{"key":"score","value":5}""")
        assertTrue(host.writes.isEmpty())
    }

    @Test
    fun updateModelContextWritesStructuredContentElseContent() {
        bridge.onMessage(
            request(1, "ui/update-model-context", """{"structuredContent":{"a":1},"content":"x"}""")
        )
        bridge.onMessage(request(2, "ui/update-model-context", """{"content":"only"}"""))
        assertEquals(
            listOf<Pair<String, JsonElement>>(
                "/ctx" to json("""{"a":1}"""),
                "/ctx" to JsonPrimitive("only"),
            ),
            host.writes,
        )
    }

    @Test
    fun nothingIsPushedBeforeInitialized() {
        assertNull(bridge.push("toolInput", json("""{"a":1}""")))
        bridge.pushValues(mapOf("toolInput" to json("""{"a":1}""")))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun boundValuesMapToTheirNotifications() {
        initialize()
        val input = json(assertNotNull(bridge.push("toolInput", json("""{"a":1}"""))))
        assertEquals("ui/notifications/tool-input", input["method"]!!.jsonPrimitive.content)
        assertEquals(json("""{"a":1}"""), input["params"]!!.jsonObject["arguments"])

        val objectResult = json(assertNotNull(bridge.push("toolResult", json("""{"n":2}"""))))
        val objectParams = objectResult["params"]!!.jsonObject
        assertEquals("ui/notifications/tool-result", objectResult["method"]!!.jsonPrimitive.content)
        assertEquals(json("""{"n":2}"""), objectParams["structuredContent"])
        assertEquals(1, (objectParams["content"] as JsonArray).size)

        val stringResult = json(assertNotNull(bridge.push("toolResult", JsonPrimitive("hi"))))
        val stringParams = stringResult["params"]!!.jsonObject
        assertNull(stringParams["structuredContent"])
        assertEquals(
            "hi",
            (stringParams["content"] as JsonArray)[0].jsonObject["text"]!!.jsonPrimitive.content,
        )

        val custom = json(assertNotNull(bridge.push("score", JsonPrimitive(3))))
        assertEquals("ui/notifications/data-model-update", custom["method"]!!.jsonPrimitive.content)
        assertEquals("score", custom["params"]!!.jsonObject["key"]!!.jsonPrimitive.content)
        assertEquals(JsonPrimitive(3), custom["params"]!!.jsonObject["value"])

        assertNull(bridge.push("modelContext", JsonPrimitive("never")))
    }

    @Test
    fun anEchoOfTheAppsOwnWriteIsNotPushedButTheNextDistinctValueIs() {
        initialize()
        bridge.onMessage(
            notification("ui/notifications/data-model-change", """{"key":"score","value":5}""")
        )
        assertNull(bridge.push("score", JsonPrimitive(5)))
        assertNotNull(bridge.push("score", JsonPrimitive(6)))
        // The entry was cleared by the echo, so a repeat of 5 is now a real change.
        assertNotNull(bridge.push("score", JsonPrimitive(5)))
    }

    @Test
    fun aSubpathWriteIsNotSuppressedAsAnEcho() {
        initialize()
        bridge.onMessage(
            notification(
                "ui/notifications/data-model-change",
                """{"key":"score","subpath":"/a","value":5}""",
            )
        )
        assertNotNull(bridge.push("score", JsonPrimitive(5)))
    }

    @Test
    fun pushValuesSkipsTheSameObjectAndStaysInBudget() {
        initialize()
        val value = json("""{"a":1}""")
        bridge.pushValues(mapOf("score" to value))
        bridge.pushValues(mapOf("score" to value))
        assertEquals(1, sent.size)
        sent.clear()
        val huge = JsonPrimitive("x".repeat((MAX_PUSH_BYTES + 10).toInt()))
        val diagnostics = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
        try {
            bridge.pushValues(mapOf("score" to huge, "toolResult" to JsonPrimitive("small")))
        } finally {
            SduiDiagnostics.handler = original
        }
        assertEquals(1, sent.size)
        assertTrue(sent[0].contains("tool-result"))
        assertEquals(1, diagnostics.size)
    }

    @Test
    fun functionCallRunsOnlyAListedPureFunctionWithAnEmptySchema() {
        fun call(name: String, args: String = "{}") =
            bridge.onMessage(
                request(1, "ui/requests/function-call", """{"call":"$name","args":$args}""")
            )
        assertEquals(-32601, errorCode(call("unlisted")))
        assertNotNull(errorCode(call("required")))
        assertNotNull(errorCode(call("openUrl", """{"url":"https://example.com"}""")))
        assertNotNull(errorCode(call("setTheme")))
        val ok = json(assertNotNull(call("formatNumber", """{"value":1234.5}""")))
        assertEquals("success", ok["result"]!!.jsonObject["status"]!!.jsonPrimitive.content)
        assertNotNull(ok["result"]!!.jsonObject["result"])
    }

    // #1575: `regex` returns the ValidationResult `{"valid": …}`, also to an MCP app.
    @Test
    fun functionCallOfRegexReturnsAValidationResult() {
        val ok =
            json(
                assertNotNull(
                    bridge.onMessage(
                        request(
                            1,
                            "ui/requests/function-call",
                            """{"call":"regex","args":{"value":"abc","pattern":"b"}}""",
                        )
                    )
                )
            )
        val result = ok["result"]!!.jsonObject
        assertEquals("success", result["status"]!!.jsonPrimitive.content)
        assertEquals("""{"valid":true}""", result["result"].toString())
    }

    // #1590: `email` returns the ValidationResult `{"valid": …}`, also to an MCP app.
    @Test
    fun functionCallOfEmailReturnsAValidationResult() {
        fun result(value: String): String {
            val ok =
                json(
                    assertNotNull(
                        bridge.onMessage(
                            request(
                                1,
                                "ui/requests/function-call",
                                """{"call":"email","args":{"value":"$value"}}""",
                            )
                        )
                    )
                )
            return ok["result"]!!.jsonObject["result"].toString()
        }
        assertEquals("""{"valid":true}""", result("a@b.co"))
        assertEquals("""{"valid":false}""", result("nope"))
    }

    // #1592: the bridge pays regex work from its own bucket and fails closed once it is spent.
    @Test
    fun functionCallOfRegexFailsClosedOnASpentBudget() {
        host.regexBudget = RegexStepBudget(burst = 10, stepsPerSecond = 1)
        host.regexBudget.spend(Int.MAX_VALUE)
        val response =
            bridge.onMessage(
                request(
                    1,
                    "ui/requests/function-call",
                    """{"call":"regex","args":{"value":"abc","pattern":"b"}}""",
                )
            )
        assertNotNull(errorCode(response))
    }

    // #1592: a rebuilt bridge, or a second app view on the same host, draws on the host's bucket.
    @Test
    fun aRebuiltBridgeAndASecondViewShareTheHostBucket() {
        host.regexBudget = RegexStepBudget(burst = 1 shl 20, stepsPerSecond = 1)
        val first =
            request(
                1,
                "ui/requests/function-call",
                """{"call":"regex","args":{"value":"abc","pattern":"b"}}""",
            )
        assertNull(errorCode(bridge.onMessage(first)))
        val spent = (1 shl 20) - host.regexBudget.available()
        assertTrue(spent > 0, "the host bucket paid")
        host.regexBudget.spend(Int.MAX_VALUE)
        val rebuilt = McpBridge(policy, host) { now }
        assertNotNull(errorCode(rebuilt.onMessage(first)), "a new bridge starts with no new burst")
    }

    @Test
    fun openLinkErrors() {
        assertNotNull(
            errorCode(
                bridge.onMessage(request(1, "ui/open-link", """{"url":"https://example.com"}"""))
            )
        )
    }

    @Test
    fun uiMessageDispatchesRoleAndContent() {
        bridge.onMessage(
            request(1, "ui/message", """{"role":"user","content":{"type":"text","text":"hi"}}""")
        )
        assertEquals("ui/message", host.dispatched.single().first)
        assertEquals(setOf("role", "content"), host.dispatched.single().second.keys)
    }

    @Test
    fun sizeChangesAreClampedThresholdedAndThrottled() {
        fun resize(w: Int, h: Int) =
            bridge.onMessage(
                notification("ui/notifications/size-changed", """{"width":$w,"height":$h}""")
            )
        resize(10, 50_000)
        assertEquals(listOf<Pair<Int?, Int?>>(200 to 2000), host.resizes)
        now += 200
        resize(203, 1999)
        assertEquals(1, host.resizes.size)
        now += 50
        resize(400, 1000)
        assertEquals(2, host.resizes.size)
        now += 50
        resize(600, 1500)
        assertEquals(2, host.resizes.size)
        now += 60
        resize(600, 1500)
        assertEquals(
            listOf<Pair<Int?, Int?>>(200 to 2000, 400 to 1000, 600 to 1500),
            host.resizes,
        )
    }

    @Test
    fun aMessageAtDepthTenIsAcceptedAndOneAtElevenIsNot() {
        // Envelope, params and arguments are three levels; seven arrays make ten.
        val ten =
            request(
                1,
                "tools/call",
                """{"name":"greet","arguments":{"a":${"[".repeat(7)}${"]".repeat(7)}}}""",
            )
        assertNotNull(bridge.onMessage(ten))
        val eleven =
            request(
                2,
                "tools/call",
                """{"name":"greet","arguments":{"a":${"[".repeat(8)}${"]".repeat(8)}}}""",
            )
        assertNull(bridge.onMessage(eleven))
        assertEquals(1, host.dispatched.size)
    }

    @Test
    fun everyMessageCountsAgainstTheRateBeforeAnyScan() {
        val deep =
            request(
                1,
                "tools/call",
                """{"name":"greet","arguments":${"[".repeat(9)}${"]".repeat(9)}}""",
            )
        repeat(MAX_MESSAGES_PER_SECOND) { assertNull(bridge.onMessage(deep)) }
        assertEquals(MAX_MESSAGES_PER_SECOND, bridge.scanned)
        // Past the rate the message is dropped before the byte scan, the depth scan and the parse.
        assertNull(bridge.onMessage(deep))
        assertNull(bridge.onMessage("x".repeat(MAX_MESSAGE_CHARS)))
        assertEquals(MAX_MESSAGES_PER_SECOND, bridge.scanned)
        // Over the length bound a message is dropped before it is even counted.
        now += 1000
        assertNull(bridge.onMessage("x".repeat(MAX_MESSAGE_CHARS + 1)))
        assertEquals(MAX_MESSAGES_PER_SECOND, bridge.scanned)
    }

    private fun bigWrite(index: Int): String =
        notification(
            "ui/notifications/data-model-change",
            """{"key":"score","subpath":"/k$index","value":"${"v".repeat(60_000)}"}""",
        )

    @Test
    fun theAppsWritesPerSecondAreBounded() {
        repeat(40) { bridge.onMessage(bigWrite(it)) }
        val bytes = host.writes.sumOf { (_, value) -> (value as JsonPrimitive).content.length + 2L }
        assertTrue(bytes <= MAX_APP_WRITE_BYTES_PER_SECOND, "$bytes bytes in one second")
        assertTrue(host.writes.isNotEmpty())
    }

    @Test
    fun theAppsWritesOverItsLifeAreBoundedByTheCeiling() {
        // 1,000 distinct subpaths, one second apart so the rate never bites; the ceiling does.
        repeat(1_000) {
            now += 1000
            bridge.onMessage(bigWrite(it))
        }
        val bytes = host.writes.sumOf { (_, value) -> (value as JsonPrimitive).content.length + 2L }
        assertTrue(bytes <= MAX_APP_WRITE_BYTES_TOTAL, "$bytes bytes written")
        assertTrue(bytes > MAX_APP_WRITE_BYTES_TOTAL - 70_000, "the ceiling was reached: $bytes")
        val before = host.writes.size
        now += 1000
        bridge.onMessage(bigWrite(5_000))
        assertEquals(before, host.writes.size)
    }
}
