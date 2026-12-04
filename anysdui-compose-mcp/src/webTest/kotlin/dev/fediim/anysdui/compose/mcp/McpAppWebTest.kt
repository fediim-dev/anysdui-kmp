package dev.fediim.anysdui.compose.mcp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.browser.document
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.w3c.dom.Element
import org.w3c.dom.HTMLIFrameElement

/**
 * #1209 T7 (AC3): the sandbox runs the fixture page in a real browser, through the production
 * `mountMcpSandbox`. Runs under `wasmJsBrowserTest` and `jsBrowserTest`.
 */
class McpAppWebTest {

    private class Mounted(
        val host: RecordingHost,
        val bridge: McpBridge,
        val mount: McpSandboxMount,
        val outer: HTMLIFrameElement,
        val sandbox: McpSandbox,
    )

    private val body: Element
        get() = document.body!!

    private fun mount(
        html: String,
        tool: String,
        sandbox: McpSandbox = buildSandbox(html, "Test app", null, null),
    ): Mounted {
        val host = RecordingHost()
        val policy = McpAppPolicy(setOf(tool), emptyMap(), emptyMap())
        val bridge = McpBridge(policy, host) { 0L }
        val before = body.lastElementChild
        val mount = mountMcpSandbox(sandbox, bridge, body, "Test app")
        val outer = body.lastElementChild as HTMLIFrameElement
        assertTrue(outer !== before)
        outer.style.setProperty("width", "300px")
        outer.style.setProperty("height", "200px")
        return Mounted(host, bridge, mount, outer, sandbox)
    }

    /** Runs [block] on a real clock with a 10 second limit; `runTest` alone skips delays. */
    private fun run(block: suspend () -> Unit) = runTest {
        withContext(Dispatchers.Default) { withTimeout(10_000) { block() } }
    }

    private suspend fun until(condition: () -> Boolean) {
        while (!condition()) delay(25)
    }

    private fun Mounted.dispatchedArguments(name: String): List<JsonObject> =
        host.dispatched.filter { it.first == name }.map { it.second }

    @Test
    fun theFixturePageRunsSandboxedAndOnlyAnAllowedToolDispatches() = run {
        val mounted = mount(FIXTURE_APP_HTML, "greet")
        try {
            until { mounted.dispatchedArguments("greet").size >= 3 }
            val greets = mounted.dispatchedArguments("greet")
            // ui/initialize was answered: the page reports it.
            assertTrue(greets.any { it["ready"]?.jsonPrimitive?.boolean == true }, "$greets")
            // The allowed tool dispatched with its arguments.
            assertTrue(greets.any { it["who"]?.jsonPrimitive?.content == "world" }, "$greets")
            // deleteAll was refused with -32601, and the page reports that code.
            assertTrue(greets.any { it["denied"]?.jsonPrimitive?.int == -32601 }, "$greets")
            assertTrue(mounted.host.dispatched.none { it.first == "deleteAll" })
        } finally {
            mounted.mount.dispose()
        }
    }

    @Test
    fun theAppSeesAnOpaqueOriginTheDefaultCspAndDeniedFeatures() = run {
        val mounted = mount(INTROSPECT_APP_HTML, "probe")
        try {
            until { mounted.dispatchedArguments("probe").isNotEmpty() }
            val report = mounted.dispatchedArguments("probe").first()
            assertEquals("null", report.getValue("origin").jsonPrimitive.content, "$report")
            assertEquals(DEFAULT_CSP, report.getValue("csp").jsonPrimitive.content, "$report")
            assertEquals("false", report.getValue("camera").jsonPrimitive.content, "$report")
            assertEquals("undefined", report.getValue("rtc").jsonPrimitive.content, "$report")
        } finally {
            mounted.mount.dispose()
        }
    }

    private suspend fun assertNavigationReachesNothing(sandbox: McpSandbox) {
        val mounted = mount(NAVIGATING_APP_HTML, "greet", sandbox)
        try {
            until { mounted.dispatchedArguments("greet").any { it.containsKey("phase") } }
            // Let the navigation finish, then push to the app and wait for anything it might say.
            delay(500)
            mounted.bridge.send?.invoke(
                """{"jsonrpc":"2.0","method":"ui/notifications/tool-input","params":{"arguments":{}}}"""
            )
            delay(500)
            val greets = mounted.dispatchedArguments("greet")
            assertTrue(greets.none { it["phase"]?.jsonPrimitive?.content == "second" }, "$greets")
            assertTrue(greets.none { it.containsKey("leak") }, "$greets")
        } finally {
            mounted.mount.dispose()
        }
    }

    @Test
    fun anAppThatNavigatesItselfAwayIsCutOffWhenTheProxyAllowsTheNavigation() = run {
        assertNavigationReachesNothing(
            buildSandbox(NAVIGATING_APP_HTML, null, null, null).let {
                McpSandbox(it.html, it.csp, it.allow, it.domains, frameSrc = "data:")
            }
        )
    }

    @Test
    fun anAppThatNavigatesItselfAwayIsBlockedByTheProxysFrameSrc() = run {
        assertNavigationReachesNothing(buildSandbox(NAVIGATING_APP_HTML, null, null, null))
    }

    @Test
    fun theCspBlocksAFetchToAnOutsideOrigin() = run {
        val mounted = mount(CSP_PROBE_HTML, "probe")
        try {
            until { mounted.dispatchedArguments("probe").isNotEmpty() }
            val report = mounted.dispatchedArguments("probe").first()
            val directive =
                (report["effective"] as? JsonPrimitive)?.content
                    ?: (report["violated"] as? JsonPrimitive)?.content
            assertTrue(directive.orEmpty().startsWith("connect-src"), "$report")
        } finally {
            mounted.mount.dispose()
        }
    }

    @Test
    fun aMessageFromAnotherWindowIsIgnored() = run {
        val mounted = mount(FIXTURE_APP_HTML, "greet")
        val rogue = document.createElement("iframe") as HTMLIFrameElement
        try {
            until { mounted.dispatchedArguments("greet").size >= 3 }
            val before = mounted.host.dispatched.size
            rogue.setAttribute(
                "srcdoc",
                "<script>parent.postMessage(JSON.stringify({jsonrpc:'2.0',id:9,method:'tools/call'," +
                    "params:{name:'greet',arguments:{rogue:true}}}),'*')</script>",
            )
            body.appendChild(rogue)
            delay(500)
            assertEquals(before, mounted.host.dispatched.size)
            assertTrue(mounted.dispatchedArguments("greet").none { it.containsKey("rogue") })
        } finally {
            rogue.parentElement?.removeChild(rogue)
            mounted.mount.dispose()
        }
    }

    @Test
    fun disposeRemovesBothIframesAndDetachesTheBridge() = run {
        val mounted = mount(FIXTURE_APP_HTML, "greet")
        until { mounted.dispatchedArguments("greet").isNotEmpty() }
        assertNotNull(mounted.bridge.send)
        mounted.mount.dispose()
        assertNull(mounted.outer.parentElement)
        assertNull(mounted.bridge.send)
        assertFalse(mounted.outer.isConnected)
        // The mount is unusable afterwards, and a second dispose is harmless.
        mounted.mount.place(0.0, 0.0, 10.0, 10.0)
        mounted.mount.dispose()
        val seen = mounted.host.dispatched.size
        delay(300)
        assertEquals(seen, mounted.host.dispatched.size)
    }
}
