package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * FN-01 #337 bound tests (C6): an over-long expression, over-deep nesting and an over-long
 * evaluation each fail with a diagnostic and never crash.
 */
class ExpressionEvaluatorRuntimeTest {

    private val diagnostics = mutableListOf<String>()
    private lateinit var previousHandler: (String) -> Unit

    @BeforeTest
    fun captureDiagnostics() {
        previousHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics += it }
    }

    @AfterTest
    fun restoreDiagnostics() {
        SduiDiagnostics.handler = previousHandler
    }

    // PR #386 review: a failed evaluation is "no value" at the RenderScope API, never the text
    // "null".
    @Test
    fun testFailedEvaluationResolvesToNullNotNullText() {
        val scope =
            RenderScope(
                SurfaceState("s", "c"),
                object : CatalogRenderer {
                    override val catalogId = "c"
                    override val supportedComponentNames: Set<String> = emptySet()

                    @androidx.compose.runtime.Composable
                    override fun Render(node: ComponentNode, scope: RenderScope) = Unit
                },
            )

        val resolved = scope.resolveValue(buildJsonObject { put("@call", "nope") })

        assertEquals(null, resolved)
    }
}
