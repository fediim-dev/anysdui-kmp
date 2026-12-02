---
name: anysdui-design-core
description: Platform-neutral layout, spacing, hierarchy and accessibility rules for AnySDUI (A2UI) payloads, with how each catalog expresses them. Load it with at most one platform overlay (android, ios, desktop or web).
---

# AnySDUI design guide: core

Use this guide when you write an A2UI payload for an AnySDUI client. It tells you how to space, group and rank what you put on a surface. The catalog's own instructions still decide which components and properties exist; this guide never adds one. Each rule says what it is for and which property carries it. Where a catalog has no such property, the table in [How each catalog expresses it](#how-each-catalog-expresses-it) says so and says what to do instead: never emit a property the catalog does not define.

The rules are our summary of the Material 3 guidelines; each section links the page it comes from.

## Spacing scale

Pick every padding and gap from one 8dp scale, so that related screens share a rhythm ([Spacing tokens](https://m3.material.io/styles/spacing/tokens)):

| Token | dp | Token | dp |
|---|---|---|---|
| space0 | 0 | space200 | 16 |
| space25 | 2 | space250 | 20 |
| space50 | 4 | space300 | 24 |
| space75 | 6 | space400 | 32 |
| space100 | 8 | space450 | 36 |
| space125 | 10 | space500 | 40 |
| space150 | 12 | space600 | 48 |
| space175 | 14 | space700 | 56 |
|  |  | space800 | 64 |
|  |  | space900 | 72 |

The main steps are multiples of 8 (8, 16, 24, 32 …). Use the smaller values (2, 4, 6, 10, 12, 14) only inside a component, such as between an icon and its label. Write the dp number, not the token name: spacing properties take numbers.

## Padding and gaps live on the parent

Spacing comes in three kinds ([Spacing overview](https://m3.material.io/styles/spacing/overview)): padding is space inside a container, a gap is space between its children, and a margin is space outside an element.

- Put padding and gaps on the container that holds the elements. Do not give each child its own outer space: per-child margins drift out of line and need more values.
- Where the container has a gap property, always set it. Its default is 0, which glues children together.
- Use extra outer space on a child only when one element needs more room than its parent's padding gives it.

## Grouping and rhythm

Spacing shows what belongs together ([Grids and spacing](https://m3.material.io/foundations/layout/grids-spacing/spacing)):

- **Proximity.** Put related elements close together and unrelated groups further apart. A smaller gap inside a group than between groups is what makes it read as a group. Keep an action near the content it acts on.
- **Rhythm.** Use the same gap between all siblings of one kind, such as every card in a feed, so the eye can follow them.
- **Similarity.** Give elements of one kind the same size and spacing, and line up their leading items (icons, avatars, thumbnails).
- **Continuity.** Place things that form one control, such as a set of filter chips, in one row or column.
- **Containment.** Use a card, an outline or a divider only when spacing alone does not separate a group. Do not wrap content in a card when a heading and space would do.
- **Emphasis.** Give the most important content the most surrounding space.

## Actions and buttons

From [Buttons: guidelines](https://m3.material.io/components/buttons/guidelines):

- One primary action per surface. Show it as the one filled button, used for the action that completes the task (Save, Confirm, Join).
- Rank the rest by emphasis, from most to least: filled, filled tonal, outlined, text. Use tonal for a secondary action that still needs some weight, outlined for an important alternative, and text for the least important or for actions inside cards and dialogs. Elevated is tonal with a shadow; use it rarely.
- Labels: one to three words that say what happens, in sentence case (first word and proper nouns capitalised), on one line, never truncated.
- Keep labels short enough to fit in two lines when text is scaled to 200% ([Buttons: accessibility](https://m3.material.io/components/buttons/accessibility) states this for Android; other platforms scale text too).
- A button is as wide as its label or wider, never narrower.

## Component spacing

Measured values from the Material 3 component specs:

- **Card** ([Cards: specs](https://m3.material.io/components/cards/specs)): 16dp padding on the start and end inside the card; at most 8dp between neighbouring cards.
- **Dialog** ([Dialogs: specs](https://m3.material.io/components/dialogs/specs)): 24dp padding on every side; 16dp between title and body; 24dp between body and actions; 8dp between buttons.
- **List item** ([Lists: specs](https://m3.material.io/components/lists/specs)): 16dp before the leading element and the text; 24dp after the trailing element.

## Colour and type

- Use the theme's colour roles (primary, onSurface, surfaceContainer …), never literal colours, so that light, dark and custom themes keep working. Use the type scale's roles (headlineSmall, titleMedium, bodyMedium …) for hierarchy.
- Contrast ([Colour contrast](https://m3.material.io/foundations/designing/color-contrast)): at least 4.5:1 for body text, at least 3:1 for large text (18pt regular or 14pt bold and up) and graphics. Controls placed together in a cluster, such as a row of buttons, need at least 3:1 between each container and the background. Theme roles in their intended pairs (onPrimary on primary, onSurface on surface) meet these ratios; mixing roles from different pairs may not.

## Accessibility

From [Accessibility: structure](https://m3.material.io/foundations/designing/structure) and [Accessibility: elements](https://m3.material.io/foundations/designing/elements):

- **Targets.** Make every touch target at least 48×48dp, including padding around a small icon, and keep at least 8dp between targets.
- **The envelope.** `@accessibility` (with `label`, `description`, `hidden`) and `@catalogId` belong to the A2UI component envelope, not to a catalog: every component in every catalog below takes them. Write them with the `@`.
- **Labels.** Set `@accessibility.label` on every icon-only control and on every image or icon that carries meaning. Say what the element does or shows ("Play video", "Delete draft"), not what it looks like ("Triangle"). A button with visible text needs no label; when its text is too generic out of context ("Save" when a screen has several), give it a label that starts with the visible text and adds the object ("Save address"). Never give a button a label that leaves out its visible text.
- **No roles in labels.** Never put the element's type in its label ("Send", not "Send button"): the screen reader adds the role itself.
- **Decoration.** Hide decorative images, icons and dividers from assistive technology with `@accessibility.hidden: true`.
- **Order.** Declare children in the order they should be read and focused: top to bottom, then start to end. Screen readers and keyboard focus follow that order, not the visual position.
- **Headings.** Choose headings from the structure of the content, not from how large the text looks: one title for the surface, then a section title per group, with no level skipped. No catalog below has a heading property; a section title is the first child of its group, styled with a title role where the catalog has type roles.

## How each catalog expresses it

Read from `contract/catalogs/<slug>-catalog.json`. Padding is a `modifier` entry `{"type": "padding", …}` with `all`, `horizontal`, `vertical` or `start`/`top`/`end`/`bottom` in dp.

| Catalog | Containers | Gap between children | Padding | Button emphasis |
|---|---|---|---|---|
| compose-material3 | `M3Column`, `M3Row`, `M3Box`; groups in `M3Card`, `M3ElevatedCard`, `M3OutlinedCard` | `spacing` on `M3Column` and `M3Row` (dp, default 0). `M3Box` stacks and has no gap. | `modifier` padding on any component; put it on the container (`M3Column` inside a card, or the card). | One component per level: `M3Button` (filled), `M3FilledTonalButton`, `M3OutlinedButton`, `M3TextButton`; `M3ElevatedButton` for elevated. |
| compose-foundation | `Column`, `Row`, `Box`, `FlowRow`, `FlowColumn` | `spacing` on `Column` and `Row` (ignored with `spaceBetween`, `spaceAround`, `spaceEvenly`); `horizontalSpacing` and `verticalSpacing` on `FlowRow` and `FlowColumn`. `Spacer` for a single fixed gap. | `modifier` padding on any component. | No button component. A tappable element is `BasicText` with a `clickable` modifier; it has no emphasis levels, so show the primary action with a `background` modifier in a strong colour and keep the others as plain text. |
| compose-basic | `Column`, `Row`, `List`; groups in `Card` | None. `Column` and `Row` have only `align`, `children`, `justify`, `weight`; there is no `spacing` and no `modifier`. | None: no component takes `modifier`, and `Card` adds no padding of its own. | `Button.variant`: `primary` for the one main action, `default` (tonal) for secondary ones, `borderless` for the least important. |
| compose-cupertino | None of its own. Place its components in a layout container from another catalog the client supports, by setting `@catalogId` on that container. | Whatever that container's catalog provides (see its row). | `modifier` padding on Cupertino components; padding on the container follows its catalog. | `CupertinoButton` with `filled: true` for the one main action; the default (plain tinted text) for the others. |

What to do where a property is missing:

- **compose-basic, no gap or padding.** Do not emit `spacing` or `modifier`: STRICT validation rejects them. Separate groups with `Card` and `Divider` instead of space, use `justify: "spaceBetween"` only to push a row's items to its ends, and keep each `Column` to one group. If the client also supports compose-material3 and exact spacing matters, build the layout from that catalog.
- **compose-cupertino, no container.** Do not invent a Cupertino container. Take `M3Column` or foundation `Column` when the client supports one of them, so that the gap and padding rules apply; with only compose-basic, the compose-basic row applies.
- **compose-foundation, no theme.** It has no colour roles: colours are literal names or hex strings. Prefer compose-material3 when the client supports it and the rule about theme roles matters.
- **compose-basic and compose-cupertino, colours.** They have no colour properties; the host theme decides.

## Example

A settings card in compose-material3: padding and gaps on the containers only, one filled button, a text button for the lesser action, theme roles, a labelled icon button and a hidden decorative divider.

```json
[
  {
    "version": "1.0",
    "createSurface": {
      "surfaceId": "notifications",
      "catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03"
    }
  },
  {
    "version": "1.0",
    "updateComponents": {
      "surfaceId": "notifications",
      "components": [
        {
          "id": "root",
          "component": "M3Column",
          "spacing": 8,
          "modifier": [{"type": "padding", "all": 16}],
          "content": ["page_title", "settings_card"]
        },
        {
          "id": "page_title",
          "component": "M3Text",
          "text": "Notifications",
          "style": {"type": "typography", "value": "headlineSmall"}
        },
        {
          "id": "settings_card",
          "component": "M3OutlinedCard",
          "content": ["card_column"]
        },
        {
          "id": "card_column",
          "component": "M3Column",
          "spacing": 16,
          "modifier": [{"type": "padding", "horizontal": 16, "vertical": 16}],
          "content": ["header_row", "card_body", "card_divider", "actions_row"]
        },
        {
          "id": "header_row",
          "component": "M3Row",
          "spacing": 8,
          "verticalAlignment": "centerVertically",
          "content": ["card_title", "help_button"]
        },
        {
          "id": "card_title",
          "component": "M3Text",
          "text": "Email alerts",
          "style": {"type": "typography", "value": "titleMedium"},
          "modifier": [{"type": "weight", "weight": 1}]
        },
        {
          "id": "help_button",
          "component": "M3IconButton",
          "@accessibility": {"label": "Help with email alerts"},
          "onClick": {"event": {"name": "open_alert_help"}},
          "content": ["help_icon"]
        },
        {
          "id": "help_icon",
          "component": "M3Icon",
          "image": {"type": "icon", "value": "info"}
        },
        {
          "id": "card_body",
          "component": "M3Text",
          "text": "Get an email when someone mentions you.",
          "style": {"type": "typography", "value": "bodyMedium"},
          "color": {"type": "color", "value": "onSurfaceVariant"}
        },
        {
          "id": "card_divider",
          "component": "M3Divider",
          "@accessibility": {"hidden": true}
        },
        {
          "id": "actions_row",
          "component": "M3Row",
          "spacing": 8,
          "horizontalArrangement": "end",
          "content": ["skip_button", "turn_on_button"]
        },
        {
          "id": "skip_button",
          "component": "M3TextButton",
          "onClick": {"event": {"name": "skip_alerts"}},
          "content": ["skip_label"]
        },
        {
          "id": "skip_label",
          "component": "M3Text",
          "text": "Not now"
        },
        {
          "id": "turn_on_button",
          "component": "M3Button",
          "onClick": {"event": {"name": "turn_on_alerts"}},
          "content": ["turn_on_label"]
        },
        {
          "id": "turn_on_label",
          "component": "M3Text",
          "text": "Turn on"
        }
      ]
    }
  }
]
```
