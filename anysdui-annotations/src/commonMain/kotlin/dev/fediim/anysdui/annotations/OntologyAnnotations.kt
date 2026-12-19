package dev.fediim.anysdui.annotations

/**
 * Canonical semantic role of an `@SduiComponent` emitted into
 * `metadata.extensions.anysdui_ontology.role` (reversible · confirm at the tag gate).
 *
 * [wireName] is the lowercase wire token written to `catalog.json` and `CodeFirstComponent`
 * schemas.
 */
public enum class SduiSemanticRole(public val wireName: String) {
    CONTAINER("container"),
    DISPLAY("display"),
    INPUT("input"),
    ACTION("action"),
    NAVIGATION("navigation"),
    OVERLAY("overlay"),
    FEEDBACK("feedback"),
    EMBED("embed"),
}

/**
 * Overrides the inferred semantic [role] and appends canonical [traits] for an `@SduiComponent`
 * (reversible · confirm at the tag gate).
 *
 * Explicit [traits] are unioned with processor-derived traits (`has_children`, `two_way`,
 * `interactive`, `checkable`, `requires_parent`, `bounded_children`, `horizontal_container`,
 * `vertical_container`, plus inferred `*_input` traits when no explicit `*_input` trait is set),
 * sorted, and emitted into `metadata.extensions.anysdui_ontology`.
 *
 * Custom design-system authors can disambiguate components for deterministic layout synthesis using
 * the standard optional trait vocabulary:
 * - Actions: `primary_action`, `secondary_action`, `tertiary_action`, `icon_action`
 * - Inputs: `text_input`, `toggle_input`, `checkbox_input`, `slider_input`, `choice_input`,
 *   `date_input`
 * - Media: `media_image`, `media_video`, `media_audio`
 * - Containers / Overlays: `card_container`, `elevated_card`, `dialog_overlay`, `sheet_overlay`,
 *   `horizontal_container`, `vertical_container`
 * - Specialized components: `model3d`, `bar_chart`, `line_chart`, `pie_chart`, `sparkline`,
 *   `markdown`, `mcp_app`, `xr_orbiter`
 *
 * [Invariant] Annotation-only schema metadata; never alters runtime rendering or code generation.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
public annotation class SduiRole(
    val role: SduiSemanticRole,
    vararg val traits: String = [],
)

/**
 * Restricts which parent component types may contain this `@SduiComponent`, emitted as A2UI v1.0
 * `allowedParents` (reversible · confirm at the tag gate).
 *
 * Fails KSP compilation if [parents] is empty or any entry is not a UAX #31 identifier. Use
 * `"Surface"` to allow placement as the top-level root component of a surface.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
public annotation class SduiAllowedParents(vararg val parents: String)

/**
 * Restricts which child component types this `@SduiComponent` may contain, emitted as A2UI v1.0
 * `allowedChildren` (reversible · confirm at the tag gate).
 *
 * Fails KSP compilation if [children] is empty or any entry is not a UAX #31 identifier.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
public annotation class SduiAllowedChildren(vararg val children: String)

/**
 * Declares or overrides the Compose receiver scope provided by a slot parameter, emitted as
 * `"x-scope"` on the property schema (reversible · confirm at the tag gate).
 *
 * Fails KSP compilation when [scope] is blank. Takes precedence over any scope inferred from an
 * extension composable lambda receiver, and applies to `@SduiSchema` properties as well.
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.BINARY)
public annotation class SduiScope(val scope: String)

/**
 * Declares the parent Compose receiver [scopes] required to use this parameter, emitted as a sorted
 * distinct `"x-requiresScope"` string array (reversible · confirm at the tag gate).
 *
 * Fails KSP compilation when no non-blank scope name is given. Applies to `@SduiSchema` properties
 * as well as standard parameters.
 */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.BINARY)
public annotation class SduiRequiresScope(vararg val scopes: String)
