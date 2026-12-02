package dev.fediim.anysdui.compose.material3

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import dev.fediim.anysdui.compose.material3.anysdui.generated.ComposeMaterial3Renderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Shared setup of the navigation tier tests (issue #1185): the Material 3 catalog and a surface.
 */
internal fun contract(path: String): File =
    listOf(File("../contract/catalogs/$path"), File("contract/catalogs/$path")).first {
        it.exists()
    }

internal fun controller() =
    SduiTestController(
        listOf(
            CatalogRegistration(
                ComposeMaterial3Renderer,
                CatalogValidator.fromJsonString(
                    contract("compose-material3-catalog.json").readText()
                ),
            )
        )
    )

internal fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.show(
    controller: SduiTestController,
    components: List<String>,
    data: Map<String, String> = emptyMap(),
    renderErrors: MutableList<String>? = null,
    loadingComponent: (@Composable (componentId: String) -> Unit)? = null,
) {
    controller.createSurface(components.map(::json))
    data.forEach { (path, value) ->
        controller.updateDataModel(path, Json.parseToJsonElement(value))
    }
    setContent {
        when {
            loadingComponent != null ->
                SduiSurface(
                    host = controller.host,
                    surfaceId = controller.surfaceId,
                    renderer = checkNotNull(controller.host.registeredRenderer),
                    loadingComponent = loadingComponent,
                )
            renderErrors == null -> SduiTestSurface(controller)
            else ->
                SduiTestSurface(controller) { _, error -> renderErrors += error.message.orEmpty() }
        }
    }
    waitForIdle()
}

internal fun text(id: String, value: String) =
    """{"id":"$id","component":"M3Text","text":"$value"}"""
