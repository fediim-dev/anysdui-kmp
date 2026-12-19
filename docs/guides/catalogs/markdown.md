---
description: Render long-form GitHub-flavoured Markdown on every target with the Markdown catalog.
---

# 27. The Markdown catalog

## Install

1. Add `dev.fediim:anysdui-compose-markdown`. It loads images through `anysdui-compose-foundation`'s image loader, which it brings in (and with it Ktor and its engines). It parses with `org.jetbrains:markdown` 0.7.18, colours code with `dev.snipme:highlights` 1.2.0 and draws with Compose on Android, Desktop, iOS and Web; no other module carries those libraries.

## Use

1. Show Markdown in your own screen with the `Markdown` composable. Pass `onLinkClick` to make links clickable; without it a link reads as plain text.

    ```kotlin
    Markdown(text = notes, onLinkClick = { destination -> confirmAndOpen(destination) })
    ```

    Images are alt text until you pass `loadImages = true`; see [Images](#the-markdown-catalog).

2. Or let an agent send it. Register `ComposeMarkdownRenderer` with a validator built from `contract/catalogs/compose-markdown-catalog.json`, advertise `urn:anysdui:compose-markdown:1.0.0` in `supportedCatalogIds`, and send a surface with one `Markdown` component and its `text`, as in `contract/catalogs/compose-markdown/examples/markdown-release-notes.json`. An agent's `loadImages` property loads images only where you also provide `LocalMarkdownImageLoading provides true`.

Details: [The Markdown catalog](markdown.md#the-markdown-catalog).

## Test

1. Run the catalog's parse, bounds, render, highlighting, recomposition, async, link and image tests:

    ```bash
    ./gradlew :anysdui-compose-markdown:jvmTest
    ```

2. Run the vendored-catalog checks with `make test-protocol`.

## In depth

### The Markdown catalog

`anysdui-compose-markdown` (`urn:anysdui:compose-markdown:1.0.0`) has one SDUI component, `Markdown`, with one required property, `text`, and one optional property, `loadImages`, and one composable for your own code, `Markdown(text, modifier, loadImages, onLinkClick)`. Both draw the same blocks. A `Markdown` component without `text` fails STRICT validation with an error that names `text`.

**Elements.** Headings 1 to 6 (ATX and setext), bullet, numbered and task lists with nested lists, quotes inside quotes, a horizontal rule, fenced and indented code, tables with per-column alignment, bold, italic, strikethrough, inline code, links, autolinks and hard line breaks. A numbered list starts at the number it is written with. A task item shows a read-only checkbox with its state, and has no click action. A GitHub alert is drawn as a quote. A table scrolls horizontally, and so does a code block.

**Shown as text or code, not drawn.**

- Mermaid diagrams and math are shown as code: a `mermaid` fence is labelled "Mermaid", a `$$ ... $$` paragraph is a code box, and `$a_b$` is math text, never emphasis.
- An image is shown as its alt text unless images are enabled (see **Images**).
- Raw HTML and `==highlight==` stay as written. A link definition is dropped, and a reference link shows its label.
- A backslash before ASCII punctuation is removed.

**Code.** Each fenced or indented code block has a label row (the language, or "Mermaid") and a Copy button that puts the code on the clipboard as one plain-text entry.

- A fenced block in a known language is coloured: kotlin (`kt`, `kts`), java, javascript (`js`, `jsx`, `mjs`, `cjs`), typescript (`ts`, `tsx`), python (`py`), shell (`sh`, `bash`, `zsh`), yaml (`yml`), swift, rust (`rs`), go (`golang`), c (`h`), cpp (`c++`, `cc`, `cxx`, `hpp`), csharp (`cs`), dart, ruby (`rb`), php, perl (`pl`) and coffeescript (`coffee`), matched without regard to case. YAML is coloured for comments, strings, numbers and punctuation only.
- Unknown or missing languages, Mermaid, math and indented blocks stay plain text.
- The colours come from Material 3 theme roles, so a theme change recolours without analysing again; the roles are listed on `CodeColors` in [CodeHighlighting.kt](https://github.com/fediim-dev/anysdui-kmp/blob/main/anysdui-compose-markdown/src/commonMain/kotlin/dev/fediim/anysdui/compose/markdown/CodeHighlighting.kt). Copy still puts plain text on the clipboard.

Characters that could hide or reorder code are shown as `<U+XXXX>`, the same in the box and in what Copy writes: bidi controls and marks, zero-width characters, tag characters and a carriage return not followed by a line feed.

**Links.** A link is clickable only when a destination passes the same host check `openUrl` applies, which means an http or https address with a host. A refused destination (`javascript:`, a relative path, `www.example.com` without a scheme) is plain text, and so is a reference link. With the `Markdown` component, a click runs `openUrl` as a user activation: the surface shows the host only and nothing opens before the user confirms. With no `openUrl` host, a click opens nothing and reports one diagnostic. With the composable, your `onLinkClick` gets the destination, which comes from untrusted text, and decides; show the address and ask before opening it.

**Images.** Images are off by default and an inline image is its alt text.

- Opt in with the composable's `loadImages = true`, or with the component's `loadImages` property together with the host's `LocalMarkdownImageLoading provides true`; the agent's property alone loads nothing.
- On Android and Desktop any public https URL is loaded. An http, loopback, private-literal or relative address is refused, and a name that resolves to a private address is refused when connecting. On iOS and Web only origins `LocalImageSourcePolicy` allows are loaded, exactly as for `Image`; on Web a redirect is always refused and the image host must send CORS headers.
- The limits are 10 MB and 4096 px per image and 20 images per text, counted in document order; the rest stay alt text.
- While an image loads, and when it is refused or fails, its alt text shows in a 48 dp box. A loaded image is drawn no wider than the layout or than itself, with its alt text as the content description. An image inside a link stays a link.
- An image in a table cell stays its alt text and is never loaded.
- Privacy: every fetch is visible to the image host, which learns that the text was shown. The image URL can carry data chosen by whoever wrote the text, including data-model values, to any public host on Android and Desktop, so give consent only for agents you trust with that.

**Bounds and the plain-text fallback.** Text over 64,000 characters, nesting deeper than 32 levels (quotes, lists and inline styles counted together), more than 2,000 blocks (every list item counts as one), a parse that takes over 2 seconds, or a parser failure is shown as one plain paragraph. Images past the 20th are alt text. Tables keep at most 1,000 cells in total across the document, header and padding included. Once that budget is used up, later rows and later tables are dropped. Parsing never throws. Code over 20,000 characters (as shown) is not coloured, and neither is code past a per-document cost budget (about 50 ms of analysis), spent block by block in document order, or code with more than 5,000 tokens; such code is plain text. Colouring runs off the main thread on Android, Desktop and iOS and between frames on the UI thread on Web, after the text has stayed unchanged for 150 ms.

**Performance.** Each top-level block is its own composable, so changing the last paragraph recomposes that block and no other, and adding a paragraph composes only the new one. Text of up to 8,000 characters is parsed while composing. Longer text is parsed in the background: on first load nothing is drawn until the parse finishes, and when the text changes the previous content stays until the new parse is ready.

**For the AI helper.** The catalog is supplemental: it has one component and no layout, so a tree of another catalog uses it by naming `@catalogId` `urn:anysdui:compose-markdown:1.0.0` on the node. Its `instructions` tell the model what is supported and what falls back to plain text.
