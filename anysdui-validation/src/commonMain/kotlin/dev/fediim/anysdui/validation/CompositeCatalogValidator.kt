package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.validation.CappedErrors
import dev.fediim.anysdui.validation.validation.LeafAllowance
import dev.fediim.anysdui.validation.validation.MAX_TREE_ERRORS
import dev.fediim.anysdui.validation.validation.compositionErrors
import dev.fediim.anysdui.validation.validation.pointerSegment
import dev.fediim.anysdui.validation.validation.themePropertyErrors
import kotlinx.serialization.json.*

/**
 * Aggregates multiple [CatalogValidator] instances to validate mixed-catalog component trees at
 * ingress.
 *
 * Routes each component to the catalog it resolves to per [SduiValidator] (RFC-0004 A.4), so each
 * catalog's `$defs` stay isolated and one component name can live in several catalogs. Thread-safe
 * and stateless. [Invariant] Never routes by component name: a component whose resolved catalog
 * lacks its name is `Unknown component`, even when another held catalog declares it. [Invariant]
 * `validateTree` also enforces each catalog's `allowedParents`/`allowedChildren` on the edges
 * inside the message, across catalogs, reporting `UNALLOWED_PARENT`/`UNALLOWED_CHILD`.
 * [Anti-Pattern] Do not merge catalog definitions into one schema; compose individual validators to
 * prevent `$defs` collisions. [Recipe] Compose validators for SurfaceHost ingress
 *
 * ```
 * val compositeValidator = CompositeCatalogValidator.of(foundationValidator, designsystemValidator)
 * val host = SurfaceHost(validator = compositeValidator)
 * ```
 *
 * [Invariant] A catalog that declares a `protocolVersion` other than exactly `1.0` (`v1.0` is not
 * equal; an undeclared version is unchecked) is not held: it is absent from [supportedCatalogIds],
 * and a component or call naming it fails at `…/catalogId` with "Catalog not found" naming its
 * version, never by a thrown exception.
 *
 * @throws IllegalArgumentException if two validators share a `catalogId`, or if one has a blank
 *   `catalogId` (a catalog that declares none has `""`; a composite resolves an agent's `""`
 *   against several, so it needs every id).
 */
class CompositeCatalogValidator(validators: List<CatalogValidator>) : SduiValidator {

    val validators: List<CatalogValidator>

    private val byId: Map<String, CatalogValidator>
    private val allValidators: List<CatalogValidator>

    /**
     * The catalogs that are not held because they declare another protocol version, by id, with the
     * version each declares.
     */
    @AnysduiInternalApi val otherVersions: Map<String, String>

    init {
        val all = validators.toList()
        all.forEachIndexed { index, validator ->
            require(validator.catalogId.isNotBlank()) {
                "CompositeCatalogValidator requires a non-blank catalogId; the catalog at index $index has none"
            }
        }
        require(all.map { it.catalogId }.toSet().size == all.size) {
            "CompositeCatalogValidator requires distinct catalogIds, got ${all.map { it.catalogId }}"
        }
        val (heldAsBuilt, other) =
            all.partition {
                (it.protocolVersion ?: SURFACE_PROTOCOL_VERSION) == SURFACE_PROTOCOL_VERSION
            }
        this.allValidators = all
        this.validators = heldAsBuilt
        byId = heldAsBuilt.associateBy { it.catalogId }
        otherVersions = other.associate { it.catalogId to it.protocolVersion.orEmpty() }
    }

    /** Returns whether [catalogId] is held or reserved under another protocol version. */
    @AnysduiInternalApi
    fun holdsId(catalogId: String): Boolean = catalogId in byId || catalogId in otherVersions

    /**
     * Returns a new [CompositeCatalogValidator] holding existing members followed by [validator].
     */
    @AnysduiInternalApi
    fun withAdded(validator: CatalogValidator): CompositeCatalogValidator =
        CompositeCatalogValidator(allValidators + validator)

    override val supportedCatalogIds: List<String> = this.validators.map { it.catalogId }

    /**
     * The `CATALOG_ERROR` for [catalogId] when this composite holds it out for declaring another
     * protocol version, else null. [Invariant] The message names the catalog and its declared
     * version as written in parentheses, bounded by [echoedId], as upstream's expectation words it.
     */
    @AnysduiInternalApi
    fun versionMismatchError(catalogId: String, surfaceId: String): A2uiError.Surface? =
        otherVersions[catalogId]?.let { version ->
            A2uiError.Surface(
                A2uiError.CATALOG_ERROR,
                "Protocol version mismatch: cannot mix catalog '${echoedId(catalogId)}' (${echoedId(version)}) with surface version 1.0.",
                surfaceId,
            )
        }

    override fun validateComponent(
        componentJson: JsonObject,
        surfaceId: String,
        componentIndex: Int?,
        defaultCatalogId: String?,
    ): List<A2uiError.Validation> =
        validateComponentIn(
            componentJson,
            surfaceId,
            componentIndex,
            defaultCatalogId,
            LeafAllowance(null),
        )

    /** [validateComponent] within the message whose leaf checks draw on [leaf]. */
    private fun validateComponentIn(
        sent: JsonObject,
        surfaceId: String,
        componentIndex: Int?,
        defaultCatalogId: String?,
        leaf: LeafAllowance,
    ): List<A2uiError.Validation> {
        val basePath = if (componentIndex != null) "/components/$componentIndex" else ""
        val componentJson =
            when (val result = canonicalComponent(sent, defaultCatalogId, basePath)) {
                is CanonicalEnvelope.Invalid -> return listOf(result.toValidation(surfaceId))
                is CanonicalEnvelope.Ok -> result.component
            }
        val compName = (componentJson["component"] as? JsonPrimitive)?.content
        if (compName == null) {
            return listOf(
                A2uiError.Validation(
                    message = "Component is missing required string property 'component'",
                    surfaceId = surfaceId,
                    path = "$basePath/component",
                    detailCode =
                        if ("component" in componentJson) A2uiError.TYPE_MISMATCH
                        else A2uiError.MISSING_FIELD,
                )
            )
        }
        val componentId = componentIdOf(componentJson).orEmpty()
        return when (
            val resolution =
                resolveCatalog(
                    componentJson["@catalogId"],
                    defaultCatalogId,
                    byId.keys,
                    surfaceId,
                    "Component '${echoedId(componentId)}'",
                    otherVersions,
                    "@catalogId",
                )
        ) {
            is CatalogResolution.Unresolved ->
                listOf(
                    A2uiError.Validation(
                        message = resolution.message,
                        surfaceId = surfaceId,
                        path = basePath + resolution.pathSuffix,
                        detailCode = resolution.detailCode,
                    )
                )
            is CatalogResolution.Resolved ->
                byId
                    .getValue(resolution.catalogId)
                    .validateComponentScoped(
                        componentJson,
                        surfaceId,
                        componentIndex,
                        FunctionScope(defaultCatalogId, byId, otherVersions, leaf),
                    )
        }
    }

    /**
     * Moves the bare envelope keys of [component] to their `@` keys. A bare key stays a property
     * when the component's catalog declares it as its own: that catalog is the one `@catalogId`
     * names when this composite holds it, else the one [defaultCatalogId] names.
     */
    @AnysduiInternalApi
    override fun canonicalComponent(
        component: JsonObject,
        defaultCatalogId: String?,
        basePath: String,
    ): CanonicalEnvelope {
        val named = (component["@catalogId"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val catalog = byId[named] ?: defaultCatalogId?.let { byId[it] }
        val name = (component["component"] as? JsonPrimitive)?.content
        val own = name?.let { catalog?.components?.get(it)?.ownEnvelopeKeys }.orEmpty()
        return canonicalComponentEnvelope(component, own, basePath)
    }

    override fun childReferences(
        componentJson: JsonObject,
        defaultCatalogId: String?,
    ): List<String>? {
        val resolution =
            resolveCatalog(
                componentJson["@catalogId"],
                defaultCatalogId,
                byId.keys,
                "",
                "",
                otherVersions,
            )
        return (resolution as? CatalogResolution.Resolved)?.let {
            byId.getValue(it.catalogId).childReferences(componentJson, it.catalogId)
        }
    }

    override fun childReferenceField(
        componentJson: JsonObject,
        childId: String,
        defaultCatalogId: String?,
    ): String? {
        val resolution =
            resolveCatalog(
                componentJson["@catalogId"],
                defaultCatalogId,
                byId.keys,
                "",
                "",
                otherVersions,
            )
        return (resolution as? CatalogResolution.Resolved)?.let {
            byId.getValue(it.catalogId).childReferenceField(componentJson, childId, it.catalogId)
        }
    }

    override fun valueProperties(
        componentJson: JsonObject,
        defaultCatalogId: String?,
    ): Set<String> {
        val resolution =
            resolveCatalog(componentJson["@catalogId"], defaultCatalogId, byId.keys, "", "")
        return (resolution as? CatalogResolution.Resolved)
            ?.let {
                byId.getValue(it.catalogId).valueProperties(componentJson, it.catalogId)
            }
            .orEmpty()
    }

    override fun validateTree(
        components: List<JsonObject>,
        surfaceId: String,
        mode: ValidationMode,
        defaultCatalogId: String?,
    ): ValidationResult =
        validateTree(components, surfaceId, mode, defaultCatalogId, LeafAllowance(null))

    /** [validateTree] whose components share the one [leaf] allowance of the message. */
    internal fun validateTree(
        sent: List<JsonObject>,
        surfaceId: String,
        mode: ValidationMode,
        defaultCatalogId: String?,
        leaf: LeafAllowance,
    ): ValidationResult {
        val validComponents = mutableListOf<JsonObject>()
        val allErrors = CappedErrors(MAX_TREE_ERRORS)

        val placeholderComponent = defaultCatalogId?.let { byId[it] }?.lenientPlaceholder ?: "Text"

        val (components, faults) = canonicalComponents(sent, defaultCatalogId)
        for ((index, comp) in components.withIndex()) {
            var errors =
                faults[index]?.let { listOf(it.toValidation(surfaceId)) }
                    ?: validateComponentIn(comp, surfaceId, index, defaultCatalogId, leaf)
            if (errors.isEmpty() && mode == ValidationMode.STRICT) {
                val resolution =
                    resolveCatalog(
                        comp["@catalogId"],
                        defaultCatalogId,
                        byId.keys,
                        surfaceId,
                        "Component '${echoedId(componentIdOf(comp).orEmpty())}'",
                        otherVersions,
                    )
                if (resolution is CatalogResolution.Resolved) {
                    errors =
                        byId
                            .getValue(resolution.catalogId)
                            .themePropertyErrors(comp, surfaceId, index)
                }
            }
            if (errors.isEmpty()) {
                validComponents.add(comp)
            } else {
                allErrors.addAll(errors)
                if (mode == ValidationMode.LENIENT) {
                    validComponents.add(
                        LenientRecovery.recover(
                            comp,
                            errors,
                            placeholderComponent,
                            "/components/$index",
                        )
                    )
                }
            }
        }

        // Each node's rules come from the catalog it resolves to, so edges across catalogs are
        // checked too.
        fun resolvedValidatorFor(node: JsonObject): CatalogValidator? {
            val resolution =
                resolveCatalog(
                    node["@catalogId"],
                    defaultCatalogId,
                    byId.keys,
                    surfaceId,
                    "",
                    otherVersions,
                )
            return (resolution as? CatalogResolution.Resolved)?.let { byId.getValue(it.catalogId) }
        }
        val composition =
            compositionErrors(
                components,
                surfaceId,
                definitionOf = { node ->
                    val name = (node["component"] as? JsonPrimitive)?.content
                    if (name != null) resolvedValidatorFor(node)?.components?.get(name) else null
                },
                defsOf = { node -> resolvedValidatorFor(node)?.defs ?: JsonObject(emptyMap()) },
            )
        for ((childIndex, error) in composition.firstErrorByChild) {
            if (mode == ValidationMode.LENIENT) {
                validComponents[childIndex] =
                    LenientRecovery.recover(
                        components[childIndex],
                        listOf(error),
                        placeholderComponent,
                        "/components/$childIndex",
                    )
            }
        }
        allErrors.addAll(composition.errors)

        val isValid =
            if (mode == ValidationMode.STRICT) {
                allErrors.isEmpty()
            } else {
                validComponents.isNotEmpty()
            }

        val finalComponents =
            if (mode == ValidationMode.STRICT && allErrors.isNotEmpty()) {
                emptyList()
            } else {
                validComponents
            }

        return ValidationResult(
            isValid = isValid,
            validComponents = finalComponents,
            errors = allErrors.listedForTree(surfaceId),
        )
    }

    companion object {
        /** The only catalog `protocolVersion` a composite accepts. */
        private const val SURFACE_PROTOCOL_VERSION = "1.0"

        fun of(vararg validators: CatalogValidator): CompositeCatalogValidator =
            CompositeCatalogValidator(validators.toList())
    }
}

/** Outcome of [resolveCatalog]: the catalog an item resolves to, or why it resolves to none. */
@AnysduiInternalApi
sealed interface CatalogResolution {
    data class Resolved(val catalogId: String) : CatalogResolution

    /**
     * [pathSuffix] is appended to the item's own pointer. [detailCode] is
     * [A2uiError.CATALOG_UNRESOLVED] when the catalog is unheld, has no default or is another
     * version, and null for a non-string `catalogId`, which is a type fault and not a catalog one.
     */
    data class Unresolved(val message: String, val pathSuffix: String, val detailCode: String?) :
        CatalogResolution
}

/**
 * Resolves an item's catalog per RFC-0004 A.4: [explicit] (the item's `catalogId`) wins, else
 * [surfaceDefault]; only ids in [held] resolve, and there is no fallback. [subject] names the item
 * in the no-default message, e.g. `Component 'c1'`. [otherVersions] maps a catalog id the host has
 * but built for another protocol version to that version.
 *
 * [Invariant] An unheld catalog reads "Catalog not found: <id>. Catalog '<id>' is not supported by
 * surface '<surfaceId>'.", carrying both phrasings upstream's cases expect, and no id with no
 * default on the surface reads "has no default catalogId": the wording of v1.0's `CatalogError`.
 * [catalogKey] is the key [explicit] was read from, `@catalogId` for a component, and names it in
 * the message and the path suffix.
 */
@AnysduiInternalApi
fun resolveCatalog(
    explicit: JsonElement?,
    surfaceDefault: String?,
    held: Collection<String>,
    surfaceId: String,
    subject: String,
    otherVersions: Map<String, String> = emptyMap(),
    catalogKey: String = "catalogId",
): CatalogResolution {
    val id =
        when {
            explicit != null ->
                (explicit as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?: return CatalogResolution.Unresolved(
                        "$catalogKey must be a string",
                        "/${pointerSegment(catalogKey)}",
                        null,
                    )
            surfaceDefault != null -> surfaceDefault
            else ->
                return CatalogResolution.Unresolved(
                    "$subject names no catalogId and surface '${echoedId(surfaceId)}' has no default catalogId.",
                    "/${pointerSegment(catalogKey)}",
                    A2uiError.CATALOG_UNRESOLVED,
                )
        }
    if (id in held) return CatalogResolution.Resolved(id)
    val version = otherVersions[id]
    val reason = if (version == null) "" else " (built for protocol ${echoedId(version)}, not 1.0)"
    return CatalogResolution.Unresolved(
        "Catalog not found: ${echoedId(id)}$reason. Catalog '${echoedId(id)}' is not supported by surface '${echoedId(surfaceId)}'.",
        "/${pointerSegment(catalogKey)}",
        A2uiError.CATALOG_UNRESOLVED,
    )
}
