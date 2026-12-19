package dev.fediim.anysdui.a2a.codefirst

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import dev.fediim.anysdui.a2a.A2aAgentConnection
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.contract.A2uiSchemas
import dev.fediim.anysdui.runtime.SduiPreviewSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.codefirst.CodeFirstCatalog
import dev.fediim.anysdui.runtime.codefirst.CodeFirstComponent
import dev.fediim.anysdui.runtime.codefirst.ComponentProperty
import dev.fediim.anysdui.runtime.codefirst.componentsRenderedBy
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.catalog.RcCatalog
import io.ktor.client.engine.HttpClientEngine
import java.io.File
import kotlinx.serialization.json.JsonObject

// The Kotlin blocks of docs/guides/catalog/manual-catalog.md that run in the client, compiled here.
// ManualCatalogGuideTest fails when a block of the guide is not in this file or in
// ManualCatalogAgentSnippet.kt line for line, so edit both together.

// One component: the schema comes from the declared properties, the drawing from the same names.
val badge =
    CodeFirstComponent(
        name = "Badge",
        description = "A short status label.",
        properties =
            listOf(
                ComponentProperty.dynamicString(
                    "label",
                    "Text shown in the badge.",
                    required = true,
                )
            ),
    ) { node, scope ->
        BasicText(scope.string(node, "label").orEmpty())
    }

// The basic catalog plus Badge under a new id. basicDocument is the basic catalog.json the app
// ships.
fun mergedCatalog(basicDocument: JsonObject): CodeFirstCatalog {
    val basic = RcCatalog.fromJson(basicDocument, protocolVersion = "1.0")
    return CodeFirstCatalog(
        catalogId = "urn:example:basic-with-badge:1.0.0",
        components = basic.componentsRenderedBy(ComposeFoundationRenderer) + badge,
        functions = basic.functions,
        title = "Basic with badge",
        description = "The basic catalog plus a Badge.",
    )
}

// The same value renders and validates: STRICT checks every node against its generated document.
fun surfaceHostFor(catalog: CodeFirstCatalog): SurfaceHost =
    SurfaceHost(listOf(catalog.registration()), validationMode = ValidationMode.STRICT)

// An agent that lacks the catalog gets its document inline.
fun connectionFor(
    catalog: CodeFirstCatalog,
    origin: String,
    engine: HttpClientEngine,
): A2aAgentConnection =
    A2aAgentConnection(
        origin,
        listOf(catalog.catalogId),
        engine,
        inlineCatalogs = mapOf(catalog.catalogId to catalog.document),
    )

// The basic catalog.json the app ships; the guide's preview block reads it by this name.
val basicCatalogJson: String
    get() =
        File(A2uiSchemas.repoRoot, "contract/catalogs/compose-foundation-catalog.json").readText()

// A surface from raw A2UI JSON messages, for a @Preview or a screenshot test.
private val previewRegistrations =
    listOf(
        CatalogRegistration(
            ComposeFoundationRenderer,
            CatalogValidator.fromJsonString(basicCatalogJson),
        )
    )

@Preview
@Composable
fun GreetingPreview() {
    SduiPreviewSurface(
        previewRegistrations,
        listOf(
            """{"version":"1.0","createSurface":{"surfaceId":"s","catalogId":"https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json"}}""",
            """{"version":"1.0","updateComponents":{"surfaceId":"s","components":[{"id":"root","component":"Text","text":{"@path":"/greeting"}}]}}""",
            """{"version":"1.0","updateDataModel":{"surfaceId":"s","path":"/greeting","value":"Hello"}}""",
        ),
    )
}
