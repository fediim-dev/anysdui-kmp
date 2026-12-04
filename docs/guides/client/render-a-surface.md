---
description: Show a server-driven screen in a Compose Multiplatform app and wire its data and events.
---

# 3. Rendering a surface

## Install

1. Add a catalog artifact to the app module; it brings `anysdui-runtime`.
2. Add `dev.fediim:anysdui-transport-ktor` for `WebSocketTransport`. `FixtureTransport`, which replays message JSON without a server, is in the runtime.

## Use

1. Start a server to connect to; [Run with Docker](../../get-started/docker.md) shows how.

2. Create the transport and the surface state:

    ```kotlin
    val transport = remember {
        WebSocketTransport(
            host = "localhost",
            port = 8081,
            supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03")
        )
    }

    val surfaceState = remember(transport) {
        SurfaceState(
            surfaceId = "my_dynamic_screen",
            catalogId = "urn:anysdui:compose-material3:1.12.0-alpha03",
            transport = transport
        )
    }
    ```

3. Feed incoming messages to the state:

    ```kotlin
    LaunchedEffect(surfaceState, transport) {
        transport.incoming.collect { message ->
            surfaceState.apply(message)
        }
    }
    ```

4. Draw it with the catalog's generated renderer:

    ```kotlin
    SduiSurface(
        state = surfaceState,
        renderer = ComposeMaterial3Renderer
    )
    ```

5. To let a field write back to the data model, the server binds its `value` to a path: `{"@path": "/form/name"}`.

Details: [Client Developer Integration](render-a-surface.md#2-client-developer-integration) for loading and error slots and action interceptors; [Two-way binding](../catalog/annotate-components.md#two-way-binding); [Examples Walkthrough](../../get-started/samples.md) for the message sequence of a counter and a form.

## Test

1. Run the runtime and transport tests:

    ```bash
    make test-runtime
    ```

    ```bash
    ./gradlew :anysdui-transport-ktor:jvmTest
    ```

---

## In depth

### 2. Client Developer Integration

To render server-driven screens in your Compose Multiplatform app:

### Step 1: Establish the State and Transport
Instantiate a `SurfaceState` and a communication transport (e.g. `WebSocketTransport` or `FixtureTransport`). `WebSocketTransport` comes from `dev.fediim:anysdui-transport-ktor`, a dependency beside the runtime ([publishing](../release/publishing.md)); `FixtureTransport` is in the runtime:

```kotlin
val transport = remember {
    WebSocketTransport(
        host = "localhost",
        port = 8081,
        supportedCatalogIds = listOf("urn:anysdui:compose-material3:1.12.0-alpha03")
    )
}

val surfaceState = remember(transport) {
    SurfaceState(
        surfaceId = "my_dynamic_screen",
        catalogId = "urn:anysdui:compose-material3:1.12.0-alpha03",
        transport = transport
    )
}
```

### Step 2: Bind Incoming Messages to the State
Collect message streams in a LaunchedEffect:
```kotlin
LaunchedEffect(surfaceState, transport) {
    transport.incoming.collect { message ->
        surfaceState.apply(message)
    }
}
```

### Step 3: Render the Surface
Place the `SduiSurface` host composable in your UI tree, passing in your generated catalog renderer (e.g., `ComposeMaterial3Renderer`):
```kotlin
SduiSurface(
    state = surfaceState,
    renderer = ComposeMaterial3Renderer
)
```

### Loading and error slots

`SduiSurface` takes two optional slots. Name the arguments: a trailing lambda binds to `loadingComponent`. Pass lambdas that stay the same instance across recompositions (written inline in a composable, as below, or remembered); a new instance each pass makes a new render scope.

```kotlin
SduiSurface(
    state = surfaceState,
    renderer = ComposeMaterial3Renderer,
    errorComponent = { node, error -> MyErrorTile(node.id, error) },
    loadingComponent = { componentId -> MySkeleton() }
)
```

- `loadingComponent` is drawn in place of a component that is not ready, and in place of a child id that is not on the surface yet (without the slot that case draws the "Missing component reference" placeholder). It receives the component id as the agent sent it. Nothing times out; an app that wants a timeout runs it in the slot.
- `errorComponent` replaces the built-in placeholder a renderer draws for a node with `RenderErrorComponent(node, error)`: a property that failed to decode, a reference cycle, the depth limit, and the render budget when the refused component is on the surface. It does not replace the placeholder for a child id that is missing. The default placeholder of an unknown component type and of a reference cycle is a zero-size node. A hook replaces how that node is drawn and never what is sent: the agent is sent `UNKNOWN_COMPONENT_TYPE` or `CYCLIC_REFERENCE` either way.

For a Material 3 surface, `LoadingPlaceholder` (anysdui-compose-material3) is a ready slot: `loadingComponent = { componentId -> LoadingPlaceholder(componentId) }`. It is a shimmer, and placeholders on screen sweep in sync. It is static under reduced motion (the platform setting or `MotionPolicy.REDUCED`). Its content description is "Loading".

A hand-written renderer decides readiness by overriding `CatalogRenderer.isReady`, usually with `scope.isResolved(node, "title")`; a renderer that hands `Render` on to another must hand `isReady` on too. A container can ask about a child before drawing it with `scope.childState(childId)`: `LOADING` (not arrived, or not ready), `READY`, or `FAILED` (no renderer draws that component). `READY` does not promise an error-free render: a required property with no value still draws the error placeholder when the child composes.

On a STRICT validating host, and so over A2A, a parent sent before its child is still rejected at ingress, unless the host is given `beginTurn()` and `endTurn()` (`A2aTransport` `onTurnStart` and `onTurnEnd`), which let the child arrive later in the same turn and report it if it never does (a message applied with a `ValidationConfig` is judged by its flags, not by the turn); see [Ingress integrity](../../reference/protocol/messages.md#ingress-integrity).

### Intercepting actions

An `ActionInterceptor` sees each `event` action before it is sent to the agent. It returns the action, a changed copy, or `null` to consume it.

- **Whole host:** pass `actionInterceptors` to `SurfaceHost`; they run in list order.
  ```kotlin
  val host = SurfaceHost(
      transport = transport,
      actionInterceptors = listOf(ActionInterceptor { action -> analytics.track(action.name); action })
  )
  ```
- **Around a component's children:** a container (a modal, a sheet, a wizard) wraps its children in `scope.WithActionInterceptor` and renders them through the scope it is handed. Pass a remembered interceptor.
  ```kotlin
  val closeOnDismiss = remember(onClose) { ActionInterceptor { action -> if (action.name == "dismiss") { onClose(); null } else action } }
  scope.WithActionInterceptor(closeOnDismiss) { inner -> inner.RenderChildren(node, "children") }
  ```

Order: the innermost `WithActionInterceptor`, then the ones further out, then the host's list, then the transport. Each interceptor receives the previous one's result; the first `null` ends the chain and nothing is sent. An interceptor that throws counts as consuming and reports one diagnostic (a `CancellationException` is rethrown to the event handler instead).

Interceptors run synchronously in the event handler. To ask the user first, consume the action and send it later with `transport.send`; an action sent that way passes no interceptor. A changed action is sent as returned, without validation. `functionCall` actions (`openUrl` included) pass no interceptor.

