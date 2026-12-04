package dev.fediim.anysdui.a2a.codefirst

import androidx.compose.foundation.text.BasicText
import dev.fediim.anysdui.a2a.A2aAgentConnection
import dev.fediim.anysdui.compose.basic.anysdui.generated.ComposeBasicRenderer
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.codefirst.CodeFirstCatalog
import dev.fediim.anysdui.runtime.codefirst.CodeFirstComponent
import dev.fediim.anysdui.runtime.codefirst.ComponentProperty
import dev.fediim.anysdui.runtime.codefirst.componentsRenderedBy
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.catalog.RcCatalog
import io.ktor.client.engine.HttpClientEngine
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
        components = basic.componentsRenderedBy(ComposeBasicRenderer) + badge,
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
