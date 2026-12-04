# Module Context: anysdui-compose-testing
Test kit for catalog components.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
class dev.fediim.anysdui.compose.testing.SduiTestController — Drives one surface of catalog components in a UI test: creates it from catalog registrations, updates its components and data, replaces components with stubs, and collects what the surface sends. (anysdui-compose-testing/src/commonMain/kotlin/dev/fediim/anysdui/compose/testing/SduiTestController.kt:48-158)
fun dev.fediim.anysdui.compose.testing.SduiTestSurface — Draws the surface of [controller]; in a test, call it from `setContent` of `runComposeUiTest`. (anysdui-compose-testing/src/commonMain/kotlin/dev/fediim/anysdui/compose/testing/SduiTestSurface.kt:18-28)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.compose.testing

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.FunctionRegistry
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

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

```

## L3 — Guardrails
None.

## L3 — Design Tokens
None.

## L3 — Recipes
None.
