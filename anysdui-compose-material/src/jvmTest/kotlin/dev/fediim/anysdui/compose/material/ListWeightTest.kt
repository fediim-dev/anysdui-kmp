package dev.fediim.anysdui.compose.material

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.height
import dev.fediim.anysdui.compose.material.anysdui.generated.ComposeMaterialRenderer
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.runtime.SurfaceState
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Material 2 Column and Row provide their scopes to their children (RFC-0006 MOT-03, #1189, O2): a
 * child's `weight` takes effect in them; Box provides none, so a `weight` inside it is reported and
 * ignored. The Material 3 counterpart, with the enter and exit cases, is `ListEnterExitTest`.
 */
@OptIn(ExperimentalTestApi::class)
class ListWeightTest {

    private val diagnostics = mutableListOf<String>()
    private lateinit var previousHandler: (String) -> Unit

    @BeforeTest
    fun captureDiagnostics() {
        previousHandler = SduiDiagnostics.handler
        // Setting the handler also forgets what was reported once, so a message is seen here.
        SduiDiagnostics.handler = { diagnostics += it }
    }

    @AfterTest
    fun restoreDiagnostics() {
        SduiDiagnostics.handler = previousHandler
    }

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun box(id: String, height: Int?, extra: String = "", content: String? = null) =
        """{"id":"$id","component":"M2Box","@accessibility":{"label":"$id"},$extra"modifier":[{"type":"size","width":48${height?.let { ",\"height\":$it" } ?: ""}}]${content?.let { ""","content":$it""" } ?: ""}}"""

    private fun container(id: String, component: String, vararg children: String) =
        """{"id":"$id","component":"$component","content":[${children.joinToString(",") { "\"$it\"" }}]}"""

    private fun ComposeUiTest.show(vararg components: String) {
        val state = SurfaceState("s", ComposeMaterialRenderer.catalogId)
        state.apply(
            CreateSurface(
                "s",
                ComposeMaterialRenderer.catalogId,
                components = components.map(::json),
            )
        )
        setContent {
            SduiSurface(
                state,
                ComposeMaterialRenderer,
                errorComponent = { n, e -> throw AssertionError("render error in ${n.id}", e) },
            )
        }
        waitForIdle()
    }

    private fun ComposeUiTest.bounds(label: String): DpRect =
        onNodeWithContentDescription(label).getBoundsInRoot()

    @Test
    fun aWeightedChildOfAnM2ColumnFillsTheRemainingHeightWithoutADiagnostic() = runComposeUiTest {
        show(
            container("root", "M2Column", "fixed", "weighted"),
            box("fixed", 20),
            box("weighted", null, extra = "\"weight\":1,"),
        )
        val total = onRoot().getBoundsInRoot().height.value
        assertEquals(20f, bounds("fixed").height.value, 1f)
        assertEquals(total - 20f, bounds("weighted").height.value, 1f, "fills the rest")
        assertEquals(
            emptyList(),
            diagnostics.filter { "weight" in it },
            "no weight outside a ColumnScope or RowScope is reported",
        )
    }

    @Test
    fun aWeightOnAChildOfAnM2BoxInsideAnM2ColumnIsReportedOnceAndNotApplied() = runComposeUiTest {
        show(
            container("root", "M2Column", "frame"),
            box("frame", null, content = "[\"inner\"]"),
            box("inner", 20, extra = "\"weight\":1,"),
        )
        assertEquals(20f, bounds("inner").height.value, 1f, "not stretched")
        assertEquals(
            1,
            diagnostics.count { "a 'weight' outside a ColumnScope or RowScope is ignored" in it },
            "$diagnostics",
        )
    }
}
