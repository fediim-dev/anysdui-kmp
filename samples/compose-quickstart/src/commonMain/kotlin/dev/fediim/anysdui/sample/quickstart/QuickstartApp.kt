package dev.fediim.anysdui.sample.quickstart

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.basic.anysdui.generated.ComposeBasicRenderer
import dev.fediim.anysdui.compose.charts.anysdui.generated.ComposeChartsRenderer
import dev.fediim.anysdui.compose.markdown.anysdui.generated.ComposeMarkdownRenderer
import dev.fediim.anysdui.compose.material3.anysdui.generated.ComposeMaterial3Renderer
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.runtime.ActionInterceptor
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.resolveColor
import dev.fediim.anysdui.sample.quickstart.generated.resources.Res
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.decodeThemeSpec
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.ExperimentalResourceApi

/**
 * Encapsulates the bundled catalog and fixture assets required by [QuickstartApp].
 *
 * Supplying a pre-built bundle bypasses asynchronous Compose resource reads, which is especially
 * useful in synchronous headless UI test environments.
 */
data class QuickstartBundle(
    val catalogBasicJson: String,
    val catalogMaterial3Json: String,
    val catalogChartsJson: String,
    val catalogMarkdownJson: String,
    val fixtureFormJson: String,
    val fixtureAnalyticsJson: String,
    val fixtureBrandJson: String,
    val themeOceanJson: String,
    val themeTerracottaJson: String,
)

/**
 * Root composable hosting the standalone Compose Multiplatform quickstart application.
 *
 * Demonstrates multi-catalog SDUI registration ([ComposeMaterial3Renderer], [ComposeBasicRenderer],
 * [ComposeChartsRenderer], [ComposeMarkdownRenderer]), strict ingress validation, switchable
 * fixtures (Form, Analytics, Brand Showcase), and dynamic DTCG theme token swapping.
 *
 * @param bundle Optional pre-loaded assets. When null, assets are loaded asynchronously from [Res].
 */
@OptIn(ExperimentalResourceApi::class)
@Composable
fun QuickstartApp(bundle: QuickstartBundle? = null) {
    val activeBundle by
        produceState(initialValue = bundle, bundle) {
            if (bundle != null) {
                value = bundle
            } else {
                value =
                    QuickstartBundle(
                        catalogBasicJson =
                            Res.readBytes("files/catalog-basic.json").decodeToString(),
                        catalogMaterial3Json =
                            Res.readBytes("files/catalog-material3.json").decodeToString(),
                        catalogChartsJson =
                            Res.readBytes("files/catalog-charts.json").decodeToString(),
                        catalogMarkdownJson =
                            Res.readBytes("files/catalog-markdown.json").decodeToString(),
                        fixtureFormJson = Res.readBytes("files/fixture-form.json").decodeToString(),
                        fixtureAnalyticsJson =
                            Res.readBytes("files/fixture-analytics.json").decodeToString(),
                        fixtureBrandJson =
                            Res.readBytes("files/fixture-brand.json").decodeToString(),
                        themeOceanJson = Res.readBytes("files/theme-ocean.json").decodeToString(),
                        themeTerracottaJson =
                            Res.readBytes("files/theme-terracotta.json").decodeToString(),
                    )
            }
        }

    val current =
        activeBundle
            ?: run {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Loading Quickstart Resources...")
                }
                return
            }

    QuickstartContent(current)
}

@Composable
private fun QuickstartContent(bundle: QuickstartBundle) {
    var activeTab by remember { mutableIntStateOf(0) }
    var activeThemeName by remember { mutableStateOf("Ocean") }
    var themeMode by remember { mutableStateOf(ThemeMode.LIGHT) }
    var latestAction by remember { mutableStateOf<String?>(null) }

    val oceanTheme =
        remember(bundle.themeOceanJson) {
            decodeThemeSpec(Json.parseToJsonElement(bundle.themeOceanJson)).getOrThrow()
        }
    val terracottaTheme =
        remember(bundle.themeTerracottaJson) {
            decodeThemeSpec(Json.parseToJsonElement(bundle.themeTerracottaJson)).getOrThrow()
        }
    val activeTheme = if (activeThemeName == "Ocean") oceanTheme else terracottaTheme

    val registrations = remember(bundle) { buildRegistrations(bundle) }

    val host =
        remember(bundle, registrations, oceanTheme) {
            SurfaceHost(
                    registrations = registrations,
                    validationMode = ValidationMode.STRICT,
                    actionInterceptors =
                        listOf(
                            ActionInterceptor { action ->
                                latestAction = action.name
                                action
                            }
                        ),
                )
                .apply {
                    listOf(
                            bundle.fixtureFormJson,
                            bundle.fixtureAnalyticsJson,
                            bundle.fixtureBrandJson,
                        )
                        .forEach { json ->
                            A2uiJson.decodeFromString<List<A2uiMessage>>(json).forEach(::apply)
                        }
                    surfaces.values.forEach { surface ->
                        surface.updateTheme(oceanTheme)
                        surface.updateMode(ThemeMode.LIGHT)
                    }
                }
        }

    val activeSurfaceId =
        when (activeTab) {
            0 -> "quickstart_form"
            1 -> "quickstart_analytics"
            else -> "quickstart_brand"
        }

    LaunchedEffect(host, activeTheme, themeMode) {
        host.surfaces.values.forEach { surface ->
            surface.updateTheme(activeTheme)
            surface.updateMode(themeMode)
        }
    }

    val isDark = themeMode == ThemeMode.DARK
    val colorScheme = remember(activeTheme, isDark) { activeTheme.toColorScheme(isDark) }

    MaterialTheme(colorScheme = colorScheme) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier =
                    Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf("Form", "Analytics", "Brand").forEachIndexed { index, title ->
                        if (activeTab == index)
                            Button(onClick = { activeTab = index }) { Text(title) }
                        else OutlinedButton(onClick = { activeTab = index }) { Text(title) }
                    }
                    Box(modifier = Modifier.weight(1f))
                    Button(
                        onClick = {
                            activeThemeName =
                                if (activeThemeName == "Ocean") "Terracotta" else "Ocean"
                        },
                        colors =
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary
                            ),
                    ) {
                        Text(activeThemeName)
                    }
                    OutlinedButton(
                        onClick = { themeMode = if (isDark) ThemeMode.LIGHT else ThemeMode.DARK }
                    ) {
                        Text(if (isDark) "Dark" else "Light")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Emitted Action: ${latestAction ?: "None"}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Diagnostics: ${host.emittedErrors.size} errors",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                SduiSurface(host = host, surfaceId = activeSurfaceId)
            }
        }
    }
}

private fun ThemeSpec.toColorScheme(isDark: Boolean): ColorScheme {
    fun c(token: String, fallback: Color) = resolveColor(token, isDark) ?: fallback
    val primary = c("primary", Color(0xFF00668B))
    val onPrimary = c("onPrimary", Color.White)
    val primaryContainer = c("primaryContainer", Color(0xFFC3E8FF))
    val onPrimaryContainer = c("onPrimaryContainer", Color(0xFF001E2C))
    val secondary = c("secondary", Color(0xFF4E616D))
    val onSecondary = c("onSecondary", Color.White)
    val background = c("background", Color(0xFFFBFCFE))
    val onBackground = c("onBackground", Color(0xFF191C1E))
    val surface = c("surface", Color(0xFFFBFCFE))
    val onSurface = c("onSurface", Color(0xFF191C1E))
    val surfaceVariant = c("surfaceVariant", Color(0xFFDCE3E9))
    val onSurfaceVariant = c("onSurfaceVariant", Color(0xFF40484D))

    return if (isDark) {
        darkColorScheme(
            primary,
            onPrimary,
            primaryContainer,
            onPrimaryContainer,
            secondary,
            onSecondary,
            background,
            onBackground,
            surface,
            onSurface,
            surfaceVariant,
            onSurfaceVariant,
        )
    } else {
        lightColorScheme(
            primary,
            onPrimary,
            primaryContainer,
            onPrimaryContainer,
            secondary,
            onSecondary,
            background,
            onBackground,
            surface,
            onSurface,
            surfaceVariant,
            onSurfaceVariant,
        )
    }
}

internal fun buildRegistrations(
    bundle: QuickstartBundle
): List<CatalogRegistration<CatalogRenderer>> =
    listOf(
        CatalogRegistration(
            ComposeMaterial3Renderer,
            CatalogValidator.fromJsonString(bundle.catalogMaterial3Json),
        ),
        CatalogRegistration(
            ComposeBasicRenderer,
            CatalogValidator.fromJsonString(bundle.catalogBasicJson),
        ),
        CatalogRegistration(
            ComposeChartsRenderer,
            CatalogValidator.fromJsonString(bundle.catalogChartsJson),
        ),
        CatalogRegistration(
            ComposeMarkdownRenderer,
            CatalogValidator.fromJsonString(bundle.catalogMarkdownJson),
        ),
    )
