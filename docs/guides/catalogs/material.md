---
description: Build screens from Compose Material 2 components such as M2Button, M2Card and M2TextField.
---

# Material catalog

## Install

1. Add `dev.fediim:anysdui-compose-material`.

## Use

1. Register `ComposeMaterialRenderer` (package `dev.fediim.anysdui.compose.material.anysdui.generated`) with a validator built from `contract/catalogs/compose-material-catalog.json`, and advertise `urn:anysdui:compose-material:1.12.0` in `supportedCatalogIds`.
2. Send a surface whose components come from this catalog, laid out under one component with the id `root`.

Details: [The Material catalog](#the-material-catalog).

## Test

1. Run the catalog's render tests:

    ```bash
    ./gradlew :anysdui-compose-material:jvmTest
    ```

---

## In depth

### The Material catalog

`anysdui-compose-material` (`urn:anysdui:compose-material:1.12.0`) provides 20 components. The Studio's Playground registers its renderer together with the other catalogs.

**Components.** `M2Box`, `M2Button`, `M2Card`, `M2Checkbox`, `M2CircularProgressIndicator`, `M2Column`, `M2Divider`, `M2FAB`, `M2Icon`, `M2IconButton`, `M2LinearProgressIndicator`, `M2OutlinedButton`, `M2OutlinedTextField`, `M2RadioButton`, `M2Row`, `M2Slider`, `M2Switch`, `M2Text`, `M2TextButton` and `M2TextField`.

**Writing rules.** The catalog's `instructions` (`anysdui-compose-material/catalog-instructions.md`) tell a model to lay out with `M2Column`, `M2Row` and `M2Box`, group content in an `M2Card`, label a button with a child `M2Text`, and style with theme tokens (`{"type":"color","value":"primary"}`), never literal colors.

**Functions.** The catalog lists the standard functions: `and`, `email`, `formatCurrency`, `formatDate`, `formatNumber`, `formatString`, `length`, `not`, `numeric`, `openUrl`, `or`, `pluralize`, `regex`, `required`, `setTheme` and `setThemeMode`.
