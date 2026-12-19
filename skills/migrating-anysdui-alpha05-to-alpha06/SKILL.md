---
name: migrating-anysdui-alpha05-to-alpha06
description: Use when upgrading a Kotlin Multiplatform, Compose Multiplatform, Android, or Kotlin agent project from AnySDUI 1.0.0-alpha05 (or 1.0.0-alpha04) to 1.0.0-alpha06 — replacing removed anysdui-compose-basic and anysdui-compose-material artifacts, migrating removed M3* duplicate and Foundation components to A2UI v1.0 basic names, updating moved Material3 token imports, and adopting new alpha06 KSP/Agent/Edge APIs.
---

# Migrating AnySDUI from `1.0.0-alpha05` to `1.0.0-alpha06`

`1.0.0-alpha06` consolidates the Compose catalogs around the upstream A2UI v1.0 basic catalog, removes Material 2 (`anysdui-compose-material`), drops 12 duplicate `M3*` components from `anysdui-compose-material3`, and adds multi-format and on-device model generation APIs to `anysdui-agent`.

Follow the steps below in order. Do not skip the grep audit at the end — wire JSON payloads and test fixtures often keep old component names that still compile until runtime `STRICT` validation rejects them.

---

## 1. Bump Versions & Verify Toolchain

Update the BOM (or individual `dev.fediim:anysdui-*` coordinates) to `1.0.0-alpha06`:

```kotlin
// build.gradle.kts (or gradle/libs.versions.toml)
val anysduiBom = project.dependencies.platform("dev.fediim:anysdui-bom:1.0.0-alpha06")
```

Confirm your build toolchain meets the floor (introduced in `alpha05`, required in `alpha06`):
- **JDK:** 21
- **Kotlin:** `2.5.0` or later
- **Compose Multiplatform & Material3:** `1.13.0` or later
- **Android `compileSdk`:** `37.2` (`minSdk 28`)

---

## 2. Replace Removed & Merged Artifacts

| `1.0.0-alpha05` Artifact | `1.0.0-alpha06` Action |
|---|---|
| `dev.fediim:anysdui-compose-basic` | **Deleted (merged into `anysdui-compose-foundation`).** Depend on `dev.fediim:anysdui-compose-foundation` instead. |
| `dev.fediim:anysdui-compose-material` | **Deleted (Material 2 removed).** Migrate to `dev.fediim:anysdui-compose-material3`. |

### Code & Resource Updates
- **Imports:** replace `dev.fediim.anysdui.compose.basic` → `dev.fediim.anysdui.compose.foundation`.
- **Renderer registration:** replace `ComposeBasicRenderer` → `ComposeFoundationRenderer`; remove `ComposeMaterialRenderer`.
- **Catalog JSON files:** replace `compose-basic-catalog.json` → `compose-foundation-catalog.json` (and `anysdui_types.compose-foundation.json`); delete any `compose-material-catalog.json` references.
- **Transitive Ktor note:** `anysdui-compose-foundation` (and therefore `anysdui-compose-material3`) now exposes `io.ktor:ktor-client-core` (`api`) plus one Ktor engine per target for `Image.url` loading.

---

## 3. Update Catalog IDs (Payloads, Agents, Capabilities)

| Old Catalog ID | New Catalog ID in `1.0.0-alpha06` |
|---|---|
| `urn:anysdui:compose-foundation` or `urn:anysdui:compose-foundation:1.13.0` | `https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json` |
| `urn:anysdui:compose-material:1.13.0` (or `1.12.0`) | **Removed** — migrate surfaces to `urn:anysdui:compose-material3:1.13.0` or `https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json` |
| `urn:anysdui:compose-material3:1.13.0` | Unchanged — now includes all A2UI basic components + extras |

> **Renderer registration note:** A client registering only `ComposeMaterial3Renderer` renders A2UI basic components whose surface `catalogId` is `urn:anysdui:compose-material3:1.13.0`. Surfaces whose `catalogId` is `https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json` still require `ComposeFoundationRenderer`.

---

## 4. Migrate Removed Foundation Components & Properties

`anysdui-compose-foundation` is now the A2UI v1.0 basic catalog plus five layout extras (`Box`, `Spacer`, `FlowRow`, `FlowColumn`, `ThemeScope`).

| Removed / Changed in Foundation | Replacement in `1.0.0-alpha06` |
|---|---|
| `BasicText` | `Text` |
| `BasicTextField` | `TextField` (`label` is required) |
| Compose-style `Row` / `Column` | A2UI `Row` / `Column` with `children`, `justify`, and `align` |
| Compose-style `Image` | A2UI `Image` with `url` |
| `Box` (`content`, `contentAlignment`, `propagateMinConstraints`) | `Box` with `children` and `align`; `propagateMinConstraints` is removed |
| `FlowRow` / `FlowColumn` (arrangement/alignment props) | `FlowRow` / `FlowColumn` with `children`, `justify`, and `align` |
| `ThemeScope` (`child`) | `ThemeScope` with `children` |

---

## 5. Migrate Removed Duplicate `M3*` Components (12 Components)

`anysdui-compose-material3` includes the A2UI basic catalog from `anysdui-compose-foundation` and drops its 12 duplicates. Update all Kotlin builders, JSON payloads, fixtures, prompts, and tests:

| Removed `M3*` Component | Replacement | Property & Behaviour Changes |
|---|---|---|
| `M3Column` | `Column` | `content` → `children`; arrangement → `justify`; alignment → `align`; `spacing` removed; default `align` is now stretch |
| `M3Row` | `Row` | Same as `Column` |
| `M3Box` | `Box` | `content` → `children`; `contentAlignment` → `align`; `propagateMinConstraints` removed |
| `M3Text` | `Text` | `style` → `variant` (`"body"` or `"caption"`); `color`, `textAlign`, `overflow`, `softWrap`, `maxLines`, `minLines`, and heading sizes removed |
| `M3Button` | `Button` | `content` → single `child`; `onClick` → `action`; `variant: "primary"`. `enabled`, `loading`, and custom colors removed (use `M3FilledTonalButton` or `M3ElevatedButton` when needed) |
| `M3Card` | `Card` | `content` → single `child` (use `M3ElevatedCard` for custom colors) |
| `M3Divider` | `Divider` | `color` and `thickness` removed |
| `M3VerticalDivider` | `Divider` | Set `axis: "vertical"`; `color` and `thickness` removed |
| `M3Icon` | `Icon` | `image` → `name`; `tint` removed |
| `M3TextField` | `TextField` | `label` is required; `enabled`, `readOnly`, and custom colors removed (use `M3OutlinedTextField` when needed) |
| `M3Checkbox` | `CheckBox` | Note capital `B`; `label` is required; `enabled` removed |
| `M3Slider` | `Slider` | `max` is now explicit (old default range was `0..1`); `enabled` removed |

Also remove `M3Checkbox` and `M3TextField` from any custom `anysdui.animatesInternally` configuration.

### Removed Material 2 Components (`anysdui-compose-material` — 20 Components)

| Old (`1.0.0-alpha05`, `compose-material`) | New (`1.0.0-alpha06`, `compose-material3` / `compose-foundation`) |
|---|---|
| `M2Box` | `Box` |
| `M2Column` | `Column` |
| `M2Row` | `Row` |
| `M2Text` | `Text` |
| `M2Button` | `Button` (or `M3FilledTonalButton` / `M3ElevatedButton`) |
| `M2OutlinedButton` | `M3OutlinedButton` |
| `M2TextButton` | `M3TextButton` |
| `M2IconButton` | `M3IconButton` |
| `M2FAB` | `M3FloatingActionButton` |
| `M2Card` | `Card` (or `M3ElevatedCard` / `M3OutlinedCard`) |
| `M2Divider` | `Divider` |
| `M2Icon` | `Icon` |
| `M2TextField` | `TextField` |
| `M2OutlinedTextField` | `M3OutlinedTextField` |
| `M2Checkbox` | `CheckBox` |
| `M2RadioButton` | `M3RadioButton` |
| `M2Switch` | `M3Switch` |
| `M2Slider` | `Slider` |
| `M2CircularProgressIndicator` | `M3CircularProgressIndicator` |
| `M2LinearProgressIndicator` | `M3LinearProgressIndicator` |

---

## 6. Migrate Theme Tokens & Moved Imports

1. **Removed `Foundation*` token objects:** `FoundationColors`, `FoundationTypography`, and `FoundationIcons` (along with legacy tokens `black`, `white`, `red`, `green`, `blue`, `gray`, `lightGray`, `darkGray`, `transparent`, `unspecified`, `default`, `dummy`) are removed from `anysdui-compose-foundation` and `anysdui-validation`.
   - **Migration:** Replace legacy token names in payloads and themes with Material 3 role tokens (`primary`, `onSurface`, `surfaceVariant`, `titleMedium`, `star`, etc.) or hex colors (`#RRGGBB` / `#AARRGGBB`).
2. **Moved `Material3*` token objects:** `Material3Colors`, `Material3Shapes`, `Material3Typography`, and `Material3Icons` moved packages (token names are unchanged):
   - **Before:** `import dev.fediim.anysdui.compose.material3.Material3Colors`
   - **After:** `import dev.fediim.anysdui.compose.foundation.Material3Colors`

---

## 7. Optional New `1.0.0-alpha06` Features to Adopt

- **KSP options for custom catalogs:**
  - `arg("anysdui.componentModifier", "true")` — adds optional `modifier: ModifierOps` to every component under the `a2ui-basic` schema style.
  - `arg("anysdui.themeObjects", "com.example.MyThemeColors,...")` — references `@SduiTheme` objects from a classpath library as catalog tokens.
- **On-device AI (`dev.fediim.anysdui.agent.edge` in `anysdui-agent`):**
  - Use `OnDevicePromptBuilder`, `OnDeviceConstrainedSchema`, `OnDeviceFormat` (`SEMANTIC`, `CALL_SYNTAX`, `EXPRESS`, `DIRECT_JSON`), `OnDevicePromptBudget`, and `OnDeviceFlatPayloadAdapter` to drive local models (e.g., Gemma 4 on LiteRT-LM / Tensor NPU) with constrained JSON decoding.
- **Multi-format Agent SDK (`anysdui-agent`):**
  - Opt into `SemanticSpecFormatFactory`, `CallSyntaxFormatFactory`, `ExpressFormatFactory`, `StructureIrFormatFactory`, or `TsxFormatFactory`, plus `PartialJsonSnapshot` / `FormatBridge` for streaming previews and `SurfaceNormalizer` / `OntologyReasoner` for deterministic recovery.
- **Pinned LAN TLS (`anysdui-transport-ktor`):**
  - Use `pinnedHttpEngine(pin)` and `WebSocketTransport.pinned(...)` when connecting to a LAN server with a self-signed P-256 certificate (Android/JVM; iOS and browser targets throw).

---

## 8. Audit & Verification Checklist

Run a repository-wide grep to catch any leftover `alpha05` references in code, JSON fixtures, prompts, and tests:

```bash
grep -rnE "anysdui-compose-(basic|material\b)|Compose(Basic|Material)Renderer|compose-(basic|material)-catalog\.json|urn:anysdui:compose-(foundation|material)|Foundation(Colors|Typography|Icons)|compose\.material3\.Material3(Colors|Shapes|Typography|Icons)|\b(BasicText|BasicTextField|M2[A-Z][a-zA-Z]+|M3Column|M3Row|M3Box|M3Text|M3Button|M3Card|M3Divider|M3VerticalDivider|M3Icon|M3TextField|M3Checkbox|M3Slider)\b" \
  src/ shared/ gradle/
```

Then verify:
1. Compile all enabled targets (JVM, Android debug, JS/WasmJs, iOS if on Apple Silicon macOS).
2. Run unit and UI tests — confirm every stored A2UI payload validates cleanly under `ValidationMode.STRICT`.
3. Re-generate any vendored catalogs or agent skills if your project defines a custom `@SduiCatalog` depending on `anysdui-compose-foundation` or `anysdui-compose-material3`.
