package dev.fediim.anysdui.compose.mcp

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The sandbox documents (plan #1209 T4): the CSP, the `allow` attribute and escaping. */
class SandboxDocumentTest {

    private fun csp(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun theDefaultPolicyIsSpecSection53() {
        assertEquals(
            "default-src 'self' 'unsafe-inline' 'unsafe-eval' data:; connect-src 'none'; form-action 'none';",
            cspContent(null),
        )
        assertEquals(cspContent(null), cspContent(csp("{}")))
    }

    @Test
    fun domainsThatCouldInjectAreDropped() {
        val bad =
            listOf(
                "https://a.com; script-src *",
                "https://a.com'",
                "https://a.com\"",
                "https://a .com",
                "http://a.com",
                "javascript:alert(1)",
                "data:text/html,x",
                "https://A.com",
                "https://a.com\n",
                "https://" + "a".repeat(MAX_CSP_ENTRY_CHARS) + ".com",
            )
        val list = bad.joinToString(",") { JsonPrimitive(it).toString() }
        val policy = cspContent(csp("""{"connectDomains":[$list]}"""))
        assertEquals(cspContent(null), policy)
    }

    @Test
    fun validDomainsLandInTheirDirective() {
        val policy =
            cspContent(
                csp(
                    """{"connectDomains":["https://api.example.com","https://*.cdn.example.com:8443"],
                    "resourceDomains":["https://static.example.com"],
                    "frameDomains":["https://embed.example.com"],
                    "baseUriDomains":["https://base.example.com"]}"""
                )
            )
        assertTrue("connect-src https://api.example.com https://*.cdn.example.com:8443;" in policy)
        assertFalse("connect-src 'none'" in policy)
        assertTrue(
            "script-src 'self' 'unsafe-inline' 'unsafe-eval' data: https://static.example.com" in
                policy
        )
        assertTrue(
            "img-src 'self' 'unsafe-inline' 'unsafe-eval' data: https://static.example.com" in
                policy
        )
        assertTrue("frame-src https://embed.example.com" in policy)
        assertTrue("base-uri https://base.example.com" in policy)
        assertTrue("form-action 'none'" in policy)
    }

    @Test
    fun permissionsDefaultToDenyAll() {
        assertEquals(
            "camera 'none'; microphone 'none'; geolocation 'none'; clipboard-read 'none'; clipboard-write 'none';",
            allowAttribute(null),
        )
        assertEquals(allowAttribute(null), allowAttribute(csp("{}")))
    }

    @Test
    fun grantedPermissionsLoseTheirNone() {
        assertEquals(
            "camera; microphone 'none'; geolocation 'none'; clipboard-read 'none'; clipboard-write 'none';",
            allowAttribute(csp("""{"camera":true}""")),
        )
        assertEquals(
            "camera 'none'; microphone 'none'; geolocation 'none'; clipboard-read 'none'; clipboard-write;",
            allowAttribute(csp("""{"clipboardWrite":true}""")),
        )
        assertEquals(
            "camera 'none'; microphone 'none'; geolocation; clipboard-read 'none'; clipboard-write 'none';",
            allowAttribute(csp("""{"geolocation":{"self":true},"camera":false}""")),
        )
    }

    @Test
    fun theTitleAndThePolicyAreEscapedInTheDocument() {
        val sandbox = buildSandbox("<p>app</p>", "\"><script>alert(1)</script>", null, null)
        assertTrue(
            sandbox.html.startsWith(
                "<!doctype html><html><head><meta http-equiv=\"Content-Security-Policy\" content=\""
            )
        )
        assertFalse("<script>alert(1)</script>" in sandbox.html)
        assertTrue("&quot;&gt;&lt;script&gt;alert(1)&lt;/script&gt;" in sandbox.html)
        assertTrue(sandbox.html.endsWith("<p>app</p>"))
        assertTrue(
            sandbox.html.indexOf("Content-Security-Policy") < sandbox.html.indexOf("<script>")
        )
        assertEquals(cspContent(null), sandbox.csp)
    }

    @Test
    fun urlEncodedContentIsDecodedAndMalformedContentIsRefused() {
        assertEquals("<b>hé</b>", decodeHtmlContent("url_encoded:%3Cb%3Eh%C3%A9%3C%2Fb%3E"))
        assertEquals("plain %41", decodeHtmlContent("plain %41"))
        assertEquals(null, decodeHtmlContent("url_encoded:%E0%A4%A"))
        assertEquals(null, decodeHtmlContent("url_encoded:%C3"))
        assertEquals(null, decodeHtmlContent("x".repeat(MAX_HTML_CHARS + 1)))
    }

    @Test
    fun theResourceReadyMessageCarriesTheFixedSandboxTokens() {
        val sandbox = buildSandbox("<p>a</p>", null, null, null)
        val message = Json.parseToJsonElement(resourceReadyMessage(sandbox, "T")).jsonObject
        val params = message.getValue("params").jsonObject
        assertEquals("allow-scripts", params.getValue("sandbox").jsonPrimitive.content)
        assertEquals(sandbox.html, params.getValue("html").jsonPrimitive.content)
    }
}
