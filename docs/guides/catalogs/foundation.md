---
description: Use the 18 upstream A2UI v1.0 components that ship with AnySDUI, plus Box, Spacer, FlowRow, FlowColumn and ThemeScope.
---

# 5. The A2UI basic catalog

<figure>
<img src="../../../assets/media/form-web-light.png" alt="AnySDUI Studio showing an email field and a Submit button with the status Submitted, light theme">
<figcaption>The form scenario: a valid email is submitted and the server answers Submitted. (light theme)</figcaption>
</figure>

## Install

1. Add `dev.fediim:anysdui-compose-foundation`. It brings in Ktor and its platform engines for `Image` loading.
2. Build its validator from `contract/catalogs/compose-foundation-catalog.json`.
3. Inside this repository the companion app, the Playground and the server register it already.

## Use

1. Register `ComposeFoundationRenderer` (package `dev.fediim.anysdui.compose.foundation.anysdui.generated`) with its validator, as in [section 4](../client/multiple-catalogs.md).
2. Advertise the catalog id `https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json` in `supportedCatalogIds`.
3. Have the agent send `createSurface` with that `catalogId`.
4. To load `Image` URLs, provide an `ImageSourcePolicy` that allows the image origin. Without one, images draw a placeholder.
   To play `Video` and `AudioPlayer`, add [the media module](media.md); without it they draw a placeholder.
5. To make `openUrl` and Markdown links open, pass a `urlOpener` to the host's `FunctionRegistry`.
6. To style a host's own text outside a surface with the same Markdown (emphasis, strong, strikethrough, inline code, links and autolinks, headings, bullet, numbered and task lists, quotes, fenced code), use `Text(rememberMarkdown(text))`; links are clickable only when an `onLinkClick` is passed, and that callback gets an untrusted address: show it and ask the user before opening it, as `Text` does ([Opening links](../client/multiple-catalogs.md#opening-links)).

Details: [The A2UI basic catalog](../client/multiple-catalogs.md#the-a2ui-basic-catalog); [Loading images](../client/multiple-catalogs.md#loading-images); [Opening links](../client/multiple-catalogs.md#opening-links).

## Test

1. Run the catalog's tests:

    ```bash
    ./gradlew :anysdui-compose-foundation:jvmTest
    ```

2. Check that its schema still equals upstream's with `make test-processor`, which runs `BasicCatalogEquivalenceTest`.
3. **Manual.** Start a client, press **📱 Client**, pick **Fixtures** and choose **A2UI Basic Catalog** from the Scenario menu.
4. A pass draws all 18 components, and one input shows a failing `required` check.

---

## In depth

### The extras

Beyond the 18 upstream components, `anysdui-compose-foundation` adds five that the A2UI basic catalog does not declare: `Box` (stacks its `children`, placed by `align`), `Spacer` (`width` and `height` in dp), `FlowRow` and `FlowColumn` (wrap their `children` onto new lines, placed by `justify` and `align`) and `ThemeScope` (themes its `children` apart from the rest of the surface). Like the upstream containers they take their children as `children` and, like every component, an optional `weight`.

Every component, the 18 upstream ones included, also takes an optional `modifier`: the AnySDUI modifier list (padding, size, border, background, clickable and the rest of `ModifierOps`), an extension beyond the A2UI properties. Apart from `modifier`, the 18 schemas equal upstream's (which declare `weight` themselves), so a payload written for the upstream basic catalog stays valid. A `modifier` the renderer cannot decode is dropped; STRICT validation refuses it first. `ThemeScope` draws nothing of its own, so it ignores its `weight`, `modifier` and `@accessibility`; put them on its children.

The Material 3 theme tokens (role colours, the type scale, shapes and icons) resolve from the host's `MaterialTheme`; the catalog's id, the upstream basic catalog URL, gets the built-in Material 3 token sets (as `urn:anysdui:compose-foundation` did), so a model may name `primary`, `titleMedium` or `star` where a token is accepted (see the [theme reference](../../reference/protocol/themes-and-states.md)). The catalog's `instructions` live in `anysdui-compose-foundation/catalog-instructions.md`.

### Migrating from `anysdui-compose-basic`

`anysdui-compose-basic` was merged into this module and deleted. Change the dependency to `dev.fediim:anysdui-compose-foundation`, the imports from `dev.fediim.anysdui.compose.basic` to `dev.fediim.anysdui.compose.foundation`, and `ComposeBasicRenderer` to `ComposeFoundationRenderer`. Foundation's earlier `BasicText`, `BasicTextField`, Compose-style `Row`, `Column` and `Image` and its catalog id `urn:anysdui:compose-foundation` are gone: send `Text`, `TextField`, `Row` and `Column` with `justify` and `align`, and `Image` with `url`, on the basic catalog id.

