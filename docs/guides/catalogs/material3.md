---
description: Build screens from Compose Material 3 components such as M3Scaffold and M3NavigationBar, together with the A2UI basic components such as Button, Card, Column and Text.
---

# Material3 catalog

## Install

1. Add `dev.fediim:anysdui-compose-material3`. It depends on `org.jetbrains.compose.material3:material3` 1.13.0, so your build inherits it ([publishing](../release/publishing.md)).

## Use

1. Register `ComposeMaterial3Renderer` (package `dev.fediim.anysdui.compose.material3.anysdui.generated`) with a validator built from `contract/catalogs/compose-material3-catalog.json`, and advertise `urn:anysdui:compose-material3:1.13.0` in `supportedCatalogIds`.
2. Send a surface whose components come from this catalog, laid out under one component with the id `root`.

Details: [The Material3 catalog](#the-material3-catalog).

## Test

1. Run the catalog's render tests:

    ```bash
    ./gradlew :anysdui-compose-material3:jvmTest
    ```

---

## In depth

### The Material3 catalog

`anysdui-compose-material3` (`urn:anysdui:compose-material3:1.13.0`) provides 71 components: its own 48 Material 3 components and the 23 components of the [Foundation catalog](foundation.md) (the 18 A2UI basic components and its extras), which it includes under their A2UI names. The Studio's Playground registers its renderer together with the other catalogs.

**A superset of A2UI basic.** The included components are drawn by foundation's renderer, which `ComposeMaterial3Renderer` hands them to, so a client that registers only the Material 3 catalog renders them. A document written for the A2UI basic catalog renders on a Material 3 surface when its surface `catalogId` (or a component's `@catalogId`) is the Material 3 id; a document that keeps the basic catalog's own URL is routed to the basic catalog, so that client must register `ComposeFoundationRenderer` too. The 12 earlier Material 3 duplicates (`M3Row`, `M3Column`, `M3Box`, `M3Text`, `M3Divider`, `M3VerticalDivider`, `M3Icon`, `M3Button`, `M3TextField`, `M3Checkbox`, `M3Slider`, `M3Card`) are gone; the [CHANGELOG](https://github.com/fediim-dev/anysdui-kmp/blob/main/CHANGELOG.md) maps each to its A2UI component.

**Components.** Material 3: `M3AlertDialog`, `M3AssistChip`, `M3Badge`, `M3BadgedBox`, `M3BottomAppBar`, `M3CenterAlignedTopAppBar`, `M3CircularProgressIndicator`, `M3DropdownMenu`, `M3DropdownMenuItem`, `M3ElevatedButton`, `M3ElevatedCard`, `M3FAB`, `M3FilledTonalButton`, `M3FilterChip`, `M3IconButton`, `M3InputChip`, `M3LargeTopAppBar`, `M3LinearProgressIndicator`, `M3ListItem`, `M3MediumTopAppBar`, `M3ModalBottomSheet`, `M3ModalDrawerSheet`, `M3ModalNavigationDrawer`, `M3MultiChoiceSegmentedButtonRow`, `M3NavigationBar`, `M3NavigationBarItem`, `M3NavigationDrawerItem`, `M3NavigationRail`, `M3NavigationRailItem`, `M3OutlinedButton`, `M3OutlinedCard`, `M3OutlinedTextField`, `M3PlainTooltip`, `M3PrimaryTabRow`, `M3RadioButton`, `M3RichTooltip`, `M3Scaffold`, `M3SecondaryTabRow`, `M3SegmentedButton`, `M3SingleChoiceSegmentedButtonRow`, `M3Snackbar`, `M3SnackbarHost`, `M3SuggestionChip`, `M3Switch`, `M3Tab`, `M3TextButton`, `M3TooltipBox` and `M3TopAppBar`. Included from foundation: `AudioPlayer`, `Box`, `Button`, `Card`, `CheckBox`, `ChoicePicker`, `Column`, `DateTimeInput`, `Divider`, `FlowColumn`, `FlowRow`, `Icon`, `Image`, `List`, `Modal`, `Row`, `Slider`, `Spacer`, `Tabs`, `Text`, `TextField`, `ThemeScope` and `Video`.

**Writing rules.** The catalog's `instructions` (`anysdui-compose-material3/catalog-instructions.md`) tell a model to lay out with `Column`, `Row` and `Box` (`children`, `justify`, `align`), group content in `Card`, `M3ElevatedCard` or `M3OutlinedCard`, give `Button` one child `Text` and an `action`, give `TextField` and `CheckBox` a `label`, and style with theme tokens (`{"type":"color","value":"primary"}`), never literal colors.

**Functions.** The catalog lists the standard functions: `and`, `email`, `formatCurrency`, `formatDate`, `formatNumber`, `formatString`, `length`, `not`, `numeric`, `openUrl`, `or`, `pluralize`, `regex`, `required`, `setTheme` and `setThemeMode`.
