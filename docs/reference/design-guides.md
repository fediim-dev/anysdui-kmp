# Design guides

Design guides are optional skills for agents that write AnySDUI (A2UI) payloads. They cover what the catalogs leave out: spacing, grouping, the rank of actions, window layout and accessibility. They live outside the catalogs, in `contract/design-guides/`, and change nothing in them: a catalog's `instructions` and its components stay as they are, and a guide never names a property its catalog lacks.

An agent loads the core guide and at most one platform overlay. Each file stands on its own; an overlay does not repeat the core.

| Guide | Skill name | Covers |
|---|---|---|
| [core](https://github.com/fediim-dev/anysdui-kmp/blob/main/contract/design-guides/core/SKILL.md) | `anysdui-design-core` | The 8dp spacing scale, padding and gaps on the parent, grouping, button emphasis, card, dialog and list spacing, colour and type roles, accessibility, and a table of how compose-material3, compose-foundation, compose-foundation and compose-cupertino express each rule |
| [android](https://github.com/fediim-dev/anysdui-kmp/blob/main/contract/design-guides/android/SKILL.md) | `anysdui-design-android` | Breakpoints and panes, window margins, navigation bar and rail, reachability, safety regions, Material 3 Expressive |
| [ios](https://github.com/fediim-dev/anysdui-kmp/blob/main/contract/design-guides/ios/SKILL.md) | `anysdui-design-ios` | compose-cupertino components inside a layout catalog's containers, safe areas, 44pt targets, navigation and tab bars, grouped lists and switches, sheets, alerts, Dynamic Type, VoiceOver |
| [desktop](https://github.com/fediim-dev/anysdui-kmp/blob/main/contract/design-guides/desktop/SKILL.md) | `anysdui-design-desktop` | Fixed and flexible panes, navigation rail, pointer targets, hover and focus, keyboard traversal, line length |
| [web](https://github.com/fediim-dev/anysdui-kmp/blob/main/contract/design-guides/web/SKILL.md) | `anysdui-design-web` | Reflow across breakpoints, keyboard order, targets, and which web-only rules a Compose canvas renderer can follow |

Each guide is a `SKILL.md` with YAML front matter (`name`, `description`) and holds one complete payload example in a fenced `json` block. The example passes `lintA2ui` against the compose-material3 bundle; to check one, save the block to a file and run:

```bash
./gradlew :anysdui-agent:lintA2ui --args="<example.json> contract/catalogs/compose-material3-catalog.bundle.json"
```

The iOS example mixes compose-cupertino with compose-material3 for layout, so it needs both bundles:

```bash
./gradlew :anysdui-agent:lintA2ui --args="<example.json> contract/catalogs/compose-cupertino-catalog.bundle.json contract/catalogs/compose-material3-catalog.bundle.json"
```

A custom guide set is a directory with the same layout (`<guide>/SKILL.md`).

The rules are summaries in our own words of the Material 3 guidelines, and of Apple's [Human Interface Guidelines](https://developer.apple.com/design/human-interface-guidelines) for the iOS overlay, which lists its HIG pages at its end. Each rule links its source page. The main Material 3 sources are:

- [Layout](https://m3.material.io/foundations/layout/layout-overview/overview) and [Breakpoints](https://m3.material.io/foundations/layout/breakpoints/overview)
- [Spacing](https://m3.material.io/styles/spacing/overview) and [Grids and spacing](https://m3.material.io/foundations/layout/grids-spacing/spacing)
- [Accessibility designing](https://m3.material.io/foundations/designing/overview)
- [Usability](https://m3.material.io/foundations/usability)
- [Desktop](https://m3.material.io/foundations/desktop/overview)
- [Start building with M3 Expressive](https://m3.material.io/blog/building-with-m3-expressive)
