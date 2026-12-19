---
description: Mark your own Compose components with annotations so AnySDUI can describe them to a server.
---

# Annotate components

## In depth

### 1. Design System Author Guide

To expose your native Compose Multiplatform components to the Server-Driven UI framework, annotate them using the annotations in `dev.fediim.anysdui.annotations`.

### Key Annotations

#### `@SduiComponent`
Marks a `@Composable` function as a server-driven component.
```kotlin
@SduiComponent(name = "DsCard")
@Composable
fun DsCard(
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable ColumnScope.() -> Unit
) { ... }
```
A number parameter may be `Int`, `Long`, `Float` or `Double`; each is a `DynamicNumber` in the schema.

The generated renderer calls the annotated function by its own name, whatever `name` says; `name` is only the catalog and wire name.

#### `@SduiDefault`
**MANDATORY for optional parameters.** The Kotlin compiler does not expose default parameter expressions to KSP during symbol processing. Therefore, if your composable has a default value (e.g., `enabled: Boolean = true`), you *must* annotate it with the default expression as a string so that AnySDUI can generate compile-safe fallback code:
```kotlin
@SduiComponent
@Composable
fun DsButton(
    onClick: () -> Unit,
    @SduiDefault("true") enabled: Boolean = true,
    @SduiDefault("DsButtonVariant.Primary") variant: DsButtonVariant = DsButtonVariant.Primary
) { ... }
```
The expression is pasted into the generated renderer, which imports every parameter type, so a default resolves its own parameter type by simple name, and, when a component takes a theme-token parameter, each `@SduiTheme` declaration too. Write the fully qualified name when another parameter type shares that simple name. A nested type is imported by its own name, so write `Inner.X` or the fully qualified name, not `Outer.Inner.X`.

The default applies only when the property is not written. A written `Boolean` binding that resolves to no value (a missing path, a refused or failed call) reads `false`, not the default ([DynamicBoolean table](../../reference/protocol/actions-and-checks.md#validationresult-mig-07)). So a parameter that must fail closed defaults to `false` with the safe meaning, for example `revealed: Boolean = false` rather than `masked: Boolean = true`.

#### `@SduiRes`
Specifies that a parameter accepts a design system theme-token reference instead of a hardcoded value:
```kotlin
@SduiComponent
@Composable
fun DsText(
    text: String,
    @SduiRes(ResType.COLOR) color: Color,
    @SduiRes(ResType.TYPOGRAPHY) style: TextStyle
) { ... }
```

#### `@SduiChildren`
Indicates that a Composable lambda represents a slot for nested SDUI child components. AnySDUI generates mappers to render all referenced children inside this slot automatically.

#### `@SduiUserGesture`
Put it on an action callback (`onClick: () -> Unit`) that the component invokes only from the handler of the user's own input: a click, tap, key press or accessibility action. The generated renderer then treats the action as a user activation, which lets it run a function that requires one, such as `openUrl`. Leave it off a callback fired from composition, an effect, a timer or a load callback; without it the callback is never a user activation. See [Running a renderer function from an action](../../reference/protocol/actions-and-checks.md#running-a-renderer-function-from-an-action).

#### `@SduiReadyWhenResolved`
Put it on a parameter the component cannot be drawn without. While the node has that property and it resolves to no value (a bound path with no data yet, a first agent call not yet answered, or JSON `null`), the generated renderer reports the component as not ready: the surface draws its loading slot in the component's place and does not render the component with the missing value. A node with no such property is ready. There is no timeout: a value that never arrives keeps the component loading. The annotation is a build error on a `Modifier`, a composable slot, an action callback, a two-way `value`/`onValueChange`, and a raw JSON parameter. A catalog that does not use it generates the same renderer as before.
```kotlin
@SduiComponent
@Composable
fun DsProfileCard(@SduiReadyWhenResolved name: String, subtitle: String) { ... }
```

#### `@SduiChild`
Put it on a Composable lambda slot that takes exactly one child. The property is emitted as `common_types.json#/$defs/Child` (one component id) instead of `ChildList`. On any other parameter type the build fails.

#### `@SduiCheckable`
Put it on a component function that accepts `checks`. Its schema then composes `common_types.json#/$defs/Checkable`. The function declares no `checks` parameter.

#### `@SduiSchema`
Replaces a parameter's generated property schema with the JSON object you give, emitted verbatim. Use it where a Kotlin type cannot express the schema, such as a `oneOf` union or a literal number. Put the property's `description` and `default` inside the JSON. In a raw string write `$ref` as `${'$'}ref`. The build fails when the text is not one JSON object, when it holds an unquoted value that is not a JSON number, `true`, `false` or `null` (`string`, `1f`, `NaN`), or a number no 64-bit float holds (`1e999`). The processor may print a number in another form (`12.25E+2` as `1225.0`); digits beyond the precision of a 64-bit float are not checked. The parameter's Kotlin type must still be one the processor supports, because the generated renderer decodes by it; an unsupported type skips the component with a warning.

#### `@SduiTheme`
Scans and registers design system token sets (such as colors, typography, or vector icons). The token names go to `anysdui_types.<slug>.json` and `catalog.bundle.json`, not to `catalog.json`; the resolvers go inside `Mappers.kt`:
```kotlin
@SduiTheme(ResType.COLOR)
object DsColors {
    val primary = Color(0xFF6750A4)
    val accent = Color(0xFF03DAC6)
    val surface = Color(0xFFFFFFFF)
    val onPrimary = Color(0xFFFFFFFF)
    val onSurface = Color(0xFF1C1B1F)
}
```
The object may have any name; the generated renderer imports it when a component takes a theme-token parameter. A renderer validates the tokens by passing the types file to `CatalogValidator.fromJsonString(catalogJson, typesJson)`; an agent loads `catalog.bundle.json`, which inlines them. Only `urn:anysdui:compose-material3:<version>`, `urn:anysdui:compose-foundation:<version>` and the A2UI basic catalog's URL (`https://a2ui.org/specification/v1_0/catalogs/basic/catalog.json`, which `anysdui-compose-foundation` uses and which gets foundation's sets) use built-in token sets, before any types file. Any other id, including one that contains `material` or `foundation`, uses the tokens its own catalog `$defs` declare, else its types file, else none. A declaration that is ill-shaped, or has a non-string token, allows no token.

#### `@SduiExample`
Attaches one worked example to a component: a complete agent-to-renderer message list for one surface, which agents copy as a few-shot sample. `createSurface` comes first, with a `surfaceId` and no `catalogId` (the processor writes the catalog's id). One node has the id `root`, and the annotated component appears in the list. `name` is kebab-case and unique in the catalog. `json` must be a constant, so use a raw string without `trimIndent()`:
```kotlin
@SduiExample(
    name = "greeting",
    json = """[
      {"version": "1.0", "createSurface": {"surfaceId": "greeting"}},
      {"version": "1.0", "updateComponents": {"surfaceId": "greeting", "components": [
        {"id": "root", "component": "DsText", "text": "Hello"}
      ]}}
    ]"""
)
@SduiComponent
@Composable
fun DsText(text: String) { ... }
```
The processor writes the list to the KSP resource `examples/<name>.json`. In `catalog.json`, a component's `x-example` is its first node in its own example, or else its first node across the catalog's examples in name order.

At build time the processor checks structure only: the message envelope, ids, component names, declared and required properties (in a catalog of the `a2ui-basic` schema style also a numeric `weight`, which that style declares on every component, and with `anysdui.componentModifier` a `modifier`, whose ops are not checked), enum literals, child ids (single and list children), unquoted values that are not JSON and numbers no 64-bit float holds. A violation fails the build with the JSON Pointer and the expected value. A node may name another catalog with its own `@catalogId`; the processor does not check that node and never takes it as an `x-example`, and refuses an `@catalogId` equal to this catalog's own id. The processor does not run STRICT validation, so bindings, tokens, modifiers, actions and checks pass unchecked. Validate the generated lists in STRICT mode in your catalog's own tests, as `ShippedPayloadValidationTest` does for the catalogs in this repository ([protocol §6](../../reference/protocol/catalog-gates.md)).

#### `@SduiUsage`
States when an agent should, or should not, pick a component. The text is emitted as the component's `x-usage`:
```kotlin
@SduiUsage("Use DsCard to group related content, not as a page root.")
@SduiComponent
@Composable
fun DsCard(...) { ... }
```

#### `@SduiPreferred`
Marks what an agent should prefer: on an `@SduiComponent` function a preferred component, on a parameter a property agents should set. It is emitted as `x-preferred: true` on the component or on the property's schema in `catalog.json`, and it selects the generation profile only; validation, rendering and the catalog's own contents do not change:
```kotlin
@SduiPreferred
@SduiComponent
@Composable
fun DsButton(text: String, @SduiPreferred @SduiDefault("true") enabled: Boolean = true, @SduiDefault("null") note: String? = null) { ... }
```
The selection is per catalog for components and per component for properties. A catalog with at least one marked component lists only the marked components in its profile; with none it lists every component that is not `@Deprecated`. A component with at least one marked own property lists its required properties and the marked ones; with none it lists every own property the strict subset can express. `id` and `accessibility` (from `ComponentCommon`) and `checks` (from `@SduiCheckable`) are always listed. A mark that changes nothing (on a required parameter, a deprecated component or an `@SduiIgnore`d parameter) is allowed. The processor does not read `@SduiIgnore` (or `@SduiAction`) yet, so the annotation excludes nothing from a catalog. In a catalog of the `a2ui-basic` schema style the injected `weight` is an own property no parameter mark reaches, so a component with a marked parameter loses `weight` in its profile.

#### `@SduiCatalog`
Describes the catalog on a class or file: `@SduiCatalog(catalogId, title, description, instructions)`, all strings that default to empty. A non-empty `catalogId` wins over the `anysdui.catalogId` KSP option; for the instructions, see below.
```kotlin
@SduiCatalog(
    catalogId = "urn:acme:sdui:1.0.0",
    title = "Acme design system",
    description = "Core Acme components",
)
class AcmeCatalog
```

#### Catalog instructions
A catalog's `instructions` tell agents its layout rules, id conventions, binding patterns and preferred components; `@SduiPreferred` marks the preferred components that the instructions describe. Keep the text in a Markdown file next to the module's build file and pass it to the processor as the `anysdui.instructions` KSP option:
```kotlin
ksp {
    arg("anysdui.instructions", providers.fileContents(layout.projectDirectory.file("catalog-instructions.md")).asText.get())
}
```
The text is trimmed, and a blank value counts as absent. Without the option the processor uses `@SduiCatalog(instructions = …)`, and without that a short generic default. Declaring both the option and the annotation value fails the build. The catalogs in this repository keep their instructions between 600 and 1,200 characters, which a server test enforces.

#### Catalog slug and schema style
More KSP options shape the output:
- `anysdui.functionSets` is a comma-separated list of opt-in function sets that add catalog-specific functions: `model3d` and `mcp`. An unknown name fails the build.
- `anysdui.catalogSlug` names the extension-types file (`anysdui_types.<slug>.json`). Without it the slug comes from the colons of a URN catalog id. A URL catalog id needs the option; the build fails without it.
- `anysdui.schemaStyle` is `anysdui` (the default) or `a2ui-basic`. `a2ui-basic` emits each component in the shape of the upstream A2UI basic catalog: a flat, open `{type, properties, required}` object with a `weight` property, `required` in declaration order, and string-typed enums. Use it only for a catalog that must be schema-identical to upstream's.
- `anysdui.componentWeight` is `true` (the default) or `false`, and only matters with `a2ui-basic`: `false` leaves out the injected `weight`, for a catalog whose upstream components declare none, such as the MCP catalog. Any other value fails the build.
- `anysdui.componentModifier` is `true` or `false` (the default), and only matters with `a2ui-basic`: `true` adds an optional `modifier` property (a `ModifierOps` reference into the types file) to every component, beside `weight`, as `anysdui-compose-foundation` does. Components of that style declare no `Modifier` parameter, so each applies the list itself from the render scope, as foundation's do. Any other value fails the build.
- `anysdui.themeObjects` names `@SduiTheme` objects from a library on the compile classpath that this catalog uses as its own token vocabulary, as a comma-separated list of fully qualified class names (entries are trimmed, blank ones dropped). Their tokens join those of this module's own `@SduiTheme` declarations, and the generated resolvers call the objects by their fully qualified name. An entry whose class is not found, or that has no `@SduiTheme`, fails the build with a message naming the entry. The library must be a dependency of the module (`compose-material3` names the `Material3*` objects from `anysdui-compose-foundation`).
- `anysdui.includeCatalogs` merges other generated catalogs into this one. It is a comma-separated list of `<rendererFqn>=<path to the included catalog.json>` entries (entries are trimmed, blank ones dropped). The included components and `$defs` are written into this catalog's `catalog.json`, bundle and generation profile, and the generated renderer hands each included component (and its `isReady` check) to the included catalog's own renderer, so the renderer class must be on the compile classpath. Refs in the included schemas to `anysdui_types.<slug>.json` are rewritten to this catalog's types file, so included components use this catalog's theme tokens and modifier defs; `common_types.json` and local `#/$defs/...` refs stay. A bad entry (no `=`, an unknown renderer class, an unreadable file, no `components`), a component name declared by this catalog and an included one (or two included ones), or two included `$defs` that differ fails the build with a message naming both sides. An `@SduiExample` may use an included component; its keys are checked against the included schema's properties only. The processor reads the file directly, so the consuming module must declare the included `catalog.json` as an input of its KSP task, or Gradle will not rerun KSP when it changes. In this repository `anysdui-compose-material3` includes foundation's generated catalog this way.

#### Motion options and hand-written components
A theme with `motion` animates the change of a component's states ([State transitions](../../reference/protocol/motion.md#state-transitions-rfc-0006-md-2-to-md-4-md-7), RFC-0006 MD-4). The generated renderer reads every `Color`, every `Dp` with a fallback and every listed `Float` through `scope.animatedColor`, `animatedDp` and `animatedFloat`, so a catalog needs nothing to opt in. Two KSP options, both comma-separated lists, adjust that:
- `anysdui.animatesInternally` lists the components that animate their own state colours, as `Component` for every parameter or `Component.param` for one. The renderer reads these with `resolvedColor`, `resolvedDp` and `resolvedFloat`, which resolve the same way and never animate, so the component's motion and the theme's do not fight. The Material 3 catalog lists `M3RadioButton`, `M3OutlinedTextField` and `M3NavigationBarItem`; the A2UI `CheckBox` and `TextField` it includes from foundation have no colour or size parameter to animate, so they are not listed.
- `anysdui.animatedFloats` lists the `Float` parameters that carry style, as `Component.param`. A `Float` is data as often as style (a progress value, a camera angle that gestures write back), so one that is not listed keeps its model-state-only read and never animates. List only a non-null `Float` that is no two-way `value` and feeds no semantics.

An entry that names no component or parameter, a listed parameter that is not a non-null `Float`, and a listed two-way `value` fail the build. The options change the renderer only; the catalog, the types file and the bundle stay as they were.

**Enter and exit for children.** A theme whose `motion` declares an `enter` or `exit` for a component type animates that child when it joins or leaves a list that a Column or Row lays out ([Enter and exit for children](../../reference/protocol/motion.md#enter-and-exit-for-children-rfc-0006-md-5-md-7)). A catalog's Column or Row opts in by providing `LocalColumnScope` or `LocalRowScope` to its own children, as the Material 3 Column and Row, the foundation and basic ones do:
```kotlin
ComposeColumn(modifier) {
    CompositionLocalProvider(LocalColumnScope provides this, LocalRowScope provides null) { content() }
}
```
A container that is not a row or a column, and lays its children out in a `Box`, should provide `null` for both, as foundation's `Box` does (the Material 3 catalog includes it): otherwise its children inherit the scope of the Column above it: a child's `weight` lands on parent data the box ignores, and nothing reports it. A container that provides nothing is safe for the animation: its children appear and leave at once. The enter is applied by `scope.modifier(...)`: a component that never calls it appears at once, and one that calls it for several elements animates each.

A hand-written component opts in by calling the same accessors on its `RenderScope`, in composition, with today's value as the default:
```kotlin
val container = scope.animatedColor(node, "containerColor", Color.Unspecified)
Box(Modifier.size(scope.animatedDp(node, "side", 48.dp)))
```
A call resolves the node for model and transient states, so a theme's `states.hovered.properties` reach it, and animates only a change of states whose value comes from a theme style block. `Color.Unspecified` or a non-finite number as the start or the target snaps. The platform's duration scale applies, and a scale of 0 snaps. Under reduced motion `animatedColor` keeps its transition and `animatedDp` and `animatedFloat` return the target at once.

#### Two-way binding
A component with a `value` and an `onValueChange` parameter of the same type is two-way bound: the generated renderer reads `value` from the data model and writes each change back. The value may be one of these types:

| `value` | Schema type | Stored as |
|---|---|---|
| `String` | `DynamicString` | a JSON string |
| `Boolean` | `DynamicBoolean` | a JSON boolean |
| `Float`, `Double` | `DynamicNumber` | a JSON number; a missing or non-numeric value reads `0`, as does a number a `Float` cannot hold, and a `Float` is stored as the `Double` it widens to (`0.3f` becomes `0.30000001192092896`), so prefer `Double` |
| `List<String>` | `DynamicStringList` | an array of strings |

Nothing else is a pair: not a nullable `Boolean`, number or list, not another value type, and not an `onValueChange` that takes no argument. `value` is then an ordinary property and `onValueChange` an ordinary action. An action is a `() -> Unit`, so a component that declares a one-argument `onValueChange` beside an unsupported `value` type (`value: Int, onValueChange: (Int) -> Unit`) fails when its generated renderer is compiled; the processor does not report it.

**Read-only values.** Input can only be stored when `value` is a `{"@path": "..."}` binding. A literal, a function call or a missing `value` has nowhere to store it, so the component shows the resolved value and takes no input: a generated component with a `readOnly: Boolean` parameter is drawn read-only, one with only `enabled: Boolean` is drawn disabled, and one with neither ignores the change. An agent that wants an editable field binds `value` to a path.

**Hand-written components.** `RenderScope.bindValue(node, "value", codec)` returns a `ValueBinding<T>` with the current `value` and an `update` function. `update` is `null` when the value is read-only; draw the component disabled or read-only then. Call `update` only from a user event. Inside a template row a relative path is under the row's item; an absolute path (including `/global/...`) resolves from the data-model root. A binding to `""` or `/` (the whole data model, or a row's whole item) or to `@index` takes input on screen and stores nothing; before, one keystroke replaced the data model or the row. An input bound to `@index` shows the data-model member at that path (normally nothing), not the row index; to show the index, bind a display component such as `Text` to `@index`.

| Codec | Reads | Writes |
|---|---|---|
| `TwoWayCodec.Text` | any primitive's text, else `""` | a JSON string |
| `TwoWayCodec.Bool` | a boolean by the [DynamicBoolean table](../../reference/protocol/actions-and-checks.md#validationresult-mig-07) (`"true"` in any case is `true`) | a JSON boolean |
| `TwoWayCodec.Number` | a finite JSON number as `Double?`, else `null` (a numeric string is not a number) | a JSON number, so a whole value is stored as `3.0`; `null` removes an object member and nulls a list slot |
| `TwoWayCodec.StringList` | the string items of an array; a single non-empty string is one item | an array of strings |

For another type, pass your own `TwoWayCodec(decode, encode)`; `decode` must accept any element and never throw.

`M3Switch` takes a `Boolean` and stores a JSON boolean. Its `value` is a `DynamicBoolean`, and STRICT refuses a JSON string for it (`"value": "true"`). A data-model `"true"` or `"0.5"` is not refused, because `updateDataModel` is not typed by the catalog: `"true"` reads as `true` and `"0.5"` as `0`, and nothing rewrites them. A slider with no number reads 0 (it was 0.5).

The A2UI basic catalog's inputs (`TextField`, `CheckBox`, `Slider`, `ChoicePicker`, `DateTimeInput`) follow the read-only rule too: a `value` that is a literal, a function call or missing is shown and takes no input. Before, such a field accepted typing and stored it nowhere. The foundation catalog's `ChoicePicker` and `DateTimeInput` follow it too: with a `value` that is no path, the `ChoicePicker`'s options are drawn disabled (its filter field still takes text), and the `DateTimeInput` shows the date and opens no picker.

`RenderScope.twoWay` and `TwoWayBinding` were removed; use `bindValue`, whose `update` is null for a read-only value.

### Android-only projects
A project that is not Kotlin Multiplatform, with a design system that ships as a binary (an AAR you cannot annotate), exposes it through a wrapper module. The wrapper is a `@Composable` in the project's own module that calls the design system's component; the processor reads the wrapper, not the binary.

Root `build.gradle.kts` (plugins declared `apply false`) and `gradle.properties`:
```kotlin
plugins {
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.ksp) apply false
}
```
```properties
android.useAndroidX=true
```

The wrapper module's `build.gradle.kts`; AGP 9 compiles Kotlin itself, and the KSP output is a source of the `debug` variant with no `srcDir` or `dependsOn`:
```kotlin
plugins {
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.ksp)
}

// The version under test; verify-publication.sh passes the VERSION_NAME it just published.
val anysduiVersion = providers.gradleProperty("anysduiVersion").get()

android {
    namespace = "com.acme.sdui"
    compileSdk {
        version =
            release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
    }
    defaultConfig { minSdk = libs.versions.android.minSdk.get().toInt() }
}

ksp {
    arg("anysdui.catalogId", "urn:acme:sdui")
    arg("anysdui.libraryVersion", anysduiVersion)
}

dependencies {
    implementation(project(":designsystem"))
    implementation("dev.fediim:anysdui-annotations:$anysduiVersion")
    api("dev.fediim:anysdui-runtime:$anysduiVersion")
    implementation(libs.compose.foundation)
    ksp("dev.fediim:anysdui-processor:$anysduiVersion")
}
```
In a real project, replace `libs.compose.foundation` with your own Compose dependency (for example the androidx Compose BOM and `androidx.compose.foundation:foundation`), `libs.plugins.*` with your plugin ids and versions, and the `anysduiVersion` property lookup with the `dev.fediim` version you consume.

The wrapper:
```kotlin
package com.acme.sdui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.acme.ds.AcmeButton
import com.acme.ds.AcmeButtonStyle
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiUserGesture

/** Served as "AcmeButton"; the generated renderer calls this function by its own name. */
@SduiComponent(name = "AcmeButton")
@Composable
fun AcmeButtonSdui(
    @SduiUserGesture onClick: () -> Unit,
    @SduiDefault("AcmeButtonStyle.Primary") style: AcmeButtonStyle = AcmeButtonStyle.Primary,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    AcmeButton(onClick = onClick, style = style, modifier = modifier, content = content)
}
```
- `@SduiComponent(name = "AcmeButton")` is the catalog and wire name; the generated renderer calls the function by its own name (`AcmeButtonSdui`) whatever `name` says.
- A parameter may have a type from the design system's package. The renderer imports each parameter type, so `@SduiDefault("AcmeButtonStyle.Primary")` resolves it by simple name. Write the fully qualified name when two parameter types share a simple name. A nested type (`pkg.Outer.Inner`) is imported by its own name, so write `Inner.X` or the fully qualified name, not `Outer.Inner.X`.

The output is per variant: `build/generated/ksp/<variant>/kotlin/<package>/anysdui/generated/<Slug>Renderer.kt` and `build/generated/ksp/<variant>/resources/catalog.json`, for example `build/generated/ksp/debug/...`.

A library module cannot take a local `.aar` file as a dependency (AGP: "Direct local .aar file dependencies are not supported when building an AAR"). Publish the design system to a Maven repository and depend on it by coordinates, or put the wrapper in the app module.

A complete, compiling example, checked by `tools/verify-publication.sh`: [`contract/android-smoke/`](https://github.com/fediim-dev/anysdui-kmp/tree/main/contract/android-smoke).

No KSP build? You can declare a catalog in code instead: [Manual catalog (code-first)](manual-catalog.md).
