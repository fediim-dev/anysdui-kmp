---
name: anysdui-design-desktop
description: Desktop overlay for AnySDUI (A2UI) payloads - window margins, two-pane layouts with fixed pane widths, navigation rail, pointer targets, hover and focus, keyboard traversal and line length. Load it after anysdui-design-core.
---

# AnySDUI design guide: desktop

Load this after `anysdui-design-core`; it adds only what is specific to desktop windows driven by a mouse, a trackpad and a keyboard. Component and property names are from compose-material3 (`contract/catalogs/compose-material3-catalog.json`). On another catalog, use the core guide's table to find the property that carries each rule, or skip the rule where none does.

## Use the space

Desktop windows usually open at the medium or large breakpoint (600dp and up) and can grow past 1600dp. People expect more on screen at once than on a phone ([Desktop: layout](https://m3.material.io/foundations/desktop/layout)).

- Show more content side by side rather than scaling a phone layout up. A stretched single column reads as a phone app on a big screen.
- If one pane is the right layout, cap its width and centre it, for example with `modifier` `{"type": "sizeIn", "maxWidth": 840}` with `{"type": "alignHorizontally", "alignment": "CenterHorizontally"}` on the pane column.

## Window margins and panes

From [Expanded](https://m3.material.io/foundations/layout/breakpoints/expanded) and [Large and extra-large](https://m3.material.io/foundations/layout/breakpoints/large-extra-large):

- Keep 24dp between the content and the window's start and end edges, and 24dp between panes. Carry the margin as horizontal padding on the root container and the spacer as the `spacing` of the `M3Row` that holds the panes.
- Prefer two panes from 840dp up. The common forms are list and detail, a feed, and a main pane with a supporting pane.
- In a fixed-and-flexible layout, the fixed pane is 360dp wide up to 1199dp and 412dp wide from 1200dp; the flexible pane takes the rest. Set the fixed pane with `modifier` `{"type": "size", "width": 360}` (or 412) and the flexible pane with `{"type": "weight", "weight": 1}`.
- In a split layout with two flexible panes, give both weight 1 so the spacer stays in the middle.
- A third pane fits only from 1600dp, and never more than three.
- A payload cannot read the window width. Unless the conversation tells you the size, assume an expanded window (840–1199dp) and a 360dp fixed pane.

## Navigation

- Put top-level destinations in an `M3NavigationRail` on the start edge, not a bottom navigation bar ([Desktop: components](https://m3.material.io/foundations/desktop/components)). The rail sits outside the panes and is not counted as one.
- For sorting, filtering or secondary navigation, use tabs (`M3PrimaryTabRow`) inside the pane they affect.

## Don't overstretch components

Buttons and text fields that span a phone screen look imprecise on a wide window ([Desktop: components](https://m3.material.io/foundations/desktop/components)):

- Keep buttons and text fields at their natural width. Do not give them `fillMaxWidth` or a `weight` that spreads them across a pane.
- Align a group of actions to one end of its row (`horizontalArrangement: "end"`) rather than spreading them out.
- Prefer a dialog over a bottom sheet for a decision, since attention sits higher on a desktop screen; prefer a dropdown menu (`M3DropdownMenu`) over a sheet for a short list of choices.

## Pointer targets

Make every pointer target at least 44×44dp ([Accessibility: structure](https://m3.material.io/foundations/designing/structure)). If the window may also be used by touch, keep the core guide's larger touch target.

## Hover and focus

Desktop users rely on hover and focus states to see what they can act on ([Desktop: interaction](https://m3.material.io/foundations/desktop/interaction)).

- Build every action from an interactive component (`M3Button`, `M3IconButton`, `M3ListItem` in a clickable container, `M3Tab` …). The renderer draws its hover, focus and pressed states; a payload cannot draw them.
- If you must make a plain element tappable with the `clickable` modifier, give it a `role` (`button`, `tab`, `checkbox` …) and an `@accessibility.label`, so it is announced and reached like a control.
- Never hide an action so that only hover reveals it. Hover does not exist for keyboard or touch users.

## Keyboard

From [Accessibility: flow](https://m3.material.io/foundations/designing/flow):

- Every task must be possible with the keyboard alone: Tab and Shift+Tab move between controls, arrow keys move within one control (a menu, a tab row, a segmented button), and Enter activates the focused control.
- Declare the navigation rail before the panes.
- The payload has no property that sets or moves focus. Initial focus, and returning focus to the control that opened a dialog when it closes, are the renderer's job, and not every renderer does them. What you can do is make the first control in declaration order the one most people want, and keep a dialog's first control the one most often chosen.

## Line length

Keep body text between 40 and 60 characters per line at every width ([Breakpoints](https://m3.material.io/foundations/layout/breakpoints/overview)). On a wide pane, cap the width of a text column, for example with `{"type": "sizeIn", "maxWidth": 600}` rather than letting paragraphs run across the window.

## Example

An inbox in an expanded window: a navigation rail, a 360dp fixed list pane and a flexible detail pane, 24dp margins and spacer, actions at their natural width.

```json
[
  {
    "version": "1.0",
    "createSurface": {
      "surfaceId": "inbox",
      "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03"
    }
  },
  {
    "version": "1.0",
    "updateComponents": {
      "surfaceId": "inbox",
      "components": [
        {
          "id": "root",
          "component": "M3Row",
          "modifier": [{"type": "fillMaxSize"}],
          "content": ["nav_rail", "panes_row"]
        },
        {
          "id": "nav_rail",
          "component": "M3NavigationRail",
          "value": {"@path": "/nav/selected"},
          "content": ["rail_inbox", "rail_settings"]
        },
        {
          "id": "rail_inbox",
          "component": "M3NavigationRailItem",
          "key": "inbox",
          "label": "Inbox",
          "icon": "rail_inbox_icon",
          "onClick": {"event": {"name": "open_inbox"}}
        },
        {
          "id": "rail_inbox_icon",
          "component": "M3Icon",
          "image": {"type": "icon", "value": "email"},
          "@accessibility": {"hidden": true}
        },
        {
          "id": "rail_settings",
          "component": "M3NavigationRailItem",
          "key": "settings",
          "label": "Settings",
          "icon": "rail_settings_icon",
          "onClick": {"event": {"name": "open_settings"}}
        },
        {
          "id": "rail_settings_icon",
          "component": "M3Icon",
          "image": {"type": "icon", "value": "settings"},
          "@accessibility": {"hidden": true}
        },
        {
          "id": "panes_row",
          "component": "M3Row",
          "spacing": 24,
          "modifier": [
            {"type": "weight", "weight": 1},
            {"type": "padding", "horizontal": 24, "vertical": 24}
          ],
          "content": ["list_pane", "detail_pane"]
        },
        {
          "id": "list_pane",
          "component": "M3Column",
          "spacing": 8,
          "modifier": [{"type": "size", "width": 360}],
          "content": ["list_title", "message_one", "message_two"]
        },
        {
          "id": "list_title",
          "component": "M3Text",
          "text": "Inbox",
          "style": {"type": "typography", "value": "titleLarge"}
        },
        {
          "id": "message_one",
          "component": "M3OutlinedCard",
          "modifier": [
            {"type": "clickable", "role": "button", "action": {"event": {"name": "open_message", "context": {"id": "m1"}}}}
          ],
          "@accessibility": {"label": "Open message from Ana"},
          "content": ["message_one_item"]
        },
        {
          "id": "message_one_item",
          "component": "M3ListItem",
          "headlineContent": "message_one_from",
          "supportingContent": "message_one_subject"
        },
        {
          "id": "message_one_from",
          "component": "M3Text",
          "text": "Ana"
        },
        {
          "id": "message_one_subject",
          "component": "M3Text",
          "text": "Quarterly report"
        },
        {
          "id": "message_two",
          "component": "M3OutlinedCard",
          "modifier": [
            {"type": "clickable", "role": "button", "action": {"event": {"name": "open_message", "context": {"id": "m2"}}}}
          ],
          "@accessibility": {"label": "Open message from Ben"},
          "content": ["message_two_item"]
        },
        {
          "id": "message_two_item",
          "component": "M3ListItem",
          "headlineContent": "message_two_from",
          "supportingContent": "message_two_subject"
        },
        {
          "id": "message_two_from",
          "component": "M3Text",
          "text": "Ben"
        },
        {
          "id": "message_two_subject",
          "component": "M3Text",
          "text": "Lunch on Friday?"
        },
        {
          "id": "detail_pane",
          "component": "M3Column",
          "spacing": 16,
          "modifier": [{"type": "weight", "weight": 1}],
          "content": ["detail_title", "detail_body", "detail_actions"]
        },
        {
          "id": "detail_title",
          "component": "M3Text",
          "text": "Quarterly report",
          "style": {"type": "typography", "value": "headlineSmall"}
        },
        {
          "id": "detail_body",
          "component": "M3Text",
          "text": "The draft is ready for your review before Thursday.",
          "style": {"type": "typography", "value": "bodyLarge"},
          "modifier": [{"type": "sizeIn", "maxWidth": 600}]
        },
        {
          "id": "detail_actions",
          "component": "M3Row",
          "spacing": 8,
          "content": ["reply_button", "archive_button"]
        },
        {
          "id": "reply_button",
          "component": "M3Button",
          "onClick": {"event": {"name": "reply"}},
          "content": ["reply_label"]
        },
        {
          "id": "reply_label",
          "component": "M3Text",
          "text": "Reply"
        },
        {
          "id": "archive_button",
          "component": "M3OutlinedButton",
          "onClick": {"event": {"name": "archive"}},
          "content": ["archive_label"]
        },
        {
          "id": "archive_label",
          "component": "M3Text",
          "text": "Archive"
        }
      ]
    }
  },
  {
    "version": "1.0",
    "updateDataModel": {
      "surfaceId": "inbox",
      "path": "/nav",
      "value": {"selected": "inbox"}
    }
  }
]
```
