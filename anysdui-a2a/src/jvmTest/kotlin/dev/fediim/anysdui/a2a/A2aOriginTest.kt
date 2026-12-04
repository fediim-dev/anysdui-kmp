package dev.fediim.anysdui.a2a

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class A2aOriginTest {

    private fun rejected(raw: String, allowLoopback: Boolean = false): A2aErrorKind =
        assertFailsWith<A2aException>(raw) { parseAgentUrl(raw, allowLoopback) }.error.kind

    @Test
    fun acceptsHttpsNamesAndCanonicalAddresses() {
        assertEquals(
            "agent.example.com",
            parseAgentUrl("https://Agent.Example.com", false).host.lowercase(),
        )
        assertEquals(8443, parseAgentUrl("https://203.0.113.9:8443/a2a", false).port)
    }

    @Test
    fun rejectsEachSection81Form() {
        val forms =
            listOf(
                "https://user@agent.example.com",
                "https://user:pw@agent.example.com",
                "https://agent.example.com.",
                "https://agent%2eexample.com",
                "https://2130706433",
                "https://0x7f.0.0.1",
                "https://127.1",
                "https://010.0.0.1",
                "https://256.0.0.1",
                "https://\u00e4gent.example.com",
                "https://agent.example.com\\@evil.example",
                "https://agent.example.com/\u0000",
                "https://agent.example.com x",
                "ftp://agent.example.com",
                "https://",
            )
        for (form in forms) assertEquals(A2aErrorKind.INVALID_ORIGIN, rejected(form), form)
    }

    @Test
    fun httpIsRefusedOffLoopbackEvenWithTheFlag() {
        assertEquals(A2aErrorKind.INSECURE_TRANSPORT, rejected("http://agent.example.com"))
        assertEquals(
            A2aErrorKind.INSECURE_TRANSPORT,
            rejected("http://agent.example.com", allowLoopback = true),
        )
    }

    @Test
    fun loopbackHttpNeedsTheFlagAndOnlyTheSection81Set() {
        for (host in listOf("localhost:8080", "127.0.0.5", "[::1]:8080")) {
            assertEquals(
                A2aErrorKind.INSECURE_TRANSPORT,
                rejected("http://$host"),
                "flag off: $host",
            )
            parseAgentUrl("http://$host", allowInsecureLoopback = true)
        }
        for (host in listOf("10.0.2.2", "a.localhost", "192.168.1.2")) {
            assertEquals(
                A2aErrorKind.INSECURE_TRANSPORT,
                rejected("http://$host", allowLoopback = true),
                host,
            )
        }
    }

    @Test
    fun sameOriginComparesSchemeHostAndEffectivePort() {
        fun url(raw: String) = parseAgentUrl(raw, allowInsecureLoopback = true)
        assertTrue(sameOrigin(url("https://a.example.com:443/rpc"), url("https://A.example.com")))
        assertFalse(sameOrigin(url("https://a.example.com:8443"), url("https://a.example.com")))
        assertFalse(sameOrigin(url("https://b.example.com"), url("https://a.example.com")))
        assertFalse(sameOrigin(url("http://localhost:443"), url("https://localhost:443")))
    }
}
