---
name: anysdui-design-ios
description: iOS overlay for AnySDUI (A2UI) payloads - Cupertino components in a layout catalog, safe areas, 44pt targets, navigation and tab bars, lists and switches, sheets, alerts, Dynamic Type and VoiceOver. Load it after anysdui-design-core.
---

# AnySDUI design guide: iOS

Load this after `anysdui-design-core`; it adds only what is specific to iPhone and iPad. Where Apple's Human Interface Guidelines (HIG) differ from a core rule, the rule here says **Overrides core** and wins on iOS; every other core rule still applies. The rules are our summary of the HIG. Each names the page and section it comes from, and [Sources](#sources) links every page.

## Two catalogs on one surface

compose-cupertino (`contract/catalogs/compose-cupertino-catalog.json`) has bars, sheets, alerts, buttons, list rows and controls, but no row, column, card, spacer, text or icon. An iOS screen takes those from a second, layout catalog:

- Set the surface `catalogId` to `urn:anysdui:compose-cupertino:1.0.0`, so Cupertino components need no envelope key.
- Take containers, text and icons (`M3Column`, `M3Row`, `M3Card`, `M3Text`, `M3Icon`) from compose-material3 when the client supports it. Without it, compose-foundation supplies `Column`, `Row` and `BasicText` but no card or icon; with only compose-basic, follow the core table's compose-basic row.
- Give every layout-catalog component `"@catalogId"` with that catalog's id (`urn:anysdui:compose-material3:1.12.0-alpha03`). The key covers that one component, not its children.
- Use a Cupertino component wherever one exists, and the layout catalog only for what compose-cupertino lacks.

## Safe areas and margins

The safe area is the part of the screen that hardware, such as the Dynamic Island, and system bars leave free ([Layout][layout], Guides and safe areas).

- Frame every screen with `CupertinoScaffold`: `CupertinoNavigationBar` in `topBar`, the page in `content`, a `CupertinoTabBar` or `CupertinoToolbar` in `bottomBar`. The bars draw the system inset, and the content pads it where a bar is absent: never add padding to clear the status bar or home indicator, and never `offset` content into it.
- The HIG names no figure for the side margins, only that standard margins apply. This guide fills the gap with a value of ours: 16 from the core spacing scale on the page container's start and end, the same on every screen.

## Targets and spacing between controls

**Overrides core** (48×48dp targets, 8dp apart). From [Accessibility][a11y], Mobility, and [Buttons][buttons], Best practices:

- Every tap target is at least 44×44pt, never under 28×28pt. A control drawn less than 44pt tall, such as `CupertinoSwitch`, gets `modifier` `{"type": "sizeIn", "minHeight": 44}`.
- The HIG asks for about 12pt of clear space on each side of a control that draws a container (filled `CupertinoButton`, switch, segmented control) and about 24pt on each side of one drawn as plain text (`CupertinoButton` without `filled`). Our reading: two neighbours share the space between them, so the gap between them is the larger of their two values: 12 between two contained controls, 24 when either one is plain text.
- Rows of one list touch (`spacing` 0): each spans the full width and is at least 44pt tall.

## Layout and Dynamic Type

From [Layout][layout] (Visual hierarchy, Adaptability), [Typography][type] (Ensuring legibility, Supporting Dynamic Type) and [Accessibility][a11y], Vision:

- A payload cannot read the size class. Unless told the client is an iPad or a wide window, build for an iPhone in portrait: one column, a tab bar for top-level sections. Only the arrangement may change with size, never the functions.
- People can scale text to 200% and more. Stack text that may grow in an `M3Column`, not side by side in an `M3Row`; set no `maxLines` on content text; keep `CupertinoListRow` titles and subtitles short, since the row cuts each to one line.
- Size text only through the layout catalog's type roles, never literal sizes, so scaling applies. Default body text is 17pt and 11pt the smallest legible size: keep body text on the body role, the smallest roles for captions.
- Order by priority: what people need first goes first in the column, and first in a row (the start edge).

## Navigation bar

From [Toolbars][toolbars] (Titles, Navigation, iOS); on iOS the navigation bar is a toolbar:

- `CupertinoNavigationBar.title` says what the screen holds, in fewer than 15 characters; the app's name is never a title. VoiceOver reads it as the screen's heading, so no two screens share one ([VoiceOver][voiceover], Navigation).
- Set `largeTitle: true` on top-level screens, so the screen's name stays prominent and people know where they are; a screen pushed below one can use the standard title.
- Put the screen's key action (Done, Save) in `trailing` as a `CupertinoButton` with `filled: true`. Keep only essential actions in the bar.
- Back uses the standard symbol, never a text button saying "Back". compose-cupertino has no icon, so when the payload draws back itself, put an `M3IconButton` holding an `M3Icon` with icon `arrowBack` in `leading`, with `@accessibility.label` "Back".

## Tab bar and toolbar

From [Tab bars][tabbars], Best practices:

- `CupertinoTabBar` switches between top-level sections only. Actions on the current screen go in a `CupertinoToolbar` (`actions`) or the navigation bar.
- Keep the tab bar on every top-level screen; only a sheet may cover it.
- Use as few tabs as the structure needs: the bar has no More tab, and extra items get narrow cells with cut labels.
- Give every `CupertinoTabBarItem` a one-word `label`. A layout-catalog `icon` keeps its own colour and the selection shows only in the label.
- Never set `enabled: false` on a tab because its section is empty; let the section say why.

## Lists, rows and switches

From [Lists and tables][lists] (Style, iOS) and [Toggles][toggles], iOS:

- Show settings and other scannable text as a grouped list: per group an `M3Column` with an optional section title (`M3Text`), the rows, and an optional footer `M3Text`. Groups are separated by the page container's `spacing`.
- A row showing a value is a `CupertinoListRow` with `title`, optional `subtitle` and `trailing`. The row is not tappable: for a row that opens a choice, put a `CupertinoButton` in `trailing` with an `@accessibility.label` that names the row ("Change alert sound").
- Use a switch only as a list row. `CupertinoSwitch` draws its own `label`, so the switch is the row: place it in the group with the setting's name as `label`, never inside a `CupertinoListRow` that repeats the name. Explain the setting in the footer.
- Outside a list the HIG wants a button that toggles, not a switch. compose-cupertino has no such button, so our substitute is a two-option `CupertinoSegmentedControl`; a choice among more options is a `CupertinoSegmentedControl` or a `CupertinoPullDownMenu`.

## Buttons

From [Buttons][buttons] (Style, Content, Role, iOS) and [Alerts][alerts], Buttons:

- **Overrides core** (one primary action): at most two buttons per screen are prominent (`filled: true`); prefer one. Mark the preferred choice by style, not size.
- **Overrides core** (sentence case): button labels use title-style capitalisation ("Add to Cart", "Turn Off"), start with a verb, and end without punctuation.
- Never make a destructive action the filled one, even when it is the likely choice.
- For an action that does not finish at once, the HIG shows progress inside the button. `CupertinoButton` cannot, so place a `CupertinoActivityIndicator` beside it until the result arrives.

## Sheets

From [Sheets][sheets] (Best practices, iOS):

- Use a `CupertinoSheet` for a short task tied to the screen behind it; give a long or multi-step task its own screen.
- Show one sheet at a time.
- Start the `sheet` list with a `CupertinoNavigationBar`: Cancel in `leading`, Done in `trailing` when the task saves. Never Done without Cancel or a back step, never all three.
- People swipe sheets away: bind `open` with `@path` and handle `onDismissRequest`; with unsaved changes, confirm first. Keep `showDragHandle` on, and set `label` to the sheet's task for VoiceOver.

## Alerts

From [Alerts][alerts] (Best practices, Content, Buttons, iOS):

- Use a `CupertinoAlertDialog` only for an uncommon action that cannot be undone or a problem the person must act on; never for information alone, an undoable delete, or at app start.
- `title` is short enough never to wrap past a second line and states the situation. Write it either as a question or statement, capitalised like a sentence and punctuated ("Turn off all notifications?"), or as a label-like phrase in title case with no closing mark. A `message` is optional; send one only when the title alone leaves the person unsure.
- `confirmLabel` is a verb of at most two words for what tapping it does ("Delete", "Turn Off"); "OK" and "Yes" are not labels for a confirmation. `cancelLabel` stays "Cancel".
- `destructive: true` (red) is a warning, so keep it for an alert that would destroy something by surprise. When the alert only confirms a delete the person asked for by tapping "Delete", leave it false.
- When an action the person started offers several follow-up choices, the HIG uses an action sheet. compose-cupertino has none: use a `CupertinoSheet` with one `CupertinoButton` per choice, Cancel last.

## Colour, motion and timing

- Never carry meaning by colour alone; add text or an icon ([Accessibility][a11y], Vision; [Color][color], Inclusive color).
- **Overrides core** (large text from 18pt, or 14pt bold): text up to 17pt needs 4.5:1 and text from 18pt 3:1; we read the table's bold row as 3:1 for bold text of any size ([Accessibility][a11y], Vision).
- The client follows Reduce Motion; nothing in the payload moves except a `CupertinoActivityIndicator` while work runs. Never let motion be the only sign of a change ([Accessibility][a11y], Cognitive; [Motion][motion]).
- A `CupertinoToastHost` message goes away on its own, so never put there what people must read or act on ([Accessibility][a11y], Cognitive).

## Example

A top-level settings screen: Cupertino bars, rows and switches in compose-material3 columns, the 16 side margin chosen above, groups and the plain-text button 24 apart (the plain-text value), 44pt switches, one filled button, an alert for a deliberate action.

```json
[
  {"version": "1.0", "createSurface": {"surfaceId": "notifications", "catalogId": "urn:anysdui:compose-cupertino:1.0.0"}},
  {
    "version": "1.0",
    "updateComponents": {
      "surfaceId": "notifications",
      "components": [
        {"id": "root", "component": "CupertinoScaffold", "topBar": "nav_bar", "content": "page"},
        {"id": "nav_bar", "component": "CupertinoNavigationBar", "title": "Notifications", "largeTitle": true, "trailing": ["done"]},
        {"id": "done", "component": "CupertinoButton", "label": "Done", "filled": true, "onClick": {"event": {"name": "save_notifications"}}},
        {
          "id": "page", "@catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03", "component": "M3Column",
          "spacing": 24, "modifier": [{"type": "padding", "horizontal": 16, "vertical": 16}],
          "content": ["alerts_group", "sound_group", "turn_off_alert"]
        },
        {"id": "alerts_group", "@catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03", "component": "M3Column", "spacing": 8, "content": ["alerts_title", "alerts_rows", "alerts_footer"]},
        {
          "id": "alerts_title", "@catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03", "component": "M3Text", "text": "Alerts",
          "style": {"type": "typography", "value": "titleSmall"}, "color": {"type": "color", "value": "onSurfaceVariant"}
        },
        {"id": "alerts_rows", "@catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03", "component": "M3Column", "spacing": 0, "content": ["mentions", "messages"]},
        {"id": "mentions", "component": "CupertinoSwitch", "label": "Mentions", "value": {"@path": "/notifications/mentions"}, "modifier": [{"type": "sizeIn", "minHeight": 44}]},
        {"id": "messages", "component": "CupertinoSwitch", "label": "Direct Messages", "value": {"@path": "/notifications/directMessages"}, "modifier": [{"type": "sizeIn", "minHeight": 44}]},
        {
          "id": "alerts_footer", "@catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03", "component": "M3Text", "text": "Badges still appear when alerts are off.",
          "style": {"type": "typography", "value": "bodySmall"}, "color": {"type": "color", "value": "onSurfaceVariant"}
        },
        {"id": "sound_group", "@catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03", "component": "M3Column", "spacing": 8, "content": ["sound_title", "sound_row"]},
        {
          "id": "sound_title", "@catalogId": "urn:anysdui:compose-material3:1.12.0-alpha03", "component": "M3Text", "text": "Sound",
          "style": {"type": "typography", "value": "titleSmall"}, "color": {"type": "color", "value": "onSurfaceVariant"}
        },
        {"id": "sound_row", "component": "CupertinoListRow", "title": "Alert Sound", "subtitle": "Chime", "trailing": "change_sound"},
        {"id": "change_sound", "component": "CupertinoButton", "label": "Change", "@accessibility": {"label": "Change alert sound"}, "onClick": {"event": {"name": "open_sound_picker"}}},
        {
          "id": "turn_off_alert", "component": "CupertinoAlertDialog", "title": "Turn off all notifications?", "message": "You can turn them on again here.",
          "confirmLabel": "Turn Off", "cancelLabel": "Cancel", "onConfirm": {"event": {"name": "turn_off_all"}}, "trigger": "turn_off"
        },
        {"id": "turn_off", "component": "CupertinoButton", "label": "Turn Off All", "onClick": {"event": {"name": "turn_off_all_tapped"}}}
      ]
    }
  },
  {"version": "1.0", "updateDataModel": {"surfaceId": "notifications", "path": "/notifications", "value": {"mentions": true, "directMessages": false}}}
]
```

## Sources

Apple Human Interface Guidelines, read on 2026-11-26:

- [Layout][layout], [Typography][type], [Buttons][buttons], [Lists and tables][lists], [Toolbars][toolbars], [Tab bars][tabbars], [Toggles][toggles], [Sheets][sheets], [Alerts][alerts], [Accessibility][a11y], [VoiceOver][voiceover], [Color][color], [Motion][motion]

[layout]: https://developer.apple.com/design/human-interface-guidelines/layout
[type]: https://developer.apple.com/design/human-interface-guidelines/typography
[buttons]: https://developer.apple.com/design/human-interface-guidelines/buttons
[lists]: https://developer.apple.com/design/human-interface-guidelines/lists-and-tables
[toolbars]: https://developer.apple.com/design/human-interface-guidelines/toolbars
[tabbars]: https://developer.apple.com/design/human-interface-guidelines/tab-bars
[toggles]: https://developer.apple.com/design/human-interface-guidelines/toggles
[sheets]: https://developer.apple.com/design/human-interface-guidelines/sheets
[alerts]: https://developer.apple.com/design/human-interface-guidelines/alerts
[a11y]: https://developer.apple.com/design/human-interface-guidelines/accessibility
[voiceover]: https://developer.apple.com/design/human-interface-guidelines/voiceover
[color]: https://developer.apple.com/design/human-interface-guidelines/color
[motion]: https://developer.apple.com/design/human-interface-guidelines/motion
