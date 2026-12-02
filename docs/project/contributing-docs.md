---
description: How the documentation is organised, which page type and callout to use, and where a new page goes.
---

# Contributing to the docs

The docs are Markdown pages under `docs/`, built by MkDocs with the Material theme. `make docs-check` builds the site in strict mode and parses every Mermaid diagram, so a broken link or diagram fails the check.

## Page types

| Type | What it holds | Example |
|---|---|---|
| Landing | A short introduction to a section and one card per page or sub-section. It holds no reference text. | [Guides](../guides/index.md) |
| Guide | Steps to reach one result, in the order a reader does them: install, use, test. One topic per page. | [Quickstart](../get-started/quickstart.md) |
| Reference | Exact behaviour a reader looks up: wire format, options, rules. It says what holds, not how to get there. | [Protocol](../reference/protocol/index.md) |
| Tutorial | One worked example from start to end, with every step shown. | [Design-system chatbot](../tutorials/design-system-chatbot.md) |
| RFC | A design proposal with its decision and the alternatives it rejected. | [RFCs](../rfc/index.md) |

## Callouts

Use the admonitions below, and only when the text would otherwise be missed.

- `!!! note` for a fact the reader may want but does not need to continue.
- `!!! tip "Key point"` for the one thing a section depends on.
- `!!! warning "Caution"` for a step that can fail or lose work.
- `!!! danger "Warning"` for an action that is destructive or insecure.

## Adding a page

1. Put the page in the folder of its section, for example `docs/guides/server/` for a server guide.
2. Start the file with front matter that has a one-sentence `description:`; it becomes the page's `<meta name="description">`.
3. Add the page to `nav:` in `mkdocs.yml`, in its section.
4. Add a card for it to the section's landing page.
5. Link to the source of truth instead of repeating it, and run `make docs-check` before you open a pull request.
