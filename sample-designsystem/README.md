# Sample Design System (`sample-designsystem`)

The showcase custom design system module for AnySDUI, implementing a rich Kotlin Multiplatform component library with annotated SDUI components and resource tokens.

## Catalog Details

- **Catalog ID**: `urn:anysdui:sample-designsystem:1.0.0`
- **Catalog Annotation**: `@SduiCatalog` on `DsTheme` in `dev.fediim.anysdui.designsystem`
- **Targets**: Android, JVM (Desktop), iOS (`iosArm64`, `iosSimulatorArm64`), Web (`js`, `wasmJs`)

## Components

The catalog declares 7 annotated UI components in `dev.fediim.anysdui.designsystem.components`:

| Component | Annotation | Description |
| --- | --- | --- |
| `DsText` | `@SduiComponent` | Text display supporting brand typography styles and colour token overrides. |
| `DsButton` | `@SduiComponent`, `@SduiCheckable` | Tappable action button with primary, secondary, and tonal variants and check validation. |
| `DsCard` | `@SduiComponent` | Container card with elevated or outlined styling. |
| `DsColumn` | `@SduiComponent` | Vertical flex layout container with spacing and alignment controls. |
| `DsRow` | `@SduiComponent` | Horizontal flex layout container with spacing and alignment controls. |
| `DsIcon` | `@SduiComponent` | Icon renderer supporting declared brand icon tokens and material symbols. |
| `DsTextField` | `@SduiComponent`, `@SduiCheckable` | User input field with label, error display, and value binding to data model paths. |

## Brand Theme & Resources

Theme tokens are declared using `@SduiTheme`:

- **Colors (`ResType.COLOR`)**: `DsColors` provides primary, secondary, tertiary, background, surface, and error palette tokens.
- **Typography (`ResType.TYPOGRAPHY`)**: `DsTypography` defines display, title, body, and caption text styles.
- **Icons (`ResType.ICON`)**: `DsIcons` exports brand icons (`Check`, `Close`, `Search`, `Menu`, `Settings`, etc.).

The entire surface is wrapped by `DsTheme`, which provides Compose `CompositionLocal` tokens to all child components.

## KSP Compiler Configuration

The module applies `anysdui-processor` via KSP on `commonMain` metadata:

```kotlin
ksp {
    arg("anysdui.catalogId", "urn:anysdui:sample-designsystem")
    arg("anysdui.libraryVersion", "1.0.0")
    arg(
        "anysdui.instructions",
        providers.fileContents(layout.projectDirectory.file("catalog-instructions.md")).asText.get(),
    )
}
dependencies {
    add("kspCommonMainMetadata", project(":anysdui-processor"))
}
```

This generates `catalog.json`, `catalog.bundle.json`, `anysdui_types.brand.json`, and `SampleDesignsystemRenderer` during metadata compilation.

## Build and Test

Run JVM unit tests:

```bash
./gradlew :sample-designsystem:jvmTest
```

Generate catalog and metadata:

```bash
./gradlew :sample-designsystem:kspCommonMainKotlinMetadata
```
