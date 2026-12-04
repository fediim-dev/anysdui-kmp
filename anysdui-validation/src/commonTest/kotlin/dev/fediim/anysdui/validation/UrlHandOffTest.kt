package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** #520: which URLs `openUrl` may hand off, and the host it shows for them. */
class UrlHandOffTest {

    @Test
    fun acceptsAbsoluteHttpAndHttpsUrlsAndShowsTheLowerCaseHost() {
        assertEquals("a.example", urlHandOffHost("https://a.example/x"))
        assertEquals("a.example", urlHandOffHost("HTTP://A.example"))
        assertEquals("a.example:8443", urlHandOffHost("https://a.example:8443/x?q#f"))
        assertEquals("a.example", urlHandOffHost("https://a.example?q=1"))
        assertEquals("a.example:65535", urlHandOffHost("http://a.example:65535"))
        assertEquals("127.0.0.1:8080", urlHandOffHost("http://127.0.0.1:8080/"))
        assertEquals("1.2.3.4", urlHandOffHost("https://1.2.3.4"))
        assertEquals("xn--80ak6aa92e.com", urlHandOffHost("https://xn--80ak6aa92e.com"))
        assertEquals("a1.b-2.example", urlHandOffHost("https://a1.b-2.example"))
    }

    @Test
    fun refusesEverythingElse() {
        val refused =
            listOf(
                "javascript:alert(1)",
                "file:///etc/passwd",
                "data:text/html,x",
                "mailto:a@example.com",
                "tel:+123",
                "/relative",
                "example.com",
                "//example.com",
                "https:/x",
                "https://",
                "ftp://a.example",
                "https://good.example@evil.example/",
                "https://good.example:pw@evil.example/",
                "https://a.example\\@evil.example",
                "https://a.example/a b",
                " https://a.example",
                "https://a.example\n",
                "https://a.example/\u0007",
                "https://a.example/\u202egpj.exe",
                "https://\u0430.example",
                "https://[::1]/",
                "https://a.example:0",
                "https://a.example:65536",
                "https://a.example:123456",
                "https://a.example:",
                "https://a.example:8a",
                "https://a_b.example",
                "https://" + "a".repeat(254),
                // Forms a browser rewrites to another address than the one shown.
                "http://2130706433",
                "http://0x7f.1",
                "http://0X7F000001",
                "http://017700000001",
                "http://1.1",
                "http://1.2.3",
                "http://127.0.0.01",
                "http://1.2.3.256",
                "http://a.example.123",
                "https://a..example",
                "https://a.example.",
                "https://.a.example",
                "https://-a.example",
                "https://a-.example",
                "https://a.example:080",
                "https://a.example/" + "x".repeat(8192),
            )
        for (url in refused) assertNull(urlHandOffHost(url), url)
        assertEquals("a".repeat(253), urlHandOffHost("https://" + "a".repeat(253)))
    }
}
