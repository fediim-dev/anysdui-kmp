package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.validation.MAX_TREE_ERRORS
import dev.fediim.anysdui.validation.validation.notListedBy
import dev.fediim.anysdui.validation.validation.treeOverflowError
import kotlinx.serialization.json.JsonObject

/** Strategy determining how validation failures are handled during component ingress. */
enum class ValidationMode {
    /**
     * Aborts message processing when any component in the tree fails schema validation, or when the
     * message fails an ingress integrity rule of `SurfaceHost.apply` (id and pointer syntax,
     * duplicate ids and, with a validator, the component graph).
     */
    STRICT,

    /**
     * Preserves valid components and recovers invalid ones, emitting validation errors either way.
     * A node whose only faults are undeclared properties keeps rendering without them; any other
     * fault replaces it with a fallback placeholder. Of `SurfaceHost.apply`'s integrity rules it
     * enforces only the depth limit and the unknown-surface error, and reports duplicate ids while
     * keeping the last one.
     */
    LENIENT,
}

/**
 * Graph rules one `SurfaceHost.apply` call may relax. A flag allows what the check would reject; a
 * flag left out is strict.
 *
 * [Invariant] It is supplied by application code, never read from the wire. Under any config the
 * call's catalog and schema validation stay [ValidationMode.STRICT]; only these two topology rules
 * relax. [Invariant] Reachability under a config covers every component of the surface, not only
 * the message's.
 *
 * @property allowOrphanComponents a component the root does not reach is accepted.
 * @property allowDanglingReferences a child id that names no component is accepted.
 */
data class ValidationConfig(
    val allowOrphanComponents: Boolean = false,
    val allowDanglingReferences: Boolean = false,
)

/**
 * Result of validating a component tree against a design system catalog schema.
 *
 * In [ValidationMode.STRICT], [isValid] is true only when [errors] is empty. In
 * [ValidationMode.LENIENT], [isValid] is true if any components remain renderable, and
 * [validComponents] contains each recovered node — stripped of its undeclared properties, offending
 * modifier ops and unsafe-regex checks, or replaced by a synthesized fallback placeholder when the
 * fault was anything else — while [errors] lists the diagnostics for both outcomes, up to the
 * validator's bound on listed errors (the catalog validators list 256 per message and count the
 * rest in one last error at `/components`: the errors listed for the components past the 256th, a
 * component's own count error being one of them).
 */
data class ValidationResult(
    val isValid: Boolean,
    val validComponents: List<JsonObject>,
    val errors: List<A2uiError.Validation>,
)

/**
 * Inspects SDUI component nodes and trees against catalog schemas during ingress.
 *
 * Implementations inspect component definitions, required properties, unknown properties, and
 * property schemas, producing spec-compliant [A2uiError.Validation] errors without crashing.
 * Thread-safe and stateless. [Invariant] LENIENT validation always yields something renderable, and
 * every recovery is reported in `errors`: by its own error or, past a validator's bound on listed
 * errors, by the error that counts the rest (a component's own count error is counted too).
 * [Invariant] Each component and function call resolves its catalog per RFC-0004 A.4: its own
 * `catalogId`, else `defaultCatalogId` (the surface's `createSurface.catalogId`), else an error at
 * `…/catalogId`. Only [supportedCatalogIds] resolve; there is no fallback by component name.
 * [Anti-Pattern] Do not declare default parameter values on implementation overrides; defaults
 * belong to this interface. [Anti-Pattern] Do not rely on the `defaultCatalogId` default for a
 * multi-catalog validator: it is null there, so every component must name its catalog. Pass the
 * surface's default. [Recipe] Validate component tree in SurfaceHost
 *
 * ```
 * val result = validator.validateTree(components, surfaceId, ValidationMode.LENIENT, createSurface.catalogId)
 * ```
 */
interface SduiValidator {

    /** List of all distinct catalog URNs supported by this validator. */
    val supportedCatalogIds: List<String>

    fun canValidate(catalogId: String): Boolean = catalogId in supportedCatalogIds

    /**
     * Validates a single component JSON object against the catalog it resolves to under
     * [defaultCatalogId], which defaults to the only supported catalog, or null when there are
     * several.
     */
    fun validateComponent(
        componentJson: JsonObject,
        surfaceId: String,
        componentIndex: Int? = null,
        defaultCatalogId: String? = supportedCatalogIds.singleOrNull(),
    ): List<A2uiError.Validation>

    /**
     * Validates a list of component JSON objects for a surface according to [mode], resolving
     * catalogs as [validateComponent] does.
     */
    fun validateTree(
        components: List<JsonObject>,
        surfaceId: String,
        mode: ValidationMode = ValidationMode.LENIENT,
        defaultCatalogId: String? = supportedCatalogIds.singleOrNull(),
    ): ValidationResult

    /**
     * The component ids [componentJson] names in the child slots its definition declares, resolving
     * its catalog as [validateComponent] does; null when this validator cannot resolve the
     * definition.
     *
     * `SurfaceHost` builds the component graph from these edges for its STRICT ingress checks
     * (self-reference, cycle, dangling child). The default returns null, so a validator that does
     * not override it switches those three checks off.
     */
    fun childReferences(
        componentJson: JsonObject,
        defaultCatalogId: String? = supportedCatalogIds.singleOrNull(),
    ): List<String>? = null

    /**
     * The field path within [componentJson] (`slots[1]`, `child`, `tabs[0].child`) of the first
     * child slot naming [childId], read as [childReferences] reads slots; null when no slot does or
     * when this validator cannot resolve the definition.
     *
     * Only the dangling-reference error uses it, to name the field. The default returns null, so
     * that error then names no field.
     */
    fun childReferenceField(
        componentJson: JsonObject,
        childId: String,
        defaultCatalogId: String? = supportedCatalogIds.singleOrNull(),
    ): String? = null

    /**
     * The top-level property names of [componentJson] whose catalog type is a `Dynamic*` value (a
     * string, number, boolean or call), resolving its catalog as [validateComponent] does; empty
     * when this validator cannot tell.
     *
     * A value in such a property is never a child reference, so `SurfaceHost` leaves it out of the
     * edges that decide reachability: a text equal to another component's id does not make that
     * component reachable. The default returns the empty set, so every value is an edge.
     */
    fun valueProperties(
        componentJson: JsonObject,
        defaultCatalogId: String? = supportedCatalogIds.singleOrNull(),
    ): Set<String> = emptySet()

    /**
     * [component] with its legacy bare envelope keys moved to their `@` keys, or the fault that
     * both forms of one key are present ([CanonicalEnvelope.Invalid], path `<basePath>/<key>`).
     * `SurfaceHost` calls it before validation and storage, so stored components carry only `@`
     * keys.
     *
     * The default treats every bare envelope key as envelope; a validator that knows its component
     * definitions overrides it so a key the component declares itself stays a property.
     */
    @AnysduiInternalApi
    fun canonicalComponent(
        component: JsonObject,
        defaultCatalogId: String?,
        basePath: String,
    ): CanonicalEnvelope = canonicalComponentEnvelope(component, emptySet(), basePath)
}

/**
 * [SduiValidator] wrapping a live [current] delegate so outer wrappers such as [ModelSourceGuard]
 * unwrap to the latest inner validator when validating trees.
 */
@AnysduiInternalApi
interface DelegatingValidator : SduiValidator {
    /** Active delegate at the time of access, or null when no inner validator is attached. */
    val current: SduiValidator?
}

/**
 * [listed] followed by [more], listing at most the validators' bound of 256 errors and ending in
 * one error that counts everything not listed, including what [listed] had already counted (a last
 * error a catalog validator wrote). Under the bound, and when [listed] counted nothing, it is
 * `listed + more`.
 *
 * Used by a validator that adds its own errors to a delegate's result, so the result stays within
 * the bound the delegate keeps.
 */
@AnysduiInternalApi
fun appendTreeErrors(
    listed: List<A2uiError.Validation>,
    more: List<A2uiError.Validation>,
    surfaceId: String,
): List<A2uiError.Validation> {
    val alreadyCounted = listed.lastOrNull()?.let(::notListedBy)
    val all = (if (alreadyCounted != null) listed.dropLast(1) else listed) + more
    if (alreadyCounted == null && all.size <= MAX_TREE_ERRORS) return all
    val kept = all.take(MAX_TREE_ERRORS)
    return kept + treeOverflowError((alreadyCounted ?: 0) + all.size - kept.size, surfaceId)
}
