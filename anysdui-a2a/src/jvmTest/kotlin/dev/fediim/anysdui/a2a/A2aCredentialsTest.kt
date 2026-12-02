package dev.fediim.anysdui.a2a

import dev.fediim.anysdui.a2a.model.A2aJson
import dev.fediim.anysdui.a2a.model.AgentCardV03
import dev.fediim.anysdui.a2a.model.AgentCardV10
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** T1 (card to scheme mapping) and T2 (`A2aAuth`) of #347, without a network. */
class A2aCredentialsTest {

    private val bearer = A2aAuthScheme.Bearer("bearer")
    private val byok = A2aAuthScheme.ApiKey("byok", "X-AnySDUI-Writer-Key")

    private fun v10(schemes: String, requirements: String): AgentCardV10 =
        A2aJson.decodeFromString(
            AgentCardV10.serializer(),
            bearerCardV10("http://x/rpc", schemes = schemes, requirements = requirements),
        )

    private fun v03(schemes: String, security: String): AgentCardV03 =
        A2aJson.decodeFromString(
            AgentCardV03.serializer(),
            securedCardV03("http://x/rpc", schemes, security),
        )

    private fun apiKey10(location: String, name: String) =
        """{"s":{"apiKeySecurityScheme":{"location":"$location","name":"$name"}}}"""

    private val oneS = """[{"schemes":{"s":{}}}]"""

    private fun mapped10(schemes: String) = cardRequirements(v10(schemes, oneS))

    @Test
    fun recordedBearerCardMapsToBearerAndBearerPlusApiKey() {
        val card =
            A2aJson.decodeFromString(AgentCardV10.serializer(), bearerCardV10("http://x/rpc"))
        assertEquals(listOf(listOf(bearer), listOf(bearer, byok)), cardRequirements(card))
    }

    @Test
    fun oauth2AndOidcMapToBearer() {
        val oauth = """{"s":{"oauth2SecurityScheme":{"flows":{}}}}"""
        val oidc = """{"s":{"openIdConnectSecurityScheme":{"openIdConnectUrl":"https://i/"}}}"""
        assertEquals(listOf(listOf(A2aAuthScheme.Bearer("s"))), mapped10(oauth))
        assertEquals(listOf(listOf(A2aAuthScheme.Bearer("s"))), mapped10(oidc))
        val http = """{"s":{"httpAuthSecurityScheme":{"scheme":"BeArEr"}}}"""
        assertEquals(listOf(listOf(A2aAuthScheme.Bearer("s"))), mapped10(http))
    }

    @Test
    fun unusableSchemesMapToNull() {
        val unusable =
            listOf(
                """{"s":{"httpAuthSecurityScheme":{"scheme":"basic"}}}""",
                """{"s":{"mtlsSecurityScheme":{}}}""",
                apiKey10("query", "key"),
                apiKey10("cookie", "key"),
                """{"other":{"httpAuthSecurityScheme":{"scheme":"bearer"}}}""",
                """{"s":{"httpAuthSecurityScheme":{"scheme":"bearer"},"mtlsSecurityScheme":{}}}""",
                apiKey10("header", "Bad Name"),
                apiKey10("header", "a:b"),
                apiKey10("header", ""),
            )
        for (schemes in unusable) assertEquals(listOf(null), mapped10(schemes), schemes)
    }

    @Test
    fun reservedAndUnsafeHeaderNamesAreUnusableButOtherNamesPass() {
        val reserved =
            listOf(
                "host",
                "A2A-Version",
                "authorization",
                "AUTHORIZATION",
                "Content-Type",
                "content-length",
                "Accept",
                "Cookie",
                "A2A-Extensions",
                "X-A2A-Extensions",
                "Transfer-Encoding",
                "Upgrade",
                "Proxy-Authorization",
                "Connection",
                "cOnNeCtIoN",
                "TE",
                "Keep-Alive",
                "Trailer",
                "Expect",
                "Proxy-Connection",
                "Origin",
                "Referer",
            )
        for (name in reserved) {
            assertEquals(listOf(null), mapped10(apiKey10("header", name)), name)
        }
        assertEquals(
            listOf(listOf(A2aAuthScheme.ApiKey("s", "X-Api-Key"))),
            mapped10(apiKey10("header", "X-Api-Key")),
        )
    }

    @Test
    fun twoSchemesSendingTheSameHeaderAreUnusable() {
        val two =
            """{"a":{"httpAuthSecurityScheme":{"scheme":"bearer"}},"b":{"oauth2SecurityScheme":{"flows":{}}}}"""
        assertEquals(
            listOf(null),
            cardRequirements(v10(two, """[{"schemes":{"a":{},"b":{}}}]""")),
        )
        val keys =
            """{"a":{"apiKeySecurityScheme":{"location":"header","name":"X-K"}},"b":{"apiKeySecurityScheme":{"location":"header","name":"x-k"}}}"""
        assertEquals(listOf(null), cardRequirements(v10(keys, """[{"schemes":{"a":{},"b":{}}}]""")))
    }

    @Test
    fun emptyRequirementIsUsableAndDecodesFromABareObject() {
        val card =
            v10(
                """{"bearer":{"httpAuthSecurityScheme":{"scheme":"bearer"}}}""",
                """[{"schemes":{"bearer":{}}},{}]""",
            )
        assertEquals(listOf(listOf(bearer), emptyList()), cardRequirements(card))
        assertEquals(emptyList(), cardRequirements(v10("{}", "[]")))
    }

    @Test
    fun a03CardMapsTheSameWay() {
        val schemes =
            """{"b":{"type":"http","scheme":"bearer"},"k":{"type":"apiKey","in":"header","name":"X-Api-Key"},"q":{"type":"apiKey","in":"query","name":"key"},"o":{"type":"oauth2","flows":{}}}"""
        val card = v03(schemes, """[{"b":[]},{"k":[]},{"q":[]},{"o":["x"]},{"missing":[]},{}]""")
        assertEquals(
            listOf(
                listOf(A2aAuthScheme.Bearer("b")),
                listOf(A2aAuthScheme.ApiKey("k", "X-Api-Key")),
                null,
                listOf(A2aAuthScheme.Bearer("o")),
                null,
                emptyList(),
            ),
            cardRequirements(card),
        )
    }

    // ---- T2: A2aAuth ----

    private class Recording(private val answers: Map<String, String?>) : A2aCredentials {
        val asked = mutableListOf<String>()

        override suspend fun secretFor(scheme: A2aAuthScheme): String? {
            asked += scheme.name
            return answers[scheme.name]
        }
    }

    private val key = A2aAuthScheme.ApiKey("k", "X-Api-Key")
    private val fakeSecret = "not-real-1"

    private fun auth(vararg requirements: List<A2aAuthScheme>?, provider: A2aCredentials) =
        A2aAuth.of(requirements.toList(), provider, A2aLimits())!!

    private fun kindOf(block: suspend () -> Unit): A2aErrorKind = runBlocking {
        assertFailsWith<A2aException> { block() }.error.kind
    }

    @Test
    fun firstFullyAnsweredRequirementWins() =
        runBlocking<Unit> {
            val provider = Recording(mapOf("bearer" to fakeSecret, "k" to "not-real-2"))
            val sent = auth(listOf(bearer), listOf(key), provider = provider).headers()
            assertEquals(mapOf("Authorization" to "Bearer not-real-1"), sent.headers)
            assertEquals(listOf(fakeSecret), sent.secrets)
            assertEquals(listOf("bearer"), provider.asked)
        }

    @Test
    fun nullForBearerFallsThroughToTheApiKeyRequirement() =
        runBlocking<Unit> {
            val provider = Recording(mapOf("bearer" to null, "k" to "not-real-2"))
            val sent = auth(listOf(bearer), listOf(key), provider = provider).headers()
            assertEquals(mapOf("X-Api-Key" to "not-real-2"), sent.headers)
            assertEquals(listOf("bearer", "k"), provider.asked)
        }

    @Test
    fun unusableRequirementsAreSkippedAndAllNullIsCredentials() {
        val none = Recording(emptyMap())
        assertEquals(
            A2aErrorKind.CREDENTIALS,
            kindOf { auth(null, listOf(bearer), provider = none).headers() },
        )
        assertEquals(listOf("bearer"), none.asked)
        assertEquals(
            A2aErrorKind.UNSUPPORTED_AGENT,
            assertFailsWith<A2aException> {
                    A2aAuth.of(listOf(null), none, A2aLimits())
                }
                .error
                .kind,
        )
        assertNull(A2aAuth.of(emptyList(), none, A2aLimits()))
        assertNull(A2aAuth.of(listOf(listOf(bearer)), null, A2aLimits()))
    }

    @Test
    fun leadingEmptyRequirementReturnsNoHeadersWithoutAsking() =
        runBlocking<Unit> {
            val provider = Recording(mapOf("bearer" to fakeSecret))
            val sent = auth(emptyList(), listOf(bearer), provider = provider).headers()
            assertTrue(sent.headers.isEmpty())
            assertTrue(provider.asked.isEmpty())
        }

    @Test
    fun providerFailureIsCredentialsWithoutItsMessage() {
        val auth = auth(listOf(bearer)) { _ -> throw IllegalStateException(fakeSecret) }
        val error = runBlocking { assertFailsWith<A2aException> { auth.headers() } }.error
        assertEquals(A2aErrorKind.CREDENTIALS, error.kind)
        assertFalse(fakeSecret in error.message, error.message)
    }

    @Test
    fun unsafeSecretsAreInvalidHeaderAndTheTextNamesNoValue() {
        val bad =
            listOf(
                "ab\rcd",
                "ab\ncd",
                "ab${Char(1)}cd",
                "ab${Char(0xE9)}cd",
                "ab cd",
                "ab${Char(0x7F)}cd",
                "",
            )
        for (secret in bad) {
            val error = runBlocking {
                assertFailsWith<A2aException> {
                    auth(listOf(bearer)) { _ -> secret }.headers()
                }
            }
                .error
            assertEquals(A2aErrorKind.INVALID_HEADER, error.kind, secret)
            assertFalse(secret.isNotEmpty() && secret in error.message, error.message)
        }
    }

    @Test
    fun tokenPunctuationIsAccepted() =
        runBlocking<Unit> {
            val punctuated = "a.-_~+/=Z9"
            assertTrue(punctuated.length < 12)
            val sent = auth(listOf(bearer)) { _ -> punctuated }.headers()
            assertEquals("Bearer $punctuated", sent.headers["Authorization"])
        }

    @Test
    fun callersCancellationPropagatesWhileTheProviderSuspends() =
        runBlocking<Unit> {
            val started = CompletableDeferred<Unit>()
            val outcome = CompletableDeferred<Throwable?>()
            val subject =
                auth(listOf(bearer)) { _ ->
                    started.complete(Unit)
                    awaitCancellation()
                }
            val job = launch {
                try {
                    subject.headers()
                    outcome.complete(null)
                } catch (e: Throwable) {
                    outcome.complete(e)
                    throw e
                }
            }
            started.await()
            job.cancel()
            assertIs<CancellationException>(outcome.await())
        }

    @Test
    fun providersOwnTimeoutIsCredentialsNotCancellation() {
        val subject =
            auth(listOf(bearer)) { _ ->
                withTimeout(1) { awaitCancellation() }
            }
        val error = runBlocking { assertFailsWith<A2aException> { subject.headers() } }.error
        assertEquals(A2aErrorKind.CREDENTIALS, error.kind)
    }

    @Test
    fun providerThatNeverReturnsIsCredentialsAfterTheReadTimeout() {
        val subject =
            A2aAuth.of(
                listOf(listOf(bearer)),
                { _ -> awaitCancellation() },
                A2aLimits(readTimeoutMs = 100),
            )!!
        val error = runBlocking { assertFailsWith<A2aException> { subject.headers() } }.error
        assertEquals(A2aErrorKind.CREDENTIALS, error.kind)
    }
}
