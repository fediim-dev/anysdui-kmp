---
name: anysdui-design-web
description: Web overlay for AnySDUI (A2UI) payloads - layouts that reflow across breakpoints in a resizable browser window, keyboard traversal, line length, pointer and touch targets, and which web-only Material rules apply to a Compose canvas renderer. Load it after anysdui-design-core.
---

# AnySDUI design guide: web

Load this after `anysdui-design-core`; it adds only what is specific to a browser. Component and property names are from compose-material3 (`contract/catalogs/compose-material3-catalog.json`). On another catalog, use the core guide's table to find the property that carries each rule, or skip the rule where none does.

The AnySDUI web client is a Compose renderer (Wasm or Kotlin/JS) that draws the surface into one canvas element of the host page. That decides which web-only Material rules a payload can follow; see [Web-only rules and the canvas](#web-only-rules-and-the-canvas).

## Reflow across breakpoints

The material breakpoints apply to the web as well as to Android ([Breakpoints](https://m3.material.io/foundations/layout/breakpoints/overview)): compact under 600dp, medium 600–839dp, expanded 840–1199dp, large 1200–1599dp, extra-large 1600dp and up. A browser window can be resized at any moment, so one payload often has to hold across several of them.

- Build layouts that stretch rather than layouts tied to one width: give side-by-side panes or cards `{"type": "weight", "weight": 1}` and leave fixed `size` widths to small elements such as icons and avatars.
- A payload cannot read the window width and is not laid out again for a new breakpoint by itself. When the conversation tells you the window changed breakpoint, send an `updateComponents` with the layout for the new size: one column under 600dp, two panes from 840dp, a navigation bar below 600dp and a navigation rail above.
- Unless you know the width, assume compact if the user is likely on a phone browser and expanded otherwise, and say which you chose.
- Use 16dp window margins under 600dp and 24dp from 600dp up, as padding on the root container ([Compact](https://m3.material.io/foundations/layout/breakpoints/compact), [Medium](https://m3.material.io/foundations/layout/breakpoints/medium)).

## Line length

Keep body text between 40 and 60 characters per line at every breakpoint ([Breakpoints](https://m3.material.io/foundations/layout/breakpoints/overview)). On a wide window, cap the width of a text column, for example with `{"type": "sizeIn", "maxWidth": 600}`, instead of letting paragraphs run across it.

## Keyboard and focus order

From [Accessibility: flow](https://m3.material.io/foundations/designing/flow):

- Every task must work from the keyboard: Tab and Shift+Tab between controls, arrow keys within a control, Enter to activate.
- Declare navigation before content.
- Build actions from interactive components (`M3Button`, `M3IconButton`, `M3Tab` …) so that the renderer gives them keyboard focus and a visible focus state. A plain element made tappable with the `clickable` modifier needs a `role` and an `@accessibility.label`.
- The payload has no property that sets initial focus or returns focus after a dialog closes; that is the renderer's job.

## Pointer and touch targets

A web page may be used with a mouse or with a finger ([Accessibility: structure](https://m3.material.io/foundations/designing/structure)):

- When you do not know the input, keep the core guide's 48×48dp touch target: it also satisfies a pointer.
- When you know the page runs on a desktop browser with a mouse, 44×44dp is the minimum pointer target.
- Never put an action only behind hover: touch and keyboard users cannot hover.

## Web-only rules and the canvas

Material's accessibility pages carry rules that apply to HTML pages only ([Accessibility: structure](https://m3.material.io/foundations/designing/structure), [Accessibility: elements](https://m3.material.io/foundations/designing/elements)). On an AnySDUI canvas they split as follows:

| Rule | Applies to an AnySDUI payload? | What to do |
|---|---|---|
| ARIA landmarks (navigation, main, banner, complementary, contentinfo, region, form, search) | No. No catalog has a landmark property, and the surface is one element of the host page; the page around it owns its landmarks. | Emit nothing for landmarks. Make the structure clear through grouping and declaration order instead. |
| Heading levels H1–H6, one H1 per page, no skipped level | Only the structure. There are no HTML heading elements and no catalog has a heading-level property. | Follow the core guide's heading rule: one surface title, a title per section, levels by structure, shown through type roles. |
| ARIA roles on interactive elements | Yes, through the component itself. A Material component has its role built in; the `clickable` modifier takes `role`. | Use the real component; set `role` only on a `clickable` modifier. |
| Accessibility labels instead of `aria-label` and `alt` | Yes, through the envelope. | Follow the core guide's label and decoration rules. |
| Text alternatives through HTML `alt` text on `<img>` | No `<img>` exists; the label is the alternative. | See the core guide's label rule. |
| Contrast, target size, reading order | Yes, unchanged. | Follow the core guide. |

## Example

A help article for an expanded browser window: 24dp margins, a capped text column, two flexible cards that share the width, and actions at their natural width.

```json
[
  {
    "version": "1.0",
    "createSurface": {
      "surfaceId": "help_article",
      "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03"
    }
  },
  {
    "version": "1.0",
    "updateComponents": {
      "surfaceId": "help_article",
      "components": [
        {
          "id": "root",
          "component": "M3Column",
          "spacing": 24,
          "modifier": [{"type": "padding", "horizontal": 24, "vertical": 24}],
          "content": ["article_text", "options_row", "actions_row"]
        },
        {
          "id": "article_text",
          "component": "M3Column",
          "spacing": 8,
          "modifier": [{"type": "sizeIn", "maxWidth": 600}],
          "content": ["article_title", "article_body"]
        },
        {
          "id": "article_title",
          "component": "M3Text",
          "text": "Move your data",
          "style": {"type": "typography", "value": "headlineMedium"}
        },
        {
          "id": "article_body",
          "component": "M3Text",
          "text": "Export a copy of your projects, then import it into the new workspace.",
          "style": {"type": "typography", "value": "bodyLarge"}
        },
        {
          "id": "options_row",
          "component": "M3Row",
          "spacing": 8,
          "content": ["export_card", "import_card"]
        },
        {
          "id": "export_card",
          "component": "M3OutlinedCard",
          "modifier": [{"type": "weight", "weight": 1}],
          "content": ["export_column"]
        },
        {
          "id": "export_column",
          "component": "M3Column",
          "spacing": 4,
          "modifier": [{"type": "padding", "all": 16}],
          "content": ["export_title", "export_body"]
        },
        {
          "id": "export_title",
          "component": "M3Text",
          "text": "Export",
          "style": {"type": "typography", "value": "titleMedium"}
        },
        {
          "id": "export_body",
          "component": "M3Text",
          "text": "Download every project as one file.",
          "style": {"type": "typography", "value": "bodyMedium"},
          "color": {"type": "color", "value": "onSurfaceVariant"}
        },
        {
          "id": "import_card",
          "component": "M3OutlinedCard",
          "modifier": [{"type": "weight", "weight": 1}],
          "content": ["import_column"]
        },
        {
          "id": "import_column",
          "component": "M3Column",
          "spacing": 4,
          "modifier": [{"type": "padding", "all": 16}],
          "content": ["import_title", "import_body"]
        },
        {
          "id": "import_title",
          "component": "M3Text",
          "text": "Import",
          "style": {"type": "typography", "value": "titleMedium"}
        },
        {
          "id": "import_body",
          "component": "M3Text",
          "text": "Add the file to the new workspace.",
          "style": {"type": "typography", "value": "bodyMedium"},
          "color": {"type": "color", "value": "onSurfaceVariant"}
        },
        {
          "id": "actions_row",
          "component": "M3Row",
          "spacing": 8,
          "content": ["start_button", "contact_button"]
        },
        {
          "id": "start_button",
          "component": "M3Button",
          "onClick": {"event": {"name": "start_export"}},
          "content": ["start_label"]
        },
        {
          "id": "start_label",
          "component": "M3Text",
          "text": "Start export"
        },
        {
          "id": "contact_button",
          "component": "M3TextButton",
          "onClick": {"event": {"name": "contact_support"}},
          "content": ["contact_label"]
        },
        {
          "id": "contact_label",
          "component": "M3Text",
          "text": "Contact support"
        }
      ]
    }
  }
]
```
