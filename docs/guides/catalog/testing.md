---
description: Test the components of your catalog on a real surface with the anysdui-compose-testing library.
---

# Test catalog components

## In depth

### Testing catalog components

`dev.fediim:anysdui-compose-testing` tests the components of a catalog on a real surface: a controller creates the surface from your catalog registrations, you update it and read what it sent, and `SduiTestSurface` draws it inside Compose `ui-test`. Declare it in a test source set only; it brings `ui-test`, the runtime and kotlinx-serialization-json as `api` ([publishing](../release/publishing.md)). The kit's coordinates and targets are in [Publishing](../release/publishing.md#coordinates); `runComposeUiTest` runs on the JVM (add `compose.desktop.currentOs` to `jvmTest`), and the other targets compile.

```kotlin
jvmTest.dependencies {
    implementation("dev.fediim:anysdui-compose-testing:<version>")
    implementation(compose.desktop.currentOs)
}
```

```kotlin
@OptIn(ExperimentalTestApi::class)
@Test
fun clickSendsTheAction() = runComposeUiTest {
    val controller = SduiTestController(listOf(CatalogRegistration(MyRenderer, myValidator)))
    controller.stubById("card") { BasicText("stubbed card") }
    controller.createSurface(
        components = listOf(rootBox, card),   // List<JsonObject>
        dataModel = buildJsonObject { put("room", "A1") },
    )
    setContent { SduiTestSurface(controller) }
    waitForIdle()

    onNodeWithText("stubbed card").performClick()
    waitForIdle()

    assertEquals("open", controller.actions.single().name)
    assertEquals(emptyList(), controller.errors)
    controller.close()
}
```

- **The root.** Only the component with id `root` is drawn, as the root; the host never falls back to the first component. A surface whose components have no `root` draws nothing.
- **Updates.** `updateComponents(…)` and `updateDataModel(path, value)` apply one message on the test thread. Call `waitForIdle()` afterwards, then assert. `value(path)` reads the data model; it is null when the path is absent.
- **Stubs.** `stubById(id) { node -> … }` and `stubByComponent(name) { node -> … }` draw your content in place of a component. An id stub wins over a name stub. A stubbed node is always ready and its children are not rendered. A stub applies in every registered catalog, and a stub added later applies at that node's next recomposition. The stub gets the `ComponentNode` only.
- **Actions and errors.** `actions` holds the `Action` messages among the newest 256 the surface sent, in order; there is no agent, so nothing answers. The `timestamp` is the wall clock: compare the other fields, or copy the timestamp from the action you got. `errors` holds what the host emitted (the newest 256).
- **Invalid components.** A LENIENT host replaces a component that is unknown or misses a required property with an `[Error: Invalid component <id>]` text node at ingress and reports it in `errors`; it never reaches a renderer and never fails the surface. Assert that `errors` is empty after `createSurface`.
- **Render errors.** `SduiTestSurface(controller)` fails the test with an `AssertionError` that names the component and carries the error as its cause, for the failures the `errorComponent` slot covers: a property that failed to decode, a reference cycle, the depth limit and the render budget (see [Loading and error slots](../client/render-a-surface.md#loading-and-error-slots)). Pass `onRenderError = { componentId, error -> … }` to record it instead; the failed component then draws nothing. A child id that is missing from the surface is not reported to it.
- **Several catalogs.** Pass all registrations; each is wrapped separately, so routing by `catalogId`, resource tokens such as colours and the child state work as in production. A component of another catalog than the surface default names its `@catalogId`.

