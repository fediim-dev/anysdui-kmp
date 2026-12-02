package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.catalog.A2uiCatalogException
import dev.fediim.anysdui.agent.catalog.checkedValidator
import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CallRendererFunction
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.CompositeCatalogValidator
import dev.fediim.anysdui.validation.SduiValidator
import dev.fediim.anysdui.validation.ValidationMode
import dev.fediim.anysdui.validation.catalog.RcCatalog
import dev.fediim.anysdui.validation.strictGraphErrors
import dev.fediim.anysdui.validation.strictMessageErrors
import dev.fediim.anysdui.validation.validateThemeSpec
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * `detailCode` of the error [AgentMessageValidator] returns when the runtime's component check
 * threw instead of answering: the message was not judged, is refused all the same and must not be
 * sent; retrying the model with this error teaches it nothing.
 *
 * Set only by [AgentMessageValidator], never by the runtime or a renderer, and only on `errors`:
 * the classified form (`validateReadable`) and the prompt text do not carry it. Nothing of the
 * exception is in the error.
 */
const val VALIDATOR_FAULT: String = "validator_fault"

/**
 * Checks the messages an agent is about to send as a STRICT renderer holding the same catalogs
 * would: surface lifecycle and limits, each component and function call against the catalog it
 * resolves to, ids, the component graph and a `createSurface` theme. Checks `createSurface`,
 * `updateComponents`, `updateDataModel`, `deleteSurface` and `callRendererFunction` (surface,
 * catalog, function, `allowedCallers`, user activation, undeclared arguments, and the bindings and
 * calls nested in the arguments); any other message passes.
 *
 * Keep one instance for one session: it remembers the surfaces its accepted messages created, so
 * later updates are checked against the whole surface. An update to a surface it does not hold
 * (never created here, deleted, or refused) is checked on its own, without the graph rules, and is
 * not remembered; a renderer would refuse it. A component with no `catalogId` resolves to its
 * surface's, as created; on a surface not held there is none to resolve to, so such a component is
 * a catalog error, as the blueprint says (else `A2uiCatalogError`; PROVENANCE step 4). [Invariant]
 * Not thread-safe, and never shared between sessions: one session's surfaces would validate
 * another's messages. [Invariant] An error whose `detailCode` is [VALIDATOR_FAULT] says the
 * runtime's component check threw: the message was not judged, is refused all the same, and must
 * not be sent. [Invariant] Returned errors are sanitised copies (no control or format characters,
 * no sentinel tag, `message` and `path` at most 512 characters, ids at most
 * `limits.maxEchoedValueChars`). Nothing is logged. [Invariant] One call's work is bounded by the
 * limits and the size of its messages: the message count and each surface's component count are
 * checked before anything is walked, and a message whose values sit under keys long enough to make
 * the runtime's walks quadratic is refused. The refusal for long keys scales with `maxBlockChars`
 * (eight path characters per character of a block), so a very small `maxBlockChars` also refuses
 * ordinary components. [Invariant] The surfaces held are bounded in number (`maxSurfaces` of
 * `maxComponentsPerSurface` components), not in characters: a component is kept as it was sent.
 * [Invariant] A [SurfaceLinter] runs over every call: its ERROR findings (a wrapping `properties`
 * object, a missing `root` on an update, `@index` outside a template, a binding to a value of the
 * wrong JSON type) refuse the call and come first in `validate` and `validateReadable`, the latter
 * with a `hint`; its WARNING findings are in [advisories] and never refuse. A call with a message
 * over `maxComponentsPerSurface` components is not linted. A `root` sent only in a later call does
 * not count. [Anti-Pattern] Not checked here, because only the renderer can: which functions the
 * registry lets an agent call, argument kinds, data-model size and transport limits. A catalog
 * built by hand for a protocol before 1.0 is not refused either. [Recipe] `val errors =
 * validator.validate(messages); if (errors.isNotEmpty()) retryWith(errors.toPromptText())`
 *
 * @throws A2uiCatalogException without a catalog, for two catalogs with one id, for a catalog whose
 *   `$ref`s form a cycle or too long a chain, or one the runtime's validator cannot be built from.
 */
class AgentMessageValidator
internal constructor(
    catalogs: List<RcCatalog>,
    private val limits: AgentLimits,
    treeValidator: SduiValidator?,
) {
    constructor(
        catalogs: List<RcCatalog>,
        limits: AgentLimits = AgentLimits(),
    ) : this(catalogs, limits, null)

    private val validator: CompositeCatalogValidator
    private val catalogsById: Map<String, RcCatalog> = catalogs.associateBy { it.catalogId }
    private val linter: SurfaceLinter

    /**
     * The WARNING findings of the last [validate], [validateReadable] or `check` call: things a
     * model would better fix that a renderer accepts. Empty before any call and when none was
     * found; replaced on every call, also when the call is refused.
     */
    var advisories: List<LintFinding> = emptyList()
        private set

    /**
     * Runs the tree and graph checks; [validator] unless a test gave another, to make those checks
     * throw.
     */
    private val checker: SduiValidator
    private var committed: Map<String, HeldSurface> = emptyMap()
    private var tentative: Map<String, HeldSurface>? = null

    /**
     * Set while one message is checked, when its errors are the runtime tree check's: what they
     * were checked against.
     */
    private var treeChecked: TreeChecked? = null

    /** Set while one message is checked: the lint ERRORs that lead its errors. */
    private var leading: List<LintFinding> = emptyList()

    init {
        if (catalogs.isEmpty())
            throw A2uiCatalogException("A validator needs at least one catalog.")
        val validators = catalogs.map { checkedValidator(it, limits) }
        validator =
            try {
                CompositeCatalogValidator(validators)
            } catch (_: IllegalArgumentException) {
                throw A2uiCatalogException(
                    "The catalogs cannot be validated together: two have the same catalog id, one has a blank catalog id, or one is not for protocol 1.0."
                )
            }
        checker = treeValidator ?: validator
        linter = SurfaceLinter(validator.validators, limits)
    }

    /**
     * The errors of the first message a renderer would refuse, at most `maxReportedErrors` and one
     * more that counts the rest; empty when every message is accepted. Messages after a refused one
     * are not judged.
     *
     * [Invariant] All or nothing: surfaces are remembered only when the result is empty.
     */
    fun validate(messages: List<A2uiMessage>): List<A2uiError> =
        refusalOf(messages)?.errors.orEmpty()

    /**
     * As [validate], classified for a model: the first `maxReportedErrors` errors of the first
     * refused message, with no entry for the rest, so the list does not say whether there were
     * more.
     *
     * Lint ERROR findings come first, each [ModelErrorKind.INVALID_VALUE] with its `hint`. A fault
     * the runtime's tree check found in a component is classified against that message's components
     * ([classifyComponentErrors]). Any other error is [ModelErrorKind.INVALID_VALUE] with its own
     * path into the message body and its message; a surface or function-call error, which has no
     * path, is at `/` with `<code>: <message>`.
     */
    fun validateReadable(messages: List<A2uiMessage>): List<ModelReadableError> =
        refusalOf(messages)?.readable.orEmpty()

    private fun refusalOf(messages: List<A2uiMessage>): Refusal? {
        discard()
        val refusal = checked(messages)
        if (refusal == null) commit() else discard()
        return refusal
    }

    /**
     * As [validate], but against the state earlier [check] calls built since the last [commit] or
     * [discard], and without making the result permanent: the facade checks every part of one call,
     * then commits or discards. A call that returns errors leaves that state as it was.
     */
    internal fun check(messages: List<A2uiMessage>): List<A2uiError> =
        checked(messages)?.errors.orEmpty()

    /**
     * [check], with the refusal in both forms; null when every message is accepted.
     *
     * @param earlier the messages of the same block that earlier calls accepted. With [lint], the
     *   lint runs over [earlier] and [messages] together, against the current state, and an ERROR
     *   at an earlier message refuses this call; the pointers are indexed within the block. Only
     *   [messages] are otherwise judged, except that the surfaces [earlier] deleted count as
     *   deleted when a `callRendererFunction` in [messages] is judged; the ones it created are held
     *   already.
     * @param lint false to judge [messages] without the lint, for a group of an open block: the
     *   block is linted whole at its close, and no advisories are found.
     */
    internal fun checked(
        messages: List<A2uiMessage>,
        earlier: List<A2uiMessage> = emptyList(),
        lint: Boolean = true,
    ): Refusal? {
        leading = emptyList()
        advisories = emptyList()
        if (messages.size > limits.maxMessagesPerResponse) {
            return refusal(
                A2uiError.Validation(
                    "${messages.size} messages in one call, over the ${limits.maxMessagesPerResponse} allowed",
                    surfaceId = "",
                    path = "/",
                )
            )
        }
        val surfaces = HashMap(tentative ?: committed)
        val findings =
            if (lint)
                lintCall(
                    linter,
                    if (earlier.isEmpty()) messages else earlier + messages,
                    surfaces,
                    limits.maxComponentsPerSurface,
                ) ?: return refusal(lintFault())
            else emptyList()
        advisories = findings.filter { it.severity == LintSeverity.WARNING }
        val lintErrors =
            findings.filter { it.severity == LintSeverity.ERROR }.groupBy { it.messageIndex }
        for ((index, message) in earlier.withIndex()) {
            val ahead = lintErrors[index].orEmpty()
            val surfaceId =
                when (message) {
                    is CreateSurface -> message.surfaceId
                    is UpdateComponents -> message.surfaceId
                    else -> continue
                }
            if (ahead.isEmpty()) continue
            leading = ahead
            val errors = lintAhead(ahead, surfaceId, emptyList())
            return Refusal(reported(errors), readable(errors, null))
        }
        val createdInCall = messages.filterIsInstance<CreateSurface>().map { it.surfaceId }.toSet()
        val deletedSoFar =
            earlier.filterIsInstance<DeleteSurface>().map { it.surfaceId }.toMutableSet()
        for ((index, message) in messages.withIndex()) {
            treeChecked = null
            leading = emptyList()
            val ahead = lintErrors[earlier.size + index].orEmpty()
            val errors =
                when (message) {
                    is CreateSurface -> create(message, surfaces, ahead)
                    is UpdateComponents -> update(message, surfaces, ahead)
                    is UpdateDataModel ->
                        listOfNotNull(surfaceIdError(message.surfaceId) ?: pointerError(message))
                    is DeleteSurface ->
                        listOfNotNull(surfaceIdError(message.surfaceId)).also {
                            if (it.isEmpty()) surfaces.remove(message.surfaceId)
                            deletedSoFar += message.surfaceId
                        }
                    is CallRendererFunction ->
                        listOfNotNull(
                            rendererFunctionCallError(
                                message,
                                catalogsById,
                                surfaces,
                                createdInCall + deletedSoFar,
                                limits,
                            )
                        )
                    else -> emptyList()
                }
            val tree = treeChecked
            treeChecked = null
            if (errors.isNotEmpty()) return Refusal(reported(errors), readable(errors, tree))
            leading = emptyList()
        }
        tentative = surfaces
        return null
    }

    /**
     * The refusal of [message] by what its components alone say: the surface id, the component
     * count and each component against the catalog of the surface held (tentative state, else
     * committed), or against none when the surface is not held. No lint and no graph rules, so it
     * refuses only what the check of the whole message would refuse. [Invariant] Writes no state:
     * nothing is remembered and [advisories] is not replaced.
     */
    internal fun componentRefusal(message: UpdateComponents): Refusal? {
        treeChecked = null
        leading = emptyList()
        val id = message.surfaceId
        val held = (tentative ?: committed)[id]
        val errors =
            surfaceIdError(id)?.let { listOf(it) }
                ?: countError(held?.components?.keys.orEmpty(), message.components, id)?.let {
                    listOf(it)
                }
                ?: componentErrors(
                    message.components,
                    emptyMap(),
                    held?.catalogId,
                    id,
                    graph = false,
                )
        val tree = treeChecked
        treeChecked = null
        if (errors.isEmpty()) return null
        return Refusal(reported(errors), readable(errors, tree))
    }

    private fun refusal(error: A2uiError) =
        Refusal(reported(listOf(error)), readable(listOf(error), null))

    /**
     * Cuts first, then classifies: the work is bounded by `maxReportedErrors`, not by what the
     * runtime returned.
     */
    private fun readable(errors: List<A2uiError>, tree: TreeChecked?): List<ModelReadableError> {
        val split = splitLint(leading, errors, limits.maxReportedErrors)
        val lint = split.lint
        val first = split.rest
        val faults = first.filterIsInstance<A2uiError.Validation>()
        if (first.isEmpty()) return lint
        if (tree == null || faults.size != first.size) return lint + first.map(::unclassified)
        return lint +
            try {
                classifyComponentErrors(
                    faults,
                    tree.components,
                    validator.validators,
                    tree.catalogId,
                    limits,
                )
            } catch (_: Exception) {
                // As for the check itself: whatever the catalog's definitions throw can quote the
                // message.
                first.map(::unclassified)
            }
    }

    /**
     * The lint ERRORs as validation errors, ahead of the tree's [errors]; a tree error at the path
     * of a wrapping `properties` object is left out, the finding says it better.
     */
    private fun withLint(
        findings: List<LintFinding>,
        surfaceId: String,
        errors: List<A2uiError>,
    ): List<A2uiError> {
        leading = findings
        return lintAhead(findings, surfaceId, errors)
    }

    internal fun commit() {
        tentative?.let { committed = it }
        tentative = null
    }

    internal fun discard() {
        tentative = null
    }

    private fun reported(errors: List<A2uiError>): List<A2uiError> {
        val listed =
            errors.take(limits.maxReportedErrors).map {
                sanitisedCopy(it, limits.maxEchoedValueChars)
            }
        if (errors.size == listed.size) return listed
        val first = listed.first()
        val surfaceId =
            (first as? A2uiError.Validation)?.surfaceId
                ?: (first as? A2uiError.Surface)?.surfaceId.orEmpty()
        return listed +
            A2uiError.Validation(
                "and ${errors.size - listed.size} more errors that are not listed",
                surfaceId,
                "/",
            )
    }

    private fun create(
        message: CreateSurface,
        surfaces: MutableMap<String, HeldSurface>,
        lint: List<LintFinding>,
    ): List<A2uiError> {
        val id = message.surfaceId
        surfaceIdError(id)?.let {
            return listOf(it)
        }
        if (id in surfaces) {
            return listOf(
                A2uiError.Surface(
                    A2uiError.INTEGRITY_ERROR,
                    "Surface '${echoed(id)}' already exists and must be deleted before it is created again",
                    id,
                )
            )
        }
        if (surfaces.size >= limits.maxSurfaces) {
            return listOf(
                A2uiError.Surface(
                    "SURFACE_LIMIT_EXCEEDED",
                    "${limits.maxSurfaces} surfaces exist, the most allowed; delete one before creating another",
                    id,
                )
            )
        }
        val catalogId = message.catalogId
        if (catalogId != null && !validator.canValidate(catalogId)) {
            return listOf(
                A2uiError.Validation(
                    "catalogId '${echoed(catalogId)}' is not one of the active catalogs",
                    id,
                    "/catalogId",
                )
            )
        }
        val components = message.components.orEmpty()
        countError(emptySet(), components, id)?.let {
            return listOf(it)
        }
        val errors =
            withLint(
                lint,
                id,
                componentErrors(components, emptyMap(), catalogId, id, graph = true).ifEmpty {
                    themeErrors(message)
                },
            )
        if (errors.isEmpty()) surfaces[id] = HeldSurface(catalogId, components.byId())
        return errors
    }

    private fun update(
        message: UpdateComponents,
        surfaces: MutableMap<String, HeldSurface>,
        lint: List<LintFinding>,
    ): List<A2uiError> {
        val id = message.surfaceId
        surfaceIdError(id)?.let {
            return listOf(it)
        }
        val held = surfaces[id]
        if (held == null) {
            countError(emptySet(), message.components, id)?.let {
                return listOf(it)
            }
            return withLint(
                lint,
                id,
                componentErrors(message.components, emptyMap(), null, id, graph = false),
            )
        }
        countError(held.components.keys, message.components, id)?.let {
            return listOf(it)
        }
        val errors =
            withLint(
                lint,
                id,
                componentErrors(
                    message.components,
                    held.components,
                    held.catalogId,
                    id,
                    graph = true,
                ),
            )
        if (errors.isEmpty())
            surfaces[id] = HeldSurface(held.catalogId, held.components + message.components.byId())
        return errors
    }

    /**
     * The renderer's count: the batch alone when it is over the limit, else the ids held and sent
     * together.
     */
    private fun countError(
        held: Set<String>,
        incoming: List<JsonObject>,
        surfaceId: String,
    ): A2uiError? {
        val max = limits.maxComponentsPerSurface
        val total =
            if (incoming.size > max) incoming.size else (held + incoming.mapNotNull(::idOf)).size
        if (total <= max) return null
        return A2uiError.Validation(
            "surface would hold $total components, over the $max allowed",
            surfaceId,
            "/components",
        )
    }

    private fun componentErrors(
        components: List<JsonObject>,
        held: Map<String, JsonObject>,
        catalogId: String?,
        surfaceId: String,
        graph: Boolean,
    ): List<A2uiError> {
        return try {
            runtimeErrors(components, held, catalogId, surfaceId, graph)
        } catch (_: Exception) {
            // Whatever the runtime's validators throw can quote the message; none of it leaves.
            listOf(
                A2uiError.Validation(
                    "the components could not be checked",
                    surfaceId,
                    "/components",
                    detailCode = VALIDATOR_FAULT,
                )
            )
        }
    }

    private fun runtimeErrors(
        components: List<JsonObject>,
        held: Map<String, JsonObject>,
        catalogId: String?,
        surfaceId: String,
        graph: Boolean,
    ): List<A2uiError> {
        strictMessageErrors(components, surfaceId)
            .ifEmpty { null }
            ?.let {
                return it
            }
        pathBudgetError(components, surfaceId, limits.maxBlockChars)?.let {
            return listOf(it)
        }
        val tree = checker.validateTree(components, surfaceId, ValidationMode.STRICT, catalogId)
        if (tree.errors.isNotEmpty()) {
            treeChecked = TreeChecked(components, catalogId)
            return tree.errors
        }
        // Defensive: STRICT has no invalid result without an error today.
        if (!tree.isValid)
            return listOf(
                A2uiError.Validation("the components were refused", surfaceId, "/components")
            )
        if (!graph) return emptyList()
        val batch = components.byId()
        val candidate = held + batch
        return strictGraphErrors(
            checker,
            candidate,
            batch.keys,
            ROOT.takeIf { it in candidate },
            surfaceId,
            catalogId,
        )
    }

    private fun themeErrors(message: CreateSurface): List<A2uiError> {
        val theme =
            message.metadata?.extensions?.get(CreateSurface.ANYSDUI_THEME) ?: return emptyList()
        fun refused(reason: String) =
            listOf(
                A2uiError.Validation(
                    "${CreateSurface.ANYSDUI_THEME} $reason",
                    message.surfaceId,
                    THEME_PATH,
                )
            )
        if (nestedDeeperThan(theme, limits.maxJsonDepth))
            return refused("is nested deeper than ${limits.maxJsonDepth} levels")
        // Measured as the renderer measures it.
        val size = theme.toString().length
        if (size > MAX_THEME_CHARS)
            return refused("is $size characters, over the $MAX_THEME_CHARS limit")
        if (theme !is JsonObject) return refused("must be a JSON object")
        return try {
            validateThemeSpec(theme, message.surfaceId, THEME_PATH)
        } catch (_: Exception) {
            refused("could not be checked")
        }
    }

    private fun surfaceIdError(surfaceId: String): A2uiError? {
        if (surfaceId.isNotEmpty() && isWellFormed(surfaceId)) return null
        return A2uiError.Validation(
            "surfaceId must not be empty or hold an unpaired surrogate",
            surfaceId,
            "/surfaceId",
        )
    }

    private fun pointerError(message: UpdateDataModel): A2uiError? {
        val path = message.path
        val pointer =
            path.isEmpty() ||
                (path[0] == '/' &&
                    path.indices.none {
                        path[it] == '~' &&
                            path.getOrNull(it + 1).let { next -> next != '0' && next != '1' }
                    })
        if (pointer) return null
        return A2uiError.Validation(
            "updateDataModel path '${echoed(path)}' is not an RFC 6901 JSON Pointer: " +
                "it must be empty or start with '/', with '~' only as '~0' or '~1'",
            message.surfaceId,
            "/path",
            detailCode = A2uiError.INVALID_VALUE,
        )
    }

    private fun echoed(value: String): String = sanitizeForPrompt(value, limits.maxEchoedValueChars)

    private class TreeChecked(val components: List<JsonObject>, val catalogId: String?)

    private companion object {
        const val ROOT = "root"
        const val THEME_PATH = "/metadata/extensions/${CreateSurface.ANYSDUI_THEME}"

        /**
         * The renderer's default bound on a theme's JSON text
         * (`SurfaceHost.DEFAULT_MAX_THEME_CHARS`).
         */
        const val MAX_THEME_CHARS = 65_536

        /**
         * Components by id, the last one winning; one with no primitive `id` is left out, as the
         * renderer does.
         */
        fun List<JsonObject>.byId(): Map<String, JsonObject> = mapNotNull { component ->
            idOf(component)?.let { it to component }
        }
            .toMap()

        fun isWellFormed(text: String): Boolean {
            var index = 0
            while (index < text.length) {
                val char = text[index]
                if (char.isLowSurrogate()) return false
                if (char.isHighSurrogate()) {
                    if (index + 1 >= text.length || !text[index + 1].isLowSurrogate()) return false
                    index++
                }
                index++
            }
            return true
        }

        /** Without recursion: a caller's theme has not passed the parser's depth guard. */
        fun nestedDeeperThan(element: JsonElement, max: Int): Boolean {
            val open = ArrayDeque<Pair<JsonElement, Int>>()
            open.addLast(element to 1)
            while (open.isNotEmpty()) {
                val (current, depth) = open.removeLast()
                val children: Collection<JsonElement> =
                    when (current) {
                        is JsonObject -> current.values
                        is JsonArray -> current
                        else -> continue
                    }
                if (depth > max) return true
                for (child in children) open.addLast(child to depth + 1)
            }
            return false
        }
    }
}

/** A surface the validator holds: its default catalog and its components by id. */
internal class HeldSurface(val catalogId: String?, val components: Map<String, JsonObject>)
