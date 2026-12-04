# RFC-0013 — Spatial Computing and Android XR

| | |
|---|---|
| **Status** | **Accepted for `XR-03` (reversible runtime/validation work); Gate 2 dependency (`androidx.xr.compose:compose:1.0.0-beta02` in root catalog) was added to the root catalog in `XR-04`, while `XR-05` is open; C7 publication of `dev.fediim:anysdui-compose-xr` was approved by the operator on 2026-11-04 (decision record).** The operator closed the Android XR spike with verdict **"proceed with an RFC"** and ordered the recommended development plan on 2026-10-25 (decision record). The RFC changes no code; §9 lists the implementation issues that carry it out. |
| **Date** | 2026-10-25 |
| **Affects** | `anysdui-protocol` (`CreateSurface`) · `anysdui-validation` (`XrPanelSpec`, `validateXrPanelSpec`) · `anysdui-runtime` (`SurfaceState.extensions`, `SurfaceHost.apply`) · new opt-in module `anysdui-compose-xr` (`:sdui-xr`) · `contract/catalogs/anysdui_xr_panel.schema.json` · `.fediim/guards.json` · [`CONSTRAINTS.md`](https://github.com/fediim-dev/anysdui-kmp/blob/main/CONSTRAINTS.md) C7 (on `XR-04` publication gate) |
| **Related** | Spike · Android XR · Spike · SwiftUI Renderer · [RFC-0001](0001-3d-model-rendering.md) (3D model rendering) · [RFC-0004](0004-a2ui-v1-conformance-and-a2a.md) A.3 (surface metadata extensions) · [RFC-0009](0009-runtime-logic-ui-separation.md) (runtime/validation split) · [Roadmap](../roadmap.md) Pillar 7 |
| **Tracking issue** | The RFC-0013 issue (this RFC) · Implemented by `XR-03`, `XR-04` and `XR-05` |
| **Tree read at** | `32132ec6`. `AM` = `anysdui-protocol/src/commonMain/kotlin/dev/fediim/anysdui/protocol/A2uiMessage.kt`; `CPV` = `anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/runtime/validation/ComponentPropertyValidation.kt`; `CV` = `anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CatalogValidator.kt`; `SH` = `anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SurfaceHost.kt`; `SS` = `anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SurfaceState.kt`; `SP` = `samples/xr-spike/app/src/main/kotlin/spike/PanelSpec.kt`; `MA` = `samples/xr-spike/app/src/main/kotlin/spike/MainActivity.kt`. |

---

## 1. Summary

AnySDUI adds opt-in Android XR spatial rendering so an existing A2UI v1.0 surface can be hosted inside an Android XR `SpatialPanel` with spatial chrome (`Orbiter`) and agent-supplied panel configuration (`createSurface.metadata.extensions.anysdui_xr_panel`), without modifying `anysdui-protocol`'s nine message types and without pulling `androidx.xr.*` into `anysdui-runtime` or any 2D catalog module.

This RFC specifies four contracts discovered by the Android XR spike:

1. **Wire extension `anysdui_xr_panel` (§3):** JSON Schema (`contract/catalogs/anysdui_xr_panel.schema.json`, strict `additionalProperties: false`), `XrPanelSpec` model, and `validateXrPanelSpec` validator in `anysdui-validation`, with a no-op C1 fallback on 2D targets.
2. **Runtime metadata retention and per-extension isolation (§4):** `SurfaceState.extensions: Map<String, JsonObject>` (bounded by `MAX_SURFACE_EXTENSIONS = 16` and `MAX_SURFACE_EXTENSION_CHARS = 4_096`) and per-extension error isolation in `SurfaceHost.apply` (`SH:686-702`) so a failing `anysdui_theme` never wipes sibling extensions.
3. **Spatial chrome contract `XrOrbiter` (§5):** an `@SduiComponent("XrOrbiter")` container in catalog `urn:anysdui:compose-xr:1.0.0` that attaches an SDUI child subtree to a `SpatialPanel` edge on Android XR and renders inline (or omits) on 2D targets.
4. **Module boundary `anysdui-compose-xr` and C1 multiplatform matrix (§6, §7):** a Kotlin Multiplatform module (`anysdui-compose-xr`, referred to as `:sdui-xr`) whose `androidMain` source set depends on `androidx.xr.compose:compose:1.0.0-beta02`, guarded by `.fediim/guards.json` `forbiddenImports`, while all non-Android targets compile cleanly and draw C1 fallbacks or bounded placeholders.

> **2026-10-30:** `androidMain` also declares `androidx.xr.scenecore:scenecore:1.0.0` (Gate 2, operator, 2026-10-30; XD-4, §6.1), used to apply `passthrough` through `preferredPassthroughOpacity`. `curvatureRadiusM` is removed from the wire, the schema and `XrPanelSpec` (§3.2, §3.3), and nothing replaces it: a panel is flat because `SpatialShape` is sealed with `SpatialRoundedCornerShape` as its only public form, and `curveRadius` exists only on `SpatialCurvedRow`, which is a reason here and not work. A `curvatureRadiusM` key is now an unknown key and fails validation, `null` included. Full Space applies `passthrough`; Home Space ignores it (§7.1).

> **2026-10-30:** `XrSpatialSurface` gains `ignoreAgentPassthrough` (§6.2, §8 T-7), so a host can refuse the agent's `passthrough`. The default keeps the agent's value; the parameter is `reversible · confirm at the tag gate`.

### 1.1 Decisions at a glance

Tags follow [RFC-0008](0008-kotlin-agent-sdk.md): **reversible** (work proceeds), **irreversible** (changes a published contract), and **gated** (dependency, auth, publication, or schema change — Human Gate 2). Because no release tag exists yet in this repository, new public APIs carry *reversible · confirm at the tag gate*.

| ID | Decision | Section | Class | Status |
|---|---|---|---|---|
| XD-1 | Surface panel configuration rides `createSurface.metadata.extensions.anysdui_xr_panel` (`CreateSurface.ANYSDUI_XR_PANEL`), validated by `validateXrPanelSpec` against `contract/catalogs/anysdui_xr_panel.schema.json`; invalid panel blocks are dropped with `VALIDATION_FAILED` while the surface still renders, and 2D targets ignore the extension without error | §3 | reversible · confirm at the tag gate | binding |
| XD-2 | `SurfaceState` exposes `extensions: Map<String, JsonObject>` holding validated non-theme `createSurface.metadata.extensions` entries (capped at 16 keys and 4,096 chars per entry after `exceedsJsonDepth`); `SurfaceHost.apply` isolates `anysdui_theme` failures so sibling extensions survive | §4 | reversible · confirm at the tag gate | binding |
| XD-3 | Spatial chrome (`Orbiter`) is a catalog container component `XrOrbiter` in `urn:anysdui:compose-xr:1.0.0` taking `edge`, `offsetDp`, `alignment`, `fallback2d`, and `child: ComponentId`, rather than an untyped array inside `metadata.extensions` | §5 | reversible · confirm at the tag gate | binding |
| XD-4 | Module `anysdui-compose-xr` (`:sdui-xr`) is a Kotlin Multiplatform module (`commonMain`, `androidMain`, `jvmMain`, `iosMain`, `jsMain`, `wasmJsMain`); `androidx.xr.compose:compose:1.0.0-beta02` is confined to `androidMain` and forbidden everywhere else by `.fediim/guards.json` | §6 | module boundary: reversible · root `androidx.xr.compose` dependency: **gated** · C7 publication: approved 2026-11-04 (decision) | boundary binding; C7 publication approved 2026-11-04 (decision) |
| XD-5 | `Model3D` (`anysdui-compose-3d`) remains the 2D/panel SceneView viewport; in Android XR spatial mode `anysdui-compose-xr` provides `XrSpatialSurface` and optional SceneCore `GltfModelEntity` / `SpatialExternalSurface` integration, with C1 bounded placeholders on non-XR targets | §7 | reversible · confirm at the tag gate | binding |
| XD-6 | The Android XR emulator verification deferred from the Android XR spike (`L22`) executes as part of implementation issue `XR-05` | §7, §9 | reversible | decided by the operator, 2026-10-25 |

---

## 2. Background and Spike Findings

### 2.1 Android XR spike

The throwaway spike in `samples/xr-spike/` (report) tested `SduiSurface` (`anysdui-runtime`) with `ComposeBasicRenderer` and `Compose3dRenderer` inside Jetpack XR Compose `Subspace { SpatialPanel(...) }` (`MA:127-140`) against `androidx.xr.compose:compose:1.0.0-beta02` (`androidx.xr.scenecore:scenecore:1.0.0-rc01`, `androidx.xr.runtime:runtime:1.0.0-rc01`, `androidx.xr.arcore:arcore:1.0.0-rc01`, Apache-2.0):

1. **Compile and unit-test compatibility:** `androidx.xr.compose:compose:1.0.0-beta02` compiles cleanly with AGP `9.4.0`, Kotlin `2.4.0`, and Compose Multiplatform `1.12.0` (`compileSdk = 37`, `minSdk = 28`, JVM 21). `SduiSurface` requires no fork or patch to sit inside `SpatialPanel` (`MA:121-140`).
2. **Ingress acceptance:** `CreateSurface` carries `metadata: A2uiMetadata?` (`AM:53, 128`). `SurfaceHost.apply` checks `metadata.extensions` keys via `validateMetadataExtensionKeys` (`SH:590-600`, `CPV:781-810`). Because `anysdui_xr_panel` is a valid UAX #31 identifier that does not start with `@`, it passes `ValidationMode.STRICT` alongside `anysdui_theme`.
3. **Gap 1 — `SurfaceState` discards non-theme extensions (`SS:297-337`):** `SurfaceState.applyNow` reads `anysdui_theme` via `agentThemeCheck` (`SS:308-320`) and stores `theme`, but drops the rest of `message.metadata.extensions`. In the spike (`MA:98-99`), the host had to parse `anysdui_xr_panel` from the raw `CreateSurface` envelope *before* calling `host.apply(basic)`.
4. **Gap 2 — `SurfaceHost` couples all metadata to `anysdui_theme` validity (`SH:686-702`):** When `anysdui_theme` has a validation error outside `/motion`, `themeCheck.theme` (`keptTheme`) is `null` (`CV:811-819`), and `SurfaceHost.apply` sets `metadata = null` on `effectiveMsg` (`SH:692`). That silently drops every sibling extension in `metadata.extensions`, including a valid `anysdui_xr_panel`.

### 2.2 visionOS native SwiftUI spike and KMP library survey

Spike XR-01 (report) evaluated a native SwiftUI renderer for visionOS and was **parked**: Kotlin/Native does not emit a `visionos_arm64` target (`KT-59571`), C1 targets Kotlin Multiplatform only, and upstream A2UI's official Swift renderer is still pre-release.

A survey of the KMP ecosystem confirmed that no third-party multiplatform spatial UI library exists. AnySDUI's spatial architecture therefore uses `androidx.xr.compose` + `androidx.xr.scenecore` (**Apache-2.0**) in `anysdui-compose-xr`'s `androidMain`, and relies on C1 fallbacks on Android 2D, Desktop JVM, iOS, and Web.

---

## 3. Surface Extension: `anysdui_xr_panel` (`XD-1`)

### 3.1 Wire location and naming

Following [RFC-0004 A.3](0004-a2ui-v1-conformance-and-a2a.md) (`anysdui_theme`), spatial panel configuration rides `createSurface.metadata.extensions` under the UAX #31 key `anysdui_xr_panel`:

```kotlin
// anysdui-protocol: A2uiMessage.kt (CreateSurface.Companion)
const val ANYSDUI_XR_PANEL = "anysdui_xr_panel"
```

In the Android XR spike and the RFC-0013 issue, the schema path was referred to as `schema/v0.1/extensions/xr_panel.schema.json`. Because `contract/a2ui/` is byte-for-byte vendored from upstream A2UI (`CONSTRAINTS.md` C2), AnySDUI's first-party extension schema lives at `contract/catalogs/anysdui_xr_panel.schema.json`.

### 3.2 JSON Schema (`contract/catalogs/anysdui_xr_panel.schema.json`)

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "$id": "https://anysdui.fediim.dev/schemas/v1.0/extensions/anysdui_xr_panel.schema.json",
  "title": "AnySDUI XR SpatialPanel Extension",
  "description": "Optional spatial panel configuration carried in createSurface.metadata.extensions.anysdui_xr_panel.",
  "type": "object",
  "additionalProperties": false,
  "properties": {
    "widthDp": {
      "type": "integer",
      "minimum": 200,
      "maximum": 4096,
      "default": 1280,
      "description": "Initial panel width in density-independent pixels."
    },
    "heightDp": {
      "type": "integer",
      "minimum": 200,
      "maximum": 4096,
      "default": 800,
      "description": "Initial panel height in density-independent pixels."
    },
    "offsetDp": {
      "type": "object",
      "additionalProperties": false,
      "properties": {
        "x": { "type": "number", "minimum": -2000, "maximum": 2000, "default": 0 },
        "y": { "type": "number", "minimum": -2000, "maximum": 2000, "default": 0 },
        "z": { "type": "number", "minimum": -2000, "maximum": 2000, "default": 0 }
      },
      "description": "Subspace offset in dp relative to the subspace origin."
    },
    "movable": {
      "type": "boolean",
      "default": true,
      "description": "Whether the user may grab and reposition the SpatialPanel in full space."
    },
    "resizable": {
      "type": "boolean",
      "default": false,
      "description": "Whether the user may resize the SpatialPanel in full space."
    },
    "passthrough": {
      "type": "string",
      "enum": ["inherit", "preferred", "disabled"],
      "default": "inherit",
      "description": "Passthrough requested while the spatial panel is shown: preferred asks for passthrough, disabled asks for none, inherit leaves the app's and system's choice alone."
    }
  }
}
```

### 3.3 Validation and `XrPanelSpec` model (`I1`)

`anysdui-validation` defines the Compose-free data model and validator (respecting `CONSTRAINTS.md` Seam 8):

```kotlin
package dev.fediim.anysdui.runtime

enum class XrPassthroughPolicy { INHERIT, PREFERRED, DISABLED }

data class XrOffsetDp(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
)

data class XrPanelSpec(
    val widthDp: Int = DEFAULT_WIDTH_DP,
    val heightDp: Int = DEFAULT_HEIGHT_DP,
    val offsetDp: XrOffsetDp = XrOffsetDp(),
    val movable: Boolean = true,
    val resizable: Boolean = false,
    val passthrough: XrPassthroughPolicy = XrPassthroughPolicy.INHERIT,
) {
    companion object {
        const val DEFAULT_WIDTH_DP = 1280
        const val DEFAULT_HEIGHT_DP = 800
        const val MIN_DIMENSION_DP = 200
        const val MAX_DIMENSION_DP = 4096
        const val MIN_OFFSET_DP = -2000f
        const val MAX_OFFSET_DP = 2000f
    }
}

fun validateXrPanelSpec(
    panelObj: JsonObject,
    surfaceId: String,
    basePath: String = "/metadata/extensions/${CreateSurface.ANYSDUI_XR_PANEL}",
): List<A2uiError.Validation>

fun decodeXrPanelSpec(panelObj: JsonObject): Result<XrPanelSpec>
```

**Validation rules:**
- Unknown keys outside `{widthDp, heightDp, offsetDp, movable, resizable, passthrough}` (or outside `{x, y, z}` under `offsetDp`) emit `A2uiError.Validation` at `$basePath/<echoedId(key)>` (`additionalProperties: false`).
- `widthDp` and `heightDp` must be JSON integers in `200..4096`.
- `offsetDp.x`, `offsetDp.y`, and `offsetDp.z` must be finite JSON numbers in `-2000.0..2000.0`.
- `curvatureRadiusM` is an unknown key and is rejected like any other, including `null`.
- `movable` and `resizable` must be JSON booleans; `passthrough` must be one of `"inherit"`, `"preferred"`, or `"disabled"`.
- **Failure policy (matching `anysdui_theme`, RFC-0004 A.3):** If `anysdui_xr_panel` fails size, type, or schema validation, `SurfaceHost` emits the `A2uiError.Validation` error(s), strips `anysdui_xr_panel` from the retained extensions, and still creates the surface using the default `XrPanelSpec()`. A malformed `anysdui_xr_panel` never rejects `createSurface` and never drops `anysdui_theme`.
- **2D target behaviour (C1):** On Android 2D, Desktop JVM, iOS, and Web, `anysdui_xr_panel` is validated identically at ingress and retained in `SurfaceState.extensions`, and 2D renderers ignore it without error or warning.

---

## 4. Runtime Metadata Retention and Per-Extension Isolation (`XD-2`)

### 4.1 Per-extension error isolation in `SurfaceHost.apply` (`SH:686-702`)

Today `SurfaceHost.apply` (`SH:686-702`) builds `effectiveMsg` as:

```kotlin
// Current code at SurfaceHost.kt:689-700 — BUG: keptTheme == null drops ALL metadata
metadata =
    when {
        themeCheck.errors.isEmpty() -> message.metadata
        keptTheme == null -> null
        else ->
            A2uiMetadata(
                JsonObject(
                    message.metadata?.extensions.orEmpty() +
                        (CreateSurface.ANYSDUI_THEME to keptTheme)
                )
            )
    }
```

When `keptTheme == null`, `SurfaceHost` must remove *only* `CreateSurface.ANYSDUI_THEME` from `message.metadata.extensions` rather than nulling out `metadata` altogether:

```kotlin
val remainingExtensions =
    when {
        themeCheck.errors.isEmpty() -> message.metadata?.extensions
        keptTheme == null ->
            message.metadata?.extensions?.minus(CreateSurface.ANYSDUI_THEME)
                ?.takeIf { it.isNotEmpty() }
                ?.let(::JsonObject)
        else ->
            JsonObject(
                message.metadata?.extensions.orEmpty() +
                    (CreateSurface.ANYSDUI_THEME to keptTheme)
            )
    }
```

### 4.2 `SurfaceState.extensions` retention and C6 bounds (`I2`, `I3`)

`SurfaceState` adds a Compose-observable `extensions` map holding all validated non-theme extension objects from `createSurface.metadata.extensions`:

```kotlin
// anysdui-runtime: SurfaceState.kt
var extensions by mutableStateOf<Map<String, JsonObject>>(emptyMap())
    private set
```

To prevent an untrusted agent from exhausting client memory via `createSurface.metadata.extensions` (`CONSTRAINTS.md` C6; lesson `spec-limit-must-reach-its-consumer`), `filterRetainedExtensions` enforces four bounds before any entry enters `SurfaceState.extensions`:

| Bound | Constant / Parameter | Value | Enforcement site | Behaviour on violation |
|---|---|---|---|---|
| Key syntax | `validateMetadataExtensionKeys` (`CPV:781`) | UAX #31 identifier, not `@`-prefixed | `SurfaceHost.apply` (`SH:592`) | Emits `VALIDATION_FAILED`; `STRICT` rejects `createSurface`, `LENIENT` drops the bad key |
| Extension count | `MAX_SURFACE_EXTENSIONS` (`I3`) | `16` non-theme keys per surface | `filterRetainedExtensions` (`SurfaceHost` & `SurfaceState`) | Keys past the first 16 are dropped with one `VALIDATION_FAILED` error at `/metadata/extensions` |
| JSON nesting depth | `MAX_JSON_DEPTH` (`SH:1481`) | `64` levels | `filterRetainedExtensions` (checked *before* `.toString().length`) | That extension key is dropped with `VALIDATION_FAILED` at `/metadata/extensions/<key>`; sibling keys survive |
| Per-extension size & type | `MAX_SURFACE_EXTENSION_CHARS` (`I3`) | `4_096` UTF-16 chars; must be `JsonObject` (amended: see the note in §4.2) | `filterRetainedExtensions` (`SurfaceHost` & `SurfaceState`) | Non-`JsonObject` or `> 4_096`-char entry is dropped with `VALIDATION_FAILED` at `/metadata/extensions/<key>`; sibling keys survive |

```kotlin
internal const val MAX_SURFACE_EXTENSIONS = 16
internal const val MAX_SURFACE_EXTENSION_CHARS = 4_096

internal class RetainedExtensions(
    val kept: Map<String, JsonObject>,
    val errors: List<A2uiError.Validation>,
)

internal fun filterRetainedExtensions(
    extensions: JsonObject?,
    surfaceId: String,
    maxExtensionChars: Int = MAX_SURFACE_EXTENSION_CHARS,
    maxExtensions: Int = MAX_SURFACE_EXTENSIONS,
): RetainedExtensions
```

**Known extension schema check (`anysdui_xr_panel`):**
- Inside `filterRetainedExtensions`, when key == `CreateSurface.ANYSDUI_XR_PANEL` and it passes the depth, size, and `JsonObject` checks, `validateXrPanelSpec(entry, surfaceId)` runs. If `validateXrPanelSpec` returns non-empty errors, those errors are appended to `RetainedExtensions.errors` and `anysdui_xr_panel` is excluded from `RetainedExtensions.kept`.
- Both `SurfaceHost.apply` (which emits `RetainedExtensions.errors` via `emitError`) and `SurfaceState.applyNow` (which logs a single `SduiDiagnostics.report` line when called without a host, matching `SS:308-317`) call `filterRetainedExtensions`, so a standalone `SurfaceState` enforces the exact same C6 bounds as `SurfaceHost`.

**Throttled-host staging (`SurfaceHostLimits.maxRepaintsPerSecond`):**
- On `CreateSurface`, `SurfaceState.apply` calls `publishStaged()` then `applyNow(message)` (`SS:272-275`), publishing `extensions` immediately alongside `theme`, `components`, and `rootComponentId`.
- `extensions` is cleared to `emptyMap()` at the start of every `CreateSurface` (`SS:298-305`) before installing the new message's `RetainedExtensions.kept`, so a re-created surface never leaks a previous surface's extensions.

> **Amended 2026-11-08.** `filterRetainedExtensions` now also returns `entries`, every non-theme entry that passes the key, depth, size and XR checks, non-object values included. The cap of 16 counts all of them, not only the objects, and `SurfaceState.metadata` keeps them (with the applied theme). `SurfaceState.extensions` is unchanged: the object-valued subset.

---

## 5. `Orbiter` and Spatial Chrome Contract (`XD-3`, `I4`)

### 5.1 Why `XrOrbiter` is a catalog component rather than a surface extension

Jetpack XR Compose provides `Orbiter(position = ContentEdge.Top | Bottom | Start | End, offset = dp, alignment = ...)` to float toolbars, navigation rails, and action bars outside a `SpatialPanel`'s perimeter while keeping them anchored to the panel in 3D space.

An `Orbiter`'s content is an interactive SDUI component subtree (`Row`, `Button`, `IconButton`, `Text`) that binds to `DataModel` (`@path`), evaluates `checks`, and dispatches `ComponentAction`s. Representing `Orbiter` as an `@SduiComponent("XrOrbiter")` in the `urn:anysdui:compose-xr:1.0.0` catalog (rather than embedding component IDs inside `createSurface.metadata.extensions`) guarantees that:
- `CatalogValidator.validateTree` (`SH:610`) validates `XrOrbiter`'s properties and child reference in `STRICT` mode;
- `rejectsGraph` (`SH:657`) checks reachability and cycle-freedom from `root` through `XrOrbiter.child`;
- `IndexScopeCheck` (`SH:627`) validates template bindings inside the orbiter subtree.

### 5.2 Component signature and schema (`I4`)

```kotlin
package dev.fediim.anysdui.compose.xr

@SduiComponent("XrOrbiter")
@Composable
fun RenderScope.XrOrbiter(
    /** Edge of the SpatialPanel to anchor to: "top", "bottom", "start", or "end". */
    edge: String = "top",
    /** Distance in dp from the panel edge (clamped to 0.0..128.0). */
    offsetDp: Double = 16.0,
    /** Alignment along the anchored edge: "start", "center", or "end". */
    alignment: String = "center",
    /** Behaviour when spatial UI is unavailable (2D fallback): "inline" or "omit". */
    fallback2d: String = "inline",
    /** Child component ID rendered inside the orbiter. */
    child: ComponentId,
)
```

### 5.3 Rendering semantics across XR and 2D targets

- **Android XR (spatial UI enabled, `LocalSpatialCapabilities.current.isSpatialUiEnabled == true` inside a `SpatialPanel`):** Delegates to `androidx.xr.compose.spatial.Orbiter` anchored to the mapped `ContentEdge` (`Top`, `Bottom`, `Start`, `End`), with `offset = offsetDp.coerceIn(0.0, 128.0).dp` and `alignment` mapped to `Alignment.Start` / `CenterHorizontally` / `End` (or `Top` / `CenterVertically` / `Bottom` on vertical edges), rendering `RenderChild(child)`.
- **Android 2D, Desktop JVM, iOS, and Web (`isSpatialUiEnabled == false` or non-Android target):**
  - When `fallback2d == "inline"` (the default), renders `RenderChild(child)` inline in a `Box` aligned to the corresponding edge of its parent container, so toolbar/navigation actions remain reachable on 2D screens.
  - When `fallback2d == "omit"`, renders nothing (`Unit`), for secondary spatial-only affordances (e.g. a "Recenter panel" button that duplicates chrome).

---

## 6. Module Boundary: `anysdui-compose-xr` (`XD-4`, `I5`)

### 6.1 Module naming and multiplatform structure

In the Android XR spike and the RFC-0013 issue, the module is referred to in shorthand as `:sdui-xr` (with `:sdui-core` and `:sdui-compose` for the core and catalog layers). To match `CONSTRAINTS.md` C7 (`dev.fediim:anysdui-compose-*` under package `dev.fediim.anysdui.compose.*`), the Gradle module is named **`anysdui-compose-xr`** (`package dev.fediim.anysdui.compose.xr`, catalog ID `urn:anysdui:compose-xr:1.0.0`).

In accordance with `CONSTRAINTS.md` C1 (*"A catalog MAY ship a renderer for only a subset of the supported targets, provided the module still compiles and runs on all of them"*), `anysdui-compose-xr` is a full Kotlin Multiplatform module declaring `android`, `jvm`, `iosArm64`, `iosSimulatorArm64`, `js`, and `wasmJs`:

- `commonMain`: `@SduiCatalog` declaration, `@SduiComponent("XrOrbiter")`, `XrSpatialSurface` `@Composable` entry point, and `expect` hooks for spatial panel hosting and orbiter chrome. Depends on `api(project(":anysdui-runtime"))`, `implementation(project(":anysdui-annotations"))`, and Compose Multiplatform (`runtime`, `foundation`, `ui`). Zero `androidx.xr.*` imports.
- `androidMain`: `actual` implementation backed by `androidx.xr.compose:compose:1.0.0-beta02`. Checks `LocalSpatialCapabilities.current.isSpatialUiEnabled`: when `true`, wraps `SduiSurface` inside `Subspace { SpatialPanel(...) }` configured from `state.extensions[CreateSurface.ANYSDUI_XR_PANEL]` (`decodeXrPanelSpec`), and, unless the host sets `ignoreAgentPassthrough` (§6.2), requests the panel's `passthrough` as `preferredPassthroughOpacity` while shown, with a `preferred` or `disabled` panel clearing the app-wide preference on leaving composition; when `false` (flat Android phone/tablet or Home Space without spatial UI), renders `SduiSurface` directly.
- `jvmMain`, `iosMain`, `jsMain`, `wasmJsMain`: `actual` implementations with zero external dependencies; `XrSpatialSurface` delegates directly to `SduiSurface` (`anysdui_xr_panel` is a no-op), and `XrOrbiter` executes its `fallback2d` policy (`inline` or `omit`).

### 6.2 Host composable (`I5`)

```kotlin
package dev.fediim.anysdui.compose.xr

/**
 * Renders [state] using [renderer] inside an Android XR `SpatialPanel` when spatial UI capabilities
 * are active on Android, or directly as a flat [SduiSurface] on 2D Android, Desktop, iOS, and Web.
 *
 * Reads `state.extensions[CreateSurface.ANYSDUI_XR_PANEL]` via [decodeXrPanelSpec] for panel
 * dimensions, subspace offset, movability, and passthrough policy. With [ignoreAgentPassthrough],
 * the surface behaves as `inherit` whatever the agent sent.
 */
@Composable
fun XrSpatialSurface(
    state: SurfaceState,
    renderer: CatalogRenderer,
    modifier: Modifier = Modifier,
    ignoreAgentPassthrough: Boolean = false,
)
```

### 6.3 Architecture guard rules (`.fediim/guards.json`)

When `anysdui-compose-xr` is added in `XR-04`, `.fediim/guards.json` adds `forbiddenImports` entries matching the `anysdui-compose-3d` and `vico` patterns (`.fediim/guards.json:46-48, 138-240`):

1. `anysdui-compose-xr/src/commonMain/` forbids `^import\s+androidx\.xr\b`.
2. Every other module (`anysdui-protocol/`, `anysdui-validation/`, `anysdui-runtime/`, `anysdui-compose-basic/`, `anysdui-compose-foundation/`, `anysdui-compose-material/`, `anysdui-compose-material3/`, `anysdui-compose-3d/`, `anysdui-compose-charts/`, `anysdui-compose-cupertino/`, `anysdui-agent/`, `server/`, `shared/`) forbids `^import\s+androidx\.xr\b`.

### 6.4 Human gates for `XR-04` (Gate 2 and C7)

Two checkpoints in `XR-04` require explicit operator approval per `AGENTS.md` Human Gates:
1. **Gate 2 (New runtime dependency):** Adding `androidx.xr.compose:compose:1.0.0-beta02` to the root `gradle/libs.versions.toml` for `anysdui-compose-xr` (`androidMain`). (Its previous approval on the Android XR spike was scoped strictly to throwaway `samples/xr-spike`.)
2. **C7 amendment (Published coordinates):** Adding `anysdui-compose-xr` (`dev.fediim:anysdui-compose-xr`) to the published module list in `CONSTRAINTS.md` C7, `docs/guides/release/publishing.md`, and `tools/verify-publication.sh`.

---

## 7. Multiplatform C1 Fallback Matrix and 3D Coexistence (`XD-5`)

### 7.1 Target-by-target behaviour matrix

| Feature / Surface Artifact | Android XR (Full Space, `isSpatialUiEnabled == true`) | Android XR (Home Space) / Android 2D | Desktop JVM | iOS (`iosArm64`, `iosSimulatorArm64`) | Web (`wasmJs`, `js`) | visionOS |
|---|---|---|---|---|---|---|
| `anysdui_xr_panel` in `createSurface.metadata.extensions` | Validated; stored in `SurfaceState.extensions`; configures `SpatialPanel` (`widthDp`, `heightDp`, `offsetDp`, `movable`, `resizable`, `passthrough`); `passthrough` applies via `preferredPassthroughOpacity` unless the host sets `ignoreAgentPassthrough` | Validated; stored in `SurfaceState.extensions`; ignored by 2D renderer (flat `SduiSurface`), including `passthrough` | Validated; stored in `SurfaceState.extensions`; ignored by 2D renderer | Validated; stored in `SurfaceState.extensions`; ignored by 2D renderer | Validated; stored in `SurfaceState.extensions`; ignored by 2D renderer | Parked |
| `XrSpatialSurface` | Wraps `SduiSurface` in `Subspace { SpatialPanel(...) }` | Delegates directly to `SduiSurface` | Delegates directly to `SduiSurface` | Delegates directly to `SduiSurface` | Delegates directly to `SduiSurface` | Parked |
| `XrOrbiter` (`fallback2d = "inline"`) | Renders child inside `androidx.xr.compose.spatial.Orbiter` at `edge` + `offsetDp` | Renders `child` inline at the corresponding edge of parent container | Renders `child` inline at the corresponding edge | Renders `child` inline at the corresponding edge | Renders `child` inline at the corresponding edge | Parked |
| `XrOrbiter` (`fallback2d = "omit"`) | Renders child inside `androidx.xr.compose.spatial.Orbiter` at `edge` + `offsetDp` | Renders nothing (`Unit`) | Renders nothing (`Unit`) | Renders nothing (`Unit`) | Renders nothing (`Unit`) | Parked |
| `Model3D` (`anysdui-compose-3d`, `urn:anysdui:compose-3d:1.0.0`) | Renders 2D Filament `SceneView` viewport inside the `SpatialPanel` (or optional SceneCore `GltfModelEntity` in `XR-05`) | Renders Filament `SceneView` viewport | Renders `sceneview-compose` viewport on JDK 22+, or C1 bounded placeholder on JDK 21 | Renders Filament Metal `SceneView` viewport | Renders `sceneview-web` / C1 bounded placeholder | Parked |

Apps open in Home Space, where a surface stays flat. Spatial UI needs Full Space, and a host gets there with `session.scene.requestFullSpace()` or the manifest property `android.window.PROPERTY_XR_ACTIVITY_START_MODE` set to `XR_ACTIVITY_START_MODE_FULL_SPACE_MANAGED`. Wired XR and display glasses are additive: black renders transparent and alpha is ignored, so a theme must not depend on either.

### 7.2 `Model3D` inside `SpatialPanel` vs. SceneCore `GltfModelEntity`

As identified in the Android XR spike report, `anysdui-compose-3d`'s `Model3D` component uses Filament `SceneView` (`AndroidView` / `TextureView`) inside a 2D Compose layout:
- **Phase 1 (`XR-04`):** `Model3D` continues to render as an embedded 2D viewport inside `SpatialPanel` (`MA:124`), reusing `ModelSourcePolicy` and the C3 bounded model cache (`CONSTRAINTS.md` C3) with zero changes to `anysdui-compose-3d`.
- **Phase 2 (`XR-05`):** On the Android XR emulator, `XR-05` verifies whether `Model3D`'s Filament swapchain inside a `SpatialPanel` conflicts with Jetpack XR's OpenXR session (`libfilament-jni.so` is bundled by both SceneView and `androidx.xr.scenecore`), and evaluates hosting volumetric `.glb` assets via SceneCore `GltfModelEntity` inside `Subspace` while falling back to the C1 bounded placeholder on non-XR targets.

---

## 8. Security and C6 Ingress Threat Model

| # | Threat | Vector | Mitigation | Enforcing signature / site |
|---|---|---|---|---|
| T-1 | **Extension key flood** | Agent sends hundreds of keys in `createSurface.metadata.extensions` to exhaust memory or flood error output | `validateMetadataExtensionKeys` caps reported key errors at `MAX_COMPONENT_ERRORS` (`CPV:777-791`); `filterRetainedExtensions` retains at most `MAX_SURFACE_EXTENSIONS = 16` non-theme keys (`I3`) | `validateMetadataExtensionKeys` (`CPV:781`), `filterRetainedExtensions` (`SurfaceHost.kt`, `SurfaceState.kt`) |
| T-2 | **Deeply nested extension JSON** | Agent sends a 1,000-level nested object under `anysdui_xr_panel` or an unknown extension key to trigger stack overflow during `.toString()` | `filterRetainedExtensions` calls `exceedsJsonDepth(value)` (`MAX_JSON_DEPTH = 64`, `SH:1481`) *before* measuring `.toString().length` or running `validateXrPanelSpec` | `filterRetainedExtensions` (`SurfaceHost.kt`) |
| T-3 | **Oversized extension blob** | Agent attaches a 200 KB JSON object under a non-theme extension key so `SurfaceState.extensions` retains it for the surface's lifetime | Each non-theme extension is capped at `MAX_SURFACE_EXTENSION_CHARS = 4_096` UTF-16 chars (`I3`); larger entries are dropped with `VALIDATION_FAILED` | `filterRetainedExtensions(extensions, surfaceId, maxExtensionChars, maxExtensions)` (`I3`) |
| T-4 | **Coupled metadata failure** | Agent sends a malformed `anysdui_theme` alongside a valid `anysdui_xr_panel` (or vice versa) | `SurfaceHost.apply` (`SH:686-702`) strips only the failing extension key and preserves valid sibling extensions | `SurfaceHost.apply` (`SH:686-702`), `filterRetainedExtensions` |
| T-5 | **Extreme or non-finite spatial coordinates** | Agent sends `widthDp: 999999`, `widthDp: -10`, or `NaN`/`Infinity` to break XR compositor layout | `validateXrPanelSpec` enforces integer `200..4096` on `widthDp`/`heightDp`, finite `-2000.0..2000.0` on `offsetDp.{x,y,z}`, and rejects `curvatureRadiusM` as an unknown key; a panel is flat (`§3.2`, `§3.3`) | `validateXrPanelSpec(panelObj, surfaceId, basePath)` (`I1`) |
| T-6 | **Log / error-echo injection via extension keys** | Agent sends control characters or long strings in unknown `anysdui_xr_panel` property names | Every echoed key and path passes through `echoedId` (`MAX_ECHOED_ID_LENGTH = 64`) and `cutPath` (`MAX_ERROR_PATH_CHARS`, `SH:1507-1525`) | `validateXrPanelSpec` (`I1`), `A2uiError.withCutIds` (`SH:1507`) |
| T-7 | **Passthrough control from the agent** | Agent sets `passthrough` to hide or force the user's view of the real world in Full Space, overrides or clears a preference the host set, or alternates surfaces to flicker the view | The value is a validated enum mapped to constants, and the system keeps final control of what the user sees. A host refuses the value with `ignoreAgentPassthrough` (off by default), which makes that surface behave as `inherit`; set it from first composition, on every surface. It does not limit panel geometry, so a large non-movable panel can still cover the view; how much is unmeasured. **Open:** flicker has not been measured on a spatial runtime; settle it before a host adopts or publishes this module | `validateXrPanelSpec` (`I1`), `resolveXrPanelSpec`, `passthroughOpacityRequest`, `PlatformXrSpatialSurface` |

---

## 9. Delivery Plan and Implementation Issues

Each row below is a self-contained implementation issue following `AGENTS.md`:

| Seq | ID | Issue | Title | Scope & Deliverables | Dependencies | Human Gates |
|---|---|---|---|---|---|---|
| 1 | **XR-03** | | Retain surface extensions in `SurfaceState`, isolate `anysdui_theme` failures, and validate `anysdui_xr_panel` | Add `CreateSurface.ANYSDUI_XR_PANEL` (`anysdui-protocol`); add `contract/catalogs/anysdui_xr_panel.schema.json`, `XrPanelSpec`, `validateXrPanelSpec`, and `decodeXrPanelSpec` (`anysdui-validation`); add `SurfaceState.extensions: Map<String, JsonObject>` and `filterRetainedExtensions` (`MAX_SURFACE_EXTENSIONS = 16`, `MAX_SURFACE_EXTENSION_CHARS = 4_096`) and fix `SurfaceHost.kt:686-702` so a failing `anysdui_theme` keeps sibling extensions (`anysdui-runtime`). | The RFC-0013 issue (this RFC) | None (zero new dependencies; reversible API before release tag) |
| 2 | **XR-04** | | Add `anysdui-compose-xr` (`:sdui-xr`) module with `XrSpatialSurface`, `XrOrbiter`, and C1 fallbacks | Create KMP module `anysdui-compose-xr` (`urn:anysdui:compose-xr:1.0.0`) with `XrSpatialSurface` and `@SduiComponent("XrOrbiter")`; wire `androidx.xr.compose:compose:1.0.0-beta02` in `androidMain`; add `forbiddenImports` in `.fediim/guards.json`; add C1 fallback tests across JVM/Android/Web. | `XR-03` | **Gate 2:** approve `androidx.xr.compose:compose:1.0.0-beta02` in root `gradle/libs.versions.toml` and C7 publication of `dev.fediim:anysdui-compose-xr` |
| 3 | **XR-05** | | Verify `anysdui-compose-xr` and `Model3D` on the Android XR emulator and retire `samples/xr-spike` | Run the Android XR emulator verification deferred from the Android XR spike (`L22`): capture `SpatialPanel` + `XrOrbiter` + `Model3D` screenshots, verify Filament coexistence / SceneCore `GltfModelEntity` path, update `docs/plans/spike-android-xr.md`, and remove throwaway `samples/xr-spike/`. | `XR-04` | Operator / ARM64 host with Android XR emulator |
