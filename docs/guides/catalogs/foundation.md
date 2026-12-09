---
description: Lay out unstyled Compose Foundation components such as Row, Column, BasicText and Tabs.
---

# Foundation catalog

## Install

1. Add `dev.fediim:anysdui-compose-foundation`.

## Use

1. Register `ComposeFoundationRenderer` (package `dev.fediim.anysdui.compose.foundation.anysdui.generated`) with a validator built from `contract/catalogs/compose-foundation-catalog.json`, and advertise `urn:anysdui:compose-foundation:1.13.0` in `supportedCatalogIds`.
2. Send a surface whose components come from this catalog, laid out under one component with the id `root`.

Details: [The Foundation catalog](#the-foundation-catalog).

## Test

1. Run the catalog's render tests:

    ```bash
    ./gradlew :anysdui-compose-foundation:jvmTest
    ```

---

## In depth

### The Foundation catalog

`anysdui-compose-foundation` (`urn:anysdui:compose-foundation:1.13.0`) provides 17 components. The Studio's Playground registers its renderer together with the other catalogs.

**Components.** `AudioPlayer`, `BasicText`, `BasicTextField`, `Box`, `ChoicePicker`, `Column`, `DateTimeInput`, `FlowColumn`, `FlowRow`, `Image`, `List`, `Modal`, `Row`, `Spacer`, `Tabs`, `ThemeScope` and `Video`.

**Writing rules.** The catalog's `instructions` (`anysdui-compose-foundation/catalog-instructions.md`) tell a model to lay out with `Column`, `Row` and `Box` (`FlowRow` or `FlowColumn` when items wrap), make `BasicText` tappable with a `clickable` modifier because Foundation has no button, and use literal colors, since Foundation has no theme. For role-based styling, target the Material 3 or Material catalog.

**Functions.** The catalog lists the standard functions: `and`, `email`, `formatCurrency`, `formatDate`, `formatNumber`, `formatString`, `length`, `not`, `numeric`, `openUrl`, `or`, `pluralize`, `regex`, `required`, `setTheme` and `setThemeMode`.
