package dev.fediim.anysdui.validation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Covers #136 DoD 1: rejection of `file://`, `content://`, relative paths and non-allowlisted
 * hosts.
 */
class ModelSourcePolicyTest {

    private val policy = ModelSourcePolicy(allowedOrigins = setOf("models.example.com"))

    @Test
    fun testRejectsFileScheme() {
        assertIs<ModelSourceVerdict.Rejected>(policy.validateModelSource("file:///etc/passwd"))
    }

    @Test
    fun testRejectsContentScheme() {
        assertIs<ModelSourceVerdict.Rejected>(
            policy.validateModelSource("content://com.android.providers/document/1")
        )
    }

    @Test
    fun testRejectsRelativePath() {
        assertIs<ModelSourceVerdict.Rejected>(policy.validateModelSource("../models/chair.glb"))
        assertIs<ModelSourceVerdict.Rejected>(policy.validateModelSource("/models/chair.glb"))
        assertIs<ModelSourceVerdict.Rejected>(
            policy.validateModelSource("models.example.com/x.glb")
        )
    }

    @Test
    fun testRejectsNonAllowlistedHost() {
        assertIs<ModelSourceVerdict.Rejected>(
            policy.validateModelSource("https://evil.example.org/chair.glb")
        )
    }

    @Test
    fun testAcceptsAllowlistedHttpsHost() {
        assertEquals(
            ModelSourceVerdict.Allowed,
            policy.validateModelSource("https://models.example.com/chair.glb"),
        )
    }

    @Test
    fun testUserinfoDoesNotSpoofTheHost() {
        // The authority's host is what follows the last '@'; anything before it is userinfo.
        assertIs<ModelSourceVerdict.Rejected>(
            policy.validateModelSource("https://models.example.com@evil.example.org/chair.glb")
        )
        assertEquals(
            ModelSourceVerdict.Allowed,
            policy.validateModelSource("https://user@models.example.com/chair.glb"),
        )
    }

    @Test
    fun testHostComparisonIgnoresCaseAndPort() {
        assertEquals(
            ModelSourceVerdict.Allowed,
            policy.validateModelSource("HTTPS://Models.Example.COM:8443/chair.glb"),
        )
    }

    @Test
    fun testEmptyAllowlistDeniesEverything() {
        val denyAll = ModelSourcePolicy()
        assertIs<ModelSourceVerdict.Rejected>(
            denyAll.validateModelSource("https://models.example.com/chair.glb")
        )
    }

    @Test
    fun testSizeManifestIsFailClosed() {
        val sized =
            policy.copy(
                sizeManifest = mapOf("https://models.example.com/small.glb" to 1_024L),
                maxBytes = 4_096L,
            )
        assertEquals(
            ModelSourceVerdict.Allowed,
            sized.validateModelSize("https://models.example.com/small.glb"),
        )
        val unlisted = sized.validateModelSize("https://models.example.com/unknown.glb")
        assertIs<ModelSourceVerdict.Rejected>(unlisted)
        assertTrue(unlisted.reason.contains("unknown"))
    }

    @Test
    fun testSizeOverCapIsRejected() {
        val sized =
            policy.copy(
                sizeManifest = mapOf("https://models.example.com/big.glb" to 8_192L),
                maxBytes = 4_096L,
            )
        assertIs<ModelSourceVerdict.Rejected>(
            sized.validateModelSize("https://models.example.com/big.glb")
        )
    }

    @Test
    fun testRejectsBackslashThatWouldSplitTheAuthorityDifferently() {
        // A WHATWG parser reads the backslash as an authority delimiter and resolves this to
        // evil.example.org; taking the text after the last '@' resolves it to models.example.com.
        // Whenever two parsers disagree about the host, the allowlist is not a control.
        assertIs<ModelSourceVerdict.Rejected>(
            policy.validateModelSource("https://evil.example.org\\@models.example.com/chair.glb")
        )
        assertIs<ModelSourceVerdict.Rejected>(
            policy.validateModelSource("https://models.example.com\\evil.example.org/chair.glb")
        )
    }

    @Test
    fun testRejectsControlCharactersAndWhitespace() {
        assertIs<ModelSourceVerdict.Rejected>(
            policy.validateModelSource("https://models.example.com/a b.glb")
        )
        assertIs<ModelSourceVerdict.Rejected>(
            policy.validateModelSource("https://models.example.com/a\nb.glb")
        )
    }

    @Test
    fun testByteCeilingWithoutManifest() {
        val clientPolicy =
            policy.copy(
                sizeManifest = emptyMap(),
                maxBytes = 4_096L,
            )
        assertFalse(clientPolicy.requireSizeManifest)
        assertEquals(
            ModelSourceVerdict.Allowed,
            clientPolicy.validateModelSize("https://models.example.com/any.glb"),
        )
        assertEquals(
            ModelSourceVerdict.Allowed,
            clientPolicy.validateModelSize(
                "https://models.example.com/any.glb",
                measuredBytes = 2_048L,
            ),
        )
        val overCap =
            clientPolicy.validateModelSize(
                "https://models.example.com/any.glb",
                measuredBytes = 8_192L,
            )
        assertIs<ModelSourceVerdict.Rejected>(overCap)
        assertTrue(overCap.reason.contains("8192"))
    }

    @Test
    fun testValidateByteCount() {
        val sizedPolicy = policy.copy(maxBytes = 5_000L)
        assertEquals(ModelSourceVerdict.Allowed, sizedPolicy.validateByteCount(1_000L))
        assertEquals(ModelSourceVerdict.Allowed, sizedPolicy.validateByteCount(5_000L))
        val rejected = sizedPolicy.validateByteCount(5_001L)
        assertIs<ModelSourceVerdict.Rejected>(rejected)
        assertTrue(rejected.reason.contains("5001"))
    }

    @Test
    fun testDefaultSchemesAreHttpsOnly() {
        assertEquals(setOf("https"), ModelSourcePolicy.DEFAULT_ALLOWED_SCHEMES)
    }

    @Test
    fun testHttpIsRefusedUnderTheDefaultSchemes() {
        val rejected = policy.validateModelSource("http://models.example.com/t2.glb")
        assertIs<ModelSourceVerdict.Rejected>(rejected)
        assertEquals("model source scheme 'http' is not allowed", rejected.reason)
        assertEquals(
            ModelSourceVerdict.Allowed,
            policy.validateModelSource("https://models.example.com/t2.glb"),
        )
    }

    @Test
    fun testHttpIsAdmittedWhenTheHostOptsIn() {
        val optedIn = policy.copy(allowedSchemes = setOf("http", "https"))
        assertEquals(
            ModelSourceVerdict.Allowed,
            optedIn.validateModelSource("http://models.example.com/t2.glb"),
        )
    }
}
