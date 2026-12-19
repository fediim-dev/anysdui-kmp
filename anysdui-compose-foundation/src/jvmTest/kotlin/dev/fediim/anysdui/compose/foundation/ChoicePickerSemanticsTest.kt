package dev.fediim.anysdui.compose.foundation

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.runComposeUiTest
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import kotlin.test.Test
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** #1578: exclusive options are announced as one group; a multiple selection is not a group. */
@OptIn(ExperimentalTestApi::class)
class ChoicePickerSemanticsTest {

    private fun picker(variant: String): SurfaceHost {
        val host = SurfaceHost()
        host.apply(
            CreateSurface(
                "s",
                components =
                    listOf(
                        Json.parseToJsonElement(
                                """{"id": "root", "component": "ChoicePicker", "variant": "$variant", "value": ["a"],
                                    "options": [{"label": "A", "value": "a"}, {"label": "B", "value": "b"}]}"""
                            )
                            .jsonObject
                    ),
            )
        )
        return host
    }

    private val group = SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)

    @Test
    fun aMutuallyExclusivePickerIsASelectableGroup() = runComposeUiTest {
        val host = picker("mutuallyExclusive")
        setContent {
            SduiSurface(host = host, surfaceId = "s", renderer = ComposeFoundationRenderer)
        }

        onNode(group, useUnmergedTree = true).assertExists()
    }

    @Test
    fun aMultipleSelectionPickerIsNot() = runComposeUiTest {
        val host = picker("multipleSelection")
        setContent {
            SduiSurface(host = host, surfaceId = "s", renderer = ComposeFoundationRenderer)
        }

        onNode(group, useUnmergedTree = true).assertDoesNotExist()
    }
}
