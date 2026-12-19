package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.ontology.OntologyReasoner
import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.DeleteSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.validation.CatalogValidator
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** How a [LintFinding] counts: an ERROR fails validation, a WARNING is only advice. */
enum class LintSeverity {
    ERROR,
    WARNING,
}

/**
 * One mistake a model tends to make that a renderer would not name, found by [SurfaceLinter].
 *
 * [code] is one of the `SurfaceLinter` code constants. [jsonPointer] is an RFC 6901 pointer into
 * the checked messages, `/<messageIndex>/<createSurface|updateComponents|updateDataModel>/…`.
 * [message] says what is wrong and [hint] what to write instead.
 *
 * [Invariant] From [SurfaceLinter], every string is sanitised for a prompt: no control or format
 * character, no line break, no `a2ui` tag; [message] and [hint] at most 200 characters,
 * [jsonPointer] at most 1024.
 */
data class LintFinding(
    val code: String,
    val severity: LintSeverity,
    val jsonPointer: String,
    val message: String,
    val hint: String,
)

/**
 * [this] as a [ModelReadableError] of kind [ModelErrorKind.INVALID_VALUE]: [LintFinding.message] is
 * `expected` and [LintFinding.hint] the hint. The path is the pointer into the message body,
 * without the `/<messageIndex>/<messageKind>` prefix (`/` when there is none).
 */
fun LintFinding.toModelReadableError(): ModelReadableError =
    ModelReadableError(
        path = jsonPointer.split('/', limit = 4).getOrNull(3)?.let { "/$it" } ?: "/",
        kind = ModelErrorKind.INVALID_VALUE,
        expected = message,
        hint = hint,
    )

/** The index of the message [this] points into; 0 when the pointer has none. */
internal val LintFinding.messageIndex: Int
    get() = jsonPointer.split('/', limit = 3).getOrNull(1)?.toIntOrNull() ?: 0

/**
 * Finds mistakes in the messages of one call that the catalog check passes or names badly: a
 * wrapping `properties` object, a missing `root`, `@index` outside a template, a binding to a value
 * of the wrong JSON type, a path nothing writes, a data-model key nothing reads, an unbound form
 * input next to an event, a Modal trigger that sends an event, raw Markdown in a plain text, a
 * placeholder URL, padding on both a card and its only layout child, plus ontology-derived nested
 * interactive controls, scope mismatches, cycles or over-depth trees, missing icon accessibility
 * labels, unweighted row children, and deep non-scrollable lists or columns. Pure and
 * deterministic: no I/O, no model.
 *
 * "One call" is the list given to [lint]; a surface, its components and its data-model writes are
 * judged together, whatever the order of the messages. Components of a surface held from earlier
 * calls count where [AgentMessageValidator] has them. A `deleteSurface` forgets the surface for the
 * messages after it.
 *
 * [Invariant] ERROR findings are mistakes a renderer or the model's next turn would trip on;
 * WARNING findings never make a message invalid. Each severity holds at most `maxReportedErrors`
 * findings, the first in message order. Work is linear in the size of the messages. Every id, key,
 * path and value a finding quotes is sanitised. [Anti-Pattern] Not a replacement for the catalog
 * check: it does not judge a component against its catalog beyond the rules above.
 *
 * @param catalogs the validators the components are resolved against; a component whose catalog is
 *   not among them is not judged by the rules that need its definition.
 */
class SurfaceLinter(
    catalogs: List<CatalogValidator>,
    internal val limits: AgentLimits = AgentLimits(),
) {
    private val validators: Map<String, CatalogValidator> = catalogs.associateBy { it.catalogId }
    internal val reasoner: OntologyReasoner = OntologyReasoner.fromValidators(catalogs, limits)

    /**
     * The findings for [messages], as if no surface were held, in message order. Empty when there
     * is nothing to report.
     */
    fun lint(messages: List<A2uiMessage>): List<LintFinding> = lint(messages, emptyMap())

    /** As [lint], with the surfaces [held] from earlier calls. */
    internal fun lint(
        messages: List<A2uiMessage>,
        held: Map<String, HeldSurface>,
    ): List<LintFinding> {
        val sink = FindingSink(limits)
        val surfaces = LinkedHashMap<String, SurfaceTurn>()
        val deleted = HashSet<String>()

        fun turnOf(id: String): SurfaceTurn =
            surfaces.getOrPut(id) {
                val heldSurface = held[id].takeIf { id !in deleted }
                if (heldSurface == null) SurfaceTurn(false, null, emptyMap())
                else SurfaceTurn(true, heldSurface.catalogId, heldSurface.components)
            }

        for ((index, message) in messages.withIndex()) {
            when (message) {
                is CreateSurface -> {
                    val turn = SurfaceTurn(true, message.catalogId, emptyMap())
                    surfaces[message.surfaceId] = turn
                    message.components.orEmpty().forEachIndexed { at, component ->
                        turn.incoming += Incoming(index, CREATE, at, component)
                    }
                    message.dataModel?.let {
                        turn.writes += DataWrite(index, CREATE, emptyList(), it)
                    }
                }
                is UpdateComponents -> {
                    val turn = turnOf(message.surfaceId)
                    if (turn.firstUpdate < 0) turn.firstUpdate = index
                    message.components.forEachIndexed { at, component ->
                        turn.incoming += Incoming(index, UPDATE, at, component)
                    }
                }
                is UpdateDataModel ->
                    parsePointer(message.path)?.let {
                        turnOf(message.surfaceId).writes +=
                            DataWrite(index, DATA, it, message.value)
                    }
                is DeleteSurface -> {
                    surfaces.remove(message.surfaceId)
                    deleted += message.surfaceId
                }
                else -> Unit
            }
        }
        for (turn in surfaces.values) lintSurface(turn, sink)
        return sink.results()
    }

    private fun lintSurface(turn: SurfaceTurn, sink: FindingSink) {
        val maxKey = limits.maxEchoedValueChars
        for (incoming in turn.incoming) nestedProperties(turn, incoming, sink)
        if (turn.known && turn.firstUpdate >= 0 && ROOT !in turn.merged()) {
            sink.add(MISSING_ROOT, LintSeverity.ERROR, turn.firstUpdate) {
                FindingText(
                    "/${turn.firstUpdate}/$UPDATE/components",
                    "the surface has no component with id 'root'",
                    "send a component with \"id\": \"root\" in this updateComponents or earlier in the same call; the renderer starts at it",
                )
            }
        }
        semanticRules(turn, sink)
        if (turn.incoming.isEmpty() && turn.writes.isEmpty()) return
        val merged = turn.merged()
        val graph = ComponentGraph(merged, maxKey)
        val templateScope = reach(graph.templateRoots) { graph.edges[it].orEmpty() }
        val rootReach =
            if (turn.known && ROOT in merged)
                reach(listOf(ROOT)) { slotTargets(merged[it], turn.catalogId) }
            else emptySet()
        for (incoming in turn.incoming) {
            val id = idOf(incoming.component)
            val base = incoming.base()
            if (id != null && id in rootReach && id !in templateScope)
                indexBindings(incoming, base, maxKey, sink)
            bindingTypes(turn, incoming, base, sink)
            if (id == null || id !in templateScope) danglingPaths(turn, incoming, base, sink)
        }
        unusedKeys(turn, graph.usedKeys, sink)
    }

    private fun nestedProperties(turn: SurfaceTurn, incoming: Incoming, sink: FindingSink) {
        val wrapper = incoming.component["properties"] as? JsonObject ?: return
        val definition = definitionOf(incoming.component, turn.catalogId) ?: return
        if ("properties" in definition.properties) return
        val declared =
            wrapper.keys
                .filter { it in definition.properties && it !in STRUCTURAL_KEYS }
                .take(MAX_NAMED)
        if (declared.isEmpty()) return
        sink.add(NESTED_PROPERTIES_WRAPPER, LintSeverity.ERROR, incoming.messageIndex) {
            val names = declared.joinToString(", ") { "'${echoed(it)}'" }
            FindingText(
                "${incoming.base()}/properties",
                "the component wraps its properties in a 'properties' object, which its catalog does not declare",
                "move $names to the top level of the component object, next to \"component\" and \"id\"",
            )
        }
    }

    private fun indexBindings(incoming: Incoming, base: String, maxKey: Int, sink: FindingSink) {
        walk(incoming.component) { element, frame ->
            if (element is JsonObject && (isIndex(element["@path"]) || isIndex(element["@call"]))) {
                sink.add(INDEX_OUTSIDE_TEMPLATE, LintSeverity.ERROR, incoming.messageIndex) {
                    FindingText(
                        pointerOf(base, frame, maxKey),
                        "@index is used outside a list template",
                        "@index only exists inside the component a ChildList template repeats; bind a data path instead",
                    )
                }
            }
        }
    }

    private fun bindingTypes(
        turn: SurfaceTurn,
        incoming: Incoming,
        base: String,
        sink: FindingSink,
    ) {
        val definition = definitionOf(incoming.component, turn.catalogId) ?: return
        for ((key, value) in incoming.component) {
            val type = typeOf(definition.properties[key]?.ref) ?: continue
            val wanted = JSON_TYPES[type] ?: continue
            val path = absolutePath(value) ?: continue
            val segments = parsePointer(path)?.takeIf { it.isNotEmpty() } ?: continue
            val found = lookup(turn.writes, segments) ?: continue
            if (isUnknownShape(found) || wanted.accepts(found)) continue
            sink.add(BINDING_TYPE_MISMATCH, LintSeverity.ERROR, incoming.messageIndex) {
                FindingText(
                    "$base/${pointerSegment(key, limits.maxEchoedValueChars)}",
                    "'${echoed(path)}' holds ${kindOf(found)}, but '${echoed(key)}' needs ${wanted.text}",
                    "write ${wanted.text} at '${echoed(path)}' in the data model, or bind a path that holds one",
                )
            }
        }
    }

    private fun danglingPaths(
        turn: SurfaceTurn,
        incoming: Incoming,
        base: String,
        sink: FindingSink,
    ) {
        walk(incoming.component) { element, frame ->
            val path = absolutePath(element)
            val segments = path?.let(::parsePointer)?.takeIf { it.isNotEmpty() }
            if (path != null && segments != null && lookup(turn.writes, segments) == null) {
                sink.add(DANGLING_DATA_PATH, LintSeverity.WARNING, incoming.messageIndex) {
                    FindingText(
                        pointerOf(base, frame, limits.maxEchoedValueChars),
                        "data path '${echoed(path)}' is given no value in this call",
                        "write a value at '${echoed(path)}' with the dataModel of createSurface or an updateDataModel, or bind another path",
                    )
                }
            }
        }
    }

    private fun unusedKeys(turn: SurfaceTurn, used: Set<String>, sink: FindingSink) {
        if (!turn.known) return
        val reported = HashSet<String>()
        for (write in turn.writes) {
            val value = write.value
            if (write.segments.isEmpty()) {
                if (value !is JsonObject) continue
                val prefix = if (write.wireKey == CREATE) "dataModel" else "value"
                for (key in value.keys) {
                    if (key in used || !reported.add(key)) continue
                    unusedKey(key, write.messageIndex, sink) {
                        "/${write.messageIndex}/${write.wireKey}/$prefix/${pointerSegment(key, limits.maxEchoedValueChars)}"
                    }
                }
            } else {
                val key = write.segments.first()
                if (key in used || value is JsonNull || !reported.add(key)) continue
                unusedKey(key, write.messageIndex, sink) {
                    "/${write.messageIndex}/${write.wireKey}/path"
                }
            }
        }
    }

    private fun unusedKey(
        key: String,
        messageIndex: Int,
        sink: FindingSink,
        pointer: () -> String,
    ) {
        sink.add(UNUSED_DATA_MODEL_KEY, LintSeverity.WARNING, messageIndex) {
            FindingText(
                pointer(),
                "data-model key '${echoed(key)}' is written but no component reads it",
                "bind a component property to '/${echoed(key)}' or leave the key out",
            )
        }
    }

    internal fun slotTargets(component: JsonObject?, catalogId: String?): List<String> {
        if (component == null) return emptyList()
        val definition = definitionOf(component, catalogId) ?: return emptyList()
        val targets = ArrayList<String>()
        for ((key, property) in definition.properties) {
            if (typeOf(property.ref) !in SLOT_TYPES) continue
            when (val value = component[key]) {
                is JsonPrimitive -> if (value.isString) targets += value.content
                is JsonArray ->
                    value.forEach { if (it is JsonPrimitive && it.isString) targets += it.content }
                is JsonObject ->
                    (value["componentId"] as? JsonPrimitive)?.let { targets += it.content }
                else -> Unit
            }
        }
        return targets
    }

    internal fun definitionOf(
        component: JsonObject,
        surfaceCatalogId: String?,
    ): CatalogValidator.ComponentDefinition? {
        val catalogId =
            stringOf(component["@catalogId"] ?: component["catalogId"])
                ?: surfaceCatalogId
                ?: return null
        val name = stringOf(component["component"]) ?: return null
        return validators[catalogId]?.components?.get(name)
    }

    internal fun echoed(value: String): String =
        sanitizeForPrompt(value, limits.maxEchoedValueChars).replace('\'', '\u2019')

    companion object {
        const val NESTED_PROPERTIES_WRAPPER: String = "LINT_NESTED_PROPERTIES_WRAPPER"
        const val MISSING_ROOT: String = "LINT_MISSING_ROOT"
        const val BINDING_TYPE_MISMATCH: String = "LINT_BINDING_TYPE_MISMATCH"
        const val DANGLING_DATA_PATH: String = "LINT_DANGLING_DATA_PATH"
        const val UNUSED_DATA_MODEL_KEY: String = "LINT_UNUSED_DATA_MODEL_KEY"
        const val INDEX_OUTSIDE_TEMPLATE: String = "LINT_INDEX_OUTSIDE_TEMPLATE"
        const val UNBOUND_FORM_INPUTS: String = "LINT_UNBOUND_FORM_INPUTS"
        const val MODAL_TRIGGER_REDUNDANT_ACTION: String = "LINT_MODAL_TRIGGER_REDUNDANT_ACTION"
        const val RAW_MARKDOWN_IN_TEXT: String = "LINT_RAW_MARKDOWN_IN_TEXT"
        /**
         * WARNING: a `url`, `imageUrl`, `src`, `iconUrl`, or `modelUrl` string holds a placeholder
         * host (`example.com`, `example.org`, `placeholder.com`, or `localhost`).
         */
        const val PLACEHOLDER_URL: String = "LINT_PLACEHOLDER_URL"
        const val DOUBLE_CONTAINER_PADDING: String = "LINT_DOUBLE_CONTAINER_PADDING"

        /**
         * WARNING: a component's `modifier` array puts a `padding` before a shadow, clip,
         * background or border and no `padding` after the last of them, so the decoration is drawn
         * inside the padding.
         */
        const val PADDING_BEFORE_DECORATION: String = "LINT_PADDING_BEFORE_DECORATION"

        /**
         * ERROR: an interactive control is nested inside another interactive control without schema
         * permission (`allowedParents`/`allowedChildren`) or an overlay/navigation wrapper.
         *
         * reversible · confirm at the tag gate
         */
        const val NESTED_INTERACTIVE: String = "LINT_NESTED_INTERACTIVE"

        /**
         * ERROR: a child component uses a property or modifier op whose `x-requiresScope` does not
         * match its parent slot's `x-scope`.
         *
         * reversible · confirm at the tag gate
         */
        const val SCOPE_MISMATCH: String = "LINT_SCOPE_MISMATCH"

        /**
         * WARNING: an icon-only `role="action"` trigger lacks `@accessibility.label`.
         *
         * reversible · confirm at the tag gate
         */
        const val MISSING_A11Y_LABEL: String = "LINT_MISSING_A11Y_LABEL"

        /**
         * WARNING: a `RowScope` container holds two or more unweighted text or input children.
         *
         * reversible · confirm at the tag gate
         */
        const val ROW_MISSING_WEIGHT: String = "LINT_ROW_MISSING_WEIGHT"

        /**
         * WARNING: a deep vertical stack or `ChildList` template sits outside a scrollable
         * container.
         *
         * reversible · confirm at the tag gate
         */
        const val DEEP_NON_SCROLLABLE: String = "LINT_DEEP_NON_SCROLLABLE"

        /**
         * ERROR: a component tree contains a cycle or exceeds `AgentLimits.maxJsonDepth`.
         *
         * reversible · confirm at the tag gate
         */
        const val CYCLIC_OR_DEEP_TREE: String = "LINT_CYCLIC_OR_DEEP_TREE"

        private const val ROOT = "root"
        private const val MAX_NAMED = 5

        private fun isIndex(element: JsonElement?): Boolean = stringOf(element) == "@index"
    }
}
