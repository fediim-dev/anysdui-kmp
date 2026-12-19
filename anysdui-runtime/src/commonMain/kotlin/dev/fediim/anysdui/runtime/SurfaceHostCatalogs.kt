@file:OptIn(ExperimentalAtomicApi::class, AnysduiInternalApi::class)

package dev.fediim.anysdui.runtime

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.CallableFrom
import dev.fediim.anysdui.validation.CanonicalEnvelope
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.DelegatingValidator
import dev.fediim.anysdui.validation.ModelSourceGuard
import dev.fediim.anysdui.validation.RegexStepBudget
import dev.fediim.anysdui.validation.RegisteredFunction
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.ValidationResult
import dev.fediim.anysdui.validation.canonicalComponentEnvelope
import dev.fediim.anysdui.validation.componentIdOf
import dev.fediim.anysdui.validation.echoedId
import dev.fediim.anysdui.validation.validateTreeWithRegexBudget
import dev.fediim.anysdui.validation.validation.FunctionDefinition
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Dynamic delegate reading the latest inner [SduiValidator] of a [HostCatalogs] so outer wrappers
 * like [ModelSourceGuard] follow mid-session catalog additions.
 */
internal class LiveCatalogValidator(private val currentProvider: () -> SduiValidator?) :
    DelegatingValidator {
    override val current: SduiValidator?
        get() = currentProvider()

    override val supportedCatalogIds: List<String>
        get() = current?.supportedCatalogIds ?: emptyList()

    override fun canValidate(catalogId: String): Boolean = current?.canValidate(catalogId) ?: true

    override fun validateComponent(
        componentJson: JsonObject,
        surfaceId: String,
        componentIndex: Int?,
        defaultCatalogId: String?,
    ): List<A2uiError.Validation> =
        current?.validateComponent(componentJson, surfaceId, componentIndex, defaultCatalogId)
            ?: emptyList()

    override fun validateTree(
        components: List<JsonObject>,
        surfaceId: String,
        mode: ValidationMode,
        defaultCatalogId: String?,
    ): ValidationResult =
        current?.validateTree(components, surfaceId, mode, defaultCatalogId)
            ?: ValidationResult(isValid = true, validComponents = components, errors = emptyList())

    override fun childReferences(
        componentJson: JsonObject,
        defaultCatalogId: String?,
    ): List<String>? = current?.childReferences(componentJson, defaultCatalogId)

    override fun childReferenceField(
        componentJson: JsonObject,
        childId: String,
        defaultCatalogId: String?,
    ): String? = current?.childReferenceField(componentJson, childId, defaultCatalogId)

    override fun valueProperties(
        componentJson: JsonObject,
        defaultCatalogId: String?,
    ): Set<String> = current?.valueProperties(componentJson, defaultCatalogId).orEmpty()

    override fun canonicalComponent(
        component: JsonObject,
        defaultCatalogId: String?,
        basePath: String,
    ): CanonicalEnvelope =
        current?.canonicalComponent(component, defaultCatalogId, basePath)
            ?: canonicalComponentEnvelope(component, emptySet(), basePath)
}

internal class CatalogSnapshot(
    val innerValidator: SduiValidator?,
    val guardChain: List<ModelSourceGuard>,
    liveView: LiveCatalogValidator,
    val registrations: List<CatalogRegistration<CatalogRenderer>>?,
    val registeredRenderer: CatalogRenderer?,
) {
    val liveValidator: SduiValidator? =
        if (guardChain.isEmpty()) innerValidator else foldGuards(guardChain, liveView)
    val snapshotValidator: SduiValidator? = foldGuards(guardChain, innerValidator)
}

/**
 * Manages live and per-surface catalog state for [SurfaceHost] with thread-safe spin-locked updates
 * and serialized global Compose snapshot publication.
 */
internal class HostCatalogs(
    initialValidator: SduiValidator?,
    initialRegistrations: List<CatalogRegistration<CatalogRenderer>>?,
) {
    private val lock = AtomicInt(0)
    private val surfaceValidators = HashMap<String, SduiValidator?>()
    private val liveView = LiveCatalogValidator { atomicSnapshot.load().innerValidator }
    private val atomicSnapshot: AtomicReference<CatalogSnapshot> =
        AtomicReference(buildInitialSnapshot(initialValidator, initialRegistrations))
    private var composedSnapshot: CatalogSnapshot by mutableStateOf(atomicSnapshot.load())

    val validator: SduiValidator?
        get() = composedSnapshot.liveValidator

    val registrations: List<CatalogRegistration<CatalogRenderer>>?
        get() = composedSnapshot.registrations

    val registeredRenderer: CatalogRenderer?
        get() = composedSnapshot.registeredRenderer

    /**
     * Reads the Compose-observed renderer and matching snapshot validator from a single snapshot.
     */
    fun observedPair(): Pair<CatalogRenderer, SduiValidator?>? {
        val snap = composedSnapshot
        return snap.registeredRenderer?.let { it to snap.snapshotValidator }
    }

    fun snapshotValidator(): SduiValidator? = atomicSnapshot.load().snapshotValidator

    fun recordSurfaceValidator(surfaceId: String, snapshot: SduiValidator?) = locked {
        surfaceValidators[surfaceId] = snapshot
    }

    fun removeSurfaceValidator(surfaceId: String) = locked { surfaceValidators.remove(surfaceId) }

    /**
     * Returns the validator snapshot held at `createSurface` for [surfaceId], preserving explicit
     * null, or the live validator when the surface was inserted without `createSurface`.
     */
    fun validatorForSurface(surfaceId: String): SduiValidator? = locked {
        if (surfaceId in surfaceValidators) surfaceValidators[surfaceId]
        else atomicSnapshot.load().snapshotValidator
    }

    fun addValidator(catalog: CatalogValidator): A2uiError.Surface? {
        require(catalog.catalogId.isNotBlank()) { "addCatalog requires a non-blank catalogId" }
        return locked {
            val snap = atomicSnapshot.load()
            if (snap.registrations != null) {
                error(
                    "SurfaceHost is configured with registrations; call addCatalog(CatalogRegistration) instead"
                )
            }
            if (isHeldId(snap, catalog.catalogId))
                return@locked duplicateCatalogError(catalog.catalogId)
            val newInner = extendInnerValidator(snap.innerValidator, catalog)
            val newChain = nextGuardChain(snap.guardChain, liveView, catalog.catalogId)
            val candidate = CatalogSnapshot(newInner, newChain, liveView, null, null)
            atomicSnapshot.store(candidate)
            Snapshot.global { composedSnapshot = candidate }
            null
        }
    }

    fun addRegistration(registration: CatalogRegistration<CatalogRenderer>): A2uiError.Surface? {
        require(registration.catalogId.isNotBlank()) { "addCatalog requires a non-blank catalogId" }
        return locked {
            val snap = atomicSnapshot.load()
            val currentRegs =
                snap.registrations
                    ?: error(
                        "SurfaceHost was not configured with registrations; call addCatalog(CatalogValidator) or construct SurfaceHost with registrations"
                    )
            if (isHeldId(snap, registration.catalogId)) {
                return@locked duplicateCatalogError(registration.catalogId)
            }
            val newRegs = currentRegs + registration
            val newRenderer = CatalogRegistration.toRenderer(newRegs)
            val newInner =
                if (snap.innerValidator == null && snap.guardChain.isEmpty()) null
                else extendInnerValidator(snap.innerValidator, registration.validator)
            val newChain = nextGuardChain(snap.guardChain, liveView, registration.catalogId)
            val candidate = CatalogSnapshot(newInner, newChain, liveView, newRegs, newRenderer)
            CatalogRegistration.checkPrecedence(newRenderer, candidate.snapshotValidator)
            atomicSnapshot.store(candidate)
            Snapshot.global { composedSnapshot = candidate }
            null
        }
    }

    private inline fun <T> locked(block: () -> T): T {
        while (!lock.compareAndSet(0, 1)) {}
        try {
            return block()
        } finally {
            lock.store(0)
        }
    }

    private fun buildInitialSnapshot(
        initialValidator: SduiValidator?,
        initialRegs: List<CatalogRegistration<CatalogRenderer>>?,
    ): CatalogSnapshot {
        var inner = initialValidator
        val peeled = mutableListOf<ModelSourceGuard>()
        while (inner is ModelSourceGuard) {
            peeled.add(inner)
            inner = inner.delegate
        }
        val chain = nextGuardChain(peeled, liveView, addedCatalogId = null, forceWrap = true)
        return CatalogSnapshot(
            innerValidator = inner,
            guardChain = chain,
            liveView = liveView,
            registrations = initialRegs,
            registeredRenderer = initialRegs?.let { CatalogRegistration.toRenderer(it) },
        )
    }

    private fun isHeldId(snap: CatalogSnapshot, id: String): Boolean =
        id in snap.snapshotValidator?.supportedCatalogIds.orEmpty() ||
            (snap.innerValidator as? CompositeCatalogValidator)?.holdsId(id) == true ||
            (snap.innerValidator as? CatalogValidator)?.catalogId == id ||
            snap.registrations?.any { it.catalogId == id } == true

    private fun extendInnerValidator(
        existing: SduiValidator?,
        added: CatalogValidator,
    ): SduiValidator =
        when (existing) {
            null -> added
            is CatalogValidator -> CompositeCatalogValidator(listOf(existing, added))
            is CompositeCatalogValidator -> existing.withAdded(added)
            else ->
                error(
                    "SurfaceHost validator ${existing::class.simpleName} does not support mid-session addCatalog"
                )
        }

    private fun duplicateCatalogError(catalogId: String): A2uiError.Surface =
        A2uiError.Surface(
            code = A2uiError.CATALOG_ERROR,
            message = "Catalog '${echoedId(catalogId)}' is already registered",
            surfaceId = "global",
        )
}

private fun foldGuards(chain: List<ModelSourceGuard>, leaf: SduiValidator?): SduiValidator? =
    chain.foldRight(leaf) { guard, acc ->
        if (guard.delegate === acc) guard else guard.withDelegate(acc)
    }

private fun nextGuardChain(
    chain: List<ModelSourceGuard>,
    liveView: LiveCatalogValidator,
    addedCatalogId: String?,
    forceWrap: Boolean = false,
): List<ModelSourceGuard> {
    if (chain.isEmpty()) return emptyList()
    var child: SduiValidator = liveView
    val out = arrayOfNulls<ModelSourceGuard>(chain.size)
    for (i in chain.lastIndex downTo 0) {
        val guard = chain[i]
        val next =
            if (!forceWrap && !guard.hasExplicitDeclaredCatalogIds && guard.delegate === child)
                guard
            else guard.withDelegate(child, addedCatalogId)
        out[i] = next
        child = next
    }
    @Suppress("UNCHECKED_CAST")
    return out.asList() as List<ModelSourceGuard>
}

internal fun validateIngressTree(
    validator: SduiValidator,
    components: List<JsonObject>,
    surfaceId: String,
    mode: ValidationMode,
    catalogId: String?,
    regexBudget: RegexStepBudget,
): ValidationResult =
    if (validator is ModelSourceGuard)
        validator.validateTree(components, surfaceId, mode, catalogId, regexBudget)
    else validator.validateTreeWithRegexBudget(components, surfaceId, mode, catalogId, regexBudget)

internal fun unheldCatalogError(
    validator: SduiValidator?,
    catalogId: String,
    surfaceId: String,
): A2uiError.Surface {
    var held = validator
    while (held is ModelSourceGuard || held is LiveCatalogValidator) {
        held =
            if (held is ModelSourceGuard) held.delegate else (held as LiveCatalogValidator).current
    }
    return (held as? CompositeCatalogValidator)?.versionMismatchError(catalogId, surfaceId)
        ?: A2uiError.Surface(
            A2uiError.CATALOG_ERROR,
            "Catalog not found: ${echoedId(catalogId)}",
            surfaceId,
        )
}

/**
 * Why an agent may not call [name], or null when it may: the registered [function] or the held
 * catalog's [definition] makes it `rendererOnly`, or one of them requires a user activation, which
 * an agent's call never is. [Invariant] The same rule answers the outer `callFunction` of a
 * `callRendererFunction` and every call evaluated for its arguments, nested or in a template.
 * [Invariant] A name neither declares gets null, so a refusal text names only a declared function,
 * cut by `echoedId`.
 */
internal fun agentCallRefusal(
    name: String,
    function: RegisteredFunction<*>?,
    definition: FunctionDefinition?,
): String? =
    when {
        function?.callableFrom == CallableFrom.RENDERER_ONLY ||
            definition?.allowedCallers == CallableFrom.RENDERER_ONLY ->
            "Function '${echoedId(name)}' cannot be called by agent (allowedCallers is rendererOnly)."
        function?.requiresUserActivation == true || definition?.requiresUserActivation == true ->
            "Function '${echoedId(name)}' requires user activation context to execute."
        else -> null
    }

/**
 * [agentCallRefusal] for [name] called in [catalogId]: that catalog's declaration first, then every
 * other held catalog's, then the registered [function] alone. [Invariant] Naming a held catalog
 * that does not declare a function never dodges another held catalog that makes it rendererOnly or
 * requires a user activation for it.
 */
internal fun heldAgentCallRefusal(
    name: String,
    function: RegisteredFunction<*>?,
    validator: SduiValidator?,
    catalogId: String?,
): String? =
    (listOfNotNull(catalogId) + validator?.supportedCatalogIds.orEmpty()).firstNotNullOfOrNull {
        catalog ->
        heldFunctionsIn(validator, catalog)?.get(name)?.let { agentCallRefusal(name, function, it) }
    } ?: agentCallRefusal(name, function, null)

internal fun heldFunctionsIn(
    validator: SduiValidator?,
    catalogId: String?,
): Map<String, FunctionDefinition>? =
    heldCatalogIn(validator, catalogId)?.functionDefinitions?.takeIf { it.isNotEmpty() }

internal fun heldCatalogIn(validator: SduiValidator?, catalogId: String?): CatalogValidator? =
    when (validator) {
        is CatalogValidator -> validator.takeIf { it.catalogId == catalogId }
        is CompositeCatalogValidator ->
            validator.validators.firstOrNull { it.catalogId == catalogId }
        is ModelSourceGuard -> heldCatalogIn(validator.delegate, catalogId)
        is LiveCatalogValidator -> heldCatalogIn(validator.current, catalogId)
        else -> null
    }

private val COMPONENT_PATH = Regex("""/components/(\d+)(?:/|$)""")

internal fun emitValidationErrors(
    errors: List<A2uiError.Validation>,
    components: List<JsonObject>,
    maxEmittedErrors: Int,
    emitError: (A2uiError) -> Unit,
) {
    errors.forEach(emitError)
    val byComponent = errors.groupBy { error ->
        COMPONENT_PATH.matchAt(error.path, 0)?.groupValues?.get(1)?.toIntOrNull()
    }
    var budget = (maxEmittedErrors - errors.size).coerceAtLeast(0)
    for ((index, grouped) in byComponent) {
        if (budget == 0) break
        if (index == null || grouped.size < 2) continue
        budget--
        val component = components.getOrNull(index) ?: continue
        val type = (component["component"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        emitError(
            A2uiError.Validation(
                message =
                    "Component '${echoedId(componentIdOf(component)).orEmpty()}' (${echoedId(type).orEmpty()}) has ${grouped.size} validation errors",
                surfaceId = grouped.first().surfaceId,
                path = "/components/$index",
            )
        )
    }
}
