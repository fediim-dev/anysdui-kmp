package dev.fediim.anysdui.runtime

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.RegexStepBudget
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.ValidationResult
import dev.fediim.anysdui.validation.appendTreeErrors
import dev.fediim.anysdui.validation.componentIdOf
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.validateTreeWithRegexBudget
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Ingress guard applying a [ModelSourcePolicy] to model nodes, over any other validation.
 *
 * A null [delegate] is the case that matters for a host with no catalog validation today: the guard
 * then admits every other component untouched, so wiring it adds model-source enforcement without
 * turning on schema validation the host never had. On a STRICT host it does switch on one more
 * rule, because `SurfaceHost` runs its graph checks whenever a validator is present: a component
 * the message carries that the root does not reach is refused. The guard knows no child slots, so
 * the self-reference, cycle and dangling checks find nothing.
 *
 * [Invariant] Only a *literal* `src` is checked. By default a `{@path}` or `formatString` binding
 * passes through as unchecked, covered instead by the render-time re-check in the component; set
 * `rejectNonLiteralSource` to refuse it outright, which is what a server that cannot resolve the
 * binding must do rather than relay it. [Invariant] Rejection is expressed as a validation error on
 * the node, so STRICT refuses the tree and LENIENT substitutes the delegate's placeholder — as any
 * schema failure does other than the droppable ones (an undeclared property, an offending modifier
 * op, an unsafe-regex check), which drop the offending part and keep the node (unless the node has
 * more errors than the delegate collects). [Invariant] `defaultCatalogId` is forwarded to the
 * delegate unchanged; catalog resolution is the delegate's. [Invariant] The guard holds no function
 * metadata of its own: for a catalog id in `declaredCatalogIds` that the delegate does not hold,
 * `SurfaceHost` bounds agent calls by its function registry alone. [Invariant] With a null delegate
 * the guard fronts no catalog of its own, so a host whose renderer advertises more than one catalog
 * MUST pass `declaredCatalogIds`. `SduiSurface` compares the renderer's ids against the validator's
 * through [CatalogRegistration.Companion.checkPrecedence] and throws at first composition on a
 * mismatch — a crash no compile or unit gate can see. [Anti-Pattern] Do not wrap this in another
 * validator that discards errors — the guard is the whole control on a host whose delegate is null.
 * [Anti-Pattern] Do not read a pass as proof the fetched bytes came from an allowlisted host; the
 * redirect limitation in [ModelSourcePolicy] applies here unchanged. [Invariant] `validateTree`
 * stays within the bound the catalog validators keep: the delegate's errors followed by the guard's
 * own list at most 256, and one last error at `/components` counts the rest, including what the
 * delegate had already counted. [Recipe] see [ModelSourcePolicy]
 */
public class ModelSourceGuard(
    internal val delegate: SduiValidator?,
    private val policy: ModelSourcePolicy,
    private val rejectNonLiteralSource: Boolean = false,
    declaredCatalogIds: List<String>? = null,
) : SduiValidator {

    private val declaredCatalogIds: List<String>? = declaredCatalogIds?.toList()

    /**
     * Catalog ids supported by this guard: [declaredCatalogIds] when supplied, otherwise the live
     * [delegate]'s supported ids.
     */
    override val supportedCatalogIds: List<String>
        get() = declaredCatalogIds ?: delegate?.supportedCatalogIds ?: emptyList()

    internal val hasExplicitDeclaredCatalogIds: Boolean
        get() = declaredCatalogIds != null

    /**
     * Returns a copy of this guard wrapping [newDelegate], appending [addedCatalogId] when explicit
     * catalog ids were declared at construction.
     */
    internal fun withDelegate(
        newDelegate: SduiValidator?,
        addedCatalogId: String? = null,
    ): ModelSourceGuard =
        ModelSourceGuard(
            delegate = newDelegate,
            policy = policy,
            rejectNonLiteralSource = rejectNonLiteralSource,
            declaredCatalogIds =
                declaredCatalogIds?.let { ids ->
                    if (addedCatalogId != null && addedCatalogId !in ids) ids + addedCatalogId
                    else ids
                },
        )

    override fun canValidate(catalogId: String): Boolean = delegate?.canValidate(catalogId) ?: true

    override fun validateComponent(
        componentJson: JsonObject,
        surfaceId: String,
        componentIndex: Int?,
        defaultCatalogId: String?,
    ): List<A2uiError.Validation> {
        val inherited =
            delegate?.validateComponent(componentJson, surfaceId, componentIndex, defaultCatalogId)
                ?: emptyList()
        return inherited + modelSourceErrors(componentJson, surfaceId, componentIndex)
    }

    override fun childReferences(
        componentJson: JsonObject,
        defaultCatalogId: String?,
    ): List<String>? = delegate?.childReferences(componentJson, defaultCatalogId)

    override fun childReferenceField(
        componentJson: JsonObject,
        childId: String,
        defaultCatalogId: String?,
    ): String? = delegate?.childReferenceField(componentJson, childId, defaultCatalogId)

    override fun valueProperties(
        componentJson: JsonObject,
        defaultCatalogId: String?,
    ): Set<String> = delegate?.valueProperties(componentJson, defaultCatalogId).orEmpty()

    override fun validateTree(
        components: List<JsonObject>,
        surfaceId: String,
        mode: ValidationMode,
        defaultCatalogId: String?,
    ): ValidationResult = validateTree(components, surfaceId, mode, defaultCatalogId, null)

    /**
     * [validateTree] whose delegate's leaf `pattern` work also draws on [regexBudget], a host's
     * bucket: a nested [ModelSourceGuard] passes it on, any other delegate gets it through
     * [validateTreeWithRegexBudget].
     */
    internal fun validateTree(
        components: List<JsonObject>,
        surfaceId: String,
        mode: ValidationMode,
        defaultCatalogId: String?,
        regexBudget: RegexStepBudget?,
    ): ValidationResult {
        val inner = (delegate as? LiveCatalogValidator)?.current ?: delegate
        val delegated =
            when (inner) {
                is ModelSourceGuard ->
                    inner.validateTree(components, surfaceId, mode, defaultCatalogId, regexBudget)
                null -> null
                else ->
                    inner.validateTreeWithRegexBudget(
                        components,
                        surfaceId,
                        mode,
                        defaultCatalogId,
                        regexBudget,
                    )
            }
                ?: ValidationResult(
                    isValid = true,
                    validComponents = components,
                    errors = emptyList(),
                )

        val rejectedIds = mutableSetOf<String>()
        val ownErrors = components.flatMapIndexed { index, component ->
            val errors = modelSourceErrors(component, surfaceId, index)
            if (errors.isNotEmpty()) {
                componentIdOf(component)?.let { rejectedIds.add(it) }
            }
            errors
        }
        if (ownErrors.isEmpty()) return delegated

        val kept =
            delegated.validComponents.filterNot { component ->
                componentIdOf(component) in rejectedIds
            }
        val errors = appendTreeErrors(delegated.errors, ownErrors, surfaceId)
        return when (mode) {
            ValidationMode.STRICT ->
                ValidationResult(
                    isValid = false,
                    validComponents = emptyList(),
                    errors = errors,
                )
            ValidationMode.LENIENT ->
                ValidationResult(
                    isValid = kept.isNotEmpty(),
                    validComponents = kept,
                    errors = errors,
                )
        }
    }

    private fun modelSourceErrors(
        componentJson: JsonObject,
        surfaceId: String,
        componentIndex: Int?,
    ): List<A2uiError.Validation> {
        val type = (componentJson["component"] as? JsonPrimitive)?.content
        if (type != policy.componentName) return emptyList()

        val componentId = componentIdOf(componentJson)
        val path = componentIndex?.let { "/components/$it/src" } ?: "/src"
        val srcElement =
            componentJson["src"]
                ?: return listOf(
                    error("${policy.componentName} requires a src", surfaceId, componentId, path)
                )

        val literal = (srcElement as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (literal == null) {
            // A binding resolves after ingress; the render-time re-check is what covers it.
            return if (rejectNonLiteralSource) {
                listOf(
                    error(
                        "${policy.componentName} src must be a literal URL here, not a binding",
                        surfaceId,
                        componentId,
                        path,
                    )
                )
            } else {
                emptyList()
            }
        }

        return when (val verdict = policy.validateModelSource(literal)) {
            is ModelSourceVerdict.Allowed -> emptyList()
            is ModelSourceVerdict.Rejected ->
                listOf(error(verdict.reason, surfaceId, componentId, path))
        }
    }

    // A2uiError.Validation carries no componentId field, so the node is identified by the JSON
    // Pointer in path, and its id is folded into the message for a reader who sees only the text.
    private fun error(
        message: String,
        surfaceId: String,
        componentId: String?,
        path: String,
    ): A2uiError.Validation =
        A2uiError.Validation(
            message =
                if (componentId == null) message
                else "$message (component '${echoedId(componentId)}')",
            surfaceId = surfaceId,
            path = path,
        )
}
