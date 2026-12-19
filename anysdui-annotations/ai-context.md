# Module Context: anysdui-annotations
Annotations marking composables as SDUI components.

> Compiled automatically — do not edit. (SAKL-JSON schema v2 / AI-First Documentation spec v1.0)

## L1 — Symbol Index
enum dev.fediim.anysdui.annotations.ResType — Types of resources supported by the design system. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:151-166)
class dev.fediim.anysdui.annotations.SduiAction — Overrides or specifies the action name associated with a callback parameter. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:200)
enum dev.fediim.anysdui.annotations.SduiAlignment — Alignment options for SDUI layout containers (e.g. Box). (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:332-342)
class dev.fediim.anysdui.annotations.SduiAllowedChildren — Restricts which child component types this `@SduiComponent` may contain, emitted as A2UI v1.0 `allowedChildren` (reversible · confirm at the tag gate). (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/OntologyAnnotations.kt:57)
class dev.fediim.anysdui.annotations.SduiAllowedParents — Restricts which parent component types may contain this `@SduiComponent`, emitted as A2UI v1.0 `allowedParents` (reversible · confirm at the tag gate). (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/OntologyAnnotations.kt:47)
class dev.fediim.anysdui.annotations.SduiCatalog — Declares catalog-level metadata and design guidance instructions for an SDUI component catalog. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:25)
class dev.fediim.anysdui.annotations.SduiCheckable — Makes the component accept `checks`: its schema gains `common_types.json#/$defs/Checkable` in `allOf`. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:272)
class dev.fediim.anysdui.annotations.SduiChild — Makes a composable slot hold exactly one child: the property is emitted as `common_types.json#/$defs/Child` (one component id) instead of `ChildList`. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:262)
class dev.fediim.anysdui.annotations.SduiChildren — Designates a lambda value parameter as a slot for nested SDUI child components. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:251)
class dev.fediim.anysdui.annotations.SduiComponent — Marks a Composable function as a Server-Driven UI (SDUI) component. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:50)
class dev.fediim.anysdui.annotations.SduiDefault — Supplies a fallback Kotlin expression string as the default value during code generation. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:315)
class dev.fediim.anysdui.annotations.SduiExample — Attaches one worked example to an `@SduiComponent` function: a complete A2UI agent-to-renderer message list that agents copy as a few-shot sample. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:94)
enum dev.fediim.anysdui.annotations.SduiHorizontalAlignment — Horizontal alignment options for vertical layouts (e.g. Column). (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:345-349)
enum dev.fediim.anysdui.annotations.SduiHorizontalArrangement — Horizontal arrangement options for horizontal layouts (e.g. Row, FlowRow). (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:359-366)
class dev.fediim.anysdui.annotations.SduiIgnore — Excludes a parameter or a function from being processed as part of the SDUI contract. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:148)
class dev.fediim.anysdui.annotations.SduiPreferred — Marks what an agent should prefer: on an `@SduiComponent` function a preferred component, on a parameter a property agents should set. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:131)
class dev.fediim.anysdui.annotations.SduiReadyWhenResolved — Declares that the component is not ready to draw until this parameter's property has a value. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:235)
class dev.fediim.anysdui.annotations.SduiRequiresScope — Declares the parent Compose receiver [scopes] required to use this parameter, emitted as a sorted distinct `"x-requiresScope"` string array (reversible · confirm at the tag gate). (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/OntologyAnnotations.kt:79)
class dev.fediim.anysdui.annotations.SduiRes — Marks a parameter as a theme-token reference of a specific [ResType]. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:184)
class dev.fediim.anysdui.annotations.SduiRole — Overrides the inferred semantic [role] and appends canonical [traits] for an `@SduiComponent` (reversible · confirm at the tag gate). (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/OntologyAnnotations.kt:33)
class dev.fediim.anysdui.annotations.SduiSchema — Replaces the generated property schema with [json], emitted verbatim. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:291)
class dev.fediim.anysdui.annotations.SduiScope — Declares or overrides the Compose receiver scope provided by a slot parameter, emitted as `"x-scope"` on the property schema (reversible · confirm at the tag gate). (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/OntologyAnnotations.kt:68)
enum dev.fediim.anysdui.annotations.SduiSemanticRole — Canonical semantic role of an `@SduiComponent` emitted into `metadata.extensions.anysdui_ontology.role` (reversible · confirm at the tag gate). (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/OntologyAnnotations.kt:10-19)
enum dev.fediim.anysdui.annotations.SduiTextAlign — Text alignment options. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:379-386)
enum dev.fediim.anysdui.annotations.SduiTextOverflow — Text overflow options. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:389-393)
class dev.fediim.anysdui.annotations.SduiTheme — Marks a class or object definition as a theme-tokens container for scanning. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:329)
class dev.fediim.anysdui.annotations.SduiUsage — States when an agent should, or should not, pick an `@SduiComponent`; emitted as the component's `x-usage` in `catalog.json`. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:104)
class dev.fediim.anysdui.annotations.SduiUserGesture — Declares that the component invokes this action callback only from the handler of the user's own input: a click, tap, key press or accessibility action. (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:216)
enum dev.fediim.anysdui.annotations.SduiVerticalAlignment — Vertical alignment options for horizontal layouts (e.g. Row). (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:352-356)
enum dev.fediim.anysdui.annotations.SduiVerticalArrangement — Vertical arrangement options for vertical layouts (e.g. Column, FlowColumn). (anysdui-annotations/src/commonMain/kotlin/dev/fediim/anysdui/annotations/Annotations.kt:369-376)

## L2 — Signatures & Contracts
```kotlin
package dev.fediim.anysdui.annotations

import kotlin.enums.EnumEntries

enum ResType : Enum<ResType> {
    val entries: EnumEntries<ResType>
}

/**
 * Example:
 *  ```kotlin
 *  @SduiComponent
 *  @Composable
 *  fun DsButton(
 *      @SduiAction(name = "onClick") onClick: () -> Unit
 *  )
 *  ```
 */
annotation class SduiAction : Annotation {
    val name: String
    constructor(name: String)
}

enum SduiAlignment : Enum<SduiAlignment> {
    val entries: EnumEntries<SduiAlignment>
}

/**
 * Fails KSP compilation if [children] is empty or any entry is not a UAX #31 identifier.
 */
annotation class SduiAllowedChildren : Annotation {
    val children: Array<out String>
    constructor(children: String)
}

/**
 * Fails KSP compilation if [parents] is empty or any entry is not a UAX #31 identifier. Use
 *  `"Surface"` to allow placement as the top-level root component of a surface.
 */
annotation class SduiAllowedParents : Annotation {
    val parents: Array<out String>
    constructor(parents: String)
}

/**
 * Sourced by the processor to populate `catalogId`, `title`, `description`, and `instructions` in
 *  the generated `catalog.json`.
 * 
 *  `instructions` is the fallback source: the `anysdui.instructions` KSP option (the text of the
 *  module's `catalog-instructions.md`) is the primary one. Declaring both non-blank fails the build.
 * 
 *  Example:
 *  ```kotlin
 *  @SduiCatalog(
 *      catalogId = "urn:anysdui:compose-material3:1.13.0",
 *      title = "Compose Material 3",
 *      description = "Material 3 components",
 *      instructions = "Use Row and Column for container layouts."
 *  )
 *  class Material3Catalog
 *  ```
 */
annotation class SduiCatalog : Annotation {
    val catalogId: String
    val title: String
    val description: String
    val instructions: String
    constructor(catalogId: String, title: String, description: String, instructions: String)
}

/**
 * The component declares no `checks` parameter; the runtime evaluates the rules.
 */
annotation class SduiCheckable : Annotation {
    constructor()
}

// [Invariant] Only valid on a `@Composable` lambda parameter; on any other type the build fails.
annotation class SduiChild : Annotation {
    // [Invariant] Only valid on a `@Composable` lambda parameter; on any other type the build fails.
    constructor()
}

/**
 * Example:
 *  ```kotlin
 *  @SduiComponent
 *  @Composable
 *  fun DsCard(
 *      @SduiChildren content: @Composable ColumnScope.() -> Unit
 *  )
 *  ```
 */
annotation class SduiChildren : Annotation {
    constructor()
}

/**
 * The compiler processor will scan functions annotated with this to construct the design catalog
 *  schema. A component also annotated `@Deprecated(message)` is emitted with `deprecated: true` and
 *  the message as `x-deprecated-reason`; a blank message fails the build. The generated renderer
 *  calls the annotated function by its own name, whatever [name] says; [name] is only the catalog
 *  and wire name.
 * 
 *  Example:
 *  ```kotlin
 *  @SduiComponent(name = "DsButton")
 *  @Composable
 *  fun DsButton(...)
 *  ```
 */
annotation class SduiComponent : Annotation {
    val name: String
    constructor(name: String)
}

/**
 * Used because Kotlin compiler defaults are not fully readable via standard KSP symbol processing.
 *  The expression is pasted into the generated renderer, where the parameter's own type resolves by
 *  simple name unless another parameter type (or a renderer import) shares that simple name; any
 *  other type needs its fully qualified name. When a component takes a theme-token parameter, each
 *  `@SduiTheme` declaration of the catalog also resolves by simple name, unless that name clashes
 *  with a renderer import or a parameter type. A nested type is imported as `pkg.Outer.Inner`, so
 *  write `Inner.X` or the fully qualified name, not `Outer.Inner.X`.
 * 
 *  Example:
 *  ```kotlin
 *  @SduiComponent
 *  @Composable
 *  fun DsColumn(
 *      @SduiDefault("8") spacing: Int = 8
 *  )
 *  ```
 */
annotation class SduiDefault : Annotation {
    val expression: String
    constructor(expression: String)
}

/**
 * [json] is a JSON array for one surface: `createSurface` first (with a `surfaceId` and no
 *  `catalogId`; the processor writes the catalog's id), then `updateComponents` / `updateDataModel`
 *  for the same surface. It must use the annotated component and one node with id `root`. It must be
 *  a compile-time constant, so a raw string without `trimIndent()`. [name] is kebab-case and unique
 *  in the catalog; it becomes the file name.
 * 
 *  Emitted as the KSP resource `examples/<name>.json`. A component's `x-example` in `catalog.json`
 *  is its first node in its own example, or else its first node across the catalog's examples in
 *  name order. At most one per function.
 * 
 *  The processor checks structure only and fails the build with the JSON Pointer and the expected
 *  value: envelope shape, ids, component names, declared and required properties, enum literals,
 *  child ids (single and list children), unquoted values that are not JSON and numbers no 64-bit
 *  float holds. A node may name another catalog with its own non-blank `@catalogId`; the processor
 *  does not check that node and never takes it as an `x-example`, so STRICT tests must. A node with
 *  this catalog's own id is refused. [Anti-Pattern] Treating a green build as STRICT-valid:
 *  bindings, tokens, modifiers, actions and checks are not checked here. Validate the generated
 *  lists with the runtime validator in STRICT mode in the catalog's own tests.
 */
annotation class SduiExample : Annotation {
    val name: String
    val json: String
    constructor(name: String, json: String)
}

enum SduiHorizontalAlignment : Enum<SduiHorizontalAlignment> {
    val entries: EnumEntries<SduiHorizontalAlignment>
}

enum SduiHorizontalArrangement : Enum<SduiHorizontalArrangement> {
    val entries: EnumEntries<SduiHorizontalArrangement>
}

/**
 * Example:
 *  ```kotlin
 *  @SduiComponent
 *  @Composable
 *  fun DsText(
 *      text: String,
 *      @SduiIgnore internalContext: Any
 *  )
 *  ```
 */
annotation class SduiIgnore : Annotation {
    constructor()
}

/**
 * Emitted as `x-preferred: true` on the component or on the property schema in `catalog.json`.
 * 
 *  It selects the generation profile only (RFC-0003 §4.3): a catalog with at least one marked
 *  component lists only the marked ones, and a component with at least one marked property lists its
 *  required properties and the marked ones. A catalog or component with no mark is listed whole. It
 *  never changes validation, the renderer or which components the catalog holds. A mark that changes
 *  nothing (a required parameter, an `@SduiIgnore`d one, a deprecated component) is allowed.
 * 
 *  Example:
 *  ```kotlin
 *  @SduiPreferred
 *  @SduiComponent
 *  @Composable
 *  fun DsButton(
 *      text: String,
 *      @SduiPreferred @SduiDefault("true") enabled: Boolean = true,
 *      @SduiDefault("null") note: String? = null,
 *  )
 *  ```
 */
annotation class SduiPreferred : Annotation {
    constructor()
}

/**
 * The generated renderer then reports the component as not ready (`CatalogRenderer.isReady`) while
 *  the property is present on the node and resolves to no value or JSON `null`: a bound path with no
 *  data yet, or a first agent call not yet answered. The surface draws its loading slot in the
 *  component's place, and the component is not rendered with the missing value.
 * 
 *  parameter's `@SduiDefault`, or its "is required" error, applies as before. [Invariant] There is
 *  no timeout and no failed state: a value that never arrives keeps the component loading.
 *  `value`/`onValueChange` pair of a two-way component, or a raw JSON parameter: none is a bound
 *  value, and the processor rejects it.
 */
// [Invariant] A node with no such property, after theme defaults are applied, is ready; the
annotation class SduiReadyWhenResolved : Annotation {
    // [Invariant] A node with no such property, after theme defaults are applied, is ready; the
    constructor()
}

/**
 * Fails KSP compilation when no non-blank scope name is given. Applies to `@SduiSchema` properties
 *  as well as standard parameters.
 */
annotation class SduiRequiresScope : Annotation {
    val scopes: Array<out String>
    constructor(scopes: String)
}

/**
 * Example:
 *  ```kotlin
 *  @SduiComponent
 *  @Composable
 *  fun DsText(
 *      text: String,
 *      @SduiRes(ResType.TYPOGRAPHY) style: TextStyle,
 *      @SduiRes(ResType.COLOR) color: Color
 *  )
 *  ```
 */
annotation class SduiRes : Annotation {
    val type: ResType
    constructor(type: ResType)
}

/**
 * Explicit [traits] are unioned with processor-derived traits (`has_children`, `two_way`,
 *  `interactive`, `checkable`, `requires_parent`, `bounded_children`), sorted, and emitted into
 *  `metadata.extensions.anysdui_ontology`.
 */
// [Invariant] Annotation-only schema metadata; never alters runtime rendering or code generation.
annotation class SduiRole : Annotation {
    val role: SduiSemanticRole
    val traits: Array<out String>
    constructor(role: SduiSemanticRole, traits: String)
}

/**
 * For schemas a Kotlin type cannot express, such as a `oneOf` union or a literal (non-dynamic)
 *  number. Nothing is added to it: put the property's `description` and `default` inside [json]. The
 *  generated renderer still decodes the parameter by its Kotlin type.
 * 
 *  unquoted value in [json] must be a JSON number a 64-bit float holds, `true`, `false` or `null`;
 *  otherwise the build fails. The processor may print a number in another form (`12.25E+2` as
 *  `1225.0`); digits beyond the precision of a 64-bit float are not checked. [Invariant] A Kotlin
 *  type the processor does not support still skips the whole component with a warning, as it does
 *  without this annotation. [Anti-Pattern] In a raw string write `$ref` as `${'$'}ref`: a bare
 *  `$ref` is a string template, which is not a constant.
 */
// [Invariant] [json] must parse as one JSON object; otherwise the build fails. [Invariant] An
annotation class SduiSchema : Annotation {
    val json: String
    constructor(json: String)
}

/**
 * Fails KSP compilation when [scope] is blank. Takes precedence over any scope inferred from an
 *  extension composable lambda receiver, and applies to `@SduiSchema` properties as well.
 */
annotation class SduiScope : Annotation {
    val scope: String
    constructor(scope: String)
}

/**
 * [wireName] is the lowercase wire token written to `catalog.json` and `CodeFirstComponent`
 *  schemas.
 */
enum SduiSemanticRole : Enum<SduiSemanticRole> {
    val wireName: String
    val entries: EnumEntries<SduiSemanticRole>
}

enum SduiTextAlign : Enum<SduiTextAlign> {
    val entries: EnumEntries<SduiTextAlign>
}

enum SduiTextOverflow : Enum<SduiTextOverflow> {
    val entries: EnumEntries<SduiTextOverflow>
}

/**
 * The declaration may have any name; the renderer imports it when a component takes a theme-token parameter.
 * 
 *  Example:
 *  ```kotlin
 *  @SduiTheme(ResType.COLOR)
 *  class DsColors(...)
 *  ```
 */
annotation class SduiTheme : Annotation {
    val type: ResType
    constructor(type: ResType)
}

/**
 * A blank [text] fails the build.
 */
annotation class SduiUsage : Annotation {
    val text: String
    constructor(text: String)
}

/**
 * The generated renderer then treats the action as a user activation, which lets it run a function
 *  that requires one, such as `openUrl`.
 * 
 *  or a load callback (such as an `onLoadError`): the agent could then trigger it without a gesture.
 *  Nothing checks the component body.
 */
// [Invariant] Fail-closed: a callback without this annotation is never a user activation.
annotation class SduiUserGesture : Annotation {
    // [Invariant] Fail-closed: a callback without this annotation is never a user activation.
    constructor()
}

enum SduiVerticalAlignment : Enum<SduiVerticalAlignment> {
    val entries: EnumEntries<SduiVerticalAlignment>
}

enum SduiVerticalArrangement : Enum<SduiVerticalArrangement> {
    val entries: EnumEntries<SduiVerticalArrangement>
}

```

## L3 — Guardrails
- [Anti-Pattern]: Annotating a `Modifier`, a composable slot, an action callback, the
`value`/`onValueChange` pair of a two-way component, or a raw JSON parameter: none is a bound
value, and the processor rejects it.
- [Anti-Pattern]: Annotating a callback the component invokes from composition, an effect, a timer
or a load callback (such as an `onLoadError`): the agent could then trigger it without a gesture.
Nothing checks the component body.
- [Anti-Pattern]: Do not combine with [SduiSchema] on the same parameter; the build fails.

## L3 — Design Tokens
None.

## L3 — Recipes
### Untitled Recipe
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
fun DsText(text: String) {}
```

