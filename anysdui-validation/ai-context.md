# Module Context: anysdui-validation
Catalog model, validators, evaluators, theme model.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
class dev.fediim.anysdui.validation.A2uiRegex — A compiled A2UI regex pattern: a boolean Thompson-NFA simulation with no recursion, no priority and no captures. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/RegexMatcher.kt:22-525)
enum dev.fediim.anysdui.validation.AgentThemeResult — What became of an agent's theme or mode call on a [FunctionHost]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/FunctionHost.kt:51-59)
class dev.fediim.anysdui.validation.AnysduiInternalApi — Marks a declaration that AnySDUI's own modules share with each other and that is not API for a host: it can change or disappear in any release without notice or a migration path. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/AnysduiInternalApi.kt:24)
class dev.fediim.anysdui.validation.BorderSpec — Border specification carrying stroke width in dp and optional color or brush styling. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:184)
interface dev.fediim.anysdui.validation.BrushSpec — Brush specification for solid colors, gradients, mesh gradients, built-in shader presets and custom shader source ([CustomShader]). (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:94-177)
enum dev.fediim.anysdui.validation.CallableFrom — Execution origin permissions for registered SDUI functions per A2UI v1.0. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/CallableFrom.kt:4-13)
interface dev.fediim.anysdui.validation.CanonicalEnvelope — The result of [canonicalComponentEnvelope]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ComponentEnvelope.kt:10-17)
interface dev.fediim.anysdui.validation.CatalogIdentity — What a [CatalogRegistration] reads of a renderer: which catalogs it serves. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/CatalogRegistration.kt:7-17)
class dev.fediim.anysdui.validation.CatalogRegistration — Binds a renderer [R] and a [CatalogValidator] for a single catalog so both sides hold the same catalogs. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/CatalogRegistration.kt:41-92)
interface dev.fediim.anysdui.validation.CatalogResolution — Outcome of [resolveCatalog]: the catalog an item resolves to, or why it resolves to none. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/CompositeCatalogValidator.kt:372-382)
class dev.fediim.anysdui.validation.CatalogValidator — Validates component nodes and trees against a design system catalog schema. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/CatalogValidator.kt:69-746)
class dev.fediim.anysdui.validation.CheckResult — Result of one check rule: the Kotlin form of the A2UI v1.0 `ValidationResult`. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ChecksEvaluator.kt:21)
interface dev.fediim.anysdui.validation.CheckScope — What [ChecksEvaluator] asks of the place a check is evaluated in: values, agent answers and the text bound. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/CheckScope.kt:15-51)
enum dev.fediim.anysdui.validation.CheckSeverity — Severity of a failing [CheckResult]; the wire value is the lower-case name. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ChecksEvaluator.kt:43-47)
object dev.fediim.anysdui.validation.ChecksEvaluator — Evaluates standard A2UI v1.0 `Checkable.checks` items against a component node and surface data model. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ChecksEvaluator.kt:83-626)
interface dev.fediim.anysdui.validation.ColorSpec — A colour carried by [ModifierOp.Background] and [ModifierOp.Border], in the two forms the catalog admits. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:18-34)
class dev.fediim.anysdui.validation.ColorToken — Design token representing a color role, supporting light/dark mode pairs or aliasing. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:61)
object dev.fediim.anysdui.validation.ComponentIntegrity — Ingress integrity rules [SurfaceHost] applies to `createSurface`, `updateComponents` and `updateDataModel`. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ComponentIntegrity.kt:34-355)
class dev.fediim.anysdui.validation.ComponentNode — Represents an SDUI component node within the UI tree. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ComponentNode.kt:13-20)
class dev.fediim.anysdui.validation.ComponentOverrideSpec — Component-level styling overrides declared in a [ThemeSpec]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:154)
class dev.fediim.anysdui.validation.ComponentStyleSpec — Styling specification for a component, defining modifier operations and property overrides. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:141)
class dev.fediim.anysdui.validation.CompositeCatalogValidator — Aggregates multiple [CatalogValidator] instances to validate mixed-catalog component trees at ingress. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/CompositeCatalogValidator.kt:39-368)
interface dev.fediim.anysdui.validation.DelegatingValidator — [SduiValidator] wrapping a live [current] delegate so outer wrappers such as [ModelSourceGuard] unwrap to the latest inner validator when validating trees. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/SduiValidator.kt:177-180)
interface dev.fediim.anysdui.validation.DimenSpec — Dimension specification in dp literal or design token string. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:196-202)
class dev.fediim.anysdui.validation.DimenToken — Design token representing a dimension or spacing distance in dp. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:98)
class dev.fediim.anysdui.validation.EffectiveComponentNode — Resolved [ComponentNode] containing merged component defaults, variant styling, state layers, and node overrides. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ComponentNode.kt:29)
interface dev.fediim.anysdui.validation.ElevationSpec — Shadow elevation depth specification in dp or design token. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:75-85)
class dev.fediim.anysdui.validation.ElevationToken — Design token representing an elevation depth in dp. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:104)
class dev.fediim.anysdui.validation.EvalContext — What an evaluation reads: data-model paths, resolved against the caller's scope, and the loop index of the enclosing `ChildList` template, if any. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/EvalContext.kt:11)
class dev.fediim.anysdui.validation.EvaluationFailure — A failure that stops the whole top-level evaluation; [message] repeats no data value. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/EvalContext.kt:81)
enum dev.fediim.anysdui.validation.EvaluationFailureKind — Why an evaluation stopped on a rule of the function it ran, as upstream's error categories. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/EvalContext.kt:71-77)
object dev.fediim.anysdui.validation.ExpressionEvaluator — Evaluates A2UI dynamic values synchronously, so it is safe inside composition: literals, `{@path}` bindings and `{@call, args}` function calls, with call arguments evaluated recursively. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ExpressionEvaluator.kt:50-493)
interface dev.fediim.anysdui.validation.ExpressionFunction — A synchronous function callable from a dynamic value; [args] are already evaluated. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ExpressionFunctions.kt:13-15)
object dev.fediim.anysdui.validation.ExpressionFunctions — The renderer-side functions [ExpressionEvaluator] can call: the check functions `required`, `regex`, `length`, `numeric` and `email`, `and`, `or`, `not`, `openUrl`, the `@index` system function, and the four formatting functions. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ExpressionFunctions.kt:50-234)
class dev.fediim.anysdui.validation.ExpressionParseException — A template that does not parse; the message carries upstream's wording, e.g. "Unclosed interpolation". (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ExpressionTemplateParser.kt:27)
interface dev.fediim.anysdui.validation.ExpressionPart — One parsed part of an A2UI expression template: a literal, a data-model binding, or a function call. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ExpressionTemplateParser.kt:14-21)
object dev.fediim.anysdui.validation.ExpressionTemplateParser — Parses A2UI v1.0 `formatString` templates (`${expression}`) into [ExpressionPart]s, as upstream's `core/expressions.yaml` defines them. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ExpressionTemplateParser.kt:55-340)
interface dev.fediim.anysdui.validation.FunctionHost — What the functions of [FunctionRegistry.default] ask of a host: its theme policy, its 3D cameras, and the three things they do to it. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/FunctionHost.kt:12-48)
class dev.fediim.anysdui.validation.FunctionRegistry — Registry of renderer-side functions: an agent runs them through `callRendererFunction` messages, and a component action's `functionCall` runs one when the action is a user activation. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/FunctionRegistry.kt:54-426)
const dev.fediim.anysdui.validation.MAX_CHECK_NUMBER_CHARS — The longest text, in characters, read as a check's bound or `numeric` value; longer text is no number at ingress and at evaluation, so no evaluation scans unbounded text. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ValidationLimits.kt:109)
const dev.fediim.anysdui.validation.MAX_COMPONENT_NESTING_DEPTH — Deepest JSON nesting counted from the message (the message is level 1, a component level 4) and the most levels a chain of component references (any value naming another component) runs below the root that a surface accepts, on every host: 50 levels is a chain of 51 components. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ValidationLimits.kt:14)
const dev.fediim.anysdui.validation.MAX_ECHOED_CYCLE_IDS — Maximum number of a reference cycle's path ids listed in its diagnostic; the rest are counted. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ValidationLimits.kt:19)
const dev.fediim.anysdui.validation.MAX_ECHOED_ID_LENGTH — Longest agent-supplied id echoed into an error or diagnostic message; longer ids are cut and end in `…`. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/SduiDiagnostics.kt:99)
const dev.fediim.anysdui.validation.MAX_JSON_DEPTH — Most JSON arrays and objects open at once in a frame the transports decode. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/JsonDepthGuard.kt:15)
const dev.fediim.anysdui.validation.MAX_MESH_PATCHES — The most patches a `meshGradient` brush has along one axis, so `rows` and `columns` lie in `1..MAX_MESH_PATCHES` and a mesh has at most `(MAX_MESH_PATCHES + 1)` squared vertices. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/MeshGradientDecoding.kt:16)
const dev.fediim.anysdui.validation.MAX_SHADER_SOURCE_LENGTH — Most UTF-16 characters of custom shader source a `shader` brush may carry. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ValidationLimits.kt:22)
const dev.fediim.anysdui.validation.MAX_SHADER_UNIFORMS — Most uniforms (floats and colours together) a custom shader brush may carry. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ValidationLimits.kt:25)
interface dev.fediim.anysdui.validation.Model3dCameraController — Imperative camera controller for a mounted 3D model viewport. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/Model3dCameraController.kt:12-30)
class dev.fediim.anysdui.validation.ModelSourceGuard — Ingress guard applying a [ModelSourcePolicy] to model nodes, over any other validation. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModelSourceGuard.kt:39-237)
class dev.fediim.anysdui.validation.ModelSourcePolicy — Origin, size and concurrency controls for agent-supplied 3D model sources. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModelSourcePolicy.kt:36)
interface dev.fediim.anysdui.validation.ModelSourceVerdict — Outcome of checking one agent-supplied model URL against a [ModelSourcePolicy]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModelSourcePolicy.kt:7-17)
interface dev.fediim.anysdui.validation.ModifierOp — One decoded entry of a `ModifierOps` array, mirroring the ops the renderer applies. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:236-473)
enum dev.fediim.anysdui.validation.ModifierOrder — How a theme orders the modifier layers of one component when it resolves a node's chain (RFC-0002 section 5.3): the theme's defaults, the active variant, the active states and the node's own ops. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOrder.kt:9-31)
class dev.fediim.anysdui.validation.MotionComponentSpec — The motion of one component type: [transition] for a state change, [states] per state that overrides it, and [enter] and [exit] for children. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeMotion.kt:145)
class dev.fediim.anysdui.validation.MotionDurationToken — A duration in whole milliseconds, or an alias to another duration token via [ref]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeMotion.kt:119)
class dev.fediim.anysdui.validation.MotionEasingToken — A cubic-Bezier easing as `[x1, y1, x2, y2]`, or an alias to another easing token via [ref]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeMotion.kt:122)
class dev.fediim.anysdui.validation.MotionEnterExit — The enter or exit of a child: 1 to 3 distinct [presets] played with [transition]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeMotion.kt:158)
interface dev.fediim.anysdui.validation.MotionPreset — A closed set of enter and exit presets (RFC-0006 §6.5). (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeMotion.kt:161-173)
class dev.fediim.anysdui.validation.MotionSpringToken — A spring (Compose `spring()` parameters), or an alias to another spring token via [ref]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeMotion.kt:125)
class dev.fediim.anysdui.validation.MotionTransition — A transition spec that names tokens: [duration] with an optional [easing], or [spring] alone. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeMotion.kt:135)
interface dev.fediim.anysdui.validation.RegexCaptureOutcome — The result of [captureFirstMatch]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/RegexCapture.kt:5-20)
enum dev.fediim.anysdui.validation.RegexRejection — Why [SafeRegex.compile] refused a pattern. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/SafeRegex.kt:8-29)
class dev.fediim.anysdui.validation.RegexStepBudget — A token bucket of regex matching steps for one host: every `regex` check and `regex` call on its surfaces spends the steps its run takes (plus the cost of building its program), the bucket refills with time at [stepsPerSecond] up to [burst], and a run that would need more than what is left is… (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/RegexStepBudget.kt:31-116)
class dev.fediim.anysdui.validation.RegisteredFunction — Metadata and invocation handler for a registered SDUI function. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/FunctionRegistry.kt:32)
object dev.fediim.anysdui.validation.SafeRegex — The A2UI regex dialect and its static safety check (spec "The `regex` function"), implemented without the platform regex engine: [compile] parses the pattern, applies the safety rules and returns a matcher whose cost is bounded by the pattern's program weight. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/SafeRegex.kt:44-239)
class dev.fediim.anysdui.validation.SduiDecodeException — Signals that an SDUI property value or theme reference token failed decoding. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/SduiDecodeException.kt:9)
object dev.fediim.anysdui.validation.SduiDiagnostics — Sink for non-fatal renderer diagnostics, such as a theme token that could not be resolved. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/SduiDiagnostics.kt:19-93)
interface dev.fediim.anysdui.validation.SduiFunctionHandler — Functional handler for executing an SDUI function invocation on a host of type [H]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/FunctionRegistry.kt:16-21)
interface dev.fediim.anysdui.validation.SduiValidator — Inspects SDUI component nodes and trees against catalog schemas during ingress. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/SduiValidator.kt:83-170)
object dev.fediim.anysdui.validation.ShaderPresets — The built-in shader presets a `shader` brush can name, with the uniforms and ranges each accepts. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ShaderPresets.kt:23-64)
class dev.fediim.anysdui.validation.ShaderUniform — One tunable number of a shader preset. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ShaderPresets.kt:9)
interface dev.fediim.anysdui.validation.ShapeSpec — Geometric shape specification for border, clip, shadow, and background modifiers. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:42-67)
class dev.fediim.anysdui.validation.ShapeToken — Design token representing a shape definition (uniform radius, individual corners, or alias). (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:88)
enum dev.fediim.anysdui.validation.SlideDirection — Where a `slide` preset moves from (enter) or to (exit). (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeMotion.kt:176-187)
class dev.fediim.anysdui.validation.StateLayers — Opacity multipliers for interactive state layers conforming to Material 3 baseline tokens. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:110)
class dev.fediim.anysdui.validation.TemplatedExpression — Marks [function] as taking [templateArgs]: arguments whose sent value is a string literal are interpolated by [ExpressionEvaluator] at the raw call site before [function] runs. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ExpressionFunctions.kt:23-27)
class dev.fediim.anysdui.validation.TextStyleSpec — Text style specification carrying an optional base typography token and font/styling overrides. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:209)
class dev.fediim.anysdui.validation.ThemeCheck — The verdict of [checkThemeSpec]: all [errors], the [theme] that may apply, and whether only its `motion` was refused. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/CatalogValidator.kt:819)
enum dev.fediim.anysdui.validation.ThemeMode — Display mode for runtime theme token resolution. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:14-29)
class dev.fediim.anysdui.validation.ThemeMotion — Motion tokens and per-component transitions of a theme; `ThemeSpec.motion` (RFC-0006 MD-1). (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeMotion.kt:23)
enum dev.fediim.anysdui.validation.ThemePolicy — Precedence policy governing how agent-supplied themes interact with the host theme: the `createSurface` theme and the agent-callable `setTheme` and `setThemeMode`. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:36-54)
class dev.fediim.anysdui.validation.ThemeSpec — Runtime specification of design tokens, theme mode, and component styling overrides. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:216)
class dev.fediim.anysdui.validation.TypographyToken — Design token representing a typography scale entry or alias. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:73)
enum dev.fediim.anysdui.validation.UrlHandOffResult — What became of a link offered through [FunctionHost.offerUrlHandOff]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/FunctionHost.kt:62-71)
class dev.fediim.anysdui.validation.ValidationConfig — Graph rules one `SurfaceHost.apply` call may relax. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/SduiValidator.kt:40)
enum dev.fediim.anysdui.validation.ValidationMode — Strategy determining how validation failures are handled during component ingress. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/SduiValidator.kt:10-26)
class dev.fediim.anysdui.validation.ValidationResult — Result of validating a component tree against a design system catalog schema. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/SduiValidator.kt:57)
class dev.fediim.anysdui.validation.XrOffsetDp — 3D spatial translation offset in density-independent pixels relative to the subspace origin (RFC-0013 §3). (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/XrPanelSpec.kt:46)
class dev.fediim.anysdui.validation.XrPanelSpec — Initial spatial panel configuration for an XR surface carried in `createSurface.metadata.extensions.anysdui_xr_panel` (RFC-0013 §3). (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/XrPanelSpec.kt:59)
enum dev.fediim.anysdui.validation.XrPassthroughPolicy — Passthrough display policy for spatial rendering in full space (RFC-0013 §3). (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/XrPanelSpec.kt:34-38)
fun dev.fediim.anysdui.validation.appendTreeErrors — [listed] followed by [more], listing at most the validators' bound of 256 errors and ending in one error that counts everything not listed, including what [listed] had already counted (a last error a catalog validator wrote). (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/SduiValidator.kt:192-202)
fun dev.fediim.anysdui.validation.canonicalComponentEnvelope — Moves the legacy bare envelope keys (`catalogId`, `metadata`, `accessibility`, `checks`) of [component] to their `@` keys, so every later reader sees only the `@` form. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ComponentEnvelope.kt:39-62)
fun dev.fediim.anysdui.validation.captureFirstMatch — The capture groups of the first match of a pattern in [value], in the A2UI regex dialect. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/RegexCapture.kt:34-75)
const dev.fediim.anysdui.validation.catalog.BASIC_CATALOG_ID (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/TypedBasicCatalog.kt:7)
object dev.fediim.anysdui.validation.catalog.BASIC_COMPONENTS — The 18 components in upstream's order, which is the order of `anyComponent`. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/BasicCatalogComponents.kt:65)
object dev.fediim.anysdui.validation.catalog.BASIC_FUNCTIONS — The 14 functions in upstream's order, which is the order of `anyFunction`. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/BasicCatalogFunctions.kt:117)
class dev.fediim.anysdui.validation.catalog.CatalogMeta — The parts of a catalog document that are not component or function shapes: the keys are component and function names. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/CatalogSchemaModel.kt:126)
enum dev.fediim.anysdui.validation.catalog.Closure — What closes an object schema against keys it does not declare. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/CatalogSchemaModel.kt:11-18)
class dev.fediim.anysdui.validation.catalog.ComponentDecl — A component's own properties; the serializer adds [COMPONENT_COMMON] and the `component` constant. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/CatalogSchemaModel.kt:107)
class dev.fediim.anysdui.validation.catalog.ComponentOntology — Semantic ontology, containment bounds, and parameter scope metadata parsed from a component's schema. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/ComponentOntology.kt:21)
class dev.fediim.anysdui.validation.catalog.FunctionDecl — A catalog function, declared by its flat arguments. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/CatalogSchemaModel.kt:110)
class dev.fediim.anysdui.validation.catalog.FunctionInfo — What a function entry carries besides its arguments; [atLeastOneOf] names arguments. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/CatalogSchemaModel.kt:114)
class dev.fediim.anysdui.validation.catalog.Property — One named property; [required] ones are listed in declaration order. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/CatalogSchemaModel.kt:83)
class dev.fediim.anysdui.validation.catalog.RcCatalog — A v1.0 catalog definition document as loaded: its identity plus the raw schema of every component and function. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/RcCatalog.kt:43)
class dev.fediim.anysdui.validation.catalog.RcCatalogException — The refusal [RcCatalog.fromJson] and [RcCatalog.derive] raise; its message echoes at most one name, cut and made safe to log. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/RcCatalog.kt:18)
class dev.fediim.anysdui.validation.catalog.RcCatalogMetadataException — A refused component-metadata envelope: a non-object `metadata` or `extensions`, or a bad key. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/RcCatalog.kt:21)
interface dev.fediim.anysdui.validation.catalog.SchemaType — The JSON Schema shapes a catalog declaration can use; [catalogSchema] is the only place they become JSON. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/CatalogSchemaModel.kt:25-79)
class dev.fediim.anysdui.validation.catalog.TypeDef — A shared definition, emitted under `$defs` only when something reachable refers to it. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/CatalogSchemaModel.kt:97)
object dev.fediim.anysdui.validation.catalog.TypedBasicCatalog — The A2UI v1.0 basic catalog as typed declarations ([BASIC_COMPONENTS], [BASIC_FUNCTIONS]). (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/TypedBasicCatalog.kt:19-23)
fun dev.fediim.anysdui.validation.catalog.catalogSchema — Serializes typed declarations to a catalog validation schema in the form upstream's `Catalog.validation_schema` emits. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/CatalogSchemaModel.kt:144-313)
fun dev.fediim.anysdui.validation.catalog.collectModifierRequiredScopes — Collects modifier-op name to required composition scope sets from `$defs`, external [extensionTypes], and component `$defs` `ModifierOps` schemas. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/ComponentOntology.kt:253-297)
fun dev.fediim.anysdui.validation.catalog.isUax31Identifier — Whether [name] is a UAX #31 identifier (`_` or `XID_Start`, then `XID_Continue*`) after one leading `@` is dropped, judged by code point: a surrogate pair is one character. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/Uax31Identifier.kt:17-30)
object dev.fediim.anysdui.validation.catalog.publishedCommonTypes — The v1.0 `common_types.json` at the pin, as a document: [publishedCommonDefs] under `$defs` and nothing else. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/catalog/CommonTypesDefs.kt:27-29)
fun dev.fediim.anysdui.validation.checkBoundOrNull — The bound [primitive] holds for a `length` or `numeric` check, read by one grammar on every target: a JSON number, or text that is written as one (an optional minus, digits with no leading zero, an optional fraction, an optional exponent with an optional sign). (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ValidationLimits.kt:121-126)
fun dev.fediim.anysdui.validation.checkThemeSpec — Validates a theme as [validateThemeSpec] does, but in two scopes (RFC-0006 MD-7): the theme without `motion`, and `motion` alone. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/CatalogValidator.kt:836-851)
fun dev.fediim.anysdui.validation.componentCatalogId — The catalog id [this] component names: its string `@catalogId`, else its string bare `catalogId`, else null. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ComponentEnvelope.kt:69-70)
fun dev.fediim.anysdui.validation.componentIdOf — The id the runtime stores [component] under: the content of its `id` entry when that is any JSON primitive. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ComponentId.kt:18)
fun dev.fediim.anysdui.validation.decimalOrNull — The number this primitive holds, by [decimalOrNull] on its text, whether the payload quoted it or not: a JSON string is a number only when its text is written as one, and so is an unquoted token, which kotlinx-serialization keeps as a literal even when it is no JSON number (`+8`, `010`, `8f`). (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ValidationLimits.kt:103)
fun dev.fediim.anysdui.validation.decimalOrNull — The number [text] holds when it is written as a JSON number (an optional minus, digits with no leading zero, an optional fraction, an optional exponent with an optional sign), else null: `8` is 8, and `8f`, `0x10`, ` 8`, `+8`, `.5`, `NaN` and the empty text are null, on every target. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ValidationLimits.kt:94)
fun dev.fediim.anysdui.validation.decodeBorderSpec — Decodes border specifications with required width in dp and optional color or brush styling. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:886-898)
fun dev.fediim.anysdui.validation.decodeBorderSpec — Decodes border specification at [prop] on [node]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:906-907)
fun dev.fediim.anysdui.validation.decodeBrushSpec — Decodes brush specifications for solid colors, linear, radial, and sweep gradients, mesh gradients, shader presets and custom shader source. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:794-831)
fun dev.fediim.anysdui.validation.decodeBrushSpec — Decodes brush specification at [prop] on [node]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:985-986)
fun dev.fediim.anysdui.validation.decodeColorSpec — Decodes color specifications from reference objects or hex/token string primitives. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:670-689)
fun dev.fediim.anysdui.validation.decodeComponentOverrideSpec — Pure decoder parsing a component-level override specification. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:466-482)
fun dev.fediim.anysdui.validation.decodeComponentStyleSpec — Pure decoder parsing a style specification block (modifier ops and properties). (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:489-506)
fun dev.fediim.anysdui.validation.decodeDimenSpec — Decodes dimension specifications from a numeric dp literal or typed token object `{"type":"dimen","value":…}`. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:841-869)
fun dev.fediim.anysdui.validation.decodeDimenSpec — Decodes dimension specification at [prop] on [node]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:877-878)
fun dev.fediim.anysdui.validation.decodeElevationSpec — Decodes shadow elevation specifications from numeric dp literals or typed token objects. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:758-784)
fun dev.fediim.anysdui.validation.decodeElevationSpec — Decodes elevation specification at [prop] on [node]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:994-995)
fun dev.fediim.anysdui.validation.decodeModifierOps — Decodes a `ModifierOps` value into ops that can be applied without failing. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:491-509)
fun dev.fediim.anysdui.validation.decodeModifierOps — Decodes the `ModifierOps` value stored at [prop] on [node]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:518)
fun dev.fediim.anysdui.validation.decodeShapeSpec — Decodes geometric shape specifications from token objects, primitives, or rounded-corner definitions. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:713-749)
fun dev.fediim.anysdui.validation.decodeShapeSpec — Decodes shape specification at [prop] on [node]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:976-977)
fun dev.fediim.anysdui.validation.decodeTextStyleSpec — Decodes text style specifications carrying base typography token and font/styling overrides. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:921-959)
fun dev.fediim.anysdui.validation.decodeTextStyleSpec — Decodes text style specification at [prop] on [node]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:967-968)
fun dev.fediim.anysdui.validation.decodeThemeSpec — Pure decoder parsing an incoming JSON element into a strongly-typed [ThemeSpec]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:396-458)
fun dev.fediim.anysdui.validation.decodeXrPanelSpec — Decodes a validated [panelObj] into an [XrPanelSpec]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/XrPanelSpec.kt:260-297)
fun dev.fediim.anysdui.validation.echoedId — Returns [id] through [echoedText] at [MAX_ECHOED_ID_LENGTH] characters, so an agent-supplied id cannot forge or hide text in a log. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/SduiDiagnostics.kt:116)
fun dev.fediim.anysdui.validation.echoedText — Returns [text] cut to at most [maxChars] characters plus `…`, with each of the following replaced by U+FFFD so an agent-supplied text cannot forge or hide text in a log: C0 and C1 controls, U+2028 and U+2029, every BMP format character (bidirectional controls, zero-width characters, the byte-order… (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/SduiDiagnostics.kt:129-148)
fun dev.fediim.anysdui.validation.encodeComponentOverrideSpec — Pure encoder serializing a component-level override specification into a JSON object. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:603-625)
fun dev.fediim.anysdui.validation.encodeComponentStyleSpec — Pure encoder serializing a component style specification into a JSON object. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:632-641)
fun dev.fediim.anysdui.validation.encodeThemeSpec — Pure encoder serializing a strongly-typed [ThemeSpec] into an RFC-0002 compliant JSON object. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:514-596)
fun dev.fediim.anysdui.validation.exceedsJsonDepth — Whether [text] has more than [maxDepth] JSON arrays and objects open at once, counting `[` and `{` outside strings. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/JsonDepthGuard.kt:29-49)
fun dev.fediim.anysdui.validation.exceedsJsonDepth — Whether the decoded [root] has more than [maxDepth] arrays and objects nested, [root] itself counting as the first: the same count [exceedsJsonDepth] makes on the text. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/JsonDepthGuard.kt:59-75)
fun dev.fediim.anysdui.validation.hasComponentCatalogId — True when [this] component carries `@catalogId` or the bare `catalogId`, whatever the value. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ComponentEnvelope.kt:79)
fun dev.fediim.anysdui.validation.isComponentIdentifier — True when [id] is a component id a STRICT [SurfaceHost] accepts: a UAX #31 identifier (`_` or an XID_Start character first, then XID_Continue characters). (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ComponentIntegrity.kt:362)
fun dev.fediim.anysdui.validation.isUsableWeight — Whether the renderer applies [weight]: finite and above zero. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ValidationLimits.kt:39-42)
fun dev.fediim.anysdui.validation.isZeroWeight — Whether [weight] is zero once judged as a 32-bit float, as [isUsableWeight] judges it: `0`, `-0` and any value that narrows to a zero float (`1e-50`, `-1e-50`). (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ValidationLimits.kt:49)
fun dev.fediim.anysdui.validation.parseHexArgbOrNull — The ARGB value of a `#RRGGBB` or `#AARRGGBB` literal, or null for anything else; never throws. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/HexColor.kt:14-20)
fun dev.fediim.anysdui.validation.resolveCatalog — Resolves an item's catalog per RFC-0004 A.4: [explicit] (the item's `catalogId`) wins, else [surfaceDefault]; only ids in [held] resolve, and there is no fallback. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/CompositeCatalogValidator.kt:397)
fun dev.fediim.anysdui.validation.resolveStateLayerBackgroundOp — Resolves a `stateLayer` sugar declaration in a state styling block to a synthetic `ModifierOp.Background` JSON payload. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ThemeSpec.kt:168-199)
fun dev.fediim.anysdui.validation.scaledAlpha — [argb] with its alpha multiplied by [factor], red, green and blue kept. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ModifierOps.kt:702-705)
fun dev.fediim.anysdui.validation.strictGraphErrors — The graph errors a STRICT [SurfaceHost] holding [validator] emits for [candidate], the surface's components overlaid with the message's: a reference chain past [MAX_COMPONENT_NESTING_DEPTH], a self-reference, a cycle, a dangling child, and each of [messageIds] not reachable from [rootId]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ComponentIntegrity.kt:388)
fun dev.fediim.anysdui.validation.strictMessageErrors — The errors a STRICT [SurfaceHost] emits from [components] alone, before it looks at the surface: JSON nested past [MAX_COMPONENT_NESTING_DEPTH] levels counted from the message, an id carried twice, an id that fails [isComponentIdentifier]. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/ComponentIntegrity.kt:370)
fun dev.fediim.anysdui.validation.toValidator — Derives the effective [SduiValidator] from this ordered registration list. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/CatalogRegistration.kt:100)
fun dev.fediim.anysdui.validation.urlHandOffHost — The lower-case `host` or `host:port` of a URL `openUrl` may hand off, or null for any other text. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/UrlHandOffHost.kt:20-60)
fun dev.fediim.anysdui.validation.validateThemeSpec — Validates a ThemeSpec JSON object against RFC-0002 §5.2, §5.3, and §6 security invariants. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/CatalogValidator.kt:805)
fun dev.fediim.anysdui.validation.validateTreeWithRegexBudget — Validates [components] as [SduiValidator.validateTree] does, with the leaf `pattern` work of the message also drawn from [regexBudget], a host's bucket. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/CatalogValidator.kt:757)
fun dev.fediim.anysdui.validation.validateXrPanelSpec — Validates an `anysdui_xr_panel` object from `createSurface.metadata.extensions`. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/XrPanelSpec.kt:85-252)
class dev.fediim.anysdui.validation.validation.FunctionDefinition — A catalog `functions` entry: its declared [returnType], the JSON Schema of its `args`, and who may call it. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/validation/FunctionCallValidation.kt:37)
const dev.fediim.anysdui.validation.validation.MAX_ERROR_PATH_CHARS — Most characters of an error path kept before the cut: the classifier's walk bound. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/validation/ErrorPaths.kt:10)
fun dev.fediim.anysdui.validation.validation.cutPath — The first [MAX_ERROR_PATH_CHARS] characters of [path] and `…` when it is longer, never ending the kept part on the first half of a surrogate pair or on the `~` that opens an escape. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/validation/ErrorPaths.kt:47-53)
fun dev.fediim.anysdui.validation.validation.validateComponentMetadata — Appends the errors of a component's `metadata` [value] found at [path]: an object whose only key is `extensions`, an object whose keys are UAX #31 identifiers, none starting with `@`. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/validation/ComponentPropertyValidation.kt:767-788)
fun dev.fediim.anysdui.validation.validation.validateMetadataExtensionKeys — Appends one error per key of a `metadata.extensions` object [extensions], found at [path], that is not a UAX #31 identifier or starts with `@`. (anysdui-validation/src/commonMain/kotlin/dev/fediim/anysdui/validation/validation/ComponentPropertyValidation.kt:799-829)

## L2 — Signatures & Contracts
```kotlin
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.SduiState
import kotlin.enums.EnumEntries
import kotlin.time.Duration
import kotlin.time.TimeSource
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// package dev.fediim.anysdui.validation
/**
 * position and the setup one step per instruction and per lookahead table entry, so about 50.4
 *  million steps at the caps ([SafeRegex.MAX_PROGRAM_WEIGHT] and [SafeRegex.MAX_INPUT_CODE_POINTS]),
 *  under [SafeRegex.MAX_STEPS], which is a backstop a run with a bucket never reaches. Building the
 *  programs is charged apart ([buildVisits]). All per-run state is local, so one instance may be
 *  used by several threads. [Invariant] The programs are built on the first match, not when the
 *  pattern is checked, so a pattern that is only checked (ingress) costs time and memory
 *  proportional to its length. A built program has at most as many instructions as the weight
 *  [SafeRegex] bounded. [Anti-Pattern] Constructing one directly: obtain it from
 *  [SafeRegex.compile], which applies the dialect and the safety check.
 */
// [Invariant] A run's steps are at most [stepBound]: the passes take at most the weight per
class A2uiRegex {
    fun containsMatchIn(input: String): Boolean
}

enum AgentThemeResult : Enum<AgentThemeResult> {
    val entries: EnumEntries<AgentThemeResult>
}

/**
 * The modules of this repository that use a marked declaration opt in for the whole module in their
 *  build files. [Anti-Pattern] Do not opt in from a host application or a catalog of your own:
 *  nothing marked is kept stable.
 */
annotation class AnysduiInternalApi : Annotation {
    constructor()
}

// [Invariant] width is non-negative dp. Requires at least one of [color] or [brush] to be non-null.
data class BorderSpec {
    val width: Float
    val color: ColorSpec?
    val brush: BrushSpec?
}

/**
 * `0.0..1.0`.
 */
// [Invariant] Gradient color stops, when present, must match colors count and have values in
sealed interface BrushSpec {
}

enum CallableFrom : Enum<CallableFrom> {
    val entries: EnumEntries<CallableFrom>
}

sealed interface CanonicalEnvelope {
}

/**
 * The runtime's `CatalogRenderer` is one; a host that validates without drawing can register any other.
 */
interface CatalogIdentity {
    val catalogId: String
    val supportedCatalogIds: List<String>
}

/**
 * An ordered list of [CatalogRegistration] instances is the single source of truth for the catalogs
 *  a host validates and renders, making divergence unrepresentable. Both composites resolve each
 *  node by `catalogId` (RFC-0004 A.4), so the order no longer decides which catalog serves a name;
 *  [checkPrecedence] still requires the two id lists to match. [Invariant] renderer.catalogId ==
 *  validator.catalogId. [Anti-Pattern] Do not instantiate CompositeCatalogRenderer and
 *  CompositeCatalogValidator with separate lists; use CatalogRegistration. [Invariant] Covariant in
 *  [R]: a list of registrations of different renderer classes is a list of
 *  `CatalogRegistration<CatalogRenderer>`, which is what the runtime's `toRenderer` and `toPair`
 *  take. [Recipe] Bind multiple catalogs:
 *  ```
 *  val (renderer, validator) = listOf(
 *      CatalogRegistration(foundationRenderer, foundationValidator),
 *      CatalogRegistration(customRenderer, customValidator)
 *  ).toPair() // `toPair` and `toRenderer` are in anysdui-runtime; `toValidator` is here
 *  ```
 * 
 *  @throws IllegalArgumentException if [renderer] and [validator] catalog IDs differ.
 */
data class CatalogRegistration {
    val renderer: CatalogRegistration.R
    val validator: CatalogValidator
    val catalogId: String
    constructor(renderer: CatalogRegistration.R, validator: CatalogValidator)
}

sealed interface CatalogResolution {
}

/**
 * Thread-safe and stateless; emits spec-compliant [A2uiError.Validation] errors. [Invariant] Built
 *  through the constructor it knows no catalog `functions`, so it accepts only the built-in
 *  `formatString` and `@index` calls; build it with [fromJsonObject] or [fromJsonString] to honour
 *  `functions`. [Invariant] A function the catalog declares `agentOnly` is rejected where a
 *  component binds it as a call object: in a nested argument, a check, an action, an event's context
 *  or message, a `clickable` op, or a property, except a `ChildList`, `Child`, `ComponentId`,
 *  theme-reference or `TextStyleOverride` property. Inside a literal `formatString` template it is
 *  rejected only in a `Dynamic*` property. [Invariant] On a [SurfaceHost] the `allowedCallers` of
 *  its functions also bound what the agent may call and which bound calls are sent to the agent; an
 *  absent `allowedCallers` is `rendererOnly`. [Invariant] Holds exactly [catalogId]: a component or
 *  call whose `catalogId` (else the surface default) is any other id fails at `…/catalogId`.
 *  message (`root` sits under `Surface`), and no node may be a `Surface`. [Invariant] Built with the
 *  catalog's extension file (`anysdui_types.<slug>.json`) it also holds that file's
 *  `$defs.ThemeSpec`, which [agentThemeSchemaErrors] checks an agent theme against; without it, or
 *  with a file that has no `ThemeSpec`, that check finds nothing. [Invariant] The token sets
 *  ([colorTokens], [typographyTokens], [iconTokens]) come from the first hit of: the catalog's own
 *  `$defs.<ColorRef|TypographyRef|IconRef>` enum; the built-in set, only for a `urn:anysdui:` id
 *  whose slug is exactly `compose-material3` or `compose-foundation`, or the A2UI basic URL id
 *  (foundation's sets; any other id, one with `material` or `foundation` in it included, gets none);
 *  the same `$defs` enum of the extension file; else empty. An ill-shaped catalog `$defs.<Ref>`, or
 *  one whose enum has a non-string item, gives an empty set. [Invariant] A property value that
 *  reaches a leaf `$defs` definition is checked against it, within one allowance per validated
 *  message (a `validateTree`, or a lone `validateComponent`): 2^16 schema units plus 8 per JSON node
 *  and 1 per 64 characters of key of each such value, and 2^25 regex steps for `pattern`; number
 *  reads, name lookups and text compares are charged by length; a value whose charge does not fit
 *  fails closed with one `invalid_value` error. [Recipe] Parse validator from JSON string
 * 
 *  ```
 *  val validator = CatalogValidator.fromJsonString(catalogJson, extensionTypesJson)
 *  ```
 */
// [Invariant] `validateTree` enforces `allowedParents`/`allowedChildren` on edges inside the
class CatalogValidator : SduiValidator {
    val catalogId: String
    val components: Map<String, CatalogValidator.ComponentDefinition>
    val defs: JsonObject
    val supportedCatalogIds: List<String>
    val colorTokens: Set<String>
    val typographyTokens: Set<String>
    val iconTokens: Set<String>
    // [Invariant] Assigned once inside [fromJsonObject], before the instance escapes, so the
    var functionDefinitions: Map<String, FunctionDefinition>
    var protocolVersion: String?
    var modifierRequiredScopes: Map<String, Set<String>>
    override fun canValidate(catalogId: String): Boolean
    fun ontologyOf(componentName: String): ComponentOntology
    // [Invariant] Empty when no schema is held. Returns at most 100 errors plus one at [basePath]
    fun agentThemeSchemaErrors(theme: JsonObject, surfaceId: String, basePath: String): List<A2uiError.Validation>
    override fun validateComponent(componentJson: JsonObject, surfaceId: String, componentIndex: Int?, defaultCatalogId: String?): List<A2uiError.Validation>
    override fun canonicalComponent(component: JsonObject, defaultCatalogId: String?, basePath: String): CanonicalEnvelope
    fun validateColorRef(value: JsonElement, surfaceId: String, path: String, errors: MutableList<A2uiError.Validation>): List<A2uiError.Validation>
    fun validateTypographyRef(value: JsonElement, surfaceId: String, path: String, errors: MutableList<A2uiError.Validation>): List<A2uiError.Validation>
    fun validateIconRef(value: JsonElement, surfaceId: String, path: String, errors: MutableList<A2uiError.Validation>): List<A2uiError.Validation>
    fun validateDimenRef(value: JsonElement, surfaceId: String, path: String, errors: MutableList<A2uiError.Validation>): List<A2uiError.Validation>
    fun validateElevationRef(value: JsonElement, surfaceId: String, path: String, errors: MutableList<A2uiError.Validation>): List<A2uiError.Validation>
    fun validateShapeRef(value: JsonElement, surfaceId: String, path: String, errors: MutableList<A2uiError.Validation>): List<A2uiError.Validation>
    fun validateBrushRef(value: JsonElement, surfaceId: String, path: String, errors: MutableList<A2uiError.Validation>): List<A2uiError.Validation>
    fun validateTextStyleOverride(value: JsonElement, surfaceId: String, path: String, errors: MutableList<A2uiError.Validation>): List<A2uiError.Validation>
    override fun validateTree(components: List<JsonObject>, surfaceId: String, mode: ValidationMode, defaultCatalogId: String?): ValidationResult
    override fun childReferences(componentJson: JsonObject, defaultCatalogId: String?): List<String>?
    override fun childReferenceField(componentJson: JsonObject, childId: String, defaultCatalogId: String?): String?
    override fun valueProperties(componentJson: JsonObject, defaultCatalogId: String?): Set<String>
    constructor(catalogId: String, components: Map<String, CatalogValidator.ComponentDefinition>, defs: JsonObject)
}

/**
 * result's own or the rule's `message` (the rule's first for a `@call` check), else "Invalid
 *  value". A passing one carries no [message] or [code]. [Invariant] Only [CheckSeverity.ERROR], or
 *  no severity, puts a component in the error state; see `RenderScope.checkResults`.
 */
// [Invariant] A failing result from [ChecksEvaluator.evaluateRule] always has a [message]: the
data class CheckResult {
    val isValid: Boolean
    val message: String?
    val code: String?
    val severity: CheckSeverity?
    operator override fun component3(): String?
    operator override fun component4(): CheckSeverity?
}

/**
 * Implement it to evaluate a component's `checks` without a UI; `RenderScope` is the runtime's.
 * 
 *  per scope. [Anti-Pattern] Returning a previous answer from [resolveValue] for an agent call whose
 *  arguments changed while [requiringAgentAnswers] runs: a check would read the answer to other
 *  arguments.
 */
// [Invariant] Not thread-safe unless the implementation says so: one check is evaluated at a time
interface CheckScope {
    // [Invariant] Internal API: the type is not part of the supported surface.
    val regexBudget: RegexStepBudget?
    fun resolveValue(element: JsonElement?): JsonElement?
    // [Invariant] May be nested: a failed call found by an inner block also fails the outer one,
    fun requiringAgentAnswers(block: Function0<Boolean>): Boolean
    fun refusesText(text: String): Boolean
}

/**
 * An unknown wire value is [ERROR].
 */
enum CheckSeverity : Enum<CheckSeverity> {
    val entries: EnumEntries<CheckSeverity>
}

/**
 * coroutine context. [Invariant] Evaluates check conditions against the live data model via
 *  [CheckScope.resolveValue]. [Invariant] A check does not fail while a function routed to the agent
 *  that it evaluates, the condition itself or a nested argument, waits for its answer (RFC-0004 A.5;
 *  blueprint "Checks"): it passes, so what the check gates stays usable until the agent answers. It
 *  fails once such a call failed or was refused, and when a limit or an error stops an expression it
 *  evaluates (see [CheckScope.requiringAgentAnswers]); the previous answer to other arguments is
 *  never read. A condition that is itself a call other than a check function (an expression
 *  function, or one routed to the agent) passes only on the JSON literal `true` (a bare `TRUE`
 *  fails) or a ValidationResult object with `valid: true`. [Invariant] A condition that yields a
 *  JSON object, from a binding or a routed call, is read as a ValidationResult and fails closed
 *  unless `valid` is a boolean; an object nested under `and`/`or`/`not` is read by
 *  [ExpressionEvaluator.coerceDynamicBoolean] instead.
 * 
 * 
 *  rejected pattern is reported through [SduiDiagnostics].
 * 
 *  `RenderScope.evaluateChecks`, `RenderScope.isNodeError`, or `RenderScope.nodeErrorMessage` so
 *  that layer-4 theme overrides and accessibility semantics are consistently resolved.
 */
// [Invariant] Operates purely synchronously within composition and layout without suspending or
// [SideEffects] Shares a process-wide cache of up to [MAX_CACHED_PATTERNS] `regex` patterns; a
object ChecksEvaluator {
    val MAX_EMAIL_INPUT_LENGTH: Int
    var compileCount: Int
    val FUNCTION_NAMES: Set<String>
    fun resetPatternCacheForTests(): Unit
    // [Invariant] For a `@call` condition or shorthand rule, the rule's `message` wins over the
    // [Invariant] A rule whose condition would pass but for an agent call that failed or was
    // [Invariant] If [ruleElem] omits `args.value`, defaults to evaluating the parent component's
    fun evaluateRule(ruleElem: JsonElement, node: ComponentNode, scope: CheckScope): CheckResult
    // [Invariant] Resolves literal booleans, RFC 6901 data model paths, and function calls; a call
    // [Invariant] A literal passes only as the JSON boolean `true`; a literal number or text fails,
    fun evaluateCondition(condition: JsonElement, node: ComponentNode, scope: CheckScope): Boolean
    // [Invariant] Purely synchronous, non-suspending, safe for invocation within Compose layout and
    fun evaluateFunctionCall(call: String, args: JsonObject?, node: ComponentNode, scope: CheckScope): Boolean
    // [Invariant] Operates purely synchronously within composition and layout without suspending or
    // [SideEffects] Shares a process-wide cache of up to [MAX_CACHED_PATTERNS] `regex` patterns; a
    constructor()
}

/**
 * and is therefore `@Composable`, which cannot run inside a pure decoder.
 */
// [Invariant] A hex literal is parsed during decoding, so [Literal] always holds a usable colour.
// [Invariant] A named token is *not* resolved during decoding — resolution reads the active theme
sealed interface ColorSpec {
}

// [Invariant] At least one of [light], [dark], or [ref] should be non-null in valid specs.
data class ColorToken {
    val light: String?
    val dark: String?
    val ref: String?
}

/**
 * Which host runs which rule is [SurfaceHost.apply]'s decision; these functions only find the faults.
 * 
 *  Two edge sets are used. *Declared* edges are the child slots a catalog definition names
 *  (`declaredChildren`), at any depth below a property; they decide self-reference, cycle and
 *  dangling, where a false edge would reject a valid tree. *Value* edges are every primitive value,
 *  at any depth, that names a candidate component. They decide reachability, where a missed edge
 *  would reject a valid tree, and chain length, where a missed edge would let a deep chain through.
 *  Their ceiling: a text equal to a component's id is an edge too, so it can lengthen a chain, and
 *  hide an orphan unless the text is in a property the validator says holds a value
 *  (`valueProperties`).
 * 
 *  skipped, so a chain that runs through a reference cycle can be undercounted. `RenderScope` caps
 *  the render depth for every surface.
 * 
 *  stacks, so hostile nesting or a long chain cannot overflow the call stack. [Invariant] Output is
 *  bounded: at most one error per rule per call, at most [MAX_ECHOED_CYCLE_IDS] offending ids per
 *  error, each cut to [MAX_ECHOED_ID_LENGTH], with the rest counted.
 */
// [Invariant] The chain check is an early rejection, not the depth guarantee: a back edge is
// [Invariant] Pure, iterative and linear: each call is O(nodes + edges + JSON size), with explicit
object ComponentIntegrity {
    fun isJsonPointer(path: String): Boolean
    fun hasValidEscapes(path: String): Boolean
    fun isIdentifier(id: String): Boolean
    fun messageErrors(batch: List<JsonObject>, surfaceId: String, maxDepth: Int, checkIdentifiers: Boolean): List<A2uiError>
    fun depthError(candidate: Map<String, JsonObject>, surfaceId: String, maxDepth: Int): A2uiError?
    fun graphErrors(candidate: Map<String, JsonObject>, messageIds: Set<String>, rootId: String?, surfaceId: String, declaredChildren: Function1<JsonObject, List<String>?>, valueProperties: Function1<JsonObject, Set<String>>, childField: Function2<JsonObject, String, String?>): List<A2uiError>
    fun primitiveTexts(node: JsonObject, skipped: Set<String>): Set<String>
    // [Invariant] The chain check is an early rejection, not the depth guarantee: a back edge is
    // [Invariant] Pure, iterative and linear: each call is O(nodes + edges + JSON size), with explicit
    constructor()
}

/**
 * Each node has a unique identifier, a component type name matching the catalog, and a set of
 *  properties.
 */
open class ComponentNode {
    val id: String
    val component: String
    val props: JsonObject
    operator fun get(prop: String): JsonElement?
    constructor(id: String, component: String, props: JsonObject)
}

/**
 * Captures theme-level defaults, named variant presets, and interactive state blocks per RFC-0002
 *  §5.3.
 */
data class ComponentOverrideSpec {
    val defaults: ComponentStyleSpec?
    val variants: Map<String, ComponentStyleSpec>
    val states: Map<String, ComponentStyleSpec>
}

/**
 * read on a component's defaults and variants only; the active variant's value wins over the
 *  defaults', and null means [ModifierOrder.APPEND].
 */
// [Invariant] [modifier] holds wire modifier operations in sequential order. [modifierOrder] is
data class ComponentStyleSpec {
    val modifier: List<JsonElement>
    val properties: JsonObject
    val stateLayer: JsonObject?
    val modifierOrder: ModifierOrder?
}

/**
 * Routes each component to the catalog it resolves to per [SduiValidator] (RFC-0004 A.4), so each
 *  catalog's `$defs` stay isolated and one component name can live in several catalogs. Thread-safe
 *  and stateless. [Invariant] Never routes by component name: a component whose resolved catalog
 *  lacks its name is `Unknown component`, even when another held catalog declares it. [Invariant]
 *  `validateTree` also enforces each catalog's `allowedParents`/`allowedChildren` on the edges
 *  inside the message, across catalogs, reporting `UNALLOWED_PARENT`/`UNALLOWED_CHILD`.
 *  prevent `$defs` collisions. [Recipe] Compose validators for SurfaceHost ingress
 * 
 *  ```
 *  val compositeValidator = CompositeCatalogValidator.of(foundationValidator, designsystemValidator)
 *  val host = SurfaceHost(validator = compositeValidator)
 *  ```
 * 
 *  equal; an undeclared version is unchecked) is not held: it is absent from [supportedCatalogIds],
 *  and a component or call naming it fails at `…/catalogId` with "Catalog not found" naming its
 *  version, never by a thrown exception.
 * 
 *  @throws IllegalArgumentException if two validators share a `catalogId`, or if one has a blank
 *    `catalogId` (a catalog that declares none has `""`; a composite resolves an agent's `""`
 *    against several, so it needs every id).
 */
// [Invariant] A catalog that declares a `protocolVersion` other than exactly `1.0` (`v1.0` is not
class CompositeCatalogValidator : SduiValidator {
    val validators: List<CatalogValidator>
    val otherVersions: Map<String, String>
    val supportedCatalogIds: List<String>
    fun holdsId(catalogId: String): Boolean
    fun withAdded(validator: CatalogValidator): CompositeCatalogValidator
    fun versionMismatchError(catalogId: String, surfaceId: String): A2uiError.Surface?
    override fun validateComponent(componentJson: JsonObject, surfaceId: String, componentIndex: Int?, defaultCatalogId: String?): List<A2uiError.Validation>
    override fun canonicalComponent(component: JsonObject, defaultCatalogId: String?, basePath: String): CanonicalEnvelope
    override fun childReferences(componentJson: JsonObject, defaultCatalogId: String?): List<String>?
    override fun childReferenceField(componentJson: JsonObject, childId: String, defaultCatalogId: String?): String?
    override fun valueProperties(componentJson: JsonObject, defaultCatalogId: String?): Set<String>
    override fun validateTree(components: List<JsonObject>, surfaceId: String, mode: ValidationMode, defaultCatalogId: String?): ValidationResult
    constructor(validators: List<CatalogValidator>)
}

interface DelegatingValidator : SduiValidator {
    val current: SduiValidator?
}

/**
 * [ResourceResolver.resolveDimen].
 */
// [Invariant] Literal values are non-negative dp. Tokens resolve via
sealed interface DimenSpec {
}

data class DimenToken {
    val value: Float?
    val ref: String?
}

/**
 * Tracks [activeStates] evaluated for this node resolution.
 */
// [Invariant] Preserves reference to [rawNode] for diagnostics and state tracking. [Invariant]
class EffectiveComponentNode : ComponentNode {
    val rawNode: ComponentNode
    val activeStates: Set<SduiState>
    constructor(id: String, component: String, props: JsonObject, rawNode: ComponentNode, activeStates: Set<SduiState>)
}

/**
 * [ResourceResolver.resolveElevation].
 */
// [Invariant] Literal elevation is non-negative dp. Token references resolve via
sealed interface ElevationSpec {
}

data class ElevationToken {
    val value: Float?
    val ref: String?
}

/**
 * Also counts steps, depth and budgets for one top-level evaluation.
 */
class EvalContext {
    val resolvePath: Function1<String, JsonElement?>
    val index: Int?
    val functions: Map<String, ExpressionFunction>
    val agentCall: Function5<Any, String, String?, EvalContext, Function0<Map<String, JsonElement>>, JsonElement?>?
    val catalogFailure: Function1<String?, String?>?
    val onFailure: Function1<EvaluationFailure, Unit>?
    val regexBudget: RegexStepBudget?
    val callerRefusal: Function2<String, String?, String?>?
    var stopped: Boolean
    var unsettled: Int
    constructor(resolvePath: Function1<String, JsonElement?>, index: Int?, functions: Map<String, ExpressionFunction>, agentCall: Function5<Any, String, String?, EvalContext, Function0<Map<String, JsonElement>>, JsonElement?>?, catalogFailure: Function1<String?, String?>?, onFailure: Function1<EvaluationFailure, Unit>?, regexBudget: RegexStepBudget?, callerRefusal: Function2<String, String?, String?>?)
}

class EvaluationFailure : Exception {
    val kind: EvaluationFailureKind
    val message: String
    constructor(kind: EvaluationFailureKind, message: String)
}

enum EvaluationFailureKind : Enum<EvaluationFailureKind> {
    val entries: EnumEntries<EvaluationFailureKind>
}

/**
 * unless it is a `@` name or a template part; when that routes it to the agent the result is the
 *  call site's current value, `JsonNull` while it has none, and [EvalContext.unsettled] is raised. A
 *  function the renderer implements is not run when evaluating its arguments raised
 *  [EvalContext.unsettled]: its result is `JsonNull`. A `@` name the renderer does not implement
 *  stops the evaluation with an [EvaluationFailureKind.EXPRESSION] failure. A template part that
 *  calls an unimplemented function tells [EvalContext.onFailure] once and renders as empty text; the
 *  rest of the evaluation goes on. [Invariant] Never throws and never suspends. Past a bound —
 *  [MAX_EXPRESSION_LENGTH] characters of template parsed, [MAX_OUTPUT_CHARS] characters of template
 *  output, nesting deeper than [MAX_CALL_DEPTH] calls, a template nested deeper than
 *  [ExpressionTemplateParser.MAX_DEPTH], arrays nested more than [MAX_ARRAY_DEPTH], or [MAX_STEPS]
 *  steps — or on an unknown function, a template that does not parse or an unexpected error, the
 *  result is `JsonNull` plus one sanitized diagnostic through [SduiDiagnostics]. [Invariant] A call
 *  that resolves to no catalog ([EvalContext.catalogFailure]), that [EvalContext.callerRefusal]
 *  refuses or that a function refuses ([EvaluationFailure]) also gives `JsonNull`, and tells
 *  [EvalContext.onFailure] once. [Invariant] `formatString` of an object or array stops writing its
 *  text once past [MAX_OUTPUT_CHARS]. A text cut this way is returned only as the result of the
 *  whole evaluation, where the reader's string bound drops it; as an argument or an array entry it
 *  stops the evaluation like any other bound, so it never stands in for the value. [Invariant] Call
 *  depth counts each nested call once, exactly as ingress validation counts it, so a value STRICT
 *  accepts is never cut off at render. [Invariant] Only a *literal* `formatString` template is
 *  interpolated; a template value read from the data model or computed by a call is rendered as
 *  plain text, so user-entered `${…}` never reads other data; a string literal sent under an
 *  argument name the function's registration declares as a template argument ([TemplatedExpression])
 *  is interpolated the same way. [Anti-Pattern] Not the suspend, agent-callable `FunctionRegistry`:
 *  that one runs agent requests, this one computes values during rendering.
 */
// [Invariant] A function the renderer does not implement is offered to [EvalContext.agentCall],
object ExpressionEvaluator {
    val MAX_EXPRESSION_LENGTH: Int
    val MAX_CALL_DEPTH: Int
    val MAX_ARRAY_DEPTH: Int
    val MAX_OUTPUT_CHARS: Int
    val MAX_STEPS: Int
    fun evaluate(value: JsonElement?, ctx: EvalContext): JsonElement
    // [Invariant] An argument named in [templates] whose sent value is a string literal is
    fun evaluateArgs(args: Map<String, JsonElement>, templates: Set<String>, ctx: EvalContext): JsonObject?
    fun coerceDynamicBoolean(value: JsonElement?): Boolean
    fun sanitize(text: String, max: Int): String
    // [Invariant] A function the renderer does not implement is offered to [EvalContext.agentCall],
    constructor()
}

fun interface ExpressionFunction {
    fun invoke(args: Map<String, JsonElement>, ctx: EvalContext): JsonElement
}

/**
 * `formatString` is handled by the evaluator itself, because only a literal template may be interpolated.
 * 
 *  [ExpressionEvaluator.coerceDynamicBoolean]; an absent `grouping` is true. [Invariant] All five
 *  check functions return the ValidationResult `{"valid": <bool>}` as a value; a check rule's
 *  condition reads code, message and severity through [ChecksEvaluator]. [Invariant] A function that
 *  refuses its arguments throws an [EvaluationFailure] of kind [EvaluationFailureKind.EXPRESSION]:
 *  `regex` with a pattern [SafeRegex] rejects (the message names the token), `and` and `or` with
 *  fewer than two values, `openUrl` with anything but an `http` or `https` URL with a plain host.
 *  `openUrl` here only validates and returns null; the registered function runs the hand-off from a
 *  user-activated action.
 * 
 *  `formatNumber`, `formatCurrency`, `formatDate` and `pluralize` are locale-aware (FN-02,
 *  [LocaleFormatters]): they format for the device locale, and upstream's schemas allow no `locale`
 *  argument. Dates are ISO-8601; see [LocaleFormatters].
 */
// [Invariant] `and`, `or`, `not` and `grouping` read their operands by
object ExpressionFunctions {
    val DEFAULT: Map<String, ExpressionFunction>
    fun forLocale(localeTag: String?): Map<String, ExpressionFunction>
    // [Invariant] `and`, `or`, `not` and `grouping` read their operands by
    constructor()
}

class ExpressionParseException : Exception {
    constructor(message: String)
}

sealed interface ExpressionPart {
}

/**
 * Grammar: text outside `${…}` is literal and `\${` is a literal `${`. An expression is a nested
 *  `${…}`, a quoted string (`'…'` or `"…"`; `\n \t \r` are escapes, any other `\x` yields x), a
 *  number (`[+-]?(digits[.[digits]] | .digits)[e±digits]`; a sign or a dot starts a number only when
 *  a digit follows, so `-.` and `.foo` stay paths), `true`/`false`/`null` (an empty string) when the
 *  next code point is not `XID_Continue`, a call `name(arg: expression, …)` with named arguments
 *  only and an optional trailing comma (the function name and each argument name are UAX #31
 *  identifiers: `_` or `XID_Start`, then `XID_Continue*`; else "Invalid function name" or "after
 *  argument name"), or else a path of `XID_Continue` code points and `/ . -`. A name after `@` is
 *  ASCII `[A-Za-z_][A-Za-z0-9_]*` and needs `(`, so a bare `@index` is refused: write `@index()`.
 *  Text is read by code point.
 * 
 *  A number outside the double range throws "out of range"; a letter or digit right after a number
 *  throws "Unexpected characters"; a second `.` or an exponent without digits throws "Invalid number
 *  literal".
 * 
 *  throws "Max recursion depth". Linear in the template length. Pure common Kotlin: the parts are
 *  the same on every target (a whole number with an exponent, such as `1e5`, is a Double whose text
 *  form differs by platform).
 */
// [Invariant] Adjacent string literals are joined; numbers and booleans stay separate parts.
// [Invariant] Nested interpolations and call arguments both count towards [maxDepth]; going deeper
object ExpressionTemplateParser {
    val MAX_DEPTH: Int
    fun parse(template: String, maxDepth: Int): List<ExpressionPart>
    // [Invariant] Adjacent string literals are joined; numbers and booleans stay separate parts.
    // [Invariant] Nested interpolations and call arguments both count towards [maxDepth]; going deeper
    constructor()
}

/**
 * `SurfaceHost` is the runtime's; implement [FunctionHost] to run the standard functions for a host without a UI.
 * 
 *  a user's action runs, under [themePolicy] and a user activation. A host's own theme changes do
 *  not go through them.
 */
// [Invariant] [applyAgentTheme], [applyAgentMode] and [offerUrlHandOff] are what an agent's call or
interface FunctionHost {
    val themePolicy: ThemePolicy
    val maxThemeChars: Int
    fun getModel3dController(componentId: String): Model3dCameraController?
    // [Invariant] The policy and the base theme are this host's own, never read from the surface.
    fun applyAgentTheme(surfaceId: String?, theme: ThemeSpec): AgentThemeResult
    fun applyAgentMode(surfaceId: String?, mode: ThemeMode): AgentThemeResult
    // [Invariant] Opens nothing itself: [open] runs at most once, and only after the user confirms.
    // [Invariant] Outside a user activation, or on a host that cannot ask, the answer is
    suspend fun offerUrlHandOff(destination: String, open: Function0<Unit>): UrlHandOffResult
}

/**
 * invocation a user gesture (`@SduiUserGesture`, the `clickable` modifier op, or a Markdown link's
 *  click listener in the basic `Text`), the function is not `AGENT_ONLY`, and, on a host that holds
 *  function metadata for any catalog, the catalog the action resolves to declares it and not as
 *  `agentOnly`. Any other action `functionCall` that is not routed to the agent runs nothing.
 *  `Model3D.onLoadError`) to run a function registered here: it is not a user activation.
 *  renderer's, so a call of it bound in the UI is never sent as `callAgentFunction`.
 */
// [Invariant] From an action a registered function runs only when compiled code declared the
class FunctionRegistry {
    fun register(function: RegisteredFunction<FunctionRegistry.H>): Unit
    fun register(function: RegisteredFunction<FunctionRegistry.H>, templateArgs: Set<String>): Unit
    fun templateArgs(name: String): Set<String>
    fun get(name: String): RegisteredFunction<FunctionRegistry.H>?
    // [Invariant] Throws [IllegalArgumentException] for a name the built-in expression functions,
    fun registerExpression(name: String, function: ExpressionFunction): Unit
    fun expression(name: String): ExpressionFunction?
    fun expressionFunctions(): Map<String, ExpressionFunction>
    fun registeredNames(): Set<String>
    // [Invariant] From an action a registered function runs only when compiled code declared the
    constructor()
}

const val MAX_CHECK_NUMBER_CHARS: Int

/**
 * A message past either is dropped with `RECURSION_LIMIT_EXCEEDED`. Also the deepest a surface renders: the error component is drawn for a child past it.
 */
const val MAX_COMPONENT_NESTING_DEPTH: Int

const val MAX_ECHOED_CYCLE_IDS: Int

const val MAX_ECHOED_ID_LENGTH: Int

/**
 * Measured, not derived: on a 256 KB JVM stack `toString` of a decoded object chain overflows
 *  between 96 and 128 levels. Above what [MAX_COMPONENT_NESTING_DEPTH] lets a message nest (50,
 *  counted from the message).
 */
const val MAX_JSON_DEPTH: Int

/**
 * `meshGradient` BrushRef schema branch is pinned to it by a test.
 */
// [Invariant] The decoder, the validator and the renderer read this constant, and the
const val MAX_MESH_PATCHES: Int

const val MAX_SHADER_SOURCE_LENGTH: Int

const val MAX_SHADER_UNIFORMS: Int

/**
 * from agent `callRendererFunction` messages (`model3d_resetCamera`, `model3d_frameContent`,
 *  `model3d_setCamera`). [Invariant] Camera angles are expressed in degrees; distance is in scene
 *  units. [Anti-Pattern] Do not drive continuous camera animations through data model updates; use
 *  imperative commands instead to prevent whole-surface recompositions.
 */
// [Invariant] Exposed via `SurfaceHost.registerModel3dController` and addressed by component ID
interface Model3dCameraController {
    fun resetCamera(): Unit
    fun frameContent(): Unit
    fun setCamera(distance: Float?, azimuth: Float?, elevation: Float?): Unit
}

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
    val delegate: SduiValidator?
    val supportedCatalogIds: List<String>
    val hasExplicitDeclaredCatalogIds: Boolean
    fun withDelegate(newDelegate: SduiValidator?, addedCatalogId: String?): ModelSourceGuard
    override fun canValidate(catalogId: String): Boolean
    override fun validateComponent(componentJson: JsonObject, surfaceId: String, componentIndex: Int?, defaultCatalogId: String?): List<A2uiError.Validation>
    override fun childReferences(componentJson: JsonObject, defaultCatalogId: String?): List<String>?
    override fun childReferenceField(componentJson: JsonObject, childId: String, defaultCatalogId: String?): String?
    override fun valueProperties(componentJson: JsonObject, defaultCatalogId: String?): Set<String>
    override fun validateTree(components: List<JsonObject>, surfaceId: String, mode: ValidationMode, defaultCatalogId: String?): ValidationResult
    fun validateTree(components: List<JsonObject>, surfaceId: String, mode: ValidationMode, defaultCatalogId: String?, regexBudget: RegexStepBudget?): ValidationResult
    constructor(delegate: SduiValidator?, policy: ModelSourcePolicy, rejectNonLiteralSource: Boolean, declaredCatalogIds: List<String>?)
}

/**
 * viewports. [Anti-Pattern] Never pass an unresolved `{@path}` binding to [validateModelSource];
 *  resolve first, or refuse non-literal bindings before they reach here. Local dev over cleartext
 *  passes `allowedSchemes = setOf("http", "https")`. [Recipe] Guarding a component tree against an
 *  allowlist
 * 
 *  ```
 *  val policy = ModelSourcePolicy(allowedOrigins = setOf("models.example.com"))
 *  val guard = ModelSourceGuard(delegate = null, policy = policy)
 *  val result = guard.validateTree(components, surfaceId, ValidationMode.STRICT)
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
 * `background` before `padding` differs from the reverse. [Invariant] Every fallible check — op
 *  shape, field types, hex format — has already run by the time an instance exists. Applying these
 *  ops cannot fail on malformed input.
 */
// [Invariant] Order is significant and preserved: the array is a Compose modifier chain, so
sealed interface ModifierOp {
}

// [Invariant] The order of ops inside one layer is never changed by any value.
enum ModifierOrder : Enum<ModifierOrder> {
    val wireName: String
    // [Invariant] The order of ops inside one layer is never changed by any value.
    val entries: EnumEntries<ModifierOrder>
}

data class MotionComponentSpec {
    val transition: MotionTransition?
    val states: Map<SduiState, MotionTransition>
    val enter: MotionEnterExit?
    val exit: MotionEnterExit?
}

data class MotionDurationToken {
    val millis: Int?
    val ref: String?
}

data class MotionEasingToken {
    val cubic: List<Float>?
    val ref: String?
}

/**
 * Kotlin-built value is not checked.
 */
// [Invariant] In decoded values `Expand` appears only in an enter, `Shrink` only in an exit; a
data class MotionEnterExit {
    val presets: List<MotionPreset>
    val transition: MotionTransition
}

sealed interface MotionPreset {
}

data class MotionSpringToken {
    val dampingRatio: Float?
    val stiffness: Float?
    val ref: String?
}

/**
 * Token names that are not defined are not an error (RFC-0006 §6.1 Defaults).
 */
data class MotionTransition {
    val duration: String?
    val easing: String?
    val spring: String?
}

sealed interface RegexCaptureOutcome {
}

/**
 * The enum name is the wire token carried in error messages.
 */
enum RegexRejection : Enum<RegexRejection> {
    val entries: EnumEntries<RegexRejection>
}

/**
 * A token bucket of regex matching steps for one host: every `regex` check and `regex` call on its
 *  surfaces spends the steps its run takes (plus the cost of building its program), the bucket
 *  refills with time at [stepsPerSecond] up to [burst], and a run that would need more than what is
 *  left is stopped and fails closed. It bounds many heavy checks on one host, which the per-call cap
 *  ([SafeRegex.MAX_STEPS]) does not.
 * 
 *  The rate is the sustained CPU the host's regex work may take, well under one CPU-second per
 *  second; the burst is what a form may spend at once. Nothing but time refills it: a data write
 *  (which an agent controls) does not.
 * 
 *  `callRendererFunction` may be answered off the composition thread). [Invariant] The bound is per
 *  `SurfaceHost`: all the surfaces a host holds, and those it deletes and creates, share one bucket.
 *  A `SurfaceState` shown without a host has a bucket of its own, so n such states get n times the
 *  rate. [Invariant] Leaf `pattern` tests at `SurfaceHost` ingress also spend from the bucket, at
 *  most `MAX_LEAF_PATTERN_STEPS` per message.
 */
// [Invariant] [available] is between 0 and [burst]. Safe to use from several threads (a
class RegexStepBudget {
    fun available(): Int
    fun spend(steps: Int): Unit
    fun reportExhausted(): Unit
    constructor(burst: Int, stepsPerSecond: Int, clock: TimeSource, reportEvery: Duration)
}

/**
 * (`callRendererFunction` fails with `INVALID_FUNCTION_CALL`); a held catalog's declaration can add
 *  the requirement and never removes it. [Anti-Pattern] Declaring the requirement only in a catalog:
 *  it then holds only for calls that resolve to that catalog. Set it here to make it hold for every
 *  call.
 */
// [Invariant] With [requiresUserActivation] the function is never run for the agent
data class RegisteredFunction {
    val name: String
    val callableFrom: CallableFrom
    val returnType: String
    val requiresUserActivation: Boolean
    val handler: SduiFunctionHandler<RegisteredFunction.H>
}

/**
 * checks run in a fixed order and the first hit wins: length, syntax, rule 2
 *  ([RegexRejection.NESTED_QUANTIFIER]), rule 3, rule 4, then the program weight. [Invariant] The
 *  limits bound untrusted input: pattern length, value length, program weight and, as a backstop,
 *  steps. The dialect, the engine and its bounds are in
 *  `docs/reference/protocol/actions-and-checks.md`, in the `regex` check function.
 */
// [Invariant] Pure common Kotlin: the verdict and every match are the same on every target. The
object SafeRegex {
    val MAX_PATTERN_CODE_POINTS: Int
    val MAX_INPUT_CODE_POINTS: Int
    val MAX_PROGRAM_WEIGHT: Int
    val MAX_STEPS: Long
    val ANALYSIS_STEPS_PER_UNIT: Int
    // [Invariant] `LenientRecovery` drops the check only for an error with this prefix at the
    val UNSAFE_CHECK_MESSAGE_PREFIX: String
    fun exceedsValueCap(value: String): Boolean
    fun analysisSteps(pattern: String): Int
    fun compile(pattern: String): SafeRegex.Verdict
    // [Invariant] Pure common Kotlin: the verdict and every match are the same on every target. The
    constructor()
}

/**
 * not let this escape composition — catch inside the decode step and render `RenderErrorComponent`.
 */
// [Invariant] Preserves the target type and input token for error diagnostics. [Anti-Pattern] Do
open class SduiDecodeException : RuntimeException {
    val type: String
    val token: String
    val allowed: String?
    constructor(type: String, token: String, allowed: String?, message: String)
    constructor(type: String, message: String)
    constructor(message: String)
}

/**
 * Generated code reports through this rather than `println`, so warnings are capturable in tests
 *  and routable to a real logger on each platform (`println` is invisible in a js/wasm browser
 *  test).
 * 
 *  exception would take down the surface it is describing.
 */
// [Invariant] Reporting must never throw: a diagnostic is emitted mid-composition, where an
object SduiDiagnostics {
    var handler: Function1<String, Unit>
    fun unresolvedToken(type: String, token: String, allowed: String, fallback: String): Unit
    // [Invariant] Never throws. Callable from any thread: two racing callers can at worst both
    fun reportOnce(message: String): Unit
    fun report(message: String): Unit
    // [Invariant] Reporting must never throw: a diagnostic is emitted mid-composition, where an
    constructor()
}

/**
 * function; the throw's message stays in the local diagnostic. [Anti-Pattern] Throwing with a
 *  secret in the message: `callRendererFunction` still sends up to 512 characters of the handler's
 *  text to the agent.
 */
// [Invariant] A handler written against [FunctionHost] serves any host that implements it.
// [Invariant] A throw in a component action sends the agent a fixed `EXECUTION_ERROR` naming the
fun interface SduiFunctionHandler {
    suspend fun invoke(args: JsonObject, host: SduiFunctionHandler.H): JsonElement
}

/**
 * Implementations inspect component definitions, required properties, unknown properties, and
 *  property schemas, producing spec-compliant [A2uiError.Validation] errors without crashing.
 *  Thread-safe and stateless. [Invariant] LENIENT validation always yields something renderable, and
 *  every recovery is reported in `errors`: by its own error or, past a validator's bound on listed
 *  errors, by the error that counts the rest (a component's own count error is counted too).
 *  `catalogId`, else `defaultCatalogId` (the surface's `createSurface.catalogId`), else an error at
 *  `…/catalogId`. Only [supportedCatalogIds] resolve; there is no fallback by component name.
 *  belong to this interface. [Anti-Pattern] Do not rely on the `defaultCatalogId` default for a
 *  multi-catalog validator: it is null there, so every component must name its catalog. Pass the
 *  surface's default. [Recipe] Validate component tree in SurfaceHost
 * 
 *  ```
 *  val result = validator.validateTree(components, surfaceId, ValidationMode.LENIENT, createSurface.catalogId)
 *  ```
 */
// [Invariant] Each component and function call resolves its catalog per RFC-0004 A.4: its own
interface SduiValidator {
    val supportedCatalogIds: List<String>
    fun canValidate(catalogId: String): Boolean
    fun validateComponent(componentJson: JsonObject, surfaceId: String, componentIndex: Int?, defaultCatalogId: String?): List<A2uiError.Validation>
    fun validateTree(components: List<JsonObject>, surfaceId: String, mode: ValidationMode, defaultCatalogId: String?): ValidationResult
    fun childReferences(componentJson: JsonObject, defaultCatalogId: String?): List<String>?
    fun childReferenceField(componentJson: JsonObject, childId: String, defaultCatalogId: String?): String?
    fun valueProperties(componentJson: JsonObject, defaultCatalogId: String?): Set<String>
    fun canonicalComponent(component: JsonObject, defaultCatalogId: String?, basePath: String): CanonicalEnvelope
}

/**
 * decoder, the renderer and the Playground read it, and the `shader` BrushRef schema branch is
 *  pinned to it by a test. Custom shader source is the separate [BrushSpec.CustomShader] form.
 */
// [Invariant] This table is the only source of preset names and uniform ranges: the validator, the
object ShaderPresets {
    val MIN_COLORS: Int
    val MAX_COLORS: Int
    val SPEED_RANGE: ClosedFloatingPointRange<Float>
    val names: List<String>
    fun uniforms(preset: String): List<ShaderUniform>?
    // [Invariant] This table is the only source of preset names and uniform ranges: the validator, the
    constructor()
}

// [Invariant] [default] lies inside [range].
data class ShaderUniform {
    val name: String
    val range: ClosedFloatingPointRange<Float>
    val default: Float
}

/**
 * time.
 */
// [Invariant] Literal radii are non-negative dp values. Token references resolve at composition
sealed interface ShapeSpec {
}

/**
 * are in dp.
 */
// [Invariant] Corner radius dimensions ([all], [topStart], [topEnd], [bottomEnd], [bottomStart])
data class ShapeToken {
    val all: Float?
    val topStart: Float?
    val topEnd: Float?
    val bottomEnd: Float?
    val bottomStart: Float?
    val ref: String?
}

enum SlideDirection : Enum<SlideDirection> {
    val wireName: String
    val entries: EnumEntries<SlideDirection>
}

data class StateLayers {
    val hovered: Float
    val focused: Float
    val pressed: Float
    val dragged: Float
    val disabledContent: Float
    val disabledContainer: Float
    // [Invariant] Conforms to Material 3 baseline state layer token specifications.
    fun opacityFor(state: SduiState): Float
}

class TemplatedExpression : ExpressionFunction {
    val templateArgs: Set<String>
    override fun invoke(args: Map<String, JsonElement>, ctx: EvalContext): JsonElement
    constructor(function: ExpressionFunction, templateArgs: Set<String>)
}

// [Invariant] [fontSize], [lineHeight], and [letterSpacing] are in sp. [fontWeight] is in 100..900.
data class TextStyleSpec {
    val base: String?
    val color: ColorSpec?
    val fontSize: Float?
    val fontWeight: Int?
    val lineHeight: Float?
    val letterSpacing: Float?
    val fontFamily: String?
    val textAlign: String?
    val textDecoration: String?
}

/**
 * `motion` when [motionDropped]; it is the checked theme itself when [errors] is empty.
 */
// [Invariant] [theme] is null when an error lies outside `/motion`; it is the checked theme minus
class ThemeCheck {
    val errors: List<A2uiError.Validation>
    val theme: JsonObject?
    val motionDropped: Boolean
    constructor(errors: List<A2uiError.Validation>, theme: JsonObject?, motionDropped: Boolean)
}

enum ThemeMode : Enum<ThemeMode> {
    val entries: EnumEntries<ThemeMode>
}

/**
 * bounds, and the token resolvers clamp Kotlin-built tokens too. Preset fields (`Slide.distance`,
 *  `Scale.value`) of a Kotlin-built value are not clamped here: their consumer (MOT-03) must.
 */
// [Invariant] Pure data; nothing here animates. [Invariant] Decoded values are clamped to the MD-7
data class ThemeMotion {
    val durations: Map<String, MotionDurationToken>
    val easings: Map<String, MotionEasingToken>
    val springs: Map<String, MotionSpringToken>
    val defaultTransition: MotionTransition?
    val components: Map<String, MotionComponentSpec>
    // [Invariant] Tokens in [other] replace this instance's per name. [Invariant]
    fun mergeWith(other: ThemeMotion?): ThemeMotion
    fun resolveDurationToken(name: String, hops: Int, visited: MutableSet<String>): MotionDurationToken?
    fun resolveEasingToken(name: String, hops: Int, visited: MutableSet<String>): MotionEasingToken?
    fun resolveSpringToken(name: String, hops: Int, visited: MutableSet<String>): MotionSpringToken?
}

/**
 * Host calls to `SurfaceState.updateTheme` and `SurfaceState.updateMode` are not subject to it.
 */
enum ThemePolicy : Enum<ThemePolicy> {
    val entries: EnumEntries<ThemePolicy>
}

/**
 * fallback to `ResourceResolver` is handled by caller. [Invariant] Pure data model; decoupled from
 *  platform composition contexts. [Invariant] [motion] is the optional RFC-0006 section; decoding
 *  clamps it and never fails on it. [Recipe] Constructing a minimal ThemeSpec
 * 
 *  ```kotlin
 *  val theme = ThemeSpec(
 *      mode = ThemeMode.DARK,
 *      colors = mapOf("primary" to ColorToken(light = "#FF6750A4", dark = "#FFD0BCFF"))
 *  )
 *  ```
 */
// [Invariant] All token lookups traverse alias chains up to 8 hops, returning null when unresolved;
data class ThemeSpec {
    val schemaVersion: String
    val mode: ThemeMode
    val colors: Map<String, ColorToken>
    val typography: Map<String, TypographyToken>
    val fontFamilies: Map<String, String>
    val shapes: Map<String, ShapeToken>
    val spacing: Map<String, DimenToken>
    val elevation: Map<String, ElevationToken>
    val stateLayers: StateLayers
    val components: Map<String, ComponentOverrideSpec>
    val motion: ThemeMotion?
    // [Invariant] Returns true if [component] has a non-empty `states` mapping.
    fun hasStateOverrides(component: String): Boolean
    fun resolveColorToken(name: String, hops: Int, visited: MutableSet<String>): ColorToken?
    fun resolveTypographyToken(name: String, hops: Int, visited: MutableSet<String>): TypographyToken?
    fun resolveShapeToken(name: String, hops: Int, visited: MutableSet<String>): ShapeToken?
    fun resolveDimenToken(name: String, hops: Int, visited: MutableSet<String>): DimenToken?
    fun resolveElevationToken(name: String, hops: Int, visited: MutableSet<String>): ElevationToken?
    // [Invariant] Token entries in [other] take precedence over entries in this instance.
    // [Invariant] Component overrides deep-merge defaults, variants, and states across instances; a
    fun mergeWith(other: ThemeSpec?): ThemeSpec
}

/**
 * [fontWeight] integer represents standard font weight in the range 100..900.
 */
// [Invariant] Dimensions [fontSize], [lineHeight], and [letterSpacing] are in sp units. [Invariant]
data class TypographyToken {
    val fontFamily: String?
    val fontSize: Float?
    val fontWeight: Int?
    val lineHeight: Float?
    val letterSpacing: Float?
    val ref: String?
}

enum UrlHandOffResult : Enum<UrlHandOffResult> {
    val entries: EnumEntries<UrlHandOffResult>
}

/**
 * A flag allows what the check would reject; a flag left out is strict.
 * 
 *  call's catalog and schema validation stay [ValidationMode.STRICT]; only these two topology rules
 *  relax. [Invariant] Reachability under a config covers every component of the surface, not only
 *  the message's.
 * 
 *  @property allowOrphanComponents a component the root does not reach is accepted.
 *  @property allowDanglingReferences a child id that names no component is accepted.
 */
// [Invariant] It is supplied by application code, never read from the wire. Under any config the
data class ValidationConfig {
    val allowOrphanComponents: Boolean
    val allowDanglingReferences: Boolean
}

enum ValidationMode : Enum<ValidationMode> {
    val entries: EnumEntries<ValidationMode>
}

/**
 * In [ValidationMode.STRICT], [isValid] is true only when [errors] is empty. In
 *  [ValidationMode.LENIENT], [isValid] is true if any components remain renderable, and
 *  [validComponents] contains each recovered node — stripped of its undeclared properties, offending
 *  modifier ops and unsafe-regex checks, or replaced by a synthesized fallback placeholder when the
 *  fault was anything else — while [errors] lists the diagnostics for both outcomes, up to the
 *  validator's bound on listed errors (the catalog validators list 256 per message and count the
 *  rest in one last error at `/components`: the errors listed for the components past the 256th, a
 *  component's own count error being one of them).
 */
data class ValidationResult {
    val isValid: Boolean
    val validComponents: List<JsonObject>
    val errors: List<A2uiError.Validation>
}

/**
 * [Bounds] Coordinates `x`, `y`, and `z` are bounded within `[-2000f, 2000f]`.
 */
data class XrOffsetDp {
    val x: Float
    val y: Float
    val z: Float
}

/**
 * [Bounds] `widthDp` and `heightDp` in `[MIN_DIMENSION_DP, MAX_DIMENSION_DP]`; `offsetDp`
 *  coordinates in `[MIN_OFFSET_DP, MAX_OFFSET_DP]`.
 */
data class XrPanelSpec {
    val widthDp: Int
    val heightDp: Int
    val offsetDp: XrOffsetDp
    val movable: Boolean
    val resizable: Boolean
    val passthrough: XrPassthroughPolicy
}

/**
 * `"disabled"`. While the spatial panel is shown, `PREFERRED` asks for passthrough, `DISABLED` asks
 *  for none, and `INHERIT` leaves the app's and system's choice alone.
 */
// [Invariant] Serialized in `anysdui_xr_panel` as lowercase strings `"inherit"`, `"preferred"`, and
enum XrPassthroughPolicy : Enum<XrPassthroughPolicy> {
    // [Invariant] Serialized in `anysdui_xr_panel` as lowercase strings `"inherit"`, `"preferred"`, and
    val entries: EnumEntries<XrPassthroughPolicy>
}

/**
 * Under the bound, and when [listed] counted nothing, it is `listed + more`.
 * 
 *  Used by a validator that adds its own errors to a delegate's result, so the result stays within
 *  the bound the delegate keeps.
 */
fun appendTreeErrors(listed: List<A2uiError.Validation>, more: List<A2uiError.Validation>, surfaceId: String): List<A2uiError.Validation>

/**
 * A bare key in [ownBareKeys] is a property the component's catalog declares itself and stays as it is.
 * 
 *  `<basePath>/<bare key>`, even when either value is null (upstream). A null bare `catalogId` moves
 *  as null. Idempotent. Values, including function calls, are never read or changed: only the
 *  top-level keys of the component move. This is the single place the transition rules live.
 */
// [Invariant] A bare key counted as envelope beside its `@` key is [CanonicalEnvelope.Invalid] at
fun canonicalComponentEnvelope(component: JsonObject, ownBareKeys: Set<String>, basePath: String): CanonicalEnvelope

/**
 * charged to [budget] as `regex` is: a run whose [CaptureEngine.requiredCaptureSteps] the bucket
 *  cannot pay (or which exceeds [SafeRegex.MAX_STEPS]) is [RegexCaptureOutcome.Failed] and spends
 *  nothing; a run spends the steps it took. A value over the cap is [RegexCaptureOutcome.NoMatch]
 *  and costs no run. The match is leftmost-first (the groups ECMAScript gives), linear in the value:
 *  a repeated group keeps the last iteration it took part in, and a capture inside a lookahead is
 *  null.
 */
// [Invariant] The pattern is read after the value and cached as `regex` does, and the run is
fun SafeRegex.captureFirstMatch(value: String, budget: RegexStepBudget?, pattern: Function0<String?>): RegexCaptureOutcome

// package dev.fediim.anysdui.validation.catalog
const val BASIC_CATALOG_ID: String

val BASIC_COMPONENTS: List<ComponentDecl>

val BASIC_FUNCTIONS: List<FunctionDecl>

class CatalogMeta {
    val protocolVersion: String
    val instructions: String
    val componentDescriptions: Map<String, String>
    val functions: Map<String, FunctionInfo>
    constructor(protocolVersion: String, instructions: String, componentDescriptions: Map<String, String>, functions: Map<String, FunctionInfo>)
}

enum Closure : Enum<Closure> {
    val entries: EnumEntries<Closure>
}

class ComponentDecl {
    val name: String
    val properties: List<Property>
    constructor(name: String, properties: List<Property>)
}

/**
 * Immutable; read via [RcCatalog.ontologyOf] from the catalog's single construction-time parse.
 *  Absent or non-ontology third-party metadata yields [EMPTY]. [Invariant] [traits],
 *  [allowedParents], [allowedChildren], [propertyScopes], and [propertyRequiredScopes] reflect the
 *  catalog's declared `anysdui_ontology`, `allowedParents`, `allowedChildren`, `x-scope`, and
 *  `x-requiresScope` entries.
 * 
 *  reversible · confirm at the tag gate
 */
data class ComponentOntology {
    val role: String?
    val traits: Set<String>
    val valueType: String?
    val allowedParents: Set<String>?
    val allowedChildren: Set<String>?
    val propertyScopes: Map<String, String>
    val propertyRequiredScopes: Map<String, Set<String>>
}

class FunctionDecl {
    val name: String
    val args: List<Property>
    constructor(name: String, args: List<Property>)
}

class FunctionInfo {
    val description: String
    val returnType: String
    val requiresUserActivation: Boolean
    val atLeastOneOf: List<String>
    constructor(description: String, returnType: String, requiresUserActivation: Boolean, atLeastOneOf: List<String>)
}

class Property {
    val name: String
    val type: SchemaType
    val description: String?
    val required: Boolean
    val default: JsonPrimitive?
    constructor(name: String, type: SchemaType, description: String?, required: Boolean, default: JsonPrimitive?)
}

/**
 * Immutable. The agent SDK builds its validators from [toSchema] (RFC-0008 §4.5); the renderer's
 *  message ingress does not use this class. A caller that feeds it agent input owns the size limit,
 *  because [fromJson] takes an already-parsed document. [Invariant] An instance built through the
 *  constructor has skipped every check [fromJson] makes (identifier rules, JSON types); only
 *  [fromJson] output is safe for a document from an untrusted source. [Invariant] [toSchema] follows
 *  upstream's `Catalog.catalog_schema` up to its reference rewriting: external `$ref`s stay as
 *  written and no shared type definitions are injected. [Invariant] [fromJson] keeps only the
 *  entries a document's own `$defs.anyComponent`/`anyFunction` union lists (every entry when the
 *  document has no such union), as upstream does, and it does not inline local `$ref`s. [Invariant]
 *  [fromJson] follows no `$ref`. It reads fixed levels (document, section, entry, property keys)
 *  and, from v1.0 on, walks `components`, `functions` and `$defs` once, iteratively
 *  ([firstExternalRef]), so its work is linear in the document. [Invariant] [schemaId] is the
 *  document's `$id` (null when absent or not a string). [Invariant] A [derive]d catalog is as safe
 *  as [fromJson] output when its source is. [Invariant] [fromJson] refuses, from v1.0 on, a `$ref`
 *  that points outside the document ([firstExternalRef]); a catalog never links to another one.
 */
class RcCatalog {
    val catalogId: String
    val protocolVersion: String
    val components: Map<String, JsonObject>
    val functions: Map<String, JsonObject>
    val theme: JsonObject
    val definitions: JsonObject
    val instructions: String?
    val declaredProtocolVersion: String?
    val schemaId: String?
    val metadata: JsonObject?
    fun componentMetadata(name: String): JsonObject?
    fun ontologyOf(componentName: String): ComponentOntology
    fun derive(catalogId: String, components: List<RcCatalog.Entry>?, functions: List<RcCatalog.Entry>?, instructions: String?): RcCatalog
    fun validationSchema(): JsonObject
    fun toSchema(): JsonObject
    constructor(catalogId: String, protocolVersion: String, components: Map<String, JsonObject>, functions: Map<String, JsonObject>, theme: JsonObject, definitions: JsonObject, instructions: String?, declaredProtocolVersion: String?, schemaId: String?, metadata: JsonObject?)
}

/**
 * [RcCatalogMetadataException] is the subclass for component metadata.
 */
open class RcCatalogException : IllegalArgumentException {
    constructor(message: String)
}

class RcCatalogMetadataException : RcCatalogException {
    constructor(message: String)
}

sealed interface SchemaType {
}

/**
 * [type] is built on first use, so definitions may refer to each other in a cycle.
 */
class TypeDef {
    val name: String
    val description: String?
    val type: Function0<SchemaType>
    constructor(name: String, description: String?, type: Function0<SchemaType>)
}

/**
 * catalog at the pin in `contract/a2ui/PROVENANCE.md` (`validationSchema` of the published v1
 *  catalog): arrays in upstream's order, key order unspecified. [Invariant] It is a schema document,
 *  not a catalog definition a `CatalogValidator` loads; the runtime validates basic surfaces against
 *  the published catalog, never against this document.
 */
// [Invariant] [catalogSchema] is structurally equal to upstream's validation schema of the basic
object TypedBasicCatalog {
    fun catalogSchema(): JsonObject
    // [Invariant] [catalogSchema] is structurally equal to upstream's validation schema of the basic
    constructor()
}

/**
 * Pure and deterministic. `$defs` holds the definitions reachable from [components] and [functions]
 *  plus the generated `anyComponent` and `anyFunction` unions, whose `oneOf` follows the order of
 *  the two lists.
 * 
 *  @throws NoSuchElementException when a function of [functions] has no entry in [meta].
 */
fun catalogSchema(catalogId: String, components: List<ComponentDecl>, functions: List<FunctionDecl>, meta: CatalogMeta): JsonObject

/**
 * reversible · confirm at the tag gate
 */
fun collectModifierRequiredScopes(defs: JsonObject, extensionTypes: JsonObject?, components: Map<String, JsonObject>): Map<String, Set<String>>

/**
 * not from the platform, and give CPython's `str.isidentifier()` verdict of that version.
 *  names: blank-rendering letters such as U+3164, the invisible U+200C and U+200D after the first
 *  character, variation selectors and cross-script homoglyphs are valid identifiers, and names are
 *  not normalised.
 */
// [Invariant] Exact for Unicode 17.0 on every platform: the properties come from the tables below,
// [Invariant] A lone or reversed surrogate is refused. [Invariant] Not a defence against look-alike
fun isUax31Identifier(name: String): Boolean

/**
 * It is the document the agent SDK's `protocolReferencedDocuments` ships.
 */
// [Invariant] Its `$defs` equal the vendored file's; `CommonTypesDriftTest` fails when they differ.
val publishedCommonTypes: JsonObject

// package dev.fediim.anysdui.validation
/**
 * Null for anything else, so no platform parser decides what `"3d"`, `" 3 "`, `"0x10"` or `"+3"` mean; null too for a number that is not finite and, with [whole], for a fraction. Ingress and evaluation both read a bound with this function, as do the `numeric` value under test and the `length` and `numeric` expression functions. Text longer than [MAX_CHECK_NUMBER_CHARS] is no number.
 */
fun checkBoundOrNull(primitive: JsonPrimitive, whole: Boolean): Double?

/**
 * An invalid `motion` is dropped by itself, the rest of the theme still applies.
 * 
 *  never hides the theme's errors. [Invariant] A summary error at `basePath` (more than 100 theme
 *  errors) lies outside `/motion` and so drops the whole theme; the shipped schemas cannot reach it
 *  with motion alone.
 */
// [Invariant] Never throws. [Invariant] Each scope has its own 100-error cap, so a motion flood
fun checkThemeSpec(themeObj: JsonObject, surfaceId: String, basePath: String): ThemeCheck

/**
 * A non-string value of either key reads as absent for that key.
 */
fun JsonObject.componentCatalogId(): String?

/**
 * A number `7` gives "7", `true` gives "true" and JSON `null` gives "null". Returns null when `id` is missing, an object or an array.
 * 
 *  function, so they agree on which component an id names. `ComponentIdReadGuardTest` fails on any
 *  other raw read of a component id from a JSON object in the runtime and validation main sources.
 *  the defect.
 */
// [Invariant] Storage, integrity, limits and validation all read component ids through this
fun componentIdOf(component: JsonObject): String?

/**
 * Whether a string may stand for a number at all is the caller's rule.
 */
fun JsonPrimitive.decimalOrNull(): Double?

/**
 * The platform's `String.toDoubleOrNull` read the first of those on JVM only, the second on Kotlin/JS only and the next three on all of them.
 * 
 *  through this function or [checkBoundOrNull], so that no platform parser decides what a payload
 *  means. [Invariant] A text of the grammar that is out of a Double's range (`1e999`) is returned as
 *  an infinity; the caller judges the range.
 */
// [Invariant] Every number AnySDUI reads from untrusted JSON as a floating-point value is read
fun decimalOrNull(text: String): Double?

/**
 * Throws [SduiDecodeException] on missing required width or when neither color nor brush is
 *  provided.
 */
fun decodeBorderSpec(borderElement: JsonElement?): BorderSpec

/**
 * present but malformed.
 */
// [Invariant] Returns null when [prop] is absent from [node]. Throws [SduiDecodeException] if
fun decodeBorderSpec(node: ComponentNode, prop: String): BorderSpec?

/**
 * is read as absent, and such a stop is left out, so `stops` can be shorter than `colors`. Throws
 *  [SduiDecodeException] on missing required fields, non-object input, or unknown brush types.
 */
// [Invariant] No coordinate, radius or stop is infinite: one that is not finite as a 32-bit float
fun decodeBrushSpec(brushElement: JsonElement?): BrushSpec

/**
 * present but malformed.
 */
// [Invariant] Returns null when [prop] is absent from [node]. Throws [SduiDecodeException] if
fun decodeBrushSpec(node: ComponentNode, prop: String): BrushSpec?

/**
 * remain unresolved. [Invariant] An `alpha` that is not written as a JSON number (`"+0.5"`, `".5"`,
 *  `0.5f`), quoted or not, is read as absent on every target. Throws [SduiDecodeException] on
 *  malformed hex literals or missing values.
 */
// [Invariant] Literal hex values are parsed into an ARGB value, with any `alpha` applied; tokens
fun decodeColorSpec(colorElement: JsonElement?): ColorSpec

/**
 * shapes.
 */
// [Invariant] Never throws; gracefully returns an empty [ComponentOverrideSpec] on unexpected JSON
fun decodeComponentOverrideSpec(element: JsonElement?): ComponentOverrideSpec

// [Invariant] Never throws; supports modifier as a `JsonArray` or a single `JsonObject`.
fun decodeComponentStyleSpec(element: JsonElement?): ComponentStyleSpec

/**
 * (`1e39`) is read as a token of that text, which no theme declares, so it resolves to the
 *  fallback. Throws [SduiDecodeException] on malformed dimension input.
 */
// [Invariant] A [DimenSpec.Literal] is finite: a number that is not finite as a 32-bit float
fun decodeDimenSpec(dimenElement: JsonElement?): DimenSpec

/**
 * present but malformed.
 */
// [Invariant] Returns null when [prop] is absent from [node]. Throws [SduiDecodeException] if
fun decodeDimenSpec(node: ComponentNode, prop: String): DimenSpec?

/**
 * (`1e39`) is read as a token of that text, which no theme declares, so it resolves to the
 *  fallback. Throws [SduiDecodeException] on missing required fields or unexpected types.
 */
// [Invariant] A [ElevationSpec.Literal] is finite: a number that is not finite as a 32-bit float
fun decodeElevationSpec(elevationElement: JsonElement?): ElevationSpec

/**
 * present but malformed.
 */
// [Invariant] Returns null when [prop] is absent from [node]. Throws [SduiDecodeException] if
fun decodeElevationSpec(node: ComponentNode, prop: String): ElevationSpec?

/**
 * Accepts the array form and the single-object shorthand. A structural defect — an op that is not
 *  an object, or an op missing required fields — is a failure, so the caller can render an error
 *  component in place. An *unrecognised* op type is not: it decodes to [ModifierOp.Unknown] and is
 *  reported.
 * 
 *  to call from inside a `runCatching` decode step or directly. [Invariant] No decoded op holds an
 *  infinite float: a number that is not finite as a 32-bit float (`1e39`) is read as a missing one,
 *  on every target, and an `aspectRatio` whose ratio is not above zero is a failure. [Invariant]
 *  Decodes at most [CatalogValidator.MAX_MODIFIER_OPS] + 1 ops of an array: a longer one still shows
 *  its caller that it is over the cap, and an op past those is not read, so a malformed one there is
 *  no failure.
 */
// [Invariant] Never throws. Every failure is carried in the returned [Result], so this stays safe
fun decodeModifierOps(element: JsonElement?): Result<List<ModifierOp>>

/**
 * generated renderers use this overload rather than the [JsonElement] one — their modules depend on
 *  `anysdui-runtime` without inheriting its serialization dependency.
 */
// [Invariant] Keeps `kotlinx.serialization` off the caller's compile classpath, which is why
fun decodeModifierOps(node: ComponentNode, prop: String): Result<List<ModifierOp>>

/**
 * Throws [SduiDecodeException] on missing required fields or unknown shape types.
 */
fun decodeShapeSpec(shapeElement: JsonElement?): ShapeSpec

/**
 * present but malformed.
 */
// [Invariant] Returns null when [prop] is absent from [node]. Throws [SduiDecodeException] if
fun decodeShapeSpec(node: ComponentNode, prop: String): ShapeSpec?

/**
 * truncated, on every target: `399.99999999` is 400 on Kotlin/JS too. It is not range-checked here
 *  (`1e39` is `Int.MAX_VALUE`). [Invariant] A `fontWeight` that is neither an integer to
 *  kotlinx-serialization's lexer (`"0400"`, `" 400"` and `"4e2"` are 400) nor written as a JSON
 *  number (`"+400"`, `"400."`, `"400f"`) is read as absent on every target, and so is a `fontSize`,
 *  `lineHeight` or `letterSpacing` that is not written as a JSON number. [Invariant] `fontSize`,
 *  `lineHeight` and `letterSpacing` are finite or null: a number that is not finite as a 32-bit
 *  float is read as absent. Throws [SduiDecodeException] on unexpected element shapes.
 */
// [Invariant] A `fontWeight` that is not an integer literal is rounded to a 32-bit float and then
fun decodeTextStyleSpec(styleElement: JsonElement?): TextStyleSpec

/**
 * present but malformed.
 */
// [Invariant] Returns null when [prop] is absent from [node]. Throws [SduiDecodeException] if
fun decodeTextStyleSpec(node: ComponentNode, prop: String): TextStyleSpec?

// [Invariant] Never throws; returns [Result.failure] on structural defects.
fun decodeThemeSpec(element: JsonElement?): Result<ThemeSpec>

/**
 * [FailureMode] Returns [Result.failure] with [IllegalArgumentException] if [validateXrPanelSpec]
 *  reports any validation error.
 */
fun decodeXrPanelSpec(panelObj: JsonObject): Result<XrPanelSpec>

/**
 * Null stays null.
 * 
 *  text in an `A2uiError` message, exception or diagnostic goes through. Documented exceptions: the
 *  protocol module's own `echoed` (no path to validation), the agent's prompt sanitisers (a stricter
 *  rule for text that reaches a model) and the server's `sanitize` (JVM prompt text).
 * 
 *  no category lookup for a code point. Default-ignorable characters outside the format category
 *  (U+FE0F, U+034F, U+3164, U+2800, U+E0100) are kept too: they cannot forge a line, only hide
 *  characters.
 */
// [Invariant] [echoedText], or [echoedId] for an id, is the one helper that agent- or model-chosen
// [Invariant] Other supplementary format characters (U+1D173..U+1D17A) are kept: common Kotlin has
fun echoedId(id: String?): String?

/**
 * Returns [text] cut to at most [maxChars] characters plus `…`, with each of the following replaced
 *  by U+FFFD so an agent-supplied text cannot forge or hide text in a log: C0 and C1 controls,
 *  U+2028 and U+2029, every BMP format character (bidirectional controls, zero-width characters, the
 *  byte-order mark), a surrogate pair in the tag block U+E0000..U+E007F, and any lone surrogate. A
 *  cut that would end on the first half of a surrogate pair drops that half.
 * 
 *  error's diagnostics text (512) differ only in [maxChars].
 */
// [Invariant] The same rule at every bound: [echoedId] (64), a diagnostics line (1,024) and an
fun echoedText(text: String, maxChars: Int): String

// [Invariant] Omits defaults, variants, or states when empty or unconfigured.
fun encodeComponentOverrideSpec(override: ComponentOverrideSpec): JsonObject

// [Invariant] Omits empty or null fields to produce minimal JSON representations.
fun encodeComponentStyleSpec(spec: ComponentStyleSpec): JsonObject

/**
 * unconfigured token categories to minimize payload size.
 */
// [Invariant] Round-trips losslessly through [decodeThemeSpec]. [Invariant] Omits empty or
fun encodeThemeSpec(theme: ThemeSpec): JsonObject

/**
 * Run it before handing untrusted text to a decoder: kotlinx.serialization's tree reader, and
 *  `toString` and `equals` of the tree it builds, recurse once per level, and Kotlin/Native cannot
 *  catch the stack overflow. [Invariant] One pass, no recursion, no allocation; never throws; stops
 *  at the first level past [maxDepth]. Says nothing about whether [text] is valid JSON. Surplus
 *  closers give no credit. [Anti-Pattern] Do not rely on it in front of a `Json` with `isLenient` or
 *  `allowComments`: it reads strings as the strict [dev.fediim.anysdui.protocol.A2uiJson] does, and
 *  was compared with that configuration only.
 */
fun exceedsJsonDepth(text: String, maxDepth: Int): Boolean

/**
 * Shared with `SurfaceHost`, which asks it before it measures an agent's theme as text.
 */
// [Invariant] No recursion; never throws; stops at the first element past [maxDepth].
fun exceedsJsonDepth(root: JsonElement, maxDepth: Int): Boolean

/**
 * Stampers skip such a component so that no output carries both forms, which canonicalisation
 *  refuses ([canonicalComponentEnvelope]).
 */
fun JsonObject.hasComponentCatalogId(): Boolean

/**
 * For a sender that must name each bad id; [strictMessageErrors] names only the first.
 */
fun isComponentIdentifier(id: String): Boolean

/**
 * Compose's `weight()` throws on zero, a negative number and NaN; an infinite weight is skipped by choice, since it is never a layout an agent meant.
 * 
 *  validation rejects the same values, except that a top-level `weight` for which [isZeroWeight]
 *  holds is legal and means no weight; but a host may run without a validator. [Invariant] [weight]
 *  is judged as a 32-bit float on every target: on Kotlin/JS a Float is a JS number that
 *  `Double.toFloat()` does not narrow, so `1e39` would be finite and `1e-50` above zero there only.
 */
// [Invariant] Every agent-supplied weight passes through here before `weight()` is called;
fun isUsableWeight(weight: Float): Boolean

/**
 * A top-level `weight` of zero is CSS flex-grow 0: legal, and drawn as no weight.
 */
fun isZeroWeight(weight: Float): Boolean

/**
 * Six digits are opaque.
 * 
 *  last; this does not.
 * 
 *  form of this parse would otherwise surface as an uncaught `NumberFormatException`.
 */
// [Invariant] The 8-digit form is alpha first: `#80FF0000` is half-transparent red. CSS puts alpha
// [Invariant] Rejects a correct-length value containing non-hex characters, which the arithmetic
fun parseHexArgbOrNull(hex: String): Int?

/**
 * [subject] names the item in the no-default message, e.g. `Component 'c1'`. [otherVersions] maps a catalog id the host has but built for another protocol version to that version.
 * 
 *  surface '<surfaceId>'.", carrying both phrasings upstream's cases expect, and no id with no
 *  default on the surface reads "has no default catalogId": the wording of v1.0's `CatalogError`.
 *  [catalogKey] is the key [explicit] was read from, `@catalogId` for a component, and names it in
 *  the message and the path suffix.
 */
// [Invariant] An unheld catalog reads "Catalog not found: <id>. Catalog '<id>' is not supported by
fun resolveCatalog(explicit: JsonElement?, surfaceDefault: String?, held: Collection<String>, surfaceId: String, subject: String, otherVersions: Map<String, String>, catalogKey: String): CatalogResolution

/**
 * [defaultStateLayers.opacityFor].
 */
// [Invariant] Returns `null` if [stateLayer] is null or contains no usable `color` reference.
// [Invariant] If `opacity` is omitted in [stateLayer], inherits default opacity from
fun resolveStateLayerBackgroundOp(state: SduiState, stateLayer: JsonObject?, defaultStateLayers: StateLayers): JsonObject?

/**
 * on an sRGB colour on the same target: the product is clamped to 0..1 and rounded half up to a
 *  byte, so no factor throws (`ColorAlphaParityTest`). [Invariant] Not the same byte on every
 *  target: the product is not narrowed to a 32-bit float, so on Kotlin/JS, where a Float is a JS
 *  number, 264 of 256,256 in-range results differed by one from the 32-bit result (measured). Parity
 *  with Compose on the target is the contract.
 */
// [Invariant] The alpha byte is what Compose gives for `color.copy(alpha = color.alpha * factor)`
fun scaledAlpha(argb: Int, factor: Float): Int

/**
 * Any error means the host drops the message.
 * 
 *  skips it; the caller decides which component the host would take as the root. A caller that
 *  passes every candidate id as [messageIds] judges the whole surface.
 */
// [Invariant] Reachability is skipped when [rootId] is null or not in [candidate], as the host
fun strictGraphErrors(validator: SduiValidator, candidate: Map<String, JsonObject>, messageIds: Set<String>, rootId: String?, surfaceId: String, catalogId: String?): List<A2uiError>

/**
 * Any error means the host drops the whole message.
 */
fun strictMessageErrors(components: List<JsonObject>, surfaceId: String): List<A2uiError>

/**
 * @throws IllegalArgumentException if registrations list is empty, or, for two or more, if a
 *    `catalogId` is blank or two are equal.
 */
fun List<CatalogRegistration<*>>.toValidator(): SduiValidator

/**
 * made of printable ASCII without backslashes, with no userinfo, a host of non-empty labels of
 *  ASCII letters, digits and inner `-`, and a port absent or 1–65535 without a leading zero. The
 *  result is therefore plain ASCII and safe to show. [Invariant] The shown host is the one a browser
 *  opens: a host whose last label is a number (`2130706433`, `0x7f.1`, `1.1`) is refused unless it
 *  is a dotted quad of four decimal numbers 0–255 without leading zeros, because browsers rewrite
 *  the other forms to a different address. [Invariant] Stricter than RFC-0004 A.7.2 in two places: a
 *  relative URL is refused on every target, the web included, and a non-ASCII host is refused rather
 *  than shown in punycode. An `xn--` label is shown as written. Loopback and private addresses are
 *  not refused.
 */
// [Invariant] Accepts only an absolute `http://` or `https://` URL of at most 8 192 characters,
fun urlHandOffHost(url: String): String?

/**
 * Enforces caps on token counts (<= 256 per kind), components (<= 64), modifier ops (<= 32 per
 *  style block), alias hops (<= 8), circular alias detection, hex color validation, font family
 *  allowlist, and state layer bounds.
 * 
 *  at most 100 errors plus one at `basePath` that counts the rest, and another 100 plus one at
 *  `basePath/motion` for the `motion` section (the cap is per scope), and cuts every name or value
 *  of the theme echoed in a `message` or `path` to 64 characters plus `…`. [Invariant] Error paths
 *  are prefixed with `basePath`, by default the `createSurface` theme path
 *  (`/metadata/extensions/anysdui_theme`); pass `basePath` when validating a theme from any other
 *  source.
 */
// [Invariant] Never throws; emits spec-compliant [A2uiError.Validation] errors. [Invariant] Returns
fun validateThemeSpec(themeObj: JsonObject, surfaceId: String, basePath: String): List<A2uiError.Validation>

/**
 * A [CatalogValidator] and a [CompositeCatalogValidator] run with the bucket; any other validator
 *  runs its own 4-argument `validateTree`, without it. The leaf work of the message is capped at
 *  `MAX_LEAF_PATTERN_STEPS` regex steps whatever the bucket holds.
 */
fun SduiValidator.validateTreeWithRegexBudget(components: List<JsonObject>, surfaceId: String, mode: ValidationMode, defaultCatalogId: String?, regexBudget: RegexStepBudget?): ValidationResult

/**
 * [Bounds] `widthDp` and `heightDp` integer in `200..4096`; `offsetDp.{x,y,z}` finite float in
 *  `-2000.0..2000.0`; `movable` and `resizable` booleans; `passthrough` in `{"inherit", "preferred",
 *  "disabled"}`; unknown keys rejected (`additionalProperties: false`) with keys cut via [echoedId].
 */
// [Invariant] Never throws on arbitrary [JsonObject] input; returns an empty list when valid.
fun validateXrPanelSpec(panelObj: JsonObject, surfaceId: String, basePath: String): List<A2uiError.Validation>

// package dev.fediim.anysdui.validation.validation
/**
 * [CallableFrom.RENDERER_ONLY], the schema default, so a catalog can only narrow what the agent may
 *  call. [Invariant] [requiresUserActivation] is true only for a JSON `true` under that key.
 */
// [Invariant] [allowedCallers] is the spec `allowedCallers` key; absent or unrecognised it is
data class FunctionDefinition {
    val name: String
    val returnType: String
    val argsSchema: JsonObject
    val allowedCallers: CallableFrom
    val requiresUserActivation: Boolean
}

/**
 * A cut path is these characters plus [CUT_MARK]. Shared with `SurfaceHost`, which cuts the path of an error it keeps.
 */
const val MAX_ERROR_PATH_CHARS: Int

fun cutPath(path: String): String

/**
 * of its own, and by the host's component-metadata rule (`SurfaceHost.apply`) for every component.
 *  Checks the shape and the keys only; the count and size bounds are the host's.
 */
// [Invariant] Called by the catalog validator for a component that declares no `metadata` property
fun validateComponentMetadata(value: JsonElement, surfaceId: String, path: String, errors: MutableList<A2uiError.Validation>): Unit

/**
 * The rule for a component's `metadata` and for a `createSurface`'s.
 * 
 *  the rest, so a message of many bad keys cannot amplify into as many errors.
 */
// [Invariant] Appends at most [MAX_COMPONENT_ERRORS] key errors, then one error at [path] counting
fun validateMetadataExtensionKeys(extensions: JsonObject, surfaceId: String, path: String, errors: MutableList<A2uiError.Validation>): Unit

```

## L3 — Guardrails
- [Anti-Pattern]: Do not declare default parameter values on implementation overrides; defaults
belong to this interface. [Anti-Pattern] Do not rely on the `defaultCatalogId` default for a
multi-catalog validator: it is null there, so every component must name its catalog. Pass the
surface's default. [Recipe] Validate component tree in SurfaceHost
```
val result = validator.validateTree(components, surfaceId, ValidationMode.LENIENT, createSurface.catalogId)
```
- [Anti-Pattern]: Do not merge catalog definitions into one schema; compose individual validators to
prevent `$defs` collisions. [Recipe] Compose validators for SurfaceHost ingress
```
val compositeValidator = CompositeCatalogValidator.of(foundationValidator, designsystemValidator)
val host = SurfaceHost(validator = compositeValidator)
```
- [Anti-Pattern]: Do not read a pass as proof the fetched bytes came from an allowlisted host; the
redirect limitation in [ModelSourcePolicy] applies here unchanged. [Invariant] `validateTree`
stays within the bound the catalog validators keep: the delegate's errors followed by the guard's
own list at most 256, and one last error at `/components` counts the rest, including what the
delegate had already counted. [Recipe] see [ModelSourcePolicy]
- [Anti-Pattern]: Expecting an action fired from an effect or a load callback (such as
`Model3D.onLoadError`) to run a function registered here: it is not a user activation.
- [Anti-Pattern]: Narrowing it to strings here: a string-only check beside any-primitive storage is
the defect.
- [Anti-Pattern]: Never invoke [ChecksEvaluator] directly from UI composable renderers. Use
`RenderScope.evaluateChecks`, `RenderScope.isNodeError`, or `RenderScope.nodeErrorMessage` so
that layer-4 theme overrides and accessibility semantics are consistently resolved.
- [Anti-Pattern]: Registering an agent-callable function that changes a theme or mode through
`SurfaceState.updateTheme` or `SurfaceState.updateMode` without checking
[FunctionHost.themePolicy] in its handler: those two are the host's own path and skip the
policy, which the built-in `setTheme` and `setThemeMode` apply.

## L3 — Design Tokens
None.

## L3 — Recipes
### A 100 ms duration and a transition that uses it
```kotlin
val motion = ThemeMotion(
durations = mapOf("short2" to MotionDurationToken(millis = 100)),
defaultTransition = MotionTransition(duration = "short2"),
)
```

### Decode before composing, then apply inside it
```kotlin
val ops = decodeModifierOps(node["modifier"]).getOrElse { return scope.RenderErrorComponent(node, it) }
Box(modifier = scope.modifier(node, ops))
```

### Untitled Recipe
```kotlin
val result = ChecksEvaluator.evaluateRule(ruleElem, node, scope)
if (!result.isValid) {
// Surface error message from result.message
}
```

### Untitled Recipe
```kotlin
val result = ChecksEvaluator.evaluateRule(ruleElem, node, scope)
if (!result.isValid) {
// Surface error message from result.message
}
```

