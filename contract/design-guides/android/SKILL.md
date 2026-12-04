---
name: anysdui-design-android
description: Android overlay for AnySDUI (A2UI) payloads - window margins, breakpoints and panes, phone navigation, Material 3 Expressive emphasis and system safety regions. Load it after anysdui-design-core.
---

# AnySDUI design guide: Android

Load this after `anysdui-design-core`; it adds only what is specific to Android phones, foldables and tablets. Component and property names are from compose-material3 (`contract/catalogs/compose-material3-catalog.json`). On another catalog, use the core guide's table to find the property that carries each rule, or skip the rule where none does.

## Breakpoints and panes

A layout changes at a breakpoint: a window width at which the available space calls for a different arrangement ([Breakpoints](https://m3.material.io/foundations/layout/breakpoints/overview)).

| Breakpoint | Width | Panes | Navigation |
|---|---|---|---|
| Compact | under 600dp | 1 | navigation bar |
| Medium | 600–839dp | 1 (preferred), or 2 for light content | navigation rail with one pane; navigation bar with two |
| Expanded | 840–1199dp | 2 (preferred), or 1 for dense media | navigation rail |
| Large | 1200–1599dp | 2 (preferred), or 1 for dense media | navigation rail |
| Extra-large | 1600dp and up | up to 3 | navigation rail, expanded |

- A payload cannot read the window width. Unless the conversation tells you the window size or the device class, build for compact: one pane and a navigation bar.
- On medium, use two panes only for low-density content with clear actions, such as settings. Give each pane half the width (`modifier` weight 1 on both pane columns).
- Phones change breakpoint when rotated and foldables when unfolded. Build each pane so it also works alone.
- Move content to a new pane, rather than stretching one column, when the window grows. Never use more than three panes.

## Window margins and pane spacer

Margins separate content from the window edge, and the spacer separates panes ([Compact](https://m3.material.io/foundations/layout/breakpoints/compact), [Medium](https://m3.material.io/foundations/layout/breakpoints/medium), [Expanded](https://m3.material.io/foundations/layout/breakpoints/expanded)):

- Compact: 16dp on the start and end edges.
- Medium and wider: 24dp on the start and end edges, and 24dp between panes.

Carry the margin as horizontal padding on the root container (`modifier` `{"type": "padding", "horizontal": 16}`), and the spacer as the `spacing` of the `M3Row` that holds the panes.

## Navigation

- Compact: `M3NavigationBar` with one `M3NavigationBarItem` per top-level destination, at the bottom, where the thumb reaches it ([Compact](https://m3.material.io/foundations/layout/breakpoints/compact)).
- Medium and wider: swap the bar for an `M3NavigationRail` on the start edge with the same destinations; the content keeps the full height. The one exception is a two-pane layout on medium, which keeps the navigation bar so both panes get the full width ([Breakpoints](https://m3.material.io/foundations/layout/breakpoints/overview)). Swap only components that do the same job.
- Inside a pane, use tabs (`M3PrimaryTabRow`) for secondary navigation, sorting or filtering.
- Place both through `M3Scaffold`: `bottomBar` for the navigation bar, `topBar` for the app bar.

## Reachability

On tablets and unfolded foldables held in landscape, the top quarter of the screen is hard to reach, and the very bottom edge is awkward for large hands. Put frequent controls in the middle and lower part of the window, away from the bottom edge ([Medium](https://m3.material.io/foundations/layout/breakpoints/medium)).

## Safety regions

The top and bottom edges of a phone screen hold system UI: the status bar, the camera cutout and the gesture area. Keep primary content out of them; app bars and navigation bars sit next to them, not in them ([Scaffold: bars](https://m3.material.io/foundations/layout/scaffold/bars)). Use `M3Scaffold` with `topBar` and `bottomBar` and put the content in its `content` slot. Do not push content to the screen edge with negative offsets, and do not draw full-bleed backgrounds that carry text or controls under the system bars.

## Material 3 Expressive

Expressive design steers attention to what matters on a screen ([Start building with M3 Expressive](https://m3.material.io/blog/building-with-m3-expressive)). Use one tactic at a time, for a reason:

- **Shape.** Break from the surrounding shape to draw the eye to one element: clip a hero image or an avatar with a different shape (`modifier` `{"type": "clip", "shape": {"type": "shape", "value": "extraLarge"}}`, or `{"type": "clip", "shape": {"type": "circle"}}`). Do not make a key action smaller to fit a shape: it then looks less important.
- **Colour.** Use contrast between colour roles for priority: the main element on `primaryContainer` or `tertiaryContainer`, the rest on surface roles. Without contrast, elements blend together.
- **Type.** Draw attention to a headline or a key number with a larger type role (`displaySmall`, `headlineMedium`) and a strong colour role. The compose-material3 type scale has no emphasized styles, so use size and colour, not invented style names.
- **Containment.** Put the most important group on the brightest surface (`surfaceContainerHighest` as `containerColor`, or an `M3ElevatedCard`).
- **Motion.** Springs and shape morphs come from the theme's motion section; a component never carries an animation. Send a theme only in `createSurface` or with `setTheme`.
- **Hero moments.** A hero moment combines several tactics to frame one key interaction. Use one or two per product, not per screen; more become noise.

## Example

A compact feed screen: 16dp window margin on the content column, a navigation bar in the scaffold, one hero card using shape, colour and type for emphasis.

```json
[
  {
    "version": "1.0",
    "createSurface": {
      "surfaceId": "today",
      "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03"
    }
  },
  {
    "version": "1.0",
    "updateComponents": {
      "surfaceId": "today",
      "components": [
        {
          "id": "root",
          "component": "M3Scaffold",
          "topBar": "top_bar",
          "bottomBar": "nav_bar",
          "content": "page_column"
        },
        {
          "id": "top_bar",
          "component": "M3TopAppBar",
          "title": "top_bar_title"
        },
        {
          "id": "top_bar_title",
          "component": "M3Text",
          "text": "Today"
        },
        {
          "id": "page_column",
          "component": "M3Column",
          "spacing": 8,
          "modifier": [{"type": "padding", "horizontal": 16, "vertical": 16}],
          "content": ["hero_card", "next_card"]
        },
        {
          "id": "hero_card",
          "component": "M3Card",
          "containerColor": {"type": "color", "value": "primaryContainer"},
          "content": ["hero_column"]
        },
        {
          "id": "hero_column",
          "component": "M3Column",
          "spacing": 8,
          "modifier": [{"type": "padding", "all": 16}],
          "content": ["hero_steps", "hero_caption", "hero_button"]
        },
        {
          "id": "hero_steps",
          "component": "M3Text",
          "text": "8,204 steps",
          "style": {"type": "typography", "value": "displaySmall"},
          "color": {"type": "color", "value": "onPrimaryContainer"}
        },
        {
          "id": "hero_caption",
          "component": "M3Text",
          "text": "Your best day this week.",
          "style": {"type": "typography", "value": "bodyLarge"},
          "color": {"type": "color", "value": "onPrimaryContainer"}
        },
        {
          "id": "hero_button",
          "component": "M3Button",
          "onClick": {"event": {"name": "share_steps"}},
          "content": ["hero_button_label"]
        },
        {
          "id": "hero_button_label",
          "component": "M3Text",
          "text": "Share"
        },
        {
          "id": "next_card",
          "component": "M3OutlinedCard",
          "content": ["next_column"]
        },
        {
          "id": "next_column",
          "component": "M3Column",
          "spacing": 4,
          "modifier": [{"type": "padding", "all": 16}],
          "content": ["next_title", "next_body"]
        },
        {
          "id": "next_title",
          "component": "M3Text",
          "text": "Evening walk",
          "style": {"type": "typography", "value": "titleMedium"}
        },
        {
          "id": "next_body",
          "component": "M3Text",
          "text": "Planned for 19:00",
          "style": {"type": "typography", "value": "bodyMedium"},
          "color": {"type": "color", "value": "onSurfaceVariant"}
        },
        {
          "id": "nav_bar",
          "component": "M3NavigationBar",
          "value": {"@path": "/nav/selected"},
          "content": ["nav_today", "nav_history"]
        },
        {
          "id": "nav_today",
          "component": "M3NavigationBarItem",
          "key": "today",
          "icon": "nav_today_icon",
          "label": "Today",
          "onClick": {"event": {"name": "open_today"}}
        },
        {
          "id": "nav_today_icon",
          "component": "M3Icon",
          "image": {"type": "icon", "value": "home"},
          "@accessibility": {"hidden": true}
        },
        {
          "id": "nav_history",
          "component": "M3NavigationBarItem",
          "key": "history",
          "icon": "nav_history_icon",
          "label": "History",
          "onClick": {"event": {"name": "open_history"}}
        },
        {
          "id": "nav_history_icon",
          "component": "M3Icon",
          "image": {"type": "icon", "value": "star"},
          "@accessibility": {"hidden": true}
        }
      ]
    }
  },
  {
    "version": "1.0",
    "updateDataModel": {
      "surfaceId": "today",
      "path": "/nav",
      "value": {"selected": "today"}
    }
  }
]
```
