---
description: Combine components from several catalogs in one surface tree, including the A2UI basic catalog.
---

# 4. Multiple catalogs on one surface

## Install

1. Add one artifact per catalog, for example `anysdui-compose-foundation` beside your own design system.
2. Have each catalog's `catalog.json` at hand; the validator of each registration is built from it.

## Use

1. Pair each renderer with its validator:

    ```kotlin
    val registrations = remember {
        listOf(
            CatalogRegistration(ComposeFoundationRenderer, foundationValidator),
            CatalogRegistration(ComposeMaterial3Renderer, designSystemValidator)
        )
    }
    ```

2. Create a `SurfaceHost` with `registrations = registrations`, and feed it from a `LaunchedEffect` that collects `transport.incoming` into `host.apply`.
3. Draw it with `SduiSurface(host = host)`.
4. In the layout, give a component from a catalog other than the surface's default its own `@catalogId`:

    ```json
    { "id": "label", "component": "BasicText", "@catalogId": "urn:anysdui:compose-foundation:1.12.0", "text": "Hello" }
    ```

Details: [Composing Multiple Catalogs](multiple-catalogs.md#composing-multiple-catalogs); [Catalog resolution](../../reference/protocol/messages.md#catalog-resolution-mig-04).

## Test

1. Run the validator and renderer tests, which include `CompositeCatalogValidatorTest` and `CompositeCatalogRendererTest`:

    ```bash
    make test-validation
    ```

    ```bash
    make test-runtime
    ```

2. A component that names no catalog and is not in the surface's default fails validation as `Unknown component`; that message in your own app means step 4 of Use was skipped.

---

## In depth

### Composing Multiple Catalogs
When a single surface mixes components from multiple catalogs (e.g., foundation basic components and custom design system components), bind each catalog's renderer and validator together using `CatalogRegistration`, so validation and rendering hold the same catalogs. Each component resolves its catalog by its own `@catalogId`, else the surface's `createSurface.catalogId` ([Catalog resolution](../../reference/protocol/messages.md#catalog-resolution-mig-04)), so a component from a catalog other than the surface default must name it. A `SurfaceHost` does not collect its transport: remember the host and feed it from a `LaunchedEffect`, as below. Where your code names the type of the list (a parameter, a return type), it is `List<CatalogRegistration<CatalogRenderer>>`; `remember { listOf(…) }` as below needs no type. A host that only validates can pair any `CatalogIdentity` (an object with the catalog's id) with its validator and call `toValidator()` from `anysdui-validation` alone, without a renderer that draws.

```kotlin
val registrations = remember {
    listOf(
        CatalogRegistration(ComposeFoundationRenderer, foundationValidator),
        CatalogRegistration(ComposeMaterial3Renderer, designSystemValidator)
    )
}

val host = remember(transport) {
    SurfaceHost(
        transport = transport,
        registrations = registrations,
        validationMode = ValidationMode.LENIENT
    )
}

LaunchedEffect(host, transport) {
    transport.incoming.collect { message -> host.apply(message) }
}

// Render directly using host's registered catalogs:
SduiSurface(
    host = host
)

// Or pass registrations explicitly:
SduiSurface(
    host = host,
    registrations = registrations
)
```

Alternatively, you can aggregate renderers and validators individually using `CompositeCatalogRenderer` and `CompositeCatalogValidator`:

```kotlin
val renderers = remember { listOf(ComposeFoundationRenderer, ComposeMaterial3Renderer) }

val compositeValidator = remember { CompositeCatalogValidator.of(foundationValidator, designSystemValidator) }

val host = remember(transport) {
    SurfaceHost(
        transport = transport,
        validator = compositeValidator,
        validationMode = ValidationMode.LENIENT
    )
}

LaunchedEffect(host, transport) {
    transport.incoming.collect { message -> host.apply(message) }
}

SduiSurface(
    host = host,
    renderers = renderers
)
```

`SduiSurface` automatically collapses single-element lists to the item itself and wraps multi-element lists in `CompositeCatalogRenderer` (passing an empty list throws `IllegalArgumentException`). When multi-catalog renderers and host validators are supplied, `SduiSurface` eagerly verifies that the catalog lists match (`compositeRenderer.supportedCatalogIds == compositeValidator.supportedCatalogIds`), throwing `IllegalArgumentException` on mismatch. Both `CompositeCatalogRenderer` and `CompositeCatalogValidator` look a component's catalog up by `@catalogId` in O(1) time, so each catalog's `$defs` schema definitions stay isolated and two catalogs may declare the same component name. There is no fallback by name: a component whose resolved catalog does not declare it fails validation as `Unknown component` and renders as the unknown-component placeholder, which is a zero-size node; the agent is sent `UNKNOWN_COMPONENT_TYPE`. Both composites require distinct catalog ids, and a multi-catalog validator refuses a catalog that declares a `protocolVersion` other than `1.0`.

```json
[
  { "id": "hero", "component": "M3Card", "content": ["label"] },
  { "id": "label", "component": "BasicText", "@catalogId": "urn:anysdui:compose-foundation:1.12.0", "text": "Hello" }
]
```

#### No `$ref` across catalogs

A catalog cannot inherit from another catalog with a `$ref` into its `components` or `functions`. A protocol v1.0 catalog may reference only itself (`#/…`), the protocol's `common_types.json#/$defs/…`, the bare `catalog.json` placeholder and its own `anysdui_types.<slug>.json#/$defs/…`. Any other `$ref` makes loading fail: `RcCatalog.fromJson` throws `RcCatalogException`, `CatalogValidator.fromJsonObject` throws `IllegalArgumentException`, and the agent throws `A2uiCatalogException`, each with "Unsupported external $ref". The protocol's [Cross-Catalog References](https://github.com/google/A2UI/blob/ccf5dc20d0b0ed041b03e3913d807420ff45e178/specification/v1_0/docs/a2ui_protocol.md) no longer describe such a link.

To use components of two catalogs in one surface, name the catalog of each component with `@catalogId`, as in the example above. To reuse a component's shape, copy it into your own catalog.

#### The A2UI basic catalog

`anysdui-compose-basic` implements the 18 components of the A2UI v1.0 basic catalog. Its id is upstream's URL, `https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json`, so an agent written against the upstream catalog can target it unchanged. Use it when the agent is not yours; use a design-system catalog when you control both sides and want your own components.

Register `ComposeBasicRenderer` with a validator built from its `catalog.json` (vendored as `contract/catalogs/compose-basic-catalog.json`), like any other catalog. Ten of its names (`Column`, `Row`, `List`, `Tabs`, `Modal`, `ChoicePicker`, `DateTimeInput`, `Image`, `Video`, `AudioPlayer`) also exist in the foundation catalog with different properties. Resolution is by `@catalogId`, never by name, so both can be registered; a surface whose `createSurface.catalogId` is the basic id gets the basic ones.

The companion app, the Playground and the server register it last, and the app advertises its id in `supportedCatalogIds`. The server's A2A agent card lists it too, because the server discovers catalogs from `contract/catalogs/*-catalog.json`. `contract/fixtures/basic-all-components.json` uses every component, binds each input to a `/form` path and carries one failing `required` check; the Client panel's **Fixtures** mode shows it as "A2UI Basic Catalog".

##### Layout: stretch and scrolling

`align: stretch` is the default of `Row`, `Column` and `List`. A column's children are as wide as the column, a row's children as tall as its tallest child, and the surface's root fills the surface's width. `Button`, `TextField`, `DateTimeInput`, `Slider` and `Card` widen with their box; `CheckBox` and `ChoicePicker` keep their content at the start of it; `Icon`, `Image` and `Divider` are not resized. `justify: stretch` is the same as `start`: along the main axis a child grows only through `weight`. `List` scrolls in its direction when its items do not fit; inside another scrolling container of the same direction it is laid out at full length (up to 32 767 px) and the outer one scrolls. A `List` with a template child composes only the rows in view; its rows are keyed by the item's `id`, else by index, as in [Row identity](../../reference/protocol/data-binding.md#function-calls-in-dynamic-values).

Limits that keep measuring an agent-chosen layout bounded:

- A container sizes itself to its children by asking for their intrinsic size, which Compose answers in time exponential in the nesting depth of rows and columns. So a container asks only when at most 8 levels of components hang below it. A deeper container still stretches its children when its parent has already fixed its size on that axis (a column in a stretched column, any depth below the root); otherwise it draws `stretch` as start. The 8-level limit is final (operator decision 2026-10-21): deeper unfixed rows and columns keep drawing `stretch` as start. That check reads each component's own properties and every theme layer for its type. Independently of it, the question itself stops after passing through 8 basic-catalog components. That second limit does not count components of another catalog, so a deep chain of those placed below a basic container is bounded only by the first check.
- A component that cannot report an intrinsic size (a `SubcomposeLayout`: `LazyColumn`, `BoxWithConstraints`) switches stretching off for the basic container above it, which then keeps its children at their own size for as long as it stays composed (scrolling it out of view does not reset it; switching away from its tab does). A basic `List` with a template child does this, so a basic container that would ask its children's size (a template `List` inside a `Row`) keeps them at their own size; keep it in mind for components of your own catalog that are placed inside basic-catalog containers.
- A stretched row (or column) whose children's intrinsic size is larger than the constraint encoding holds (about 2^18 px on the stretched axis under an unbounded parent) is cut to what fits, and its content is clipped.
- Only a container's direct children are stretched, and only basic-catalog components: one from another catalog inside a basic `Column` keeps its own size.
- A column that nothing stretches (in a row without `weight`, in a card of its own size) is as wide as its widest child. `Tabs` and `Slider` take all the width such a column can get, and are 360 dp wide where nothing limits the width (inside a horizontal `List`); a tab's page and a `Modal`'s content are stretched to the full width of the tab row or dialog, so a dialog is as wide as Material allows rather than as its content needs.

##### Opening links
An `openUrl` action, and a Markdown link in the basic `Text`, opens nothing until the host is given a hand-off: `SurfaceHost(…, functionRegistry = FunctionRegistry.default(urlOpener = { url -> … }))`. The runtime calls it on the UI thread, after its URL checks and the user's confirmation, with the URL as the agent sent it except that the scheme is lower-cased (`HTTPS://` becomes `https://`; Android intent filters match schemes case-sensitively). On web, open with `window.open(url, "_blank", "noopener,noreferrer")`. On Android, start an `ACTION_VIEW` intent with `CATEGORY_BROWSABLE` from the application context. That way an agent's URL reaches only activities that accept links from the web, and the opener holds no Activity:

```kotlin
val app = LocalContext.current.applicationContext
val urlOpener: (String) -> Unit = { url ->
    app.startActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}
```

If no browsable activity handles the URL, `startActivity` throws `ActivityNotFoundException`. The runtime catches it and reports that the urlOpener failed. Elsewhere, Compose's `LocalUriHandler.current.openUri` is enough. The sample app's `rememberUrlOpener()` does all three. The rules are in [Running a renderer function from an action](../../reference/protocol/actions-and-checks.md#running-a-renderer-function-from-an-action).

##### Calling a renderer function with a surface

A `callRendererFunction` may carry a `surfaceId`; on the server, `catalog.callRendererFunction(call, args, surfaceId = "s1")`. The renderer evaluates the call's arguments before the handler runs: a `{"@path": "/a"}` argument reads `/a` of that surface's data model, and a literal reaches the handler unchanged. Without a `surfaceId` the arguments read an empty data model, so a `@path` gives null; the renderer never guesses a surface. `INVALID_FUNCTION_CALL` answers an unknown surface, an argument that reads a path of a surface created with `sendDataModel` false (the data would travel back to the agent in the answer; a call with literal arguments only still runs), and arguments that could not be evaluated. The answers are in [`callRendererFunction`](../../reference/protocol/messages.md#callrendererfunction-server-client).

##### Loading images

`Image` fetches nothing by default: it draws a labelled placeholder until the app allows the image's origin. Provide an `ImageSourcePolicy` around the surface (Markdown images in `anysdui-compose-markdown` use this policy on iOS and Web only; on Android and Desktop they accept any public https URL):

```kotlin
CompositionLocalProvider(
    LocalImageSourcePolicy provides ImageSourcePolicy(allowedOrigins = setOf("https://img.example.com"))
) {
    SduiSurface(host, surfaceId, renderer)
}
```

- An origin is written `scheme://host[:port]`, with no path and no wildcard; an entry in any other form matches nothing. `https://img.example.com` and `https://img.example.com:443` are the same origin.
- Only `https` is loaded. `allowInsecureLoopback = true` (development only) also allows a listed loopback origin such as `http://localhost:8080`; without it loopback is refused even when listed.
- An address written as an IP literal in a private, loopback, link-local or otherwise reserved range is refused even when listed, and so is any IPv6 literal other than `[::1]`.
- A root-relative URL such as `/playground/images/<key>/<sha>` (what the Playground server sends) is refused unless `baseOrigin` names the server, written `scheme://host[:port]` like an allowlist entry. It is joined to the URL as text, and the result must pass every rule here, so the same origin must be in `allowedOrigins`; `//host/…` and `/\host/…` are refused. `baseOrigin` is no exemption: a server on a private address (such as the Android emulator's `10.0.2.2`) stays refused by the address guard, so use `adb reverse` and a loopback origin with `allowInsecureLoopback` in development.
- At most 5 redirects are followed, each re-checked against the same rules; a redirect from `https` to `http` is refused.
- The image is drawn at its own pixel size, scaled by `fit` when its parent constrains it; `variant` is not applied yet.
- Limits: PNG, JPEG, GIF, WebP or BMP; at most 10 MB; at most 4 096 pixels on a side. Anything else draws the placeholder with a short reason that never quotes the URL.
- Requests carry no cookies, credentials or `Referer`, and use a client separate from any agent connection. Decoded images are kept in memory only, up to 32 MB, least recently used first.
- Per process, 6 images load at once and the rest wait; the same URL loading twice is fetched once. Images on screen hold up to 256 MiB of decoded pixels; an image past that draws the placeholder with the reason "images on screen already use the memory allowed" until it leaves the screen and comes back, or its URL or source policy changes. The 32 MB cache above is not counted in the 256 MiB. Still allow only origins you trust to serve reasonable images. Surfaces that show images must be composed on the main thread, as the image loader's bookkeeping is not shared across threads.

What the address check covers differs per target. On JVM and Android a name that resolves to a blocked address is refused at connect time, with no proxy. On iOS, JS and WasmJs the address of a host name is not checked; the controls are the allowlist, the refusal of blocked IP literals, and the per-hop re-check, so an allowed origin that resolves to a private address is fetched. In a browser a redirect cannot be read and is refused, requests go with `credentials: "omit"` and no referrer, and the image host must send CORS headers or the fetch fails to the placeholder. This is why the any-https mode for Markdown images exists only where the connect-time address check runs.

The companion app and the Playground provide no policy, so their basic-catalog images draw the placeholder.

Validating outside a `SurfaceHost`, pass the surface default yourself: `compositeValidator.validateTree(components, surfaceId, ValidationMode.STRICT, defaultCatalogId = "urn:anysdui:compose-material3:1.12.0-alpha03")`. A multi-catalog validator has no default of its own.

