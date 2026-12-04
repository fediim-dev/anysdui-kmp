---
description: Use the 18 upstream A2UI v1.0 components that ship with AnySDUI.
---

# 5. The A2UI basic catalog

<figure>
<img src="../../../assets/media/form-web-light.png" alt="AnySDUI Studio showing an email field and a Submit button with the status Submitted, light theme">
<figcaption>The form scenario: a valid email is submitted and the server answers Submitted. (light theme)</figcaption>
</figure>

## Install

1. Add `dev.fediim:anysdui-compose-basic`.
2. Build its validator from `contract/catalogs/compose-basic-catalog.json`.
3. Inside this repository the companion app, the Playground and the server register it already.

## Use

1. Register `ComposeBasicRenderer` with its validator, as in [section 4](../client/multiple-catalogs.md).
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
    ./gradlew :anysdui-compose-basic:jvmTest
    ```

2. Check that its schema still equals upstream's with `make test-processor`, which runs `BasicCatalogEquivalenceTest`.
3. **Manual.** Start a client, press **📱 Client**, pick **Fixtures** and choose **A2UI Basic Catalog** from the Scenario menu.
4. A pass draws all 18 components, and one input shows a failing `required` check.

---

