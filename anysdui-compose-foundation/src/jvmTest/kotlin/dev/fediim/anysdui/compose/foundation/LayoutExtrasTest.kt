package dev.fediim.anysdui.compose.foundation

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.ValidationMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject

/**
 * #2014: the extras foundation adds to the A2UI basic catalog (Box, FlowRow, ThemeScope) take their
 * children as `children`, like the basic containers do.
 */
@OptIn(ExperimentalTestApi::class)
class LayoutExtrasTest {

    private fun container(component: String, vararg ids: String, extra: String = ""): JsonObject =
        obj(
            """{"id":"root","component":"$component","children":[${ids.joinToString { "\"$it\"" }}]$extra}"""
        )

    @Test
    fun boxAndFlowRowRenderTheirChildren() = runComposeUiTest {
        for (component in listOf("Box", "FlowRow")) {
            val fx = ScopeFixture(listOf(container(component, "a", "b"), probe("a"), probe("b")))
            show(fx)
            onAllNodesWithTag("a").assertCountEquals(1)
            onAllNodesWithTag("b").assertCountEquals(1)
        }
    }

    @Test
    fun flowRowTakesJustifyAndAlign() = runComposeUiTest {
        val fx =
            ScopeFixture(
                listOf(
                    container(
                        "FlowRow",
                        "a",
                        extra = ""","justify":"spaceBetween","align":"center"""",
                    ),
                    probe("a"),
                )
            )
        show(fx)
        onAllNodesWithTag("a").assertCountEquals(1)
    }

    @Test
    fun anEmptyChildrenRendersNothingAndReportsNothing() = runComposeUiTest {
        val fx =
            ScopeFixture(
                listOf(container("Box")),
                useHost = true,
                validator = strictFoundationValidator(),
            )
        val (_, diagnostics) = capturingDiagnostics { show(fx) }
        assertEquals(emptyList(), fx.host!!.emittedErrors.toList())
        assertEquals(emptyList(), diagnostics)
        onAllNodesWithTag("a").assertCountEquals(0)
    }

    @Test
    fun aThemeScopeRendersItsChildrenUnderItsTheme() = runComposeUiTest {
        val fx =
            ScopeFixture(
                listOf(
                    container("Column", "ts"),
                    obj(
                        """{"id":"ts","component":"ThemeScope","theme":${textTheme("inner")},"children":["p1","p2"]}"""
                    ),
                    probe("p1"),
                    probe("p2"),
                ),
                textTheme("surface"),
            )
        show(fx)
        assertEquals("inner", fx.log.last("p1").text)
        assertEquals("inner", fx.log.last("p2").text)
    }

    @Test
    fun strictValidationReportsALegacyContentOrContentAlignmentOnBox() {
        for (legacy in listOf(",\"content\":[\"a\"]", ",\"contentAlignment\":\"center\"")) {
            // STRICT validation refuses the create, so no surface exists: apply to a bare host.
            val host =
                SurfaceHost(
                    transport = SentTransport(),
                    validator = strictFoundationValidator(),
                    validationMode = ValidationMode.STRICT,
                )
            host.apply(
                CreateSurface(
                    "s",
                    ComposeFoundationRenderer.catalogId,
                    components = listOf(container("Box", "a", extra = legacy), probe("a")),
                )
            )
            val errors = host.emittedErrors.filterIsInstance<A2uiError.Validation>()
            val property = if ("contentAlignment" in legacy) "contentAlignment" else "content"
            assertTrue(
                errors.any { "Unknown property '$property'" in (it.message ?: "") },
                "no undeclared-property error for $property in $errors",
            )
        }
    }
}
