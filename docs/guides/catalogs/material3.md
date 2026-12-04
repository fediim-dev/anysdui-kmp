---
description: Build screens from Compose Material 3 components such as M3Button, M3Card, M3Scaffold and M3NavigationBar.
---

# Material3 catalog

## Install

1. Add `dev.fediim:anysdui-compose-material3`. It depends on `org.jetbrains.compose.material3:material3` 1.12.0-alpha03, a pre-release, so your build inherits it ([publishing](../release/publishing.md)).

## Use

1. Register `ComposeMaterial3Renderer` (package `dev.fediim.anysdui.compose.material3.anysdui.generated`) with a validator built from `contract/catalogs/compose-material3-catalog.json`, and advertise `urn:anysdui:compose-material3:1.12.0-alpha03` in `supportedCatalogIds`.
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

`anysdui-compose-material3` (`urn:anysdui:compose-material3:1.12.0-alpha03`) provides 60 components. The Studio's Playground registers its renderer together with the other catalogs.

**Components.** `M3AlertDialog`, `M3AssistChip`, `M3Badge`, `M3BadgedBox`, `M3BottomAppBar`, `M3Box`, `M3Button`, `M3Card`, `M3CenterAlignedTopAppBar`, `M3Checkbox`, `M3CircularProgressIndicator`, `M3Column`, `M3Divider`, `M3DropdownMenu`, `M3DropdownMenuItem`, `M3ElevatedButton`, `M3ElevatedCard`, `M3FAB`, `M3FilledTonalButton`, `M3FilterChip`, `M3Icon`, `M3IconButton`, `M3InputChip`, `M3LargeTopAppBar`, `M3LinearProgressIndicator`, `M3ListItem`, `M3MediumTopAppBar`, `M3ModalBottomSheet`, `M3ModalDrawerSheet`, `M3ModalNavigationDrawer`, `M3MultiChoiceSegmentedButtonRow`, `M3NavigationBar`, `M3NavigationBarItem`, `M3NavigationDrawerItem`, `M3NavigationRail`, `M3NavigationRailItem`, `M3OutlinedButton`, `M3OutlinedCard`, `M3OutlinedTextField`, `M3PlainTooltip`, `M3PrimaryTabRow`, `M3RadioButton`, `M3RichTooltip`, `M3Row`, `M3Scaffold`, `M3SecondaryTabRow`, `M3SegmentedButton`, `M3SingleChoiceSegmentedButtonRow`, `M3Slider`, `M3Snackbar`, `M3SnackbarHost`, `M3SuggestionChip`, `M3Switch`, `M3Tab`, `M3Text`, `M3TextButton`, `M3TextField`, `M3TooltipBox`, `M3TopAppBar` and `M3VerticalDivider`.

**Writing rules.** The catalog's `instructions` (`anysdui-compose-material3/catalog-instructions.md`) tell a model to lay out with `M3Column`, `M3Row` and `M3Box`, group content in `M3Card`, `M3ElevatedCard` or `M3OutlinedCard`, label a button with a child `M3Text`, and style with theme tokens (`{"type":"color","value":"primary"}`), never literal colors.

**Functions.** The catalog lists the standard functions: `and`, `email`, `formatCurrency`, `formatDate`, `formatNumber`, `formatString`, `length`, `not`, `numeric`, `openUrl`, `or`, `pluralize`, `regex`, `required`, `setTheme` and `setThemeMode`.
