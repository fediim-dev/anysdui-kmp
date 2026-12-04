# Module Context: anysdui-runtime
SduiSurface host, registry, data model, theming, transport API.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
interface dev.fediim.anysdui.runtime.ActionInterceptor — Host or component code that sees an event action before it is sent to the agent. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ActionInterceptor.kt:17-28)
interface dev.fediim.anysdui.runtime.CatalogRenderer — Service Provider Interface (SPI) for rendering SDUI components mapped to a specific Catalog. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CatalogRenderer.kt:10-46)
enum dev.fediim.anysdui.runtime.ChildRenderState — What [RenderScope.childState] reports for a child component before it is composed. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ChildRenderState.kt:9-25)
class dev.fediim.anysdui.runtime.ComponentThemeCheck — The verdict of [checkComponentTheme]: the [theme] that may apply, or the [refusal] that says why none does. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ThemeScope.kt:128)
class dev.fediim.anysdui.runtime.CompositeCatalogRenderer — Aggregates multiple [CatalogRenderer] instances, enabling a single SDUI surface to mix components from multiple catalogs simultaneously. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CompositeCatalogRenderer.kt:28-95)
class dev.fediim.anysdui.runtime.DataModel — Reactive, tree-structured JSON data model for an SDUI surface backed by a single [JsonObject] root. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/DataModel.kt:44-855)
class dev.fediim.anysdui.runtime.FixtureTransport — Offline transport playing pre-loaded JSON fixture strings in sequence. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/FixtureTransport.kt:20-106)
object dev.fediim.anysdui.runtime.LocalBoxScope — The enclosing Compose `BoxScope`, or null outside a box; see [LocalColumnScope]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/RenderScope.kt:135)
object dev.fediim.anysdui.runtime.LocalColumnScope — The enclosing Compose `ColumnScope` of the container currently rendering its children, or null outside one. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/RenderScope.kt:127-129)
object dev.fediim.anysdui.runtime.LocalComponentId — CompositionLocal exposing the active component node identifier during rendering. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/RenderScope.kt:188)
object dev.fediim.anysdui.runtime.LocalRenderScope — The scope of the component being rendered: for the surface's root and a child rendered through [RenderScope.RenderChild] or [RenderScope.RenderChildren] outside a template, the scope its placement made for it, a copy of the scope it was rendered through; for a template row's component, the row's… (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/RenderScope.kt:148-150)
object dev.fediim.anysdui.runtime.LocalRowScope — The enclosing Compose `RowScope`, or null outside a row; see [LocalColumnScope]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/RenderScope.kt:132)
object dev.fediim.anysdui.runtime.LocalThemeMode — CompositionLocal delivering the active surface [ThemeMode], defaulting to [ThemeMode.SYSTEM]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ThemeSpecResolve.kt:151-153)
object dev.fediim.anysdui.runtime.LocalThemeSpec — CompositionLocal delivering the active surface [ThemeSpec], or null if unconfigured. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ThemeSpecResolve.kt:140)
object dev.fediim.anysdui.runtime.LocalUrlHandOffTimeSource — The clock that measures how long the `openUrl` confirmation prompt has been shown; a test provides a `kotlin.time.TestTimeSource` around `SduiSurface` so it need not wait. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SduiSurface.kt:281-284)
const dev.fediim.anysdui.runtime.MAX_DIAGNOSTIC_ERROR_CHARS — Most characters of an error's text that one diagnostics line repeats; the error itself is sent whole and kept with its message whole. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SurfaceHost.kt:1753)
class dev.fediim.anysdui.runtime.ModelSourceGuard — Ingress guard applying a [ModelSourcePolicy] to model nodes, over any other validation. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ModelSourceGuard.kt:48-242)
class dev.fediim.anysdui.runtime.ModelSourcePolicy — Origin, size and concurrency controls for agent-supplied 3D model sources. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ModelSourcePolicy.kt:40)
interface dev.fediim.anysdui.runtime.ModelSourceVerdict — Outcome of checking one agent-supplied model URL against a [ModelSourcePolicy]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ModelSourcePolicy.kt:9-19)
enum dev.fediim.anysdui.runtime.MotionPolicy — How a host treats a theme's motion (RFC-0006 MD-6), set on [SurfaceHost.motionPolicy]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/MotionPolicy.kt:16-25)
enum dev.fediim.anysdui.runtime.OpenMode — How an overlay reads its `open` property; see [openModeOf]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CatalogHelpers.kt:13-17)
class dev.fediim.anysdui.runtime.RenderScope — Provides access to UI state, dynamic property resolution, child rendering, and standard UI error fallback handlers. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/RenderScope.kt:297)
interface dev.fediim.anysdui.runtime.ResourceResolver — Service Provider Interface (SPI) for resolving theme-token references to concrete platform assets. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ResourceResolver.kt:18-115)
fun dev.fediim.anysdui.runtime.SduiPreviewSurface — Renders the surface that the raw A2UI JSON [jsonMessages] build, for a Compose preview or a screenshot test. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/PreviewSurface.kt:33-41)
fun dev.fediim.anysdui.runtime.SduiSurface — Displays an active SDUI surface managed by [SurfaceHost] with multiple catalog renderers. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SduiSurface.kt:125-133)
fun dev.fediim.anysdui.runtime.SduiSurface — Displays an active SDUI surface managed by [SurfaceHost] with catalog registrations. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SduiSurface.kt:145-153)
fun dev.fediim.anysdui.runtime.SduiSurface — Host composable displaying the SDUI screen layout from a specific [SurfaceState]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SduiSurface.kt:188)
fun dev.fediim.anysdui.runtime.SduiSurface — Displays the SDUI screen layout from a specific [SurfaceState] with multiple catalog renderers. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SduiSurface.kt:354-360)
fun dev.fediim.anysdui.runtime.SduiSurface — Displays the SDUI screen layout from a specific [SurfaceState] with catalog registrations. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SduiSurface.kt:369-375)
fun dev.fediim.anysdui.runtime.SduiSurface — Host composable displaying an active SDUI surface managed by [SurfaceHost]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SduiSurface.kt:54)
fun dev.fediim.anysdui.runtime.SduiSurface — Displays an active SDUI surface using the [CatalogRenderer] registered on [host], updating when catalogs are added via [SurfaceHost.addCatalog]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SduiSurface.kt:80-90)
interface dev.fediim.anysdui.runtime.SduiTransport — Transport SPI interface defining the network connection between client and server. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SduiTransport.kt:18-35)
class dev.fediim.anysdui.runtime.SentMessageLog — The messages a transport has sent, in order; [add] and [toList] may be called from any thread. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SduiTransport.kt:46-67)
class dev.fediim.anysdui.runtime.SurfaceHost — Manages the lifecycle of active SDUI surfaces for a client session. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SurfaceHost.kt:92)
class dev.fediim.anysdui.runtime.SurfaceHostLimits — Bounds on what an agent can build up on a [SurfaceHost] (RFC-0004 B.8). (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SurfaceHostLimits.kt:32-74)
class dev.fediim.anysdui.runtime.SurfaceState — Manages the client-side state of an active SDUI surface: an observable component map, root node and one reactive [DataModel] tree, which recompose the UI as updates are applied. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SurfaceState.kt:51)
class dev.fediim.anysdui.runtime.TemplateRows — The template list [rememberTemplateRows] resolved; draw it with [templateRows]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/LazyTemplateRows.kt:63)
class dev.fediim.anysdui.runtime.TwoWayCodec — How [bindValue] reads a data-model element as [T] and writes a [T] back. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/TwoWayBinding.kt:34-95)
class dev.fediim.anysdui.runtime.ValueBinding — A two-way bound value for an input component. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/TwoWayBinding.kt:26)
fun dev.fediim.anysdui.runtime.WithAgentTheme — Renders [content] under the agent theme [theme] of the ThemeScope component [componentId], or under the enclosing theme when [theme] is refused. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ThemeScope.kt:271-303)
fun dev.fediim.anysdui.runtime.WithTheme — Renders [content] with a scope whose components resolve against [theme] merged over this scope's theme: its tokens, its component defaults, variants and states, and its mode. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ThemeScope.kt:93-95)
fun dev.fediim.anysdui.runtime.animatedColor — The colour parameter [prop] of [node] for all its active states, animated towards when a state change moves it (RFC-0006 MD-4). (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/MotionAccessors.kt:43-44)
fun dev.fediim.anysdui.runtime.animatedDp — The [Dp] parameter [prop] of [node] for all its active states, animated as [animatedColor] is. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/MotionAccessors.kt:54-55)
fun dev.fediim.anysdui.runtime.animatedFloat — The `Float` parameter [prop] of [node] for all its active states, animated as [animatedColor] is. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/MotionAccessors.kt:65-66)
fun dev.fediim.anysdui.runtime.attachHost — Sets the host of this surface from another module, for a preview that swaps its policy. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/MotionPolicy.kt:63-65)
fun dev.fediim.anysdui.runtime.bindValue — Binds an input's raw property [element] two-way, as a [T] read and written through [codec]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/TwoWayBinding.kt:119-137)
fun dev.fediim.anysdui.runtime.bindValue — [bindValue] for the property [prop] of [node]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/TwoWayBinding.kt:144)
fun dev.fediim.anysdui.runtime.checkComponentTheme — Checks a theme an agent sent inside a component (`ThemeScope.theme`) as the `createSurface` theme is checked: nesting, then size against the host's `maxThemeChars`, then that it is an object, then [checkThemeSpec], then [decodeThemeSpec]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ThemeScope.kt:141-159)
interface dev.fediim.anysdui.runtime.codefirst.CatalogComponent — A component of a [CodeFirstCatalog]: the schema its document entry carries and the code that draws it, held together so they cannot drift. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/codefirst/CatalogComponent.kt:21-30)
class dev.fediim.anysdui.runtime.codefirst.CodeFirstCatalog — A component catalog declared in code (C5's manual path; KSP is preferred): one value that is the renderer and, through [document], the `catalog.json` the validator and an agent read. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/codefirst/CodeFirstCatalog.kt:34)
class dev.fediim.anysdui.runtime.codefirst.CodeFirstComponent — A component declared in code: [properties] build [schema], [content] draws it from the same [ComponentProperty] names. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/codefirst/CatalogComponent.kt:45-49)
class dev.fediim.anysdui.runtime.codefirst.ComponentProperty — One declared property of a [CodeFirstComponent]: its name, whether the document lists it in `required`, and the JSON Schema the document carries for it. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/codefirst/ComponentProperty.kt:18)
fun dev.fediim.anysdui.runtime.codefirst.componentsRenderedBy — Each component of this loaded catalog as a [CatalogComponent] whose schema is the entry as loaded and whose drawing and readiness are [renderer]'s, so a base catalog can be merged into a [CodeFirstCatalog]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/codefirst/CatalogComponent.kt:102-119)
fun dev.fediim.anysdui.runtime.collectPlatformHoverAsState — Collects pointer hover state from [interactionSource] as a Compose [State], optimizing for platform capabilities. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/PlatformHover.kt:24)
fun dev.fediim.anysdui.runtime.collectPlatformHoverAsState (anysdui-runtime/src/jvmMain/kotlin/dev/fediim/anysdui/runtime/PlatformHover.kt:14-18)
object dev.fediim.anysdui.runtime.color — The literal as a Compose colour: [ColorSpec.Literal.argb] read as sRGB `0xAARRGGBB`. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ModifierOpsCompose.kt:20)
fun dev.fediim.anysdui.runtime.decodeFontWeight — Decodes font weight from an integer in range 100..900 or standard named weight string. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ModifierOpsCompose.kt:139-187)
fun dev.fediim.anysdui.runtime.decodeFontWeight — Decodes font weight at [prop] on [node]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ModifierOpsCompose.kt:195-196)
fun dev.fediim.anysdui.runtime.detectedAnysduiPlatform — The platform this build of the runtime renders on, sent as the `anysduiPlatform` hint by default. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/DetectedPlatform.kt:11)
fun dev.fediim.anysdui.runtime.detectedAnysduiPlatform (anysdui-runtime/src/jvmMain/kotlin/dev/fediim/anysdui/runtime/DetectedPlatform.jvm.kt:5)
fun dev.fediim.anysdui.runtime.diagnosticText — [text] for a diagnostics line: [echoedText] at [MAX_DIAGNOSTIC_ERROR_CHARS] characters, so an error whose message carries an agent's text cannot forge, hide or flood a log. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SurfaceHost.kt:1780)
fun dev.fediim.anysdui.runtime.encodedBytes — The size of [element] as compact JSON in UTF-8 bytes, the unit of [SurfaceHostLimits.maxDataModelBytes], counted without building the text: exactly the length of `element.toString().encodeToByteArray()` (kotlinx-serialization-json 1.11.0), except a lone surrogate, which counts 3 bytes (U+FFFD) on… (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/DataModel.kt:869-904)
fun dev.fediim.anysdui.runtime.getCurrentIsoTimestamp — Returns the current UTC system time formatted in ISO-8601 string representation. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/getCurrentIsoTimestamp.kt:10)
fun dev.fediim.anysdui.runtime.getCurrentIsoTimestamp (anysdui-runtime/src/jvmMain/kotlin/dev/fediim/anysdui/runtime/getCurrentIsoTimestamp.kt:5-7)
fun dev.fediim.anysdui.runtime.isPlatformHoverSupported — Returns whether pointer hover interactions are actively supported on this platform runtime. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/PlatformHover.kt:13)
fun dev.fediim.anysdui.runtime.isPlatformHoverSupported (anysdui-runtime/src/jvmMain/kotlin/dev/fediim/anysdui/runtime/PlatformHover.kt:11)
fun dev.fediim.anysdui.runtime.isReducedMotionRequested — Whether motion should be reduced for what is drawn here, whatever the surface's theme declares. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/MotionPolicy.kt:56-59)
fun dev.fediim.anysdui.runtime.onMetadataChanged — Calls [listener] with the component id (null for the surface) and the new metadata after each change of a surface's or a component's metadata; returns the handle that stops the calls. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/SurfaceState.kt:1046)
fun dev.fediim.anysdui.runtime.openModeOf — Reads the `open` property of an overlay as an [OpenMode]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CatalogHelpers.kt:26-31)
fun dev.fediim.anysdui.runtime.openUrlFromLink — Runs `openUrl` for the link [destination] drawn in [node] (the basic `Text` or the Markdown component), as a user activation: the surface shows the destination host and the link opens only when the user confirms (RFC-0004 A.7.2). (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/UrlHandOff.kt:84-95)
fun dev.fediim.anysdui.runtime.parseHexColorOrNull — Parses a `#RRGGBB` or `#AARRGGBB` literal, returning null rather than throwing. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ModifierOpsCompose.kt:33)
fun dev.fediim.anysdui.runtime.rememberTemplateRows — The template list of the slot [prop] of [node], for a container that draws it in a lazy list; null when the container must draw it eagerly through [RenderScope.RenderChildren]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/LazyTemplateRows.kt:84-105)
fun dev.fediim.anysdui.runtime.resolveColor — Resolves a color token by name according to [isDark] mode and alias traversal. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ThemeSpecResolve.kt:22-31)
fun dev.fediim.anysdui.runtime.resolveDimen — Resolves a spacing/dimension token to Compose [Dp]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ThemeSpecResolve.kt:120-123)
fun dev.fediim.anysdui.runtime.resolveElevation — Resolves an elevation token to Compose [Dp]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ThemeSpecResolve.kt:130-133)
fun dev.fediim.anysdui.runtime.resolveHorizontalArrangement — The horizontal arrangement for [arrangement] and [spacing]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CatalogLayoutHelpers.kt:84-107)
fun dev.fediim.anysdui.runtime.resolveShape — Resolves a shape token to a Compose [Shape]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ThemeSpecResolve.kt:95-113)
fun dev.fediim.anysdui.runtime.resolveThemeColorOrNull — The colour of [token] in the active surface's theme, or null when the theme does not decide it. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ThemeSpecResolve.kt:42-48)
fun dev.fediim.anysdui.runtime.resolveTypography — Resolves a typography token to a Compose [TextStyle], incorporating font family mappings. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ThemeSpecResolve.kt:57-71)
fun dev.fediim.anysdui.runtime.resolveVerticalArrangement — The vertical arrangement for [arrangement] and [spacing]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CatalogLayoutHelpers.kt:51-74)
fun dev.fediim.anysdui.runtime.resolvedColor — The colour parameter [prop] of [node] for all its active states, never animated. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/MotionAccessors.kt:76-77)
fun dev.fediim.anysdui.runtime.resolvedDp — The [Dp] parameter [prop] of [node] for all its active states, never animated; see [resolvedColor]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/MotionAccessors.kt:84-85)
fun dev.fediim.anysdui.runtime.resolvedFloat — The `Float` parameter [prop] of [node] for all its active states, never animated; see [resolvedColor]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/MotionAccessors.kt:92-93)
interface dev.fediim.anysdui.runtime.search.CatalogComponentSearch — Ranked retrieval of a catalog's components for a free-text request, to shortlist what a layout model is shown. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/search/CatalogComponentSearch.kt:17-24)
class dev.fediim.anysdui.runtime.search.EmbeddingComponentSearch — Dot-product search over component vectors that were computed elsewhere, such as at build time. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/search/EmbeddingComponentSearch.kt:10-30)
class dev.fediim.anysdui.runtime.search.LexicalComponentSearch — BM25 search over the text a catalog carries for each component. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/search/LexicalComponentSearch.kt:25-221)
fun dev.fediim.anysdui.runtime.templateRows — Adds the rows of [rows] to a lazy list, keyed by item id else index. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/LazyTemplateRows.kt:115-128)
fun dev.fediim.anysdui.runtime.toAlignment (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CatalogLayoutHelpers.kt:14-25)
fun dev.fediim.anysdui.runtime.toHorizontalAlignment (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CatalogLayoutHelpers.kt:28-33)
fun dev.fediim.anysdui.runtime.toPair — Derives both the effective [CatalogRenderer] and [SduiValidator] from a single ordered registration list. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CatalogRegistrationRenderers.kt:30-34)
fun dev.fediim.anysdui.runtime.toPair — Derives both the effective [CatalogRenderer] and [SduiValidator] from this ordered registration list. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CatalogRegistrationRenderers.kt:50)
fun dev.fediim.anysdui.runtime.toRenderer — Resolves a list of [CatalogRegistration]s into an effective [CatalogRenderer]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CatalogRegistrationRenderers.kt:15-20)
fun dev.fediim.anysdui.runtime.toRenderer — Derives the effective [CatalogRenderer] from this ordered registration list. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CatalogRegistrationRenderers.kt:41)
fun dev.fediim.anysdui.runtime.toTextAlign (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CatalogHelpers.kt:45-53)
fun dev.fediim.anysdui.runtime.toTextOverflow (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CatalogHelpers.kt:56-61)
fun dev.fediim.anysdui.runtime.toVerticalAlignment (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CatalogLayoutHelpers.kt:36-41)
fun dev.fediim.anysdui.runtime.toggledKeys — [selected] with [key] removed when present, else appended. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/CatalogHelpers.kt:39-42)
fun dev.fediim.anysdui.runtime.undecodableFrameError — Builds the `error` that answers a frame [text] the decoder refused with [failure]. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/UndecodableFrameError.kt:31-77)
fun dev.fediim.anysdui.runtime.writeFromAction — Writes [value] into the data model at [path] on behalf of the user-activated action that is running this coroutine, resolving [path] as the action's scope resolves a bound path. (anysdui-runtime/src/commonMain/kotlin/dev/fediim/anysdui/runtime/ActionDataWrites.kt:23-29)

## L2 — Signatures & Contracts
```kotlin
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import dev.fediim.anysdui.annotations.SduiAlignment
import dev.fediim.anysdui.annotations.SduiHorizontalAlignment
import dev.fediim.anysdui.annotations.SduiHorizontalArrangement
import dev.fediim.anysdui.annotations.SduiTextAlign
import dev.fediim.anysdui.annotations.SduiTextOverflow
import dev.fediim.anysdui.annotations.SduiVerticalAlignment
import dev.fediim.anysdui.annotations.SduiVerticalArrangement
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.AnysduiPlatform
import dev.fediim.anysdui.protocol.FunctionResult
import dev.fediim.anysdui.runtime.SduiState
import dev.fediim.anysdui.validation.AgentThemeResult
import dev.fediim.anysdui.validation.BorderSpec
import dev.fediim.anysdui.validation.BrushSpec
import dev.fediim.anysdui.validation.CatalogIdentity
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CheckResult
import dev.fediim.anysdui.validation.CheckScope
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.DimenSpec
import dev.fediim.anysdui.validation.FunctionHost
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.Model3dCameraController
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.RegexStepBudget
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ShapeSpec
import dev.fediim.anysdui.validation.TextStyleSpec
import dev.fediim.anysdui.validation.ThemeMode
import dev.fediim.anysdui.validation.ThemePolicy
import dev.fediim.anysdui.validation.ThemeSpec
import dev.fediim.anysdui.validation.UrlHandOffResult
import dev.fediim.anysdui.validation.ValidationConfig
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.ValidationResult
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlin.enums.EnumEntries
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// package dev.fediim.anysdui.runtime
/**
 * Install one for a whole host with [SurfaceHost.actionInterceptors], or around a component's
 *  children with [RenderScope.WithActionInterceptor].
 * 
 *  click), for `event` actions only; a `functionCall` action passes no interceptor. [Anti-Pattern]
 *  Blocking, or waiting for a user's answer: return `null` and send the action later through the
 *  transport. An action sent that way passes no interceptor.
 */
// [Invariant] Runs synchronously on the thread that invoked the action lambda (the UI thread for a
fun interface ActionInterceptor {
    // [Invariant] The returned action goes to the next interceptor and then to the transport as it
    fun intercept(action: Action): Action?
}

interface CatalogRenderer : CatalogIdentity {
    val catalogId: String
    val supportedCatalogIds: List<String>
    val supportedComponentNames: Set<String>
    fun canRender(componentName: String): Boolean
    // [Invariant] Called in composition before each [Render] that [RenderScope] or `SduiSurface`
    fun isReady(node: ComponentNode, scope: RenderScope): Boolean
    fun Render(node: ComponentNode, scope: RenderScope): Unit
}

/**
 * drives.
 */
// [Invariant] Not the theme state `SduiState.LOADING`, which a component's own `loading` property
enum ChildRenderState : Enum<ChildRenderState> {
    // [Invariant] Not the theme state `SduiState.LOADING`, which a component's own `loading` property
    val entries: EnumEntries<ChildRenderState>
}

// [Invariant] Exactly one of [theme] and [refusal] is non-null.
class ComponentThemeCheck {
    val theme: ThemeSpec?
    val refusal: String?
    constructor(theme: ThemeSpec?, refusal: String?)
}

/**
 * Thread-safe and immutable. Renders each node through the catalog it resolves to (RFC-0004 A.4):
 *  the raw node's `catalogId`, else the surface's [SurfaceState.catalogId]; a node that resolves to
 *  no held catalog, or to one lacking its component, renders [RenderScope.UnknownComponent].
 *  catalog. [Anti-Pattern] Do not mutate the underlying renderer list after construction; the
 *  constructor makes a defensive copy. [Recipe] Compose two catalogs
 * 
 *  ```
 *  val composite = CompositeCatalogRenderer.of(foundationRenderer, designsystemRenderer)
 *  ```
 * 
 *  @throws IllegalArgumentException if two renderers share a `catalogId`.
 */
// [Invariant] Never routes by component name, so the same name can render differently per catalog.
// [Invariant] Resolution reads the raw node, so a theme default can never reroute a node to another
class CompositeCatalogRenderer : CatalogRenderer {
    val renderers: List<CatalogRenderer>
    val catalogId: String
    val supportedCatalogIds: List<String>
    val supportedComponentNames: Set<String>
    // [Invariant] Asks the renderer that draws [node]; a node no catalog here draws is ready, and
    override fun isReady(node: ComponentNode, scope: RenderScope): Boolean
    override fun Render(node: ComponentNode, scope: RenderScope): Unit
    constructor(renderers: List<CatalogRenderer>)
}

/**
 * Implements RFC 6901 JSON Pointer semantics (unescaping `~0` to `~`, `~1` to `/`, handling array
 *  index segments, and addressing root with `""` or `"/"`).
 * 
 *  All mutations perform structural sharing (immutable copy along the path spine down to the updated
 *  node), preserving sibling subtrees and eliminating shadowing bugs.
 * 
 *  invalidation state, and a global [set] or [delete] invalidates only the observed paths on its
 *  pointer's spine (CONSTRAINTS.md C4). Writes inside an explicit snapshot, root replacements and
 *  [reset] invalidate every render-path reader. [Invariant] On a throttled host
 *  ([SurfaceHostLimits.maxRepaintsPerSecond]) the agent's writes are staged and published to [root]
 *  together, once a window; every read of [root], [get] and the render path sees the published tree,
 *  and every global write of another kind publishes the staged writes first.
 */
// [Invariant] Render-path reads go through the internal `read`, which subscribes to one path's
class DataModel {
    // [Invariant] The published tree: on a throttled host it trails the agent's writes by at most a
    var root: JsonObject
    // [Invariant] Reads [root] directly, so the published tree: safe from any thread, and a read in
    operator fun get(pointer: String): JsonElement?
    // [Invariant] Throws [IllegalArgumentException] and leaves the tree untouched when [trySet]
    operator fun set(pointer: String, value: JsonElement): Unit
    fun trySet(pointer: String, value: JsonElement): String?
    // [Invariant] Same threading and invalidation contract as [set]; deleting an array element
    fun delete(pointer: String): Unit
    // [Invariant] Safe from any thread, serialised with [set] and [delete]. It writes [root], then
    fun reset(newRoot: JsonObject): Unit
    // [Invariant] Each call creates a new derived state that recomputes on every write to [root].
    fun derived(pointer: String): State<JsonElement?>
    constructor(initialRoot: JsonObject)
}

/**
 * Tracks the newest 256 outbound messages in [sentMessages] and responds dynamically to support offline interactive demos: `increment` bumps `/counter/value`, and `submitForm` writes `"Submitted"` to `/form/status`. Other actions get no reply.
 */
class FixtureTransport : SduiTransport {
    val sentMessages: List<A2uiMessage>
    val incoming: Flow<A2uiMessage>
    // [Invariant] No outbound message is queued, a fixture has no peer; [sentMessages] keeps the
    override fun send(message: A2uiMessage): Unit
    constructor(fixtures: List<String>, onMessageSent: Function1<A2uiMessage, Unit>?)
}

val LocalBoxScope: ProvidableCompositionLocal<BoxScope?>

/**
 * A layout container provides its own scope here and `null` for the layout locals it clears, so a
 *  `null` value means the parent is not that layout. Not every container clears all three, so do not
 *  assume at most one is non-null.
 */
val LocalColumnScope: ProvidableCompositionLocal<ColumnScope?>

/**
 * `RenderScope.RenderChildren`. [Invariant] Null outside of an active SDUI component rendering
 *  subtree.
 */
// [Invariant] Provided automatically by `SduiSurface`, `CompositeCatalogRenderer`, and
val LocalComponentId: ProvidableCompositionLocal<String?>

/**
 * The scope of the component being rendered: for the surface's root and a child rendered through
 *  [RenderScope.RenderChild] or [RenderScope.RenderChildren] outside a template, the scope its
 *  placement made for it, a copy of the scope it was rendered through; for a template row's
 *  component, the row's item scope; inside the content of [RenderScope.WithActionInterceptor] or
 *  [RenderScope.WithTheme], the intercepted or themed scope; null outside a surface.
 * 
 *  argument. Inside the content of [RenderScope.WithActionInterceptor] or [RenderScope.WithTheme] it
 *  is the scope handed to the content, not the `scope` argument of the component that called it.
 */
// [Invariant] It is the same instance the renderer of that component receives as its `scope`
val LocalRenderScope: ProvidableCompositionLocal<RenderScope?>

val LocalRowScope: ProvidableCompositionLocal<RowScope?>

/**
 * [SduiSurface] is read by the surface only while its own mode is [ThemeMode.SYSTEM]; an explicit
 *  light or dark mode, from the theme or `updateMode`, wins. [Invariant] Inside the content of
 *  [RenderScope.WithTheme] it is the innermost wrapper mode that is not [ThemeMode.SYSTEM], else the
 *  enclosing one; the colour-token rule above applies to the surface.
 */
// [Invariant] [SduiSurface] provides it to its content. [Invariant] A value a host provides around
val LocalThemeMode: ProvidableCompositionLocal<ThemeMode>

// [Invariant] Inside the content of [RenderScope.WithTheme] it is the merged theme of that scope.
val LocalThemeSpec: ProvidableCompositionLocal<ThemeSpec?>

/**
 * composes that `SduiSurface` can provide it, never a component the surface renders nor anything an
 *  agent sends. [Anti-Pattern] Providing anything but a real-time clock outside tests: a source that
 *  runs fast or jumps ahead shortens the guard against a double click in real time, down to none.
 */
// [Invariant] "Open" ignores clicks for the same fixed span, measured on the provided source.
// [Invariant] Read by `SduiSurface` itself, outside the components it renders: only code that
val LocalUrlHandOffTimeSource: ProvidableCompositionLocal<TimeSource>

const val MAX_DIAGNOSTIC_ERROR_CHARS: Int

/**
 * A null [delegate] is the case that matters for a host with no catalog validation today: the guard
 *  then admits every other component untouched, so wiring it adds model-source enforcement without
 *  turning on schema validation the host never had. On a STRICT host it does switch on one more
 *  rule, because `SurfaceHost` runs its graph checks whenever a validator is present: a component
 *  the message carries that the root does not reach is refused. The guard knows no child slots, so
 *  the self-reference, cycle and dangling checks find nothing.
 * 
 *  passes through as unchecked, covered instead by the render-time re-check in the component; set
 *  `rejectNonLiteralSource` to refuse it outright, which is what a server that cannot resolve the
 *  binding must do rather than relay it. [Invariant] Rejection is expressed as a validation error on
 *  the node, so STRICT refuses the tree and LENIENT substitutes the delegate's placeholder — as any
 *  schema failure does other than the droppable ones (an undeclared property, an offending modifier
 *  op, an unsafe-regex check), which drop the offending part and keep the node (unless the node has
 *  more errors than the delegate collects). [Invariant] `defaultCatalogId` is forwarded to the
 *  delegate unchanged; catalog resolution is the delegate's. [Invariant] The guard holds no function
 *  metadata of its own: for a catalog id in `declaredCatalogIds` that the delegate does not hold,
 *  `SurfaceHost` bounds agent calls by its function registry alone. [Invariant] With a null delegate
 *  the guard fronts no catalog of its own, so a host whose renderer advertises more than one catalog
 *  MUST pass `declaredCatalogIds`. `SduiSurface` compares the renderer's ids against the validator's
 *  through [CatalogRegistration.Companion.checkPrecedence] and throws at first composition on a
 *  mismatch — a crash no compile or unit gate can see. [Anti-Pattern] Do not wrap this in another
 *  validator that discards errors — the guard is the whole control on a host whose delegate is null.
 *  redirect limitation in [ModelSourcePolicy] applies here unchanged. [Invariant] `validateTree`
 *  stays within the bound the catalog validators keep: the delegate's errors followed by the guard's
 *  own list at most 256, and one last error at `/components` counts the rest, including what the
 *  delegate had already counted. [Recipe] see [ModelSourcePolicy]
 */
// [Invariant] Only a *literal* `src` is checked. By default a `{@path}` or `formatString` binding
class ModelSourceGuard : SduiValidator {
    val supportedCatalogIds: List<String>
    override fun canValidate(catalogId: String): Boolean
    override fun validateComponent(componentJson: JsonObject, surfaceId: String, componentIndex: Int?, defaultCatalogId: String?): List<A2uiError.Validation>
    override fun childReferences(componentJson: JsonObject, defaultCatalogId: String?): List<String>?
    override fun childReferenceField(componentJson: JsonObject, childId: String, defaultCatalogId: String?): String?
    override fun valueProperties(componentJson: JsonObject, defaultCatalogId: String?): Set<String>
    override fun validateTree(components: List<JsonObject>, surfaceId: String, mode: ValidationMode, defaultCatalogId: String?): ValidationResult
    constructor(delegate: SduiValidator?, policy: ModelSourcePolicy, rejectNonLiteralSource: Boolean, declaredCatalogIds: List<String>?)
}

/**
 * viewports. [Anti-Pattern] Never pass an unresolved `{@path}` binding to [validateModelSource];
 *  resolve first, or refuse non-literal bindings before they reach here. Local dev over cleartext
 *  passes `allowedSchemes = setOf("http", "https")`. [Recipe] Guarding a client surface
 * 
 *  ```
 *  val policy = ModelSourcePolicy(allowedOrigins = setOf("models.example.com"))
 *  SurfaceHost(
 *      transport = transport,
 *      validator = ModelSourceGuard(delegate = null, policy = policy),
 *      modelSourcePolicy = policy
 *  )
 *  ```
 */
// [Invariant] An empty [allowedOrigins] denies every URL: an allowlist is opt-in, never implicit.
// [Invariant] [sizeManifest] is fail-closed — [validateModelSize] refuses a URL it does not list.
// [Invariant] Enforced hop-by-hop by client-side model loaders before asset bytes reach platform
data class ModelSourcePolicy {
    val allowedOrigins: Set<String>
    val allowedSchemes: Set<String>
    val sizeManifest: Map<String, Long>
    val maxBytes: Long
    val maxConcurrentModels: Int
    val componentName: String
    // [Invariant] Evaluates to true when [sizeManifest] is non-empty unless explicitly configured.
    val requireSizeManifest: Boolean
    fun validateModelSource(src: String): ModelSourceVerdict
    fun validateModelSize(src: String, measuredBytes: Long?): ModelSourceVerdict
    // [Invariant] Non-negative bytes exceeding [maxBytes] are rejected. [Anti-Pattern] Do not defer
    fun validateByteCount(bytes: Long): ModelSourceVerdict
    // [Invariant] Returns ids rather than a count, so a caller merging a delta into an existing
    fun modelNodeIds(components: List<JsonObject>): Set<String>
}

sealed interface ModelSourceVerdict {
}

/**
 * [REDUCED]; nothing re-enables it, so the platform setting wins over every policy and no value
 *  forces full motion. [Invariant] Only the host sets it: an agent has no function that reads or
 *  changes it.
 */
// [Invariant] Motion is reduced when the platform's reduce-motion setting is on or the host sets
enum MotionPolicy : Enum<MotionPolicy> {
    // [Invariant] Motion is reduced when the platform's reduce-motion setting is on or the host sets
    val entries: EnumEntries<MotionPolicy>
}

enum OpenMode : Enum<OpenMode> {
    val entries: EnumEntries<OpenMode>
}

/**
 * (`SurfaceState.observePointer`), so a composable recomposes only when a write may have changed a
 *  path it read. Call the resolving helpers ([resolveValue], [string], [evaluateChecks],
 *  [resolveEffectiveNode] and the rest) in composition or in a UI event handler on the composing
 *  thread; a scope is not thread-safe. [SideEffects] Resolving a property, a check or an action that
 *  binds a function the renderer does not implement can send one `callAgentFunction` through the
 *  surface's host (see [resolveValue]).
 */
// [Invariant] Data bindings resolve through the internal per-path render read
class RenderScope : CheckScope {
    val state: SurfaceState
    val pathPrefix: String?
    // [Invariant] Motion is always the surface's. [Invariant] It is merged when read, so a later
    val theme: ThemeSpec?
    val isLeaving: Boolean
    val regexBudget: RegexStepBudget
    // [Invariant] `@index` is not a data-model path: a read resolves it to the row's index, while
    fun resolveScopedPath(relativePath: String): String
    // [Invariant] Returns false and writes nothing for a path that is not a place a component may
    // [Invariant] `/global` has no special meaning: it is the root key `global` in and out of a
    fun writeScoped(path: String, value: JsonElement): Boolean
    // [Invariant] Every refusal of [writeScoped] applies. A write that pads a list (an index above
    fun writeScopedBounded(path: String, value: JsonElement, maxEncodedBytes: Int?): Boolean
    // [Invariant] The result counts its placements against this scope's render budget.
    fun withIndex(newIndex: Int, prefix: String?): RenderScope
    // [Invariant] [content] receives that scope, and it is [LocalRenderScope] inside [content];
    fun WithActionInterceptor(interceptor: ActionInterceptor, content: @Composable Function1<RenderScope, Unit>): Unit
    // [Invariant] Idempotent: returns [node] immediately if it is already an
    // [Invariant] Modifier ops are ordered by the theme's `modifierOrder`; by default, in
    fun resolveEffectiveNode(node: ComponentNode, activeStates: Set<SduiState>?): ComponentNode
    // [Invariant] Resolves dynamic data bindings via [resolveValue]. Defaults to true if
    fun isNodeEnabled(node: ComponentNode): Boolean
    // [Invariant] Resolves dynamic data bindings via [resolveValue]. Defaults to false if
    fun isNodeSelected(node: ComponentNode): Boolean
    // [Invariant] Resolves dynamic data bindings via [resolveValue]. Defaults to false if
    fun isNodeChecked(node: ComponentNode): Boolean
    // [Invariant] Resolves dynamic data bindings via [resolveValue]. Defaults to false if
    fun isNodeExpanded(node: ComponentNode): Boolean
    // [Invariant] Resolves dynamic data bindings via [resolveValue]. Defaults to false if
    fun isNodeReadOnly(node: ComponentNode): Boolean
    // [Invariant] Resolves dynamic data bindings via [resolveValue]. Defaults to false if
    fun isNodeLoading(node: ComponentNode): Boolean
    // [Invariant] A rule passes while a call routed to the agent that it evaluates waits for its
    fun checkResults(node: ComponentNode): List<CheckResult>
    // [Invariant] Returns the messages of the failing rules of severity [CheckSeverity.ERROR], in
    fun evaluateChecks(node: ComponentNode): List<String>
    // [Invariant] Prioritizes the message of the first check rule failing with severity
    fun nodeErrorMessage(node: ComponentNode): String?
    // [Invariant] Resolves dynamic data bindings via [resolveValue]. Defaults to false if
    fun isNodeError(node: ComponentNode): Boolean
    // [Invariant] Evaluates states available prior to composition without transient input tracking.
    fun evaluateModelStates(node: ComponentNode): Set<SduiState>
    // [Invariant] Returns null if no state styling is declared and component has no click actions,
    fun interactionSource(node: ComponentNode): MutableInteractionSource?
    // [Invariant] A function the renderer does not implement, and no catalog declares `agentOnly`
    override fun resolveValue(element: JsonElement?): JsonElement?
    override fun requiringAgentAnswers(block: Function0<Boolean>): Boolean
    override fun refusesText(text: String): Boolean
    // [Invariant] True when the effective node has no such property, and when the property resolves
    fun isResolved(node: ComponentNode, prop: String): Boolean
    // [Invariant] Null for a string of more than 64,000 characters, as [resolveValue] is: the bound
    fun string(node: ComponentNode, prop: String): String?
    // [Invariant] Accepts both wire shapes: the catalog-declared object `{"type": "color", "value":
    // [Invariant] Sees model states only and never animates: a theme's transient-state `properties`
    fun resourceToken(node: ComponentNode, prop: String): String?
    // [Invariant] Null only when [prop] is not written; a written value is read by
    // [Invariant] Sees model states only and never animates, so a theme cannot change what a
    fun boolean(node: ComponentNode, prop: String): Boolean?
    // [Invariant] The value is a number when it is a JSON number or a string written as one
    // [Invariant] Sees model states only and never animates: a theme's transient-state `properties`
    fun number(node: ComponentNode, prop: String): Double?
    // [Invariant] Template form observes the row keys, not the size; rows are keyed by item `id`,
    fun RenderChildren(node: ComponentNode, prop: String): Unit
    // [Invariant] [LocalRenderScope] is read in composition at the slot, so a generated container
    fun RenderSlot(node: ComponentNode, prop: String): Unit
    // [Invariant] A missing id draws the surface's loading slot when it has one (the child may
    // [Invariant] A child whose renderer reports it not ready ([CatalogRenderer.isReady]) draws the
    fun RenderChild(childId: String): Unit
    // [Invariant] [ChildRenderState.LOADING] when the id is not on the surface (but
    fun childState(childId: String): ChildRenderState
    // [Invariant] The report is sent whether or not a host hook draws the node, once per surface
    fun UnknownComponent(node: ComponentNode): Unit
    // [Invariant] Never throws; degrades gracefully to an in-place red indicator box.
    fun RenderErrorComponent(node: ComponentNode, exception: Throwable): Unit
    // [Invariant] With no error message, draws the first WARNING or INFO check message in the
    fun RenderErrorMessage(node: ComponentNode, modifier: Modifier): Unit
    // [Invariant] A `functionCall` action is sent to the agent as `callAgentFunction` when the
    fun action(node: ComponentNode, prop: String, customActionObj: JsonObject?, userActivated: Boolean, metadata: A2uiMetadata?): Function0<Unit>
    fun sendEvent(node: ComponentNode, name: String, context: JsonObject): Unit
    // [Invariant] Never throws, with the one exception the other overload states (the `size` and
    // [Invariant] The list cap and the path budget of the other overload apply. [Anti-Pattern]
    fun modifier(node: ComponentNode, prop: String): Modifier
    // [Invariant] Never throws. Ops arrive structurally valid; an unresolvable colour token is
    // [Invariant] Applies the first [CatalogValidator.MAX_MODIFIER_OPS] ops of [ops] and ignores
    fun modifier(node: ComponentNode, ops: List<ModifierOp>): Modifier
    // [Invariant] Never throws. Resolves literal dp or queries [LocalThemeSpec] before
    fun dp(spec: DimenSpec): Dp
    // [Invariant] Never throws. Resolves geometric shapes or queries [LocalThemeSpec] before
    fun shape(spec: ShapeSpec): Shape
    // [Invariant] Never throws. Resolves width with brush or color, falling back to Transparent if
    fun border(spec: BorderSpec): BorderStroke
    // [Invariant] Never throws. Returns [SolidColor] with [Color.Unspecified] if brush cannot be
    // [Invariant] A mesh gradient brush whose color does not resolve is transparent at that vertex,
    fun brush(spec: BrushSpec): Brush
    // [Invariant] Never throws. Base style defaults to [TextStyle.Default] if not resolved.
    // [Invariant] A `lineHeight` that is negative or NaN is left out of the style: Compose throws
    fun textStyle(spec: TextStyleSpec): TextStyle
}

interface ResourceResolver {
    // [Invariant] Should not throw on unrecognized tokens; callers expect a fallback Color (e.g.
    fun resolveColor(token: String): Color
    // [Invariant] Callers fall back to [TextStyle.Default] when unresolvable.
    fun resolveTypography(token: String): TextStyle
    // [Invariant] Unresolvable tokens should report diagnostics or fall back to a default indicator
    fun resolveIcon(token: String): ImageVector
    // [Invariant] Never throws. Default implementation resolves standard design token names with
    fun resolveShape(token: String): Shape
    // [Invariant] Never throws. Default implementation resolves Material 3 elevation levels with
    fun resolveElevation(token: String): Dp
    // [Invariant] Never throws. Default implementation resolves standard spacing tokens with
    fun resolveDimen(token: String): Dp
}

/**
 * Display-only: it has no transport and the surface cannot call an agent.
 * 
 *  The messages are applied in order to a [ValidationMode.STRICT] host, so each passes the same
 *  ingress rules as [SurfaceHost.apply]; there is no mode parameter. [Invariant] A surface that is
 *  not fully applied never renders: the first refusal is thrown, so no half-applied surface shows
 *  silently.
 * 
 *  The host is rebuilt when [registrations] or [jsonMessages] change by equality, and its scope is
 *  cancelled when they change or the composition is left. [Anti-Pattern] A new [registrations] list
 *  on every recomposition rebuilds the host each time; hold it in a stable value.
 * 
 *  @throws IllegalArgumentException if a message does not decode (the text names its index), if none
 *    of the messages is a `createSurface` message, if [registrations] is empty, or if the STRICT
 *    host refuses a message (the text names the first error's code and message and the number of
 *    errors).
 */
fun SduiPreviewSurface(registrations: List<CatalogRegistration<CatalogRenderer>>, jsonMessages: List<String>): Unit

/**
 * Collapses single-element [renderers] directly or aggregates them via [CompositeCatalogRenderer].
 * 
 *  @throws IllegalArgumentException if [renderers] is empty or its ordered catalog ids differ from
 *    [host].validator's.
 */
fun SduiSurface(host: SurfaceHost, renderers: List<CatalogRenderer>, surfaceId: String?): Unit

/**
 * Derives the effective renderer and asserts its ordered catalog ids match [host].validator's.
 * 
 *  @throws IllegalArgumentException if [registrations] is empty or their ordered catalog ids differ
 *    from [host].validator's.
 */
fun SduiSurface(host: SurfaceHost, registrations: List<CatalogRegistration<CatalogRenderer>>, surfaceId: String?): Unit

/**
 * Resolves the root component and initiates the rendering tree through the provided
 *  [CatalogRenderer]. [Invariant] Provides [LocalRenderScope], [LocalComponentId], [LocalThemeSpec],
 *  and [LocalThemeMode] down the composition hierarchy. [Invariant] [LocalThemeMode] is the
 *  surface's mode (the `updateMode` override, else the theme's `mode`); only when that is `system`
 *  does it take the [LocalThemeMode] a host provides around the surface, else the platform's dark
 *  setting, so a host can show each of several surfaces in its own mode. [Invariant] Each call site
 *  holds its own render budget for [state] ([SurfaceHost.MAX_RENDERED_COMPONENTS]). [Invariant]
 *  Motion is reduced (RFC-0006 MD-6) when the theme has `motion` and the host's
 *  [SurfaceHost.motionPolicy] is [MotionPolicy.REDUCED] or the platform's reduce-motion setting is
 *  on; nothing a host, a catalog or an agent provides turns it off against the setting.
 * 
 *  gets a new scope but the same budget, so swapping renderers never admits more placements.
 *  its place, or nothing without one. With a [loadingComponent], a child id that is not on the
 *  surface draws it too, in place of the "Missing component reference" placeholder, for as long as
 *  the child is absent. [Anti-Pattern] A trailing lambda: it binds to [loadingComponent], the last
 *  parameter, not to [placeholder]. Name the argument. [Anti-Pattern] A new [errorComponent] or
 *  [loadingComponent] instance on every recomposition: each makes a new scope, so nothing below is
 *  skipped. Pass remembered lambdas.
 * 
 *  @param placeholder Optional composable rendered when the surface has no root, passed the reason
 *    message.
 *  @param errorComponent Replaces the built-in node error placeholder
 *    ([RenderScope.RenderErrorComponent] for a node); the placeholder for a missing child id is not
 *    replaced.
 *  @param loadingComponent The loading slot, passed the component id as the agent sent it (unbounded
 *    text).
 */
// [Invariant] The render budget lives as long as [state] is shown here: a new [renderer] instance
// [Invariant] A component that is not ready ([CatalogRenderer.isReady]) draws [loadingComponent] in
fun SduiSurface(state: SurfaceState, renderer: CatalogRenderer, placeholder: @Composable Function1<String, Unit>?, errorComponent: @Composable Function2<ComponentNode, Throwable, Unit>?, loadingComponent: @Composable Function1<String, Unit>?): Unit

/**
 * Collapses single-element [renderers] directly or aggregates them via [CompositeCatalogRenderer].
 *  Throws [IllegalArgumentException] if [renderers] is empty.
 */
fun SduiSurface(state: SurfaceState, renderers: List<CatalogRenderer>): Unit

/**
 * @throws IllegalArgumentException if [registrations] is empty.
 */
fun SduiSurface(state: SurfaceState, registrations: List<CatalogRegistration<CatalogRenderer>>): Unit

/**
 * If [surfaceId] is specified, renders that surface; otherwise renders the first active surface in
 *  [host].
 * 
 *  `SduiSurface` overload also shows a dialog naming the destination host; composing one surface
 *  twice shows it twice.
 * 
 *  @param placeholder Optional composable rendered when the surface is absent or has no root, passed
 *    the reason message.
 *  @param errorComponent Replaces the built-in node error placeholder; see the `SurfaceState`
 *    overload.
 *  @param loadingComponent The loading slot; see the `SurfaceState` overload.
 *  @throws IllegalArgumentException if its ordered catalog ids differ from [host].validator's.
 */
// [Invariant] While an `openUrl` action of the surface awaits the user's confirmation, every
fun SduiSurface(host: SurfaceHost, surfaceId: String?, renderer: CatalogRenderer, placeholder: @Composable Function1<String, Unit>?, errorComponent: @Composable Function2<ComponentNode, Throwable, Unit>?, loadingComponent: @Composable Function1<String, Unit>?): Unit

/**
 * @throws IllegalStateException if [host] was not configured with registrations.
 */
fun SduiSurface(host: SurfaceHost, surfaceId: String?): Unit

/**
 * `WebSocketTransport.send` in `anysdui-transport-ktor` (256 queued; one more is refused and
 *  reported), `A2aTransport` (a bounded one) and [FixtureTransport.send] (no peer).
 */
// [Invariant] What [send] does when the peer is slow or gone is the implementation's; see
interface SduiTransport {
    val incoming: Flow<A2uiMessage>
    // [Invariant] Callable from any thread and never blocks: a [SurfaceHost] calls it from the UI
    fun send(message: A2uiMessage): Unit
}

/**
 * For AnySDUI's own transports. It keeps the newest [MAX_SENT_MESSAGES]: [add] drops the oldest
 *  beyond that.
 */
class SentMessageLog {
    fun add(message: A2uiMessage): Unit
    fun toList(): List<A2uiMessage>
    constructor()
}

/**
 * Owns the surface registry (`surfaceId -> SurfaceState`), performs optional ingress schema
 *  validation via [SduiValidator], routes incoming [A2uiMessage]s to target surface instances,
 *  rejects duplicate `createSurface` attempts with an [A2uiError], tears down deleted surfaces upon
 *  `deleteSurface`, answers `callRendererFunction` and tracks the renderer's own [callAgentFunction]
 *  calls until the agent answers. When a [ModelSourcePolicy] is configured it also enforces that
 *  policy's per-surface cap on concurrent model viewports, counted across the merged tree rather
 *  than one message.
 * 
 *  told otherwise; [ValidationMode.LENIENT] and `SurfaceHostLimits()` are explicit opt-ins, unsafe
 *  for an untrusted agent. STRICT with no [validator] and no [registrations] runs the integrity
 *  rules only (identifier ids, RFC 6901 paths, rootless refusal, duplicate or missing surface,
 *  limits) and no catalog or schema check; catalog validation needs [registrations] or [validator].
 *  by an integrity rule leaves the surface as it was (see [apply] for the rules and which host runs
 *  them). The one exception is a dangling child on a STRICT validating host given [beginTurn]: it is
 *  accepted while the turn is open and reported by [endTurn], and the message is not undone. A
 *  message applied with a [ValidationConfig] is not an exception: its flags decide, with no turn
 *  deferral. [Invariant] Outbound order. The errors and refusals of one message are sent while it is
 *  applied, so they leave in the order [apply] applied the messages. A user action, a component's
 *  own write-back and the runtime's own [callAgentFunction] calls are sent at once on the UI thread,
 *  in the order the UI issued them (a [callAgentFunction] from other code is sent on its caller's
 *  thread); they are ordered against incoming messages only when [apply] is also called on the UI
 *  thread, as a loop collecting [SduiTransport.incoming] in a `LaunchedEffect` does. A renderer
 *  function's answer, and what it writes (a theme), happen on [coroutineScope] and are ordered
 *  against neither. [Invariant] Function boundaries (RFC-0004 A.5) come from [functionRegistry] and
 *  from the `allowedCallers` of the catalogs [validator] holds, never from anything the agent sent.
 *  A function call bound in the UI that the renderer does not implement is sent as
 *  `callAgentFunction` unless a held catalog declares it `agentOnly`, or requires a user activation
 *  that a binding never has; a name no catalog declares is sent too, which a host that validates has
 *  already refused at ingress. [Invariant] A registered function runs from a component action only
 *  when compiled code declared the invocation a user gesture, and a function that requires a user
 *  activation never runs for the agent. [Invariant] With [SurfaceHostLimits.maxRepaintsPerSecond] a
 *  surface publishes what an agent changed to what Compose reads at most that many times a second:
 *  [apply] still applies every message at once and the invariants above hold, but
 *  [SurfaceState.components], [SurfaceState.dataModel] and what is drawn may trail by up to one
 *  window. The tick that publishes runs on [coroutineScope] and applies, sends and reports nothing.
 */
// [Invariant] A host validates in [ValidationMode.STRICT] with [SurfaceHostLimits.DEFAULT] unless
// [Invariant] [apply] checks a message's integrity before any surface changes, so a message refused
class SurfaceHost : FunctionHost {
    val transport: SduiTransport?
    val allowFallbackToFirstComponentAsRoot: Boolean
    val validationMode: ValidationMode
    val functionRegistry: FunctionRegistry<SurfaceHost>
    val coroutineScope: CoroutineScope
    val modelSourcePolicy: ModelSourcePolicy?
    // [Invariant] Measured in characters, not bytes, matching the server's existing frame check so
    val maxThemeChars: Int
    val hostTheme: ThemeSpec?
    val themePolicy: ThemePolicy
    // [Invariant] Read on each action, on the invoking thread; pass an immutable list.
    val actionInterceptors: List<ActionInterceptor>
    val limits: SurfaceHostLimits
    // [Invariant] Never turns the platform's setting off, and a [SurfaceState] with no host reads
    val motionPolicy: MotionPolicy
    // [Invariant] Off draws the brush's fallback with one diagnostic and compiles nothing. The
    val allowCustomShaderSource: Boolean
    val validator: SduiValidator?
    val registrations: List<CatalogRegistration<CatalogRenderer>>?
    val registeredRenderer: CatalogRenderer?
    val surfaces: Map<String, SurfaceState>
    val emittedErrors: List<A2uiError>
    fun addCatalog(catalog: CatalogValidator): A2uiError.Surface?
    fun addCatalog(registration: CatalogRegistration<CatalogRenderer>): A2uiError.Surface?
    fun callAgentFunction(surfaceId: String, call: String, args: JsonObject, catalogId: String?, timeoutMs: Long, functionCallId: String?): Deferred<FunctionResult>
    // [Invariant] Callable from any thread. Messages are applied one at a time, in the order the
    // [Invariant] Every rule and limit reads the applied state, the surface as the earlier messages
    // [Invariant] Only the message's own components are judged for reachability: one already on the
    fun apply(message: A2uiMessage): Unit
    // [Invariant] The config holds for this message only; the next [apply] runs under the host's
    fun apply(message: A2uiMessage, validationConfig: ValidationConfig): Unit
    // [Invariant] A host that is never given [beginTurn] behaves as before: a dangling child drops
    fun beginTurn(): Unit
    fun endTurn(): Unit
    // [Invariant] Returns an unregister closure that detaches the controller upon composable
    fun registerModel3dController(componentId: String, controller: Model3dCameraController): Function0<Unit>
    override fun getModel3dController(componentId: String): Model3dCameraController?
    override fun applyAgentTheme(surfaceId: String?, theme: ThemeSpec): AgentThemeResult
    override fun applyAgentMode(surfaceId: String?, mode: ThemeMode): AgentThemeResult
    // [Invariant] The surface is the activation's, never looked up by id; a coroutine the runtime
    override suspend fun offerUrlHandOff(destination: String, open: Function0<Unit>): UrlHandOffResult
    fun getSurface(surfaceId: String?): SurfaceState?
    constructor(transport: SduiTransport?, allowFallbackToFirstComponentAsRoot: Boolean, validator: SduiValidator?, validationMode: ValidationMode, functionRegistry: FunctionRegistry<SurfaceHost>, coroutineScope: CoroutineScope, registrations: List<CatalogRegistration<CatalogRenderer>>?, modelSourcePolicy: ModelSourcePolicy?, maxThemeChars: Int, hostTheme: ThemeSpec?, themePolicy: ThemePolicy, actionInterceptors: List<ActionInterceptor>, limits: SurfaceHostLimits, motionPolicy: MotionPolicy, allowCustomShaderSource: Boolean)
    constructor(registrations: List<CatalogRegistration<CatalogRenderer>>, transport: SduiTransport?, allowFallbackToFirstComponentAsRoot: Boolean, validationMode: ValidationMode, functionRegistry: FunctionRegistry<SurfaceHost>, coroutineScope: CoroutineScope, modelSourcePolicy: ModelSourcePolicy?, maxThemeChars: Int, hostTheme: ThemeSpec?, themePolicy: ThemePolicy, actionInterceptors: List<ActionInterceptor>, limits: SurfaceHostLimits, motionPolicy: MotionPolicy, allowCustomShaderSource: Boolean)
}

/**
 * `null` means no limit.
 * 
 *  every field to `null` and is the explicit unlimited opt-in, unsafe for an untrusted agent.
 * 
 *  the agent, and leaves the host as it was. [Invariant] [maxDataModelBytes] judges agent writes
 *  (`createSurface`, `updateDataModel`) only; a component's own write is not checked, and while the
 *  model is over the limit an agent write is accepted only if it shrinks it.
 * 
 *  @property maxComponentsPerSurface Components one surface may hold, counted by id as sent, before
 *    validation; one message may carry at most this many entries. A playground host leaves it unset,
 *    or sets it with headroom above the server's `PLAYGROUND_MAX_COMPONENTS` (RFC-0012 §10): the
 *    host counts every id it has held on the surface cumulatively, so a layout edit that swaps ids
 *    can exceed a cap equal to the server's, which counts the current canvas. It is host
 *    configuration, never a wire message; the payload and frame limits of the transport match the
 *    server's.
 *  @property maxSurfaces Surfaces the host may hold; a `createSurface` beyond it gets
 *    [SurfaceHost.SURFACE_LIMIT_EXCEEDED].
 *  @property maxDataModelBytes Size of one surface's data model as compact JSON in UTF-8 bytes,
 *    counted without encoding; a lone surrogate counts 3 bytes.
 *  @property maxRepaintsPerSecond Times a second a surface publishes what an agent changed to the
 *    component tree and data model Compose reads; the window is `ceil(1000 / n)` ms, with a leading
 *    and a trailing publication. Every message is still applied at once; see [SurfaceHost.apply].
 *  @throws IllegalArgumentException for a limit below 1.
 */
// [Invariant] A [SurfaceHost] enforces [DEFAULT] unless told otherwise. `SurfaceHostLimits()` sets
// [Invariant] A message over a limit is refused whole, in every [ValidationMode], with an error for
data class SurfaceHostLimits {
    val maxComponentsPerSurface: Int?
    val maxSurfaces: Int?
    val maxDataModelBytes: Int?
    val maxRepaintsPerSecond: Int?
}

/**
 * instantiates is never stored in [components]; the node with id `root` is the top of the stored
 *  tree. [Invariant] On a host with [SurfaceHostLimits.maxRepaintsPerSecond] the agent's
 *  `updateComponents` and `updateDataModel` are applied at once but published to [components],
 *  [rootComponentId] and [dataModel] at most that many times a second; what Compose and every public
 *  read here see trails the host's [SurfaceHost.apply] by up to one window.
 */
// [Invariant] The implicit root container `Surface {child: "root"}` that `createSurface`
class SurfaceState {
    val surfaceId: String
    val transport: SduiTransport?
    val allowFallbackToFirstComponentAsRoot: Boolean
    // [Invariant] Observable and replaced on every applied `createSurface`. Nodes and calls that
    var catalogId: String?
    // [Invariant] The published tree: on a throttled host it trails [SurfaceHost.apply] by up to
    val components: Map<String, ComponentNode>
    var host: SurfaceHost?
    var rootComponentId: String?
    val dataModel: DataModel
    var sendDataModel: Boolean
    var theme: ThemeSpec?
    var modeOverride: ThemeMode?
    // [Invariant] Excludes [CreateSurface.ANYSDUI_THEME] (which is decoded into [theme]). Bounded
    var extensions: Map<String, JsonObject>
    // [Invariant] Holds every received non-theme entry that passed the ingress checks, non-object
    // [Invariant] A value with no extensions is stored as null.
    val metadata: A2uiMetadata?
    // [Invariant] Judged as a wire `createSurface` is: at most [MAX_SURFACE_EXTENSIONS] entries not
    fun setMetadata(metadata: A2uiMetadata?): Unit
    fun setExtension(key: String, value: JsonElement): Unit
    fun removeExtension(key: String): Unit
    // [Invariant] Published with [components] and trailing it on a throttled host.
    fun componentMetadata(componentId: String): A2uiMetadata?
    fun setComponentMetadata(componentId: String, metadata: A2uiMetadata?): Unit
    fun setComponentExtension(componentId: String, key: String, value: JsonElement): Unit
    fun removeComponentExtension(componentId: String, key: String): Unit
    // [Invariant] Preserves memoization across derived [RenderScope] instances.
    fun interactionSourceFor(nodeId: String): MutableInteractionSource
    // [Invariant] A `createSurface` agent theme (`metadata.extensions.anysdui_theme`) is applied
    fun apply(message: A2uiMessage): Unit
    // [Invariant] Not subject to [SurfaceHost.themePolicy]: this is the host's own path (for
    fun updateTheme(newTheme: ThemeSpec): Unit
    // [Invariant] Not subject to [SurfaceHost.themePolicy]; agent mode changes go through
    fun updateMode(newMode: ThemeMode): Unit
    // [Invariant] Safe from any thread; a read in composition depends on every write. Render-path
    fun resolvePointer(path: String): JsonElement?
    constructor(surfaceId: String, catalogId: String?, transport: SduiTransport?, allowFallbackToFirstComponentAsRoot: Boolean, host: SurfaceHost?, maxThemeChars: Int)
}

class TemplateRows {
}

/**
 * [decode] must accept any element, including null and one of the wrong JSON type, and never throw:
 *  the agent chose the value.
 */
class TwoWayCodec {
    val decode: Function1<JsonElement?, TwoWayCodec.T>
    val encode: Function1<TwoWayCodec.T, JsonElement>
    constructor(decode: Function1<JsonElement?, TwoWayCodec.T>, encode: Function1<TwoWayCodec.T, JsonElement>)
}

/**
 * literal, a function call, or no value): there is nowhere to store input, so the component must
 *  draw read-only or disabled. [Anti-Pattern] Never call [update] during composition; only from a
 *  user event.
 */
// [Invariant] [update] is null exactly when the property is not a `{"@path": ...}` binding (a
class ValueBinding {
    val value: ValueBinding.T
    val update: Function1<ValueBinding.T, Unit>?
    constructor(value: ValueBinding.T, update: Function1<ValueBinding.T, Unit>?)
}

/**
 * as the same [JsonObject] instance is passed, however many template rows render it, and a refusal
 *  reports one `SduiDiagnostics` message; a different instance is checked again. Every row shares
 *  one [ThemeSpec] and one merged layer per enclosing layer. [Invariant] A theme inside
 *  [MAX_THEME_SCOPE_NESTING] ThemeScope layers is refused with one message. [Invariant] [content]
 *  gets this scope when the theme is refused. [Anti-Pattern] A null [componentId] on a surface
 *  component: its check is not shared between rows.
 */
// [Invariant] [theme] is checked ([checkComponentTheme]) once per surface and component for as long
fun RenderScope.WithAgentTheme(theme: JsonObject, componentId: String?, content: @Composable Function1<RenderScope, Unit>): Unit

/**
 * A container component wraps its children in it to theme them apart from the rest of the surface.
 * 
 *  children must be rendered through it (`it.RenderChild`, `it.RenderChildren`). [Invariant] The
 *  wrapper never applies to the calling node: `themed.RenderChildren(node, prop)` reads `prop` under
 *  the theme [node] was placed under. [Invariant] A KSP-generated renderer's slot lambda renders
 *  through [LocalRenderScope] (else its own scope), so a generated container's children get the
 *  wrapper. [Anti-Pattern] A hand-written renderer's pre-bound outer scope renders children with the
 *  outer scope, so only token lookups change for them. [Anti-Pattern] Reading the calling node's own
 *  properties through the handed scope or any scope derived from it (`themed.string(node, ...)`,
 *  `themed.withIndex(i)`, `themed.withActionInterceptor`): they apply the wrapper; use the outer
 *  scope. [Invariant] [LocalThemeSpec] and [LocalThemeMode] inside [content] are the handed scope's
 *  theme and mode. [Invariant] [theme]'s `mode` applies unless it is `system`, which keeps the
 *  enclosing mode. [Invariant] Motion (`motion`) is always the surface's. [Invariant] Nests: an
 *  inner [theme] merges over the outer ones. [Anti-Pattern] A theme taken from agent input without
 *  [checkComponentTheme]: the surface's own theme is checked ([SurfaceHost]); this one is not.
 *  below is skipped.
 */
// [Invariant] [content] receives that scope, and it is [LocalRenderScope] inside [content];
fun RenderScope.WithTheme(theme: ThemeSpec, content: @Composable Function1<RenderScope, Unit>): Unit

/**
 * theme's `states.<state>.properties` reach it at once, also with no `motion`. [Invariant] The
 *  target is the property's token resolved through the theme's colours, then the [ResourceResolver]
 *  of the catalog that draws [node], or a `#RRGGBB`/`#AARRGGBB` literal; [default] applies when
 *  nothing resolves. [Invariant] Animates only a change of the active states whose new value comes
 *  from a theme style block. The first value, a value of the node's own, a data or
 *  `updateComponents` change, a start or target that is `Color.Unspecified`, no `motion` transition
 *  for the component, and more than [MAX_STATE_ANIMATIONS] animating placements in the surface snap.
 *  the easing. Colours mix per channel in sRGB. A colour keeps its transition under reduced motion
 *  (RFC-0006 MD-6). A component that animates its own colours reads [resolvedColor] instead.
 */
// [Invariant] Resolves [node] for model and transient states, as [RenderScope.modifier] does, so a
// [Invariant] Never leaves the start and the target and never overshoots, whatever the spring or
fun RenderScope.animatedColor(node: ComponentNode, prop: String, default: Color): Color

/**
 * the property is absent or malformed. A start or target that is not a finite [Dp] snaps, and so
 *  does every change under reduced motion (RFC-0006 MD-6).
 */
// [Invariant] The target is the property resolved through [RenderScope.dp]; [default] applies when
fun RenderScope.animatedDp(node: ComponentNode, prop: String, default: Dp): Dp

/**
 * no finite number. Every change snaps under reduced motion (RFC-0006 MD-6). [Anti-Pattern] For a
 *  style parameter only: never for a value the user or the agent writes, or that feeds semantics.
 */
// [Invariant] The target is the property read as a number; [default] applies when it is absent or
fun RenderScope.animatedFloat(node: ComponentNode, prop: String, default: Float): Float

fun SurfaceState.attachHost(host: SurfaceHost?): Unit

/**
 * A `{"@path": ...}` binding is writable: the value shown is local state seeded from the data model
 *  and re-seeded when the stored element changes, so an agent's `updateDataModel` shows up; `update`
 *  sets it, as [codec] reads back what it writes, and writes it. The returned object is new on every
 *  recomposition. Inside a template row a relative path is under the row's item and an absolute path
 *  is the root. Any other [element] is read-only: the value is [element] resolved
 *  ([RenderScope.resolveValue]) and decoded, `update` is null, and no state is created.
 * 
 *  nothing, reports one diagnostic and never throws: the agent chose the path. [Invariant] A stored
 *  string of more than 64,000 characters, and a path over the read bound, read as no value
 *  ([RenderScope.resolveValue]); for such a path `update` is null. An update whose encoded value is
 *  a string of more than 64,000 characters keeps the local value and writes nothing, with the
 *  diagnostic of that bound: written, it would read back as no value and empty the field.
 *  `@index`) keeps the local value and writes nothing, without a diagnostic; `update` is still
 *  non-null for it. [Invariant] The local state is keyed on the path and the stored element, never
 *  on [codec]: a codec built inline on each recomposition does not reset it.
 */
// [Invariant] An update the data model refuses ([DataModel.trySet]) keeps the local value, writes
// [Invariant] An update on a path [RenderScope.writeScoped] does not write (the empty path, `/`,
fun RenderScope.bindValue(element: JsonElement?, codec: TwoWayCodec<dev.fediim.anysdui.runtime.bindValue.T>): ValueBinding<dev.fediim.anysdui.runtime.bindValue.T>

/**
 * Generated renderers call this one: it names no JSON type, so a catalog module compiles without `kotlinx-serialization-json` on its classpath.
 */
fun RenderScope.bindValue(node: ComponentNode, prop: String, codec: TwoWayCodec<dev.fediim.anysdui.runtime.bindValue.T>): ValueBinding<dev.fediim.anysdui.runtime.bindValue.T>

/**
 * A refusal names the first error and the error count.
 * 
 *  both return it to be merged over the enclosing one. [Invariant] A theme whose only failing part
 *  is `motion` is returned without `motion`, with no refusal.
 */
// [Invariant] Never throws. [Invariant] `HOST_ONLY` refuses every theme; `MERGE` and `AGENT_WINS`
fun RenderScope.checkComponentTheme(theme: JsonObject): ComponentThemeCheck

// package dev.fediim.anysdui.runtime.codefirst
// [Invariant] [name] is a UAX #31 identifier and [schema] is the `catalog.json` entry for it.
interface CatalogComponent {
    val name: String
    val schema: JsonObject
    fun isReady(node: ComponentNode, scope: RenderScope): Boolean
    fun Render(node: ComponentNode, scope: RenderScope): Unit
}

/**
 * reflection. [Invariant] The document is the `catalog.json` shape only: no extension profile, no
 *  theme. Unlike a KSP catalog it is not a `ResourceResolver`. [Invariant] A node whose component is
 *  not declared draws as unknown and counts as ready. [Invariant] A non-empty [title] or
 *  [description] is the document's top-level `title` or `description`; a null or empty one adds no
 *  key and changes nothing else.
 * 
 *  @param functions function schemas carried into the document as given.
 *  @throws IllegalArgumentException when two [components] share a name (the message names it), or
 *    when a component name or a key of its schema's `properties` is not a UAX #31 identifier, so a
 *    hand-written [CatalogComponent] meets the same identifier rule as [CodeFirstComponent].
 */
// [Invariant] The same declarations give the same [document], byte for byte once printed; no
class CodeFirstCatalog : CatalogRenderer {
    val catalogId: String
    val supportedComponentNames: Set<String>
    val document: JsonObject
    fun registration(): CatalogRegistration<CatalogRenderer>
    override fun isReady(node: ComponentNode, scope: RenderScope): Boolean
    override fun Render(node: ComponentNode, scope: RenderScope): Unit
    constructor(catalogId: String, components: List<CatalogComponent>, functions: Map<String, JsonObject>, instructions: String?, title: String?, description: String?)
}

/**
 * `component` constant first, then [properties] in order) and `required` (`component` first, then
 *  the required properties in order). It injects no `weight`; declare one with
 *  [ComponentProperty.custom] when the component sits in a basic Row or Column.
 * 
 *  @param isReady asked before each [content] pass; false draws the surface's loading slot.
 *  @throws IllegalArgumentException when [name] is not an identifier, or two [properties] share a
 *    name (the message names it).
 */
// [Invariant] [schema] is the flat A2UI basic shape: `type`, `description`, `properties` (the
class CodeFirstComponent : CatalogComponent {
    val name: String
    val schema: JsonObject
    override fun isReady(node: ComponentNode, scope: RenderScope): Boolean
    override fun Render(node: ComponentNode, scope: RenderScope): Unit
    constructor(name: String, description: String, properties: List<ComponentProperty>, isReady: Function2<ComponentNode, RenderScope, Boolean>, content: @Composable Function2<ComponentNode, RenderScope, Unit>)
}

/**
 * for the discriminator. [Invariant] [schema] always holds [description] under `description`. Build
 *  one through the companion factories; each says which `RenderScope` accessor reads the value.
 * 
 *  @throws IllegalArgumentException when [name] is not an identifier or is `component`.
 */
// [Invariant] [name] is a UAX #31 identifier and is never `component`, which the document reserves
class ComponentProperty {
    val name: String
    val description: String
    val required: Boolean
    val schema: JsonObject
}

/**
 * carried. A `$ref` to one of its leaf `$defs` (such as the basic catalog's `#/$defs/Weight`) is
 *  replaced by that definition, the referring object's own keys winning. A `$ref` to any other
 *  `$def` (a non-leaf definition or `anyComponent`/`anyFunction`) is kept as written; the merged
 *  document carries none of the base `$defs`, so that reference dangles, and a base catalog that
 *  relies on such references is not supported.
 * 
 *  @throws IllegalArgumentException when [renderer] cannot render a listed component (the message
 *    names the first).
 */
// [Invariant] Entries keep their order. The base catalog's theme and extension profile are not
fun RcCatalog.componentsRenderedBy(renderer: CatalogRenderer): List<CatalogComponent>

// package dev.fediim.anysdui.runtime
/**
 * `collectIsHoveredAsState()`. [Invariant] On mobile touch targets (Android / iOS), returns a
 *  static `false` state with zero flow collection or coroutine overhead.
 */
// [Invariant] On desktop JVM and web targets, collects live hover state via
expect fun collectPlatformHoverAsState(interactionSource: MutableInteractionSource?): State<Boolean>

actual fun collectPlatformHoverAsState(interactionSource: MutableInteractionSource?): State<Boolean>

val color: Color

/**
 * truncated, on every target. [Invariant] Read in this order, alike on every target: an integer as
 *  kotlinx-serialization reads one (`"400"`, `" 400"`, `"0400"`, `"4e2"`), a text written as a JSON
 *  number (`"399.9"`), a weight name. Any other text throws: `"400."`, `"400f"`, `"0x190"`, and
 *  `"+400"` and digits that are not ASCII, which Kotlin's `toIntOrNull` read as 400. Throws
 *  [SduiDecodeException] on out-of-range or unrecognized weight values.
 */
// [Invariant] A number that is not an integer literal is rounded to a 32-bit float and then
fun decodeFontWeight(element: JsonElement?): FontWeight?

/**
 * present but malformed.
 */
// [Invariant] Returns null when [prop] is absent from [node]. Throws [SduiDecodeException] if
fun decodeFontWeight(node: ComponentNode, prop: String): FontWeight?

/**
 * JVM is DESKTOP (a JVM server or benchmark too), JS and Wasm are WEB.
 */
// [Invariant] Fixed by the compilation target, not the host OS: Android is ANDROID, iOS is IOS, the
expect fun detectedAnysduiPlatform(): AnysduiPlatform

actual fun detectedAnysduiPlatform(): AnysduiPlatform

/**
 * Shared so that AnySDUI's transport in another module writes a peer's text into diagnostics by the same rule. [Invariant] The failure response a handler's exception gets (`FunctionResult.Failure`) is cut by the same rule, so the agent reads back at most 512 characters of its own text, `…` after them, with replacement characters in place of controls.
 */
// [Invariant] The failure response a handler's exception gets (`FunctionResult.Failure`) is cut by
fun diagnosticText(text: String): String

/**
 * The size of [element] as compact JSON in UTF-8 bytes, the unit of
 *  [SurfaceHostLimits.maxDataModelBytes], counted without building the text: exactly the length of
 *  `element.toString().encodeToByteArray()` (kotlinx-serialization-json 1.11.0), except a lone
 *  surrogate, which counts 3 bytes (U+FFFD) on every target.
 * 
 *  Returns the exact size when it is at most [stopAbove], else some value above [stopAbove] and at
 *  most the exact size: the count stops at the first byte past the limit and reads no more of the
 *  tree. [Invariant] Iterative, with memory proportional to the depth, so a tree too deep to print
 *  is counted without overflowing the stack.
 */
fun encodedBytes(element: JsonElement, stopAbove: Long): Long

/**
 * then `Z`, in ASCII digits whatever the device locale; the number of fraction digits differs by
 *  target (none on iOS, three on Android, JS and Wasm, and zero, three, six or nine on the JVM).
 */
// [Invariant] On every target the value is `yyyy-MM-ddTHH:mm:ss`, an optional fraction of a second,
expect fun getCurrentIsoTimestamp(): String

actual fun getCurrentIsoTimestamp()

/**
 * (Android / iOS) per assumption `hovered-state-scope-desktop-web-215`.
 */
// [Invariant] Returns true on Desktop JVM and Web (JS / WasmJs); false on mobile touch targets
expect fun isPlatformHoverSupported(): Boolean

actual fun isPlatformHoverSupported()

/**
 * on; it never turns reduced motion off. [Invariant] Reads the host alone, never the theme, so it
 *  is right under a theme without `motion`. Outside a surface it reads the platform setting alone.
 */
// [Invariant] True when the surface's host sets [MotionPolicy.REDUCED] or the platform's setting is
// [Invariant] Registers one platform listener for as long as the caller is in the composition.
fun isReducedMotionRequested(): Boolean

/**
 * listener may call the setters and close its own handle; what it sets is delivered after the
 *  current call. A listener runs on whichever thread is delivering, which may not be the thread that
 *  made the change, and that thread keeps delivering while changes are pending. A listener that
 *  throws, `CancellationException` included, is reported by class name and the rest still run. An
 *  equal write delivers nothing. A metadata-only `updateComponents` delivers one call for the
 *  component and does not replace its [ComponentNode]. [Anti-Pattern] Blocking in a listener: it
 *  delays the delivery of every other writer's changes.
 */
// [Invariant] A change is delivered once, in write order, after the state's lock is released, so a
fun SurfaceState.onMetadataChanged(listener: Function2<String?, A2uiMetadata?, Unit>): AutoCloseable

/**
 * else, a boolean, a string or an object without a path, is [OpenMode.Literal].
 */
// [Invariant] Absent is [OpenMode.Local], a `{"@path"}` object is [OpenMode.Bound], and anything
fun openModeOf(open: JsonElement?): OpenMode

/**
 * as an action written on that node would. A host that cannot run it shows and opens nothing and
 *  reports one diagnostic.
 */
// [Invariant] Called only from a link's click listener, which the user's own input invokes.
// [Invariant] Resolves `openUrl` in the catalog [node] names (its `catalogId`), else the surface's,
fun RenderScope.openUrlFromLink(node: ComponentNode, destination: String): Unit

/**
 * The grammar is [parseHexArgbOrNull]'s.
 * 
 *  last; this does not.
 */
// [Invariant] The 8-digit form is alpha first: `#80FF0000` is half-transparent red. CSS puts alpha
// [Invariant] A correct-length value containing a non-hex character gives null, not an exception.
fun parseHexColorOrNull(hex: String): Color?

/**
 * nothing: the slot is not a template, its path is unreadable or over the read bound or not an
 *  array, the template is missing, a cycle, deeper than [SurfaceHost.MAX_NESTING_DEPTH], or the
 *  scope is a leaving copy.
 */
// [Invariant] Null for every case in which [RenderScope.RenderChildren] draws a placeholder or
fun RenderScope.rememberTemplateRows(node: ComponentNode, prop: String): TemplateRows?

// [Invariant] Returns null if the token cannot be resolved within 8 alias hops.
fun ThemeSpec.resolveColor(token: String, isDark: Boolean): Color?

// [Invariant] Returns null if the token is not declared in this specification.
fun ThemeSpec.resolveDimen(token: String): Dp?

// [Invariant] Returns null if the token is not declared in this specification.
fun ThemeSpec.resolveElevation(token: String): Dp?

/**
 * Start, Center or End, and any Space* value falls back to Start. With [spacing] 0 or less each
 *  value maps 1:1 to its `Arrangement`.
 */
// [Invariant] With [spacing] above 0 the result is `Arrangement.spacedBy(spacing.dp)` aligned
fun resolveHorizontalArrangement(arrangement: SduiHorizontalArrangement, spacing: Int): Arrangement.Horizontal

/**
 * radius that is negative or NaN is drawn as 0 and one above [MAX_LAYOUT_SIZE_DP] at that bound,
 *  never thrown on: `RoundedCornerShape` throws on such a corner while drawing. When `all` is set,
 *  the four corners are ignored.
 */
// [Invariant] Returns null if the token is not declared in this specification. [Invariant] A corner
fun ThemeSpec.resolveShape(token: String): Shape?

/**
 * never a theme key), or when the theme does not resolve it to a colour. [Invariant] Otherwise the
 *  theme's colour in [LocalThemeMode]; the mode is read only after a theme was found, so a
 *  composition without a theme never reads the platform's dark setting.
 */
// [Invariant] Null when there is no [LocalThemeSpec], when [token] starts with `#` (a literal is
fun resolveThemeColorOrNull(token: String): Color?

/**
 * `fontWeight` outside 1..1000 and a negative `lineHeight` are left out of the style, never thrown
 *  on.
 */
// [Invariant] Returns null if the token is not declared in this specification. [Invariant] A
fun ThemeSpec.resolveTypography(token: String): TextStyle?

/**
 * Center or Bottom, and any Space* value falls back to Top. With [spacing] 0 or less each value
 *  maps 1:1 to its `Arrangement`.
 */
// [Invariant] With [spacing] above 0 the result is `Arrangement.spacedBy(spacing.dp)` aligned Top,
fun resolveVerticalArrangement(arrangement: SduiVerticalArrangement, spacing: Int): Arrangement.Vertical

/**
 * animates its own state colours, so that a token resolves to the same colour as on one that does
 *  not.
 */
// [Invariant] Resolves as [animatedColor] does and returns the target at once. For a component that
fun RenderScope.resolvedColor(node: ComponentNode, prop: String, default: Color): Color

fun RenderScope.resolvedDp(node: ComponentNode, prop: String, default: Dp): Dp

fun RenderScope.resolvedFloat(node: ComponentNode, prop: String, default: Float): Float

// package dev.fediim.anysdui.runtime.search
/**
 * Implementations hold their index in memory and do no I/O. [Recipe] Shortlist for an on-device
 *  model
 * 
 *  ```
 *  val catalog = RcCatalog.fromJson(Json.parseToJsonElement(bundledCatalogText).jsonObject)
 *  val search: CatalogComponentSearch = LexicalComponentSearch(listOf(catalog))
 *  val shortlist = search.search("login form with email and password", catalog.catalogId)
 *  // prompt = the component index + the full detail of `shortlist` only
 *  ```
 */
interface CatalogComponentSearch {
    fun search(query: String, catalogId: String, limit: Int): List<String>
}

/**
 * Immutable; [vectors] is catalog id → component name → vector and is not copied. It computes no
 *  embedding: the query vector must come from the model that produced the stored ones, normalised
 *  the same way.
 */
class EmbeddingComponentSearch {
    fun search(queryVector: FloatArray, catalogId: String, limit: Int): List<String>
    constructor(vectors: Map<String, Map<String, FloatArray>>)
}

/**
 * Immutable and thread-safe; the index is built once, here. A component is found by its name (split
 *  on camel case, weighted 3), its `description` (2), and its property names and descriptions,
 *  `x-usage`, `x-invariants`, `x-antiPatterns` and the component named by `x-example` (1).
 *  Properties are read at the entry root and in `allOf` members; no `$ref` is followed. Words are
 *  compared lower-cased, without a final `s` and without common English words. A query is cut to
 *  [MAX_QUERY_CHARS] characters; a query word that names a UI archetype (`login`, `form`,
 *  `dashboard`, `media`, `navigation`, `settings`, `list`, `profile`, `checkout`, `search`) also
 *  searches for the kinds of component such a screen is made of. A component whose every name word
 *  is among the searched words ranks ahead of every other hit, so `text` finds `M3Text` however many
 *  other components mention text. Equal ranks keep catalog order. `IllegalArgumentException` at
 *  construction when two catalogs share a `catalogId`.
 */
class LexicalComponentSearch : CatalogComponentSearch {
    override fun search(query: String, catalogId: String, limit: Int): List<String>
    constructor(catalogs: List<RcCatalog>)
}

// package dev.fediim.anysdui.runtime
/**
 * leaves; a refused row draws the budget placeholder and the rows after it are still listed. At
 *  most [SurfaceHost.MAX_RENDERED_COMPONENTS] rows are listed.
 */
// [Invariant] A row takes its render-budget placement while composed and gives it back when it
fun LazyListScope.templateRows(rows: TemplateRows): Unit

fun SduiAlignment.toAlignment(): Alignment

fun SduiHorizontalAlignment.toHorizontalAlignment(): Alignment.Horizontal

/**
 * Guarantees `compositeRenderer.supportedCatalogIds == compositeValidator.supportedCatalogIds`.
 * 
 *  @throws IllegalArgumentException if [registrations] is empty.
 */
fun CatalogRegistration.Companion.toPair(registrations: List<CatalogRegistration<CatalogRenderer>>): Pair<CatalogRenderer, SduiValidator>

/**
 * @throws IllegalArgumentException if registrations list is empty.
 */
fun List<CatalogRegistration<CatalogRenderer>>.toPair(): Pair<CatalogRenderer, SduiValidator>

/**
 * Single element collapses directly to [CatalogRegistration.renderer]; multiple elements wrap in a
 *  [CompositeCatalogRenderer] preserving registration order.
 * 
 *  @throws IllegalArgumentException if [registrations] is empty.
 */
fun CatalogRegistration.Companion.toRenderer(registrations: List<CatalogRegistration<CatalogRenderer>>): CatalogRenderer

/**
 * @throws IllegalArgumentException if registrations list is empty.
 */
fun List<CatalogRegistration<CatalogRenderer>>.toRenderer(): CatalogRenderer

fun SduiTextAlign.toTextAlign(): TextAlign

fun SduiTextOverflow.toTextOverflow(): TextOverflow

fun SduiVerticalAlignment.toVerticalAlignment(): Alignment.Vertical

// [Invariant] Keeps the order and drops duplicates from the input.
fun toggledKeys(selected: List<String>, key: String): List<String>

/**
 * The error is, in order:
 *  1. `INVALID_FUNCTION_CALL` for the `functionCallId` of a `callRendererFunction` body whose id is
 *     a readable string;
 *  2. `VALIDATION_FAILED` for a fault in a `createSurface`, `updateComponents`, `updateDataModel` or
 *     `deleteSurface` body: its `surfaceId` is the body's string (or `""`) and its path is relative
 *     to the body (`/surfaceId`; `""` when the decoder names no field);
 *  3. `MALFORMED_FRAME` otherwise, attributed to the `functionCallId` of a stale top-level or
 *     `agentFunctionResponse` id, else to a `surfaceId` found in the frame, else to `"global"`.
 * 
 *  characters because it can repeat the peer's text; the `functionCallId` and `surfaceId` are the
 *  peer's correlation keys and go back whole, to the peer only. Never throws.
 */
// [Invariant] The message is the decoder's, cut by [echoedText] at [MAX_DIAGNOSTIC_ERROR_CHARS]
fun undecodableFrameError(text: String, failure: Throwable): A2uiError

/**
 * A [value] that is a member of an object argument the action wrote inline is evaluated inside the action's run (a binding is read from the published model; a call, local or routed to the agent, is awaited and counted in the run's step and function caps); any other value, such as a member of a bound object or of a call's result, is data and is written unchanged.
 * 
 *  the activation's surface is not one of this host's, when the action has no render scope, or when
 *  [value] evaluates to no value (a failed or stopped call). A relative path is under the action's
 *  template row and an absolute path names the data model's root. The scope's write rules and the
 *  data model's caps and `maxDataModelBytes` apply, so a refused write returns false. [Anti-Pattern]
 *  Calling it from a coroutine a handler left running: the activation stays with the child.
 */
// [Invariant] Returns false and writes nothing when the coroutine carries no [UserActivation], when
suspend fun SurfaceHost.writeFromAction(path: String, value: JsonElement): Boolean

```

## L3 — Guardrails
- [Anti-Pattern]: A new [theme] instance on every recomposition: each makes a new scope, so nothing
below is skipped.
- [Anti-Pattern]: A renderer that hands [Render] on to another renderer and keeps this default:
the gate of the renderer it wraps is lost. Hand this on too.
- [Anti-Pattern]: Do not call it inside a mutable snapshot other than the global one: messages
of other callers would be applied in that snapshot too, and this call's message may be
applied outside it. [Anti-Pattern] Do not apply a `deleteSurface` inside a mutable snapshot
of your own: the surface leaves the registry for other threads only when that snapshot is
applied, but its pending agent calls are failed now, so a call another thread starts in
between finds the surface and stays pending until its timeout (never, with a timeout of 0).
A host with [limits] judges them after the surface-id checks and before the rules below.
- [Anti-Pattern]: Do not read a pass as proof the fetched bytes came from an allowlisted host; the
redirect limitation in [ModelSourcePolicy] applies here unchanged. [Invariant] `validateTree`
stays within the bound the catalog validators keep: the delegate's errors followed by the guard's
own list at most 256, and one last error at `/components` counts the rest, including what the
delegate had already counted. [Recipe] see [ModelSourcePolicy]
- [Anti-Pattern]: Do not write to a [DataModel] from a snapshot write or apply observer that
runs during another write to it: the lock is not reentrant. [Invariant] On a throttled host a
global write publishes the agent's staged writes first, in the same lock section, so the
write lands over them. [Anti-Pattern] Do not write inside an explicit snapshot on a throttled
host and expect it to survive: a publication pending at that moment may replace it.
- [Anti-Pattern]: Passing `userActivated = true` for a lambda invoked from composition, an
effect, a timer or a load callback: it lets the agent open a confirmation prompt, or run a
local function, without a gesture. [Invariant] Arguments, `event.context` values and
`event.userMessage` are resolved when the action is invoked, by [ImperativeRun]: a call
routed to the agent in one of them is sent anew, never shared and never read from the cache,
and awaited. The `event.context` entries resolve in declared order, then the `userMessage`,
and the event is sent only after every one has settled; when one fails, one error is sent for
it and the event is not sent. An entry that breaks the reserved-key grammar is an
`EXPRESSION_ERROR` naming it. The action runs on the caller's thread until the first call
suspends it, and goes on from the thread that completes the call. [Invariant] An `event`
action is fire-and-forget: it carries the resolved `event.userMessage` (omitted when the
event declares none or it resolves to nothing) and is sent through the host's transport,
falling back to the surface's. Nothing awaits a reply; the agent answers with ordinary
messages such as `updateDataModel`. [Invariant] An `event` needs a name: with none (no `name`
key, `name: null`, a JSON-null or array action) or with a `userMessage` that resolves to
something other than a string or nothing, invoking the lambda sends no Action and sends the
agent one `INVALID_ACTION` for the surface, each time it is invoked (also when the
`userMessage` is a call the agent answered with such a value); building the lambda sends
nothing. A number or boolean name keeps its text. A `functionCall` action whose local handler
throws sends the agent one `EXECUTION_ERROR` for the surface; one whose call to the agent
failed sends one `EXPRESSION_ERROR` for it. [Invariant] Before it is sent, an `event` action
passes the interceptors installed with [WithActionInterceptor], innermost first, then the
host's [SurfaceHost.actionInterceptors] in list order; each receives the previous one's
result, and the first `null` sends nothing. An interceptor that throws sends nothing and is
reported once, except a `CancellationException`, which leaves the returned lambda unreported.
With none installed the built message is sent untouched. A `functionCall` action passes no
interceptor. [Invariant] From a leaving child's scope (RFC-0006 §6.5) it returns a lambda
that does nothing, whatever the action.
[metadata] is the dispatch metadata of an `event` action: a copy of it is the sent
`Action.metadata`, set before the interceptors run, so an interceptor may replace it. A
`functionCall` action ignores it. [Anti-Pattern] Passing a surface's [SurfaceState.metadata]:
it may hold the theme, which is not exempt here, and an invalid value throws, during
composition when called there. [Invariant] It is judged here, when `action` is called, as
[SurfaceState.setComponentMetadata] judges metadata: a fault throws and no lambda exists.
- [Anti-Pattern]: Rendering a child id held outside a slot [RenderChildren] reads (e.g. inside
an array of objects) with `renderer.Render` bypasses the cycle guard, the depth limit, the
render budget and the readiness gate (the child is rendered with its missing value), and
recurses on a cycle; call this instead. [Anti-Pattern] A loop over this function does not
stop at the budget and is not told of a refusal: each refused call draws its own placeholder.
Bound the loop, or keep the ids in a slot [RenderChildren] reads.

## L3 — Design Tokens
None.

## L3 — Recipes
### Untitled Recipe
```kotlin
scope.RenderErrorMessage(node, Modifier.padding(start = 16.dp, top = 4.dp))
```

### Untitled Recipe
```kotlin
val container = scope.animatedColor(node, "containerColor", Color.Unspecified)
```

