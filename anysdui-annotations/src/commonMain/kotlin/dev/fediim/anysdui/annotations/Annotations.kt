package dev.fediim.anysdui.annotations

/**
 * Declares catalog-level metadata and design guidance instructions for an SDUI component catalog.
 *
 * Sourced by the processor to populate `catalogId`, `title`, `description`, and `instructions` in
 * the generated `catalog.json`.
 *
 * `instructions` is the fallback source: the `anysdui.instructions` KSP option (the text of the
 * module's `catalog-instructions.md`) is the primary one. Declaring both non-blank fails the build.
 *
 * Example:
 * ```kotlin
 * @SduiCatalog(
 *     catalogId = "urn:anysdui:sample-designsystem:1.0.0",
 *     title = "Sample Design System",
 *     description = "Core components for sample UI",
 *     instructions = "Use DsRow and DsColumn for container layouts."
 * )
 * class SampleDesignSystemCatalog
 * ```
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FILE)
@Retention(AnnotationRetention.BINARY)
annotation class SduiCatalog(
    val catalogId: String = "",
    val title: String = "",
    val description: String = "",
    val instructions: String = "",
)

/**
 * Marks a Composable function as a Server-Driven UI (SDUI) component.
 *
 * The compiler processor will scan functions annotated with this to construct the design catalog
 * schema. A component also annotated `@Deprecated(message)` is emitted with `deprecated: true` and
 * the message as `x-deprecated-reason`; a blank message fails the build. The generated renderer
 * calls the annotated function by its own name, whatever [name] says; [name] is only the catalog
 * and wire name.
 *
 * Example:
 * ```kotlin
 * @SduiComponent(name = "DsButton")
 * @Composable
 * fun DsButton(...)
 * ```
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
annotation class SduiComponent(val name: String = "")

/**
 * Attaches one worked example to an `@SduiComponent` function: a complete A2UI agent-to-renderer
 * message list that agents copy as a few-shot sample.
 *
 * [json] is a JSON array for one surface: `createSurface` first (with a `surfaceId` and no
 * `catalogId`; the processor writes the catalog's id), then `updateComponents` / `updateDataModel`
 * for the same surface. It must use the annotated component and one node with id `root`. It must be
 * a compile-time constant, so a raw string without `trimIndent()`. [name] is kebab-case and unique
 * in the catalog; it becomes the file name.
 *
 * Emitted as the KSP resource `examples/<name>.json`. A component's `x-example` in `catalog.json`
 * is its first node in its own example, or else its first node across the catalog's examples in
 * name order. At most one per function.
 *
 * The processor checks structure only and fails the build with the JSON Pointer and the expected
 * value: envelope shape, ids, component names, declared and required properties, enum literals,
 * child ids (single and list children), unquoted values that are not JSON and numbers no 64-bit
 * float holds. A node may name another catalog with its own non-blank `@catalogId`; the processor
 * does not check that node and never takes it as an `x-example`, so STRICT tests must. A node with
 * this catalog's own id is refused. [Anti-Pattern] Treating a green build as STRICT-valid:
 * bindings, tokens, modifiers, actions and checks are not checked here. Validate the generated
 * lists with the runtime validator in STRICT mode in the catalog's own tests.
 *
 * [Recipe]
 *
 * ```kotlin
 * @SduiExample(
 *     name = "greeting",
 *     json = """[
 *       {"version": "1.0", "createSurface": {"surfaceId": "greeting"}},
 *       {"version": "1.0", "updateComponents": {"surfaceId": "greeting", "components": [
 *         {"id": "root", "component": "DsText", "text": "Hello"}
 *       ]}}
 *     ]"""
 * )
 * @SduiComponent
 * @Composable
 * fun DsText(text: String) {}
 * ```
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.SOURCE)
annotation class SduiExample(val name: String, val json: String)

/**
 * States when an agent should, or should not, pick an `@SduiComponent`; emitted as the component's
 * `x-usage` in `catalog.json`.
 *
 * A blank [text] fails the build.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.SOURCE)
annotation class SduiUsage(val text: String)

/**
 * Marks what an agent should prefer: on an `@SduiComponent` function a preferred component, on a
 * parameter a property agents should set. Emitted as `x-preferred: true` on the component or on the
 * property schema in `catalog.json`.
 *
 * It selects the generation profile only (RFC-0003 §4.3): a catalog with at least one marked
 * component lists only the marked ones, and a component with at least one marked property lists its
 * required properties and the marked ones. A catalog or component with no mark is listed whole. It
 * never changes validation, the renderer or which components the catalog holds. A mark that changes
 * nothing (a required parameter, an `@SduiIgnore`d one, a deprecated component) is allowed.
 *
 * Example:
 * ```kotlin
 * @SduiPreferred
 * @SduiComponent
 * @Composable
 * fun DsButton(
 *     text: String,
 *     @SduiPreferred @SduiDefault("true") enabled: Boolean = true,
 *     @SduiDefault("null") note: String? = null,
 * )
 * ```
 */
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.SOURCE)
annotation class SduiPreferred

/**
 * Excludes a parameter or a function from being processed as part of the SDUI contract.
 *
 * Example:
 * ```kotlin
 * @SduiComponent
 * @Composable
 * fun DsText(
 *     text: String,
 *     @SduiIgnore internalContext: Any
 * )
 * ```
 */
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.BINARY)
annotation class SduiIgnore

/** Types of resources supported by the design system. */
enum class ResType {
    /** Color tokens (e.g. primary, surface). */
    COLOR,

    /** Localized string resources. */
    STRING,

    /** Typography text styles (e.g. title, body). */
    TYPOGRAPHY,

    /** Vector icon drawables (e.g. check, close). */
    ICON,

    /** Geometric shape tokens (e.g. extraSmall, small, medium, large, extraLarge). */
    SHAPE,
}

/**
 * Marks a parameter as a theme-token reference of a specific [ResType].
 *
 * Example:
 * ```kotlin
 * @SduiComponent
 * @Composable
 * fun DsText(
 *     text: String,
 *     @SduiRes(ResType.TYPOGRAPHY) style: TextStyle,
 *     @SduiRes(ResType.COLOR) color: Color
 * )
 * ```
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.BINARY)
annotation class SduiRes(val type: ResType)

/**
 * Overrides or specifies the action name associated with a callback parameter.
 *
 * Example:
 * ```kotlin
 * @SduiComponent
 * @Composable
 * fun DsButton(
 *     @SduiAction(name = "onClick") onClick: () -> Unit
 * )
 * ```
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.BINARY)
annotation class SduiAction(val name: String = "")

/**
 * Declares that the component invokes this action callback only from the handler of the user's own
 * input: a click, tap, key press or accessibility action.
 *
 * The generated renderer then treats the action as a user activation, which lets it run a function
 * that requires one, such as `openUrl`.
 *
 * [Invariant] Fail-closed: a callback without this annotation is never a user activation.
 * [Anti-Pattern] Annotating a callback the component invokes from composition, an effect, a timer
 * or a load callback (such as an `onLoadError`): the agent could then trigger it without a gesture.
 * Nothing checks the component body.
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.BINARY)
annotation class SduiUserGesture

/**
 * Declares that the component is not ready to draw until this parameter's property has a value.
 *
 * The generated renderer then reports the component as not ready (`CatalogRenderer.isReady`) while
 * the property is present on the node and resolves to no value or JSON `null`: a bound path with no
 * data yet, or a first agent call not yet answered. The surface draws its loading slot in the
 * component's place, and the component is not rendered with the missing value.
 *
 * [Invariant] A node with no such property, after theme defaults are applied, is ready; the
 * parameter's `@SduiDefault`, or its "is required" error, applies as before. [Invariant] There is
 * no timeout and no failed state: a value that never arrives keeps the component loading.
 * [Anti-Pattern] Annotating a `Modifier`, a composable slot, an action callback, the
 * `value`/`onValueChange` pair of a two-way component, or a raw JSON parameter: none is a bound
 * value, and the processor rejects it.
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.BINARY)
annotation class SduiReadyWhenResolved

/**
 * Designates a lambda value parameter as a slot for nested SDUI child components.
 *
 * Example:
 * ```kotlin
 * @SduiComponent
 * @Composable
 * fun DsCard(
 *     @SduiChildren content: @Composable ColumnScope.() -> Unit
 * )
 * ```
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.BINARY)
annotation class SduiChildren

/**
 * Makes a composable slot hold exactly one child: the property is emitted as
 * `common_types.json#/$defs/Child` (one component id) instead of `ChildList`.
 *
 * [Invariant] Only valid on a `@Composable` lambda parameter; on any other type the build fails.
 * [Anti-Pattern] Do not combine with [SduiSchema] on the same parameter; the build fails.
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.BINARY)
annotation class SduiChild

/**
 * Makes the component accept `checks`: its schema gains `common_types.json#/$defs/Checkable` in
 * `allOf`.
 *
 * The component declares no `checks` parameter; the runtime evaluates the rules.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
annotation class SduiCheckable

/**
 * Replaces the generated property schema with [json], emitted verbatim.
 *
 * For schemas a Kotlin type cannot express, such as a `oneOf` union or a literal (non-dynamic)
 * number. Nothing is added to it: put the property's `description` and `default` inside [json]. The
 * generated renderer still decodes the parameter by its Kotlin type.
 *
 * [Invariant] [json] must parse as one JSON object; otherwise the build fails. [Invariant] An
 * unquoted value in [json] must be a JSON number a 64-bit float holds, `true`, `false` or `null`;
 * otherwise the build fails. The processor may print a number in another form (`12.25E+2` as
 * `1225.0`); digits beyond the precision of a 64-bit float are not checked. [Invariant] A Kotlin
 * type the processor does not support still skips the whole component with a warning, as it does
 * without this annotation. [Anti-Pattern] In a raw string write `$ref` as `${'$'}ref`: a bare
 * `$ref` is a string template, which is not a constant.
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.SOURCE)
annotation class SduiSchema(val json: String)

/**
 * Supplies a fallback Kotlin expression string as the default value during code generation.
 *
 * Used because Kotlin compiler defaults are not fully readable via standard KSP symbol processing.
 * The expression is pasted into the generated renderer, where the parameter's own type resolves by
 * simple name unless another parameter type (or a renderer import) shares that simple name; any
 * other type needs its fully qualified name. When a component takes a theme-token parameter, each
 * `@SduiTheme` declaration of the catalog also resolves by simple name, unless that name clashes
 * with a renderer import or a parameter type. A nested type is imported as `pkg.Outer.Inner`, so
 * write `Inner.X` or the fully qualified name, not `Outer.Inner.X`.
 *
 * Example:
 * ```kotlin
 * @SduiComponent
 * @Composable
 * fun DsColumn(
 *     @SduiDefault("8") spacing: Int = 8
 * )
 * ```
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.BINARY)
annotation class SduiDefault(val expression: String)

/**
 * Marks a class or object definition as a theme-tokens container for scanning. The declaration may
 * have any name; the renderer imports it when a component takes a theme-token parameter.
 *
 * Example:
 * ```kotlin
 * @SduiTheme(ResType.COLOR)
 * class DsColors(...)
 * ```
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.BINARY)
annotation class SduiTheme(val type: ResType)

/** Alignment options for SDUI layout containers (e.g. Box). */
enum class SduiAlignment {
    TopStart,
    TopCenter,
    TopEnd,
    CenterStart,
    Center,
    CenterEnd,
    BottomStart,
    BottomCenter,
    BottomEnd,
}

/** Horizontal alignment options for vertical layouts (e.g. Column). */
enum class SduiHorizontalAlignment {
    Start,
    CenterHorizontally,
    End,
}

/** Vertical alignment options for horizontal layouts (e.g. Row). */
enum class SduiVerticalAlignment {
    Top,
    CenterVertically,
    Bottom,
}

/** Horizontal arrangement options for horizontal layouts (e.g. Row, FlowRow). */
enum class SduiHorizontalArrangement {
    Start,
    Center,
    End,
    SpaceBetween,
    SpaceAround,
    SpaceEvenly,
}

/** Vertical arrangement options for vertical layouts (e.g. Column, FlowColumn). */
enum class SduiVerticalArrangement {
    Top,
    Center,
    Bottom,
    SpaceBetween,
    SpaceAround,
    SpaceEvenly,
}

/** Text alignment options. */
enum class SduiTextAlign {
    Left,
    Right,
    Center,
    Justify,
    Start,
    End,
}

/** Text overflow options. */
enum class SduiTextOverflow {
    Clip,
    Ellipsis,
    Visible,
}
