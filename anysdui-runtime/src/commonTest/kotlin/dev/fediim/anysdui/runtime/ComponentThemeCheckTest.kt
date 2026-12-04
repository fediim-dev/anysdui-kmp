package dev.fediim.anysdui.runtime

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemePolicy
import dev.fediim.anysdui.validation.checkThemeSpec
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Pins [checkComponentTheme], the check behind `ThemeScope.theme`. */
@OptIn(AnysduiInternalApi::class)
class ComponentThemeCheckTest {

    private object StubRenderer : CatalogRenderer {
        override val catalogId: String = "urn:catalog:1"
        override val supportedComponentNames: Set<String> = emptySet()

        @Composable override fun Render(node: ComponentNode, scope: RenderScope) = Unit
    }

    private fun scope(
        policy: ThemePolicy? = null,
        maxThemeChars: Int = SurfaceHost.DEFAULT_MAX_THEME_CHARS,
    ): RenderScope {
        val host = policy?.let { SurfaceHost(themePolicy = it) }
        return RenderScope(
            SurfaceState("s", "urn:catalog:1", host = host, maxThemeChars = maxThemeChars),
            StubRenderer,
        )
    }

    private val dark = buildJsonObject { put("mode", "dark") }

    @Test
    fun aValidThemeIsReturnedUnderMergeAndAgentWins() {
        for (policy in listOf(ThemePolicy.MERGE, ThemePolicy.AGENT_WINS)) {
            val check = scope(policy).checkComponentTheme(dark)
            assertNull(check.refusal, "$policy")
            assertEquals(ThemeMode.DARK, check.theme?.mode, "$policy")
        }
    }

    @Test
    fun hostOnlyRefusesAValidTheme() {
        val check = scope(ThemePolicy.HOST_ONLY).checkComponentTheme(dark)
        assertNull(check.theme)
        assertContains(check.refusal.orEmpty(), "HOST_ONLY")
    }

    @Test
    fun aThemeOverTheHostLimitIsRefused() {
        val big = buildJsonObject {
            put("fontFamilies", buildJsonObject { put("a", "x".repeat(100)) })
        }
        val check = scope(maxThemeChars = 64).checkComponentTheme(big)
        assertNull(check.theme)
        assertContains(check.refusal.orEmpty(), "over the 64 limit")
    }

    @Test
    fun aTooDeepThemeIsRefused() {
        var deep: JsonElement = JsonObject(emptyMap())
        repeat(70) { deep = JsonObject(mapOf("a" to deep)) }
        val check = scope().checkComponentTheme(deep as JsonObject)
        assertNull(check.theme)
        assertContains(check.refusal.orEmpty(), "nested deeper than")
    }

    @Test
    fun aBadColourIsRefusedWithTheSpecReason() {
        val bad = buildJsonObject {
            put("colors", buildJsonObject { put("primary", "not-a-colour") })
        }
        val spec = checkThemeSpec(bad, "s", "/theme")
        val check = scope().checkComponentTheme(bad)
        assertNull(check.theme)
        assertContains(check.refusal.orEmpty(), spec.errors.first().message)
        assertContains(check.refusal.orEmpty(), "${spec.errors.size} error")
    }

    @Test
    fun aMotionOnlyFailureAppliesTheThemeWithoutMotion() {
        val theme = buildJsonObject {
            put("mode", "dark")
            put("motion", buildJsonObject { put("bogus", 1) })
        }
        val check = scope().checkComponentTheme(theme)
        assertNull(check.refusal)
        assertEquals(ThemeMode.DARK, assertNotNull(check.theme).mode)
        assertNull(check.theme?.motion)
    }

    @Test
    fun aHostLessStateMergesWithTheDefaultLimit() {
        val state = SurfaceState("s", "urn:catalog:1")
        assertNull(state.host)
        val check = RenderScope(state, StubRenderer).checkComponentTheme(dark)
        assertNull(check.refusal)
        assertEquals(ThemeMode.DARK, check.theme?.mode)
    }
}
