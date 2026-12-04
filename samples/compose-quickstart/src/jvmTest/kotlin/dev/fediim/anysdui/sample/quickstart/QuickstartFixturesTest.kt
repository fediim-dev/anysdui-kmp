package dev.fediim.anysdui.sample.quickstart

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.decodeThemeSpec
import dev.fediim.anysdui.validation.validateThemeSpec
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class QuickstartFixturesTest {

    private fun loadAsset(name: String): String {
        val stream =
            QuickstartFixturesTest::class.java.classLoader?.getResourceAsStream("files/$name")
        if (stream != null) return stream.bufferedReader().use { it.readText() }
        val local = File("src/commonMain/composeResources/files/$name")
        if (local.exists()) return local.readText()
        val repo = File("samples/compose-quickstart/src/commonMain/composeResources/files/$name")
        if (repo.exists()) return repo.readText()
        error("Could not locate resource asset files/$name")
    }

    private val bundle by lazy {
        QuickstartBundle(
            catalogBasicJson = loadAsset("catalog-basic.json"),
            catalogMaterial3Json = loadAsset("catalog-material3.json"),
            catalogChartsJson = loadAsset("catalog-charts.json"),
            catalogMarkdownJson = loadAsset("catalog-markdown.json"),
            fixtureFormJson = loadAsset("fixture-form.json"),
            fixtureAnalyticsJson = loadAsset("fixture-analytics.json"),
            fixtureBrandJson = loadAsset("fixture-brand.json"),
            themeOceanJson = loadAsset("theme-ocean.json"),
            themeTerracottaJson = loadAsset("theme-terracotta.json"),
        )
    }

    @Test
    fun testThemeSpecsValidateAndDecodeCleanly() {
        val oceanObj = Json.parseToJsonElement(bundle.themeOceanJson).jsonObject
        val oceanErrors = validateThemeSpec(oceanObj, "test_ocean")
        assertTrue(oceanErrors.isEmpty(), "theme-ocean.json validation errors: $oceanErrors")
        val oceanSpec = decodeThemeSpec(oceanObj).getOrThrow()
        assertNotNull(oceanSpec, "decodeThemeSpec must decode theme-ocean.json")
        assertTrue(oceanSpec.colors.containsKey("primary"))
        assertTrue(oceanSpec.colors.containsKey("onPrimary"))

        val terracottaObj = Json.parseToJsonElement(bundle.themeTerracottaJson).jsonObject
        val terracottaErrors = validateThemeSpec(terracottaObj, "test_terracotta")
        assertTrue(
            terracottaErrors.isEmpty(),
            "theme-terracotta.json validation errors: $terracottaErrors",
        )
        val terracottaSpec = decodeThemeSpec(terracottaObj).getOrThrow()
        assertNotNull(terracottaSpec, "decodeThemeSpec must decode theme-terracotta.json")
        assertTrue(terracottaSpec.colors.containsKey("primary"))
        assertTrue(terracottaSpec.colors.containsKey("onPrimary"))
    }

    private fun createPopulatedStrictHost(): SurfaceHost {
        val host =
            SurfaceHost(
                registrations = buildRegistrations(bundle),
                validationMode = ValidationMode.STRICT,
            )
        listOf(bundle.fixtureFormJson, bundle.fixtureAnalyticsJson, bundle.fixtureBrandJson)
            .forEach { fixtureJson ->
                val messages = A2uiJson.decodeFromString<List<A2uiMessage>>(fixtureJson)
                messages.forEach { host.apply(it) }
            }
        return host
    }

    @Test
    fun testAllFixturesPassStrictModeWithZeroErrors() {
        val host = createPopulatedStrictHost()

        assertTrue(
            host.emittedErrors.isEmpty(),
            "All fixtures must pass STRICT validation with 0 errors: ${host.emittedErrors}",
        )
        assertNotNull(host.getSurface("quickstart_form"))
        assertNotNull(host.getSurface("quickstart_analytics"))
        assertNotNull(host.getSurface("quickstart_brand"))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun testIndividualFixturesRenderInSduiSurface() = runComposeUiTest {
        val host = createPopulatedStrictHost()
        val oceanSpec = decodeThemeSpec(Json.parseToJsonElement(bundle.themeOceanJson)).getOrThrow()
        val terracottaSpec =
            decodeThemeSpec(Json.parseToJsonElement(bundle.themeTerracottaJson)).getOrThrow()
        host.surfaces.values.forEach {
            it.updateTheme(oceanSpec)
            it.updateMode(ThemeMode.LIGHT)
        }

        var activeSurface by mutableStateOf("quickstart_form")
        setContent { SduiSurface(host = host, surfaceId = activeSurface) }
        waitForIdle()
        onNodeWithText("User Registration").assertIsDisplayed()
        onNodeWithText("Submit Registration").assertIsDisplayed()

        activeSurface = "quickstart_analytics"
        waitForIdle()
        onNodeWithText("Monthly Performance Analytics").assertIsDisplayed()
        onNodeWithContentDescription("Monthly Growth and Conversions").assertIsDisplayed()
        onNodeWithText("Performance Highlights", substring = true).assertIsDisplayed()

        activeSurface = "quickstart_brand"
        waitForIdle()
        onNodeWithText("Dynamic Brand Showcase").assertIsDisplayed()
        onNodeWithText("Explore Brand System").assertIsDisplayed()

        val brandSurface = assertNotNull(host.getSurface("quickstart_brand"))
        assertEquals(oceanSpec, brandSurface.theme)
        brandSurface.updateTheme(terracottaSpec)
        waitForIdle()
        assertEquals(terracottaSpec, brandSurface.theme)
        onNodeWithText("Dynamic Brand Showcase").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun testQuickstartAppFullInteractiveFlow() = runComposeUiTest {
        var hadUnknownComponentError = false
        val previousHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { msg ->
            if (msg.contains("UNKNOWN_COMPONENT_TYPE") || msg.contains("AnySDUI: Error")) {
                hadUnknownComponentError = true
            }
            previousHandler(msg)
        }

        try {
            setContent { QuickstartApp(bundle) }
            waitForIdle()

            // 1. Initial tab: Form
            onNodeWithText("User Registration").assertIsDisplayed()
            onNodeWithText("Submit Registration").assertIsDisplayed()

            // Two-way binding test: clear name field to trigger checks validation
            onNodeWithText("Full Name").performTextReplacement("")
            waitForIdle()
            onNodeWithText("Full Name is required").assertIsDisplayed()

            // Type valid name to restore clean check
            onNodeWithText("Full Name").performTextReplacement("Taylor Swift")
            waitForIdle()

            // Click submit button to emit action
            onNodeWithText("Submit Registration").performClick()
            waitForIdle()
            onNodeWithText("Emitted Action: submit_registration").assertIsDisplayed()

            // 2. Switch to Analytics tab
            onNodeWithText("Analytics").performClick()
            waitForIdle()
            onNodeWithText("Monthly Performance Analytics").assertIsDisplayed()
            onNodeWithContentDescription("Monthly Growth and Conversions").assertIsDisplayed()
            onNodeWithText("Performance Highlights", substring = true).assertIsDisplayed()

            // 3. Switch to Brand tab
            onNodeWithText("Brand").performClick()
            waitForIdle()
            onNodeWithText("Dynamic Brand Showcase").assertIsDisplayed()
            onNodeWithText("Explore Brand System").assertIsDisplayed()

            // Click brand button
            onNodeWithText("Explore Brand System").performClick()
            waitForIdle()
            onNodeWithText("Emitted Action: brand_action_clicked").assertIsDisplayed()

            // 4. Swap theme: Ocean -> Terracotta
            onNodeWithText("Ocean").performClick()
            waitForIdle()
            onNodeWithText("Terracotta").assertIsDisplayed()

            // 5. Toggle ThemeMode: Light -> Dark
            onNodeWithText("Light").performClick()
            waitForIdle()
            onNodeWithText("Dark").assertIsDisplayed()

            assertFalse(
                hadUnknownComponentError,
                "Expected zero SduiDiagnostics errors or UNKNOWN_COMPONENT_TYPE",
            )
        } finally {
            SduiDiagnostics.handler = previousHandler
        }
    }
}
