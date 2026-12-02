package dev.fediim.anysdui.runtime.conformance

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import dev.fediim.anysdui.contract.A2uiSchemas
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.CallAgentFunction
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.validation.CheckSeverity
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ValidationMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Parses an envelope as the shipped serializer does, except that a body key the schema does not
 * define is dropped (guide :326). The serializer's top-level and function-body key checks still
 * refuse.
 */
private val PermissiveA2uiJson = Json(from = A2uiJson) { ignoreUnknownKeys = true }

/**
 * Runs `render_surface` cases: the messages go to a [SurfaceHost] that is drawn by the basic
 * catalog's Compose renderers in a UI test, and every expectation is read back from the rendered
 * semantics tree ([RenderedSurface]).
 *
 * [Invariant] Host mode follows `MessageScenarioAdapter`: `strictMode: true` is a STRICT host with
 * the full validator, an absent `strictMode` a STRICT host that checks catalog resolution only, and
 * `strictMode: false` a LENIENT host whose envelopes are decoded with [PermissiveA2uiJson]
 * (ledger #1578/L4). [Invariant] The vendored basic catalog is held with an `incrementCounter`
 * declaration, and the function is registered beside the default ones (L8); `openUrl` gets a stub
 * opener that opens nothing. [Invariant] A case key, step key or op the harness does not know fails
 * the case, naming it, as does a mismatch in any expectation: view-tree children and outbound
 * envelopes compare exactly, `expectErrors` in order and length. [Invariant] `user_gesture` is a
 * pointer click at the target; it fails when the action logs a refusal or a handler failure.
 * `programmatic_invoke` calls the target's action with no user activation. [Invariant] Every
 * outbound envelope passes `renderer_to_agent.json`.
 */
@OptIn(ExperimentalTestApi::class)
object RenderSurfaceAdapter {

    private val CASE_KEYS =
        setOf(
            "name",
            "description",
            "protocolVersion",
            "catalogPaths",
            "catalogs",
            "strictMode",
            "action",
            "steps",
        )
    private val OPS =
        setOf(
            "process_messages",
            "user_input",
            "user_gesture",
            "programmatic_invoke",
            "unmount_surface",
        )
    private val INPUT_KEYS = setOf("op", "messages", "targetNode", "inputValue", "userActivation")
    private val EXPECT_KEYS =
        setOf(
            "expectViewTree",
            "expectSameViewIdentity",
            "expectNewViewIdentity",
            "expectDisposedNodes",
            "expectSurfaceRemoved",
            "expectDataModel",
            "expectActions",
            "expectErrors",
            "expectOutbound",
            "expectThemeAbsent",
            "expectAccessibilityTree",
            "expectActiveSubscriptions",
        )
    private val REFUSAL_LINES =
        listOf(
            "requires a user activation; nothing ran",
            "is not routed to the agent and is not a local function",
            "action function '",
            "Action function '",
        )

    fun run(case: ConformanceCase): CaseOutcome {
        val raw = case.raw
        val unknownKeys = raw.keys - CASE_KEYS
        ensure(unknownKeys.isEmpty()) { "case keys $unknownKeys cannot be verified" }
        val steps =
            (raw["steps"] as? JsonArray)?.map {
                it as? JsonObject ?: throw CaseFailure("step is not an object")
            } ?: throw CaseFailure("case declares no steps")
        for ((index, step) in steps.withIndex()) {
            val unknown = step.keys - INPUT_KEYS - EXPECT_KEYS
            ensure(unknown.isEmpty()) { "step $index: keys $unknown cannot be verified" }
            val op = (step["op"] as? JsonPrimitive)?.content
            ensure(op in OPS) { "step $index: op '$op' cannot be verified" }
        }
        val strictMode = (raw["strictMode"] as? JsonPrimitive)?.content
        val strict = strictMode == "true"
        val lenient = strictMode == "false"
        val prepared = RenderSurfaceFixtures.withIncrementCounter(raw)
        val validator =
            if (strict) MessageScenarioAdapter.hostValidator(prepared, fallbackToBasic = true)
            else
                MessageScenarioAdapter.hostValidator(prepared, fallbackToBasic = false)
                    ?.let(::CatalogResolutionOnly)
        val opened = mutableListOf<String>()
        val functions = FunctionRegistry.default<SurfaceHost>(urlOpener = { opened.add(it) })
        functions.register(RenderSurfaceFixtures.IncrementCounter)
        val surface =
            RenderedSurface(
                RenderSurfaceFixtures.renderers(raw),
                validator,
                if (lenient) ValidationMode.LENIENT else ValidationMode.STRICT,
                functions,
            )
        val diagnostics = mutableListOf<String>()
        val previousHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = { diagnostics.add(it) }
        try {
            val evidence = mutableListOf<String>()
            try {
                runComposeUiTest {
                    surface.mount(this)
                    for ((index, step) in steps.withIndex()) {
                        diagnostics.clear()
                        runStep(surface, step, "step $index", lenient, diagnostics, evidence)
                    }
                }
            } catch (e: AssertionError) {
                // The UI test reports a missing node or an input it could not inject as an Error.
                throw CaseFailure("${e::class.simpleName}: ${e.message}")
            }
            return CaseOutcome.Pass(evidence.joinToString("; "))
        } finally {
            SduiDiagnostics.handler = previousHandler
            surface.close()
        }
    }

    private fun runStep(
        surface: RenderedSurface,
        step: JsonObject,
        label: String,
        lenient: Boolean,
        diagnostics: MutableList<String>,
        evidence: MutableList<String>,
    ) {
        val op = (step["op"] as JsonPrimitive).content
        val identityKeys = listOf("expectSameViewIdentity", "expectNewViewIdentity")
        val before = if (identityKeys.any { it in step }) surface.viewTree() else null
        val sentFrom = surface.sent.size
        val refused = mutableListOf<ObservedError>()
        when (op) {
            "process_messages" -> {
                val messages =
                    step["messages"] as? JsonArray
                        ?: throw CaseFailure("$label: process_messages declares no messages")
                val resolved = messages.map {
                    resolveRefs(it, surface.sent.filterIsInstance<CallAgentFunction>())
                }
                refused += surface.apply(resolved, if (lenient) PermissiveA2uiJson else A2uiJson)
            }
            "user_input" -> userInput(surface, step, label)
            "user_gesture" -> {
                ensure((step["userActivation"] as? JsonPrimitive)?.content != "false") {
                    "$label: a pointer click is always a user activation, userActivation: false cannot be verified"
                }
                val id = target(step, label)
                surface.test
                    .onNode(hasTestTag(placementTag(id)), useUnmergedTree = true)
                    .performTouchInput { click() }
            }
            "programmatic_invoke" -> {
                val id = target(step, label)
                val instance =
                    surface.placements.lastOrNull { it.id == id }
                        ?: throw CaseFailure("$label: component '$id' is not rendered")
                instance.scope.action(instance.node, "action", userActivated = false)()
            }
            "unmount_surface" -> surface.unmount()
        }
        surface.test.waitForIdle()
        if (op == "user_gesture") {
            val failure = diagnostics.firstOrNull { line -> REFUSAL_LINES.any { it in line } }
            ensure(failure == null) {
                "$label: the gesture's action did not run: $failure${offeredLink(surface)}"
            }
            offeredLink(surface).takeIf { it.isNotEmpty() }?.let { evidence.add("$label${it}") }
        }
        val errors = refused + surface.errorsSince(sentFrom)
        val outbound = surface.sent.drop(sentFrom)

        step["expectViewTree"]?.let { expected ->
            val roots = surface.viewTree()
            ensure(roots.size == 1) { "$label: the view tree has ${roots.size} roots, expected 1" }
            checkView(
                expected as? JsonObject
                    ?: throw CaseFailure("$label: expectViewTree is not an object"),
                roots.single(),
                "$label view tree",
            )
        }
        (step["expectSameViewIdentity"] as? JsonArray)?.forEach { path ->
            val p = (path as JsonPrimitive).content
            val old = resolvePath(before!!, p)?.instance
            val now = resolvePath(surface.viewTree(), p)?.instance
            ensure(old != null && now === old) {
                "$label: view '$p' is not the same instance as before"
            }
        }
        (step["expectNewViewIdentity"] as? JsonArray)?.forEach { path ->
            val p = (path as JsonPrimitive).content
            val old = resolvePath(before!!, p)?.instance
            val now = resolvePath(surface.viewTree(), p)?.instance
            ensure(now != null && now !== old) { "$label: view '$p' is not a new instance" }
        }
        (step["expectDisposedNodes"] as? JsonArray)?.forEach { id ->
            val name = (id as JsonPrimitive).content
            val ever = surface.placementsEver(name)
            ensure(ever.isNotEmpty()) { "$label: component '$name' was never placed" }
            ensure(ever.none { it.live }) { "$label: component '$name' is still live" }
        }
        step["expectSurfaceRemoved"]?.let { expected ->
            val removed =
                surface.createdIds.none { it in surface.host.surfaces } &&
                    surface.placements.isEmpty()
            ensure(removed == (expected as JsonPrimitive).content.toBoolean()) {
                "$label: surface removed is $removed, expected $expected"
            }
        }
        step["expectDataModel"]?.let { expected ->
            val root = surface.host.surfaces.values.singleOrNull()?.dataModel?.root
            ensure(JsonCompare.equal(root, expected)) {
                "$label: data model is $root, expected $expected"
            }
        }
        step["expectActions"]?.let { checkActions(it, outbound, label) }
        step["expectErrors"]?.let {
            checkErrors(it, errors, label, surface.sent.filterIsInstance<CallAgentFunction>())
        }
        if ("expectErrors" !in step) {
            ensure(errors.isEmpty()) {
                "$label: unexpected error(s): ${errors.joinToString { "${it.code}: ${it.message}" }}"
            }
        }
        val encoded = outbound.map(::encode)
        encoded.forEach { envelope ->
            val violations = A2uiSchemas.validateEnvelope(envelope.toString())
            ensure(violations.isEmpty()) {
                "$label: outbound $envelope breaks renderer_to_agent.json: ${violations.joinToString()}"
            }
        }
        val expectedOutbound = step["expectOutbound"]
        if (expectedOutbound != null) checkOutbound(expectedOutbound, encoded, label)
        else if (encoded.isNotEmpty()) evidence.add("$label unasserted outbound: $encoded")
        step["expectThemeAbsent"]?.let { expected ->
            val theme = surface.host.surfaces.values.singleOrNull()?.theme
            ensure((theme == null) == (expected as JsonPrimitive).content.toBoolean()) {
                "$label: theme is $theme, expected absent: $expected"
            }
        }
        step["expectAccessibilityTree"]?.let {
            checkAccessibility(
                surface,
                it as? JsonObject
                    ?: throw CaseFailure("$label: expectAccessibilityTree is not an object"),
                label,
            )
        }
        step["expectActiveSubscriptions"]?.let { expected ->
            val live = surface.placements.size
            ensure(live == (expected as JsonPrimitive).content.toInt()) {
                "$label: $live live placements, expected $expected"
            }
        }
    }

    private fun offeredLink(surface: RenderedSurface): String =
        surface.host.surfaces.values
            .firstNotNullOfOrNull { it.pendingUrlHandOff?.host }
            ?.let { " (link offered for $it)" }
            .orEmpty()

    private fun target(step: JsonObject, label: String): String =
        (step["targetNode"] as? JsonPrimitive)?.content
            ?: throw CaseFailure("$label: ${step["op"]} declares no targetNode")

    // -- view tree ---------------------------------------------------------------------------

    private val VIEW_KEYS = setOf("id", "type", "state", "occupiesLayout", "children")

    private fun checkView(expected: JsonObject, actual: ViewNode, where: String) {
        for ((key, want) in expected) {
            when (key) {
                "id" ->
                    ensure(actual.id == (want as JsonPrimitive).content) {
                        "$where: id is '${actual.id}', expected $want"
                    }
                "type" ->
                    ensure(actual.type == (want as JsonPrimitive).content) {
                        "${where}/${actual.id}: type is ${actual.type}, expected $want"
                    }
                "state" ->
                    ensure(actual.state == (want as JsonPrimitive).content) {
                        "${where}/${actual.id}: state is ${actual.state}, expected $want"
                    }
                "occupiesLayout" ->
                    ensure(actual.occupiesLayout == (want as JsonPrimitive).content.toBoolean()) {
                        "${where}/${actual.id}: occupiesLayout is ${actual.occupiesLayout}, expected $want"
                    }
                "children" -> {
                    val list =
                        want as? JsonArray ?: throw CaseFailure("$where: children is not a list")
                    ensure(list.size == actual.children.size) {
                        "${where}/${actual.id}: ${actual.children.size} children ${actual.children.map { it.id }}, expected ${list.size} ${list.map { (it as? JsonObject)?.get("id") }}"
                    }
                    list.forEachIndexed { i, child ->
                        checkView(
                            child as? JsonObject
                                ?: throw CaseFailure("$where: child is not an object"),
                            actual.children[i],
                            "$where/${actual.id}[$i]",
                        )
                    }
                }
                else -> {
                    val instance =
                        actual.instance
                            ?: throw CaseFailure(
                                "${where}/${actual.id}: has no component to read '$key' from (state ${actual.state})"
                            )
                    val observed = readProperty(instance.scope, instance.node, key)
                    ensure(JsonCompare.equal(observed, want)) {
                        "${where}/${actual.id}: $key is $observed, expected $want"
                    }
                }
            }
        }
        if ("children" !in expected) {
            ensure(actual.children.isEmpty()) {
                "$where/${actual.id}: has children ${actual.children.map { it.id }}, expected none"
            }
        }
    }

    /** L9: the validation keys; any other key is the resolved value of the node's property. */
    private fun readProperty(scope: RenderScope, node: ComponentNode, key: String): JsonElement? {
        val results = scope.checkResults(node)
        fun severity(r: dev.fediim.anysdui.validation.CheckResult) =
            r.severity ?: CheckSeverity.ERROR
        ValidationProjection.read(key, results)?.let {
            return it
        }
        return when (key) {
            "hints" ->
                JsonArray(
                    results
                        .filter { severity(it) != CheckSeverity.ERROR }
                        .mapNotNull { it.message }
                        .map(::JsonPrimitive)
                )
            else -> scope.resolveValue(node[key])
        }
    }

    /** `root`, `root/children/0`: the root's id, then `children/<index>` pairs. */
    private fun resolvePath(roots: List<ViewNode>, path: String): ViewNode? {
        val parts = path.split('/')
        var current = roots.firstOrNull { it.id == parts.first() } ?: return null
        var i = 1
        while (i < parts.size) {
            if (parts[i] != "children") return null
            current =
                current.children.getOrNull(parts.getOrNull(i + 1)?.toIntOrNull() ?: return null)
                    ?: return null
            i += 2
        }
        return current
    }

    // -- user input --------------------------------------------------------------------------

    private fun userInput(surface: RenderedSurface, step: JsonObject, label: String) {
        val id = target(step, label)
        val input =
            step["inputValue"] ?: throw CaseFailure("$label: user_input declares no inputValue")
        val view =
            findView(surface.viewTree(), id)
                ?: throw CaseFailure("$label: component '$id' is not rendered")
        val tag =
            surface.test
                .onAllNodes(hasTestTag(placementTag(id)), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .singleOrNull() ?: throw CaseFailure("$label: component '$id' is not rendered once")
        val own = ownNodes(tag)
        fun act(node: SemanticsNode) =
            surface.test.onNode(
                SemanticsMatcher("node ${node.id}") { it.id == node.id },
                useUnmergedTree = true,
            )
        when (view.type) {
            "TextField" -> {
                val field =
                    own.firstOrNull { it.config.contains(SemanticsActions.SetText) }
                        ?: throw CaseFailure("$label: '$id' has no text input")
                act(field).performTextReplacement((input as JsonPrimitive).content)
            }
            "CheckBox" -> {
                val box =
                    own.firstOrNull {
                        it.config.getOrNull(SemanticsProperties.ToggleableState) != null
                    } ?: throw CaseFailure("$label: '$id' has no check box")
                val wanted = (input as JsonPrimitive).content.toBoolean()
                if (
                    (box.config[SemanticsProperties.ToggleableState] == ToggleableState.On) !=
                        wanted
                )
                    act(box).performClick()
            }
            "Slider" -> {
                val slider =
                    own.firstOrNull { it.config.contains(SemanticsActions.SetProgress) }
                        ?: throw CaseFailure("$label: '$id' has no slider")
                act(slider).performSemanticsAction(SemanticsActions.SetProgress) {
                    it((input as JsonPrimitive).content.toFloat())
                }
            }
            "ChoicePicker" -> {
                val wanted =
                    (input as? JsonArray)?.map { (it as JsonPrimitive).content }?.toSet()
                        ?: throw CaseFailure("$label: ChoicePicker input is not a list")
                val instance = view.instance!!
                for (option in instance.node["options"] as JsonArray) {
                    val value = ((option as JsonObject)["value"] as JsonPrimitive).content
                    val text =
                        (instance.scope.resolveValue(option["label"]) as? JsonPrimitive)
                            ?.content
                            .orEmpty()
                    val row =
                        own.firstOrNull { sn ->
                            (sn.config.getOrNull(SemanticsProperties.Role) in
                                listOf(Role.RadioButton, Role.Checkbox)) && textOf(sn) == text
                        } ?: throw CaseFailure("$label: '$id' has no option '$text'")
                    val selected =
                        row.config.getOrNull(SemanticsProperties.Selected) == true ||
                            row.config.getOrNull(SemanticsProperties.ToggleableState) ==
                                ToggleableState.On
                    if (selected != (value in wanted)) act(row).performClick()
                }
            }
            "Tabs" -> {
                val tabs = own.filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
                val tab =
                    tabs.getOrNull((input as JsonPrimitive).content.toInt())
                        ?: throw CaseFailure("$label: '$id' has no tab $input")
                act(tab).performClick()
            }
            "DateTimeInput" ->
                DateTimeDriver.pick(surface, id, (input as JsonPrimitive).content, label)
            else -> throw CaseFailure("$label: user_input on a ${view.type} cannot be verified")
        }
    }

    private fun findView(roots: List<ViewNode>, id: String): ViewNode? =
        roots.firstNotNullOfOrNull { n ->
            if (n.id == id && n.instance != null) n else findView(n.children, id)
        }

    /** The semantics nodes below [tag] that belong to its component, not to another placement. */
    private fun ownNodes(tag: SemanticsNode): List<SemanticsNode> {
        val out = mutableListOf<SemanticsNode>()
        fun visit(sn: SemanticsNode) {
            if (sn.config.contains(A2uiPlacementKey) && sn.id != tag.id) return
            out.add(sn)
            sn.children.forEach(::visit)
        }
        tag.children.forEach(::visit)
        return out
    }

    private fun textOf(sn: SemanticsNode): String =
        (sn.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty() +
                sn.children.joinToString("") { textOf(it) })
            .trim()

    // -- expectations ------------------------------------------------------------------------

    private fun encode(message: A2uiMessage): JsonElement =
        A2uiJson.encodeToJsonElement(A2uiMessageSerializer, message)

    private fun checkActions(expected: JsonElement, outbound: List<A2uiMessage>, label: String) {
        val list =
            expected as? JsonArray ?: throw CaseFailure("$label: expectActions is not a list")
        val actions =
            outbound.filterIsInstance<Action>().map {
                (encode(it) as JsonObject)["action"] as JsonObject
            }
        ensure(actions.size == list.size) {
            "$label: ${actions.size} action(s) $actions, expected ${list.size}"
        }
        list.forEachIndexed { i, item ->
            val want =
                item as? JsonObject
                    ?: throw CaseFailure("$label: action expectation is not an object")
            val extra =
                want.keys -
                    setOf(
                        "name",
                        "surfaceId",
                        "sourceComponentId",
                        "context",
                        "timestamp",
                        "userMessage",
                    )
            ensure(extra.isEmpty()) { "$label: action keys $extra cannot be verified" }
            for ((key, value) in want) {
                ensure(JsonCompare.equal(actions[i][key], value)) {
                    "$label: action $i $key is ${actions[i][key]}, expected $value"
                }
            }
        }
    }

    private fun checkErrors(
        expected: JsonElement,
        observed: List<ObservedError>,
        label: String,
        outbound: List<CallAgentFunction>,
    ) {
        val list = expected as? JsonArray ?: throw CaseFailure("$label: expectErrors is not a list")
        ensure(list.size == observed.size) {
            "$label: ${observed.size} error(s) ${observed.map { "${it.code}: ${it.message}" }}, expected ${list.size}"
        }
        list.forEachIndexed { i, item ->
            ErrorExpectation.mismatch(item, listOf(observed[i]), outbound)?.let {
                throw CaseFailure("$label: error $i: $it")
            }
        }
    }

    /**
     * [message] with each `{"$ref": "lastCallId"}` replaced by the id of the last
     * `callAgentFunction` in [sent]; any other `$ref` fails the case.
     */
    private fun resolveRefs(message: JsonElement, sent: List<CallAgentFunction>): JsonElement =
        when (message) {
            is JsonObject -> {
                val ref = message["\$ref"]
                if (ref != null) {
                    ensure(
                        message.keys == setOf("\$ref") &&
                            (ref as? JsonPrimitive)?.content == "lastCallId"
                    ) {
                        "\$ref $ref cannot be verified; only lastCallId is understood"
                    }
                    JsonPrimitive(
                        sent.lastOrNull()?.functionCallId
                            ?: throw CaseFailure("\$ref lastCallId: no callAgentFunction was sent")
                    )
                } else JsonObject(message.mapValues { resolveRefs(it.value, sent) })
            }
            is JsonArray -> JsonArray(message.map { resolveRefs(it, sent) })
            else -> message
        }

    private fun checkOutbound(expected: JsonElement, encoded: List<JsonElement>, label: String) {
        val list =
            expected as? JsonArray ?: throw CaseFailure("$label: expectOutbound is not a list")
        ensure(list.size == encoded.size) {
            "$label: ${encoded.size} outbound envelope(s) $encoded, expected ${list.size}"
        }
        list.forEachIndexed { i, want ->
            matchOutbound(want, encoded[i])?.let {
                throw CaseFailure("$label: outbound $i: $it, expected $want, got ${encoded[i]}")
            }
        }
    }

    /**
     * Null when [actual] equals [expected]; `{"$match": "any"}` matches any value that is there.
     */
    private fun matchOutbound(expected: JsonElement, actual: JsonElement?): String? {
        if (expected is JsonObject && expected.keys == setOf("\$match")) {
            val kind = (expected["\$match"] as? JsonPrimitive)?.content
            if (kind != "any") return "match '$kind' cannot be verified"
            return if (actual == null || actual is JsonNull) "no value to match" else null
        }
        if (expected is JsonObject) {
            if (actual !is JsonObject) return "not an object"
            if (actual.keys != expected.keys) return "keys ${actual.keys} != ${expected.keys}"
            for ((key, want) in expected) matchOutbound(want, actual[key])?.let {
                return "$key: $it"
            }
            return null
        }
        if (expected is JsonArray) {
            if (actual !is JsonArray || actual.size != expected.size) return "list differs"
            expected.forEachIndexed { i, want ->
                matchOutbound(want, actual[i])?.let {
                    return "[$i]: $it"
                }
            }
            return null
        }
        return if (JsonCompare.equal(actual, expected)) null else "value differs"
    }

    private fun checkAccessibility(surface: RenderedSurface, expected: JsonObject, label: String) {
        for ((id, want) in expected) {
            val keys = want as? JsonObject ?: throw CaseFailure("$label: '$id' asserts no object")
            checkAccessibilityOf(surface, id, keys, "$label: '$id'")
        }
    }
}

/**
 * Compares the accessibility keys of the component [id] with [want]: `label`, `description`,
 * `live`, `role`, `checked` and `hidden`, where an unset `hidden` is `false`.
 *
 * [Invariant] A key outside those fails the case, naming it.
 */
internal fun checkAccessibilityOf(
    surface: RenderedSurface,
    id: String,
    want: JsonObject,
    where: String,
) {
    val observed = surface.accessibilityOf(id)
    ensure(want.isNotEmpty()) { "$where asserts no accessibility key" }
    for ((key, value) in want) {
        ensure(key in setOf("label", "description", "live", "hidden", "role", "checked")) {
            "$where.$key cannot be verified"
        }
        val actual = observed[key] ?: if (key == "hidden") JsonPrimitive(false) else null
        ensure(JsonCompare.equal(actual, value)) { "$where.$key is $actual, expected $value" }
    }
}
