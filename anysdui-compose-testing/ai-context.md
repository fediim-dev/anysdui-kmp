# Module Context: anysdui-compose-testing
Test kit for catalog components.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
class dev.fediim.anysdui.compose.testing.GeometryBounds — Axis-aligned bounding box in root pixel coordinates. (anysdui-compose-testing/src/commonMain/kotlin/dev/fediim/anysdui/compose/testing/LayoutGeometryCheck.kt:69)
enum dev.fediim.anysdui.compose.testing.GeometryDefectKind — Categories of layout geometry defects detected from a semantics tree. (anysdui-compose-testing/src/commonMain/kotlin/dev/fediim/anysdui/compose/testing/LayoutGeometryCheck.kt:28-40)
enum dev.fediim.anysdui.compose.testing.GeometryDefectSeverity — Severity classification for layout geometry inspection findings. (anysdui-compose-testing/src/commonMain/kotlin/dev/fediim/anysdui/compose/testing/LayoutGeometryCheck.kt:19-25)
class dev.fediim.anysdui.compose.testing.GeometryFinding — A single geometry defect or heuristic warning found on a semantics node. (anysdui-compose-testing/src/commonMain/kotlin/dev/fediim/anysdui/compose/testing/LayoutGeometryCheck.kt:85)
class dev.fediim.anysdui.compose.testing.GeometryViewport — Target viewport dimensions in pixels and pixel density for geometry verification. (anysdui-compose-testing/src/commonMain/kotlin/dev/fediim/anysdui/compose/testing/LayoutGeometryCheck.kt:49-59)
object dev.fediim.anysdui.compose.testing.LayoutGeometryCheck — Stateless Compose semantics geometry inspector for detecting hard layout defects and soft usability heuristics without platform-specific views. (anysdui-compose-testing/src/commonMain/kotlin/dev/fediim/anysdui/compose/testing/LayoutGeometryCheck.kt:97-325)
class dev.fediim.anysdui.compose.testing.SduiTestController — Drives one surface of catalog components in a UI test: creates it from catalog registrations, updates its components and data, replaces components with stubs, and collects what the surface sends. (anysdui-compose-testing/src/commonMain/kotlin/dev/fediim/anysdui/compose/testing/SduiTestController.kt:48-158)
fun dev.fediim.anysdui.compose.testing.SduiTestSurface — Draws the surface of [controller]; in a test, call it from `setContent` of `runComposeUiTest`. (anysdui-compose-testing/src/commonMain/kotlin/dev/fediim/anysdui/compose/testing/SduiTestSurface.kt:18-28)
fun dev.fediim.anysdui.compose.testing.checkLayoutGeometry — Inspects the unmerged semantics tree of this [ComposeUiTest] host for layout geometry defects against [viewport] and [minTouchTargetDp]. (anysdui-compose-testing/src/commonMain/kotlin/dev/fediim/anysdui/compose/testing/LayoutGeometryCheck.kt:332-345)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.compose.testing

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.ComposeUiTest
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.FunctionRegistry
import kotlin.enums.EnumEntries
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * @property left Left coordinate in pixels.
 *  @property top Top coordinate in pixels.
 *  @property right Right coordinate in pixels.
 *  @property bottom Bottom coordinate in pixels.
 */
data class GeometryBounds {
    val left: Float
    val top: Float
    val right: Float
    val bottom: Float
}

enum GeometryDefectKind : Enum<GeometryDefectKind> {
    val entries: EnumEntries<GeometryDefectKind>
}

enum GeometryDefectSeverity : Enum<GeometryDefectSeverity> {
    val entries: EnumEntries<GeometryDefectSeverity>
}

/**
 * @property kind Category of defect detected.
 *  @property severity Whether the finding is blocking ([GeometryDefectSeverity.HARD]) or advisory.
 *  @property nodeId Semantics node identifier where the finding occurred.
 *  @property bounds Root-space bounding box of the affected node in pixels.
 *  @property detail Human-readable diagnostic describing the measurements and threshold.
 */
data class GeometryFinding {
    val kind: GeometryDefectKind
    val severity: GeometryDefectSeverity
    val nodeId: Int
    val bounds: GeometryBounds
    val detail: String
}

/**
 * @property widthPx Viewport width in physical pixels.
 *  @property heightPx Viewport height in physical pixels.
 *  @property density Display density scale factor used to convert pixels to dp.
 */
data class GeometryViewport {
    val widthPx: Int
    val heightPx: Int
    val density: Float
}

object LayoutGeometryCheck {
    // [Invariant] Scrollable containers and their descendants are excluded from
    fun inspectSemanticsNodes(nodes: List<SemanticsNode>, viewport: GeometryViewport, density: Float, minTouchTargetDp: Float): List<GeometryFinding>
    constructor()
}

/**
 * Draw the surface with [SduiTestSurface] inside `runComposeUiTest`.
 * 
 *  the registrations, each renderer wrapped only to look up stubs, so catalog routing, resource
 *  resolution and readiness behave as without the kit. [Invariant] The host validates in LENIENT
 *  mode, with no limits, set explicitly: a component that fails validation is replaced by an error
 *  text node and reported in [errors], never thrown. [SideEffects] Messages the surface sends are
 *  recorded and go nowhere: there is no agent.
 * 
 *  Threading: call the mutating members ([createSurface], [updateComponents], [updateDataModel],
 *  [stubById], [stubByComponent]) on the test thread, then call `waitForIdle()` before asserting.
 *  The UI test environment applies pending snapshot changes and recomposes in `waitForIdle()`.
 * 
 *  [functionRegistry] is the host's function registry; pass one with the MCP data functions
 *  registered to run them locally.
 * 
 *  @throws IllegalArgumentException if `registrations` is empty.
 */
// [Invariant] One surface, [surfaceId]; every message the controller applies targets it.
// [Invariant] The controller renders through production code: [host] is a [SurfaceHost] built from
class SduiTestController : AutoCloseable {
    val surfaceId: String
    val host: SurfaceHost
    val actions: List<Action>
    val errors: List<A2uiError>
    // [Invariant] Only the component with id `root` is drawn, as the root; the host never falls
    fun createSurface(components: List<JsonObject>, dataModel: JsonObject?, catalogId: String): Unit
    fun updateComponents(components: List<JsonObject>): Unit
    fun updateDataModel(path: String, value: JsonElement): Unit
    fun value(path: String): JsonElement?
    // [Invariant] An id stub wins over a [stubByComponent] stub. [Invariant] A stubbed node is
    fun stubById(id: String, content: @Composable Function1<ComponentNode, Unit>): Unit
    fun stubByComponent(name: String, content: @Composable Function1<ComponentNode, Unit>): Unit
    override fun close(): Unit
    constructor(registrations: List<CatalogRegistration<CatalogRenderer>>, surfaceId: String, functionRegistry: FunctionRegistry<SurfaceHost>)
}

/**
 * [onRenderError] is called in composition, with the id of the component and the error, when a
 *  component fails to render: a decode failure, a reference cycle, or a depth or budget limit. The
 *  default throws an `AssertionError` naming the component and carrying the error as its cause,
 *  which fails the test. [Invariant] An unknown component or a missing required property never
 *  reaches it: the LENIENT host replaces such a component at ingress, so assert that
 *  [SduiTestController.errors] is empty. [Anti-Pattern] A [onRenderError] that returns draws nothing
 *  in place of the failed component.
 */
fun SduiTestSurface(controller: SduiTestController, onRenderError: Function2<String, Throwable, Unit>): Unit

fun ComposeUiTest.checkLayoutGeometry(viewport: GeometryViewport, minTouchTargetDp: Float): List<GeometryFinding>

```

## L3 — Guardrails
None.

## L3 — Design Tokens
None.

## L3 — Recipes
None.
