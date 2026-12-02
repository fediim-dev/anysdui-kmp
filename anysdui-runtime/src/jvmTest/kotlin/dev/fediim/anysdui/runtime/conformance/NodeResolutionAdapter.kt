package dev.fediim.anysdui.runtime.conformance

import androidx.compose.runtime.getValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiJson
import dev.fediim.anysdui.protocol.A2uiMessage
import dev.fediim.anysdui.protocol.A2uiMessageSerializer
import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.protocol.UpdateDataModel
import dev.fediim.anysdui.runtime.SurfaceHost
import dev.fediim.anysdui.runtime.SurfaceState
import dev.fediim.anysdui.runtime.onMetadataChanged
import dev.fediim.anysdui.validation.FunctionRegistry
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ValidationMode
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Runs `resolve_nodes` cases (`core/node_resolution.md`): the fixture's surface is drawn by the
 * real `SduiSurface` in a Compose UI test through [RenderedSurface], with a renderer that records
 * what each node position was given, and every expectation is read back from that record
 * (ledger #1579/L11, L16).
 *
 * [Invariant] A node is the object the composition remembers at a position (`root`,
 * `root/<field>`): `same_nodes` is identity of that object, and a type change is a new node. A
 * props emission is a recomposition of the node's props reader after it was created; a metadata
 * emission is an `onMetadataChanged` call for the node's component. [Invariant] The fixture is a
 * `catalog` (a vendored path with one leading `../` removed, or `basic`) with `data` and
 * `components`; it is applied as a `createSurface` and an `updateComponents` to a STRICT host with
 * the catalog's validator. Fixture keys, case keys, ops, step keys, expect keys, node keys and
 * `errors` item keys outside the sets below fail the case, naming the key; so do a node `state`
 * other than `resolved`, a `surface` in a fixture other than a boolean, and a list-valued child
 * slot. [Invariant] Ops: `update_components` (`components`) and `invoke` (`node`, `property`,
 * optional `metadata`, passed to `action(metadata =)`) and `process_messages` (`messages`: each
 * envelope is decoded and applied in order, and composition settles after each), `write` (`node`,
 * `property`, `value`: written through the node's writable binding) and `set_data` (`path`,
 * `value`: written to the data model). A fixture with `surface: false` creates no surface; a step's
 * messages do. Expect keys: `nodes` (exhaustive over the live positions; `component_id`,
 * `type`, `state`, `data_path` (the node's scope, `/` outside a template row), `props`,
 * `metadata`), `data` (pointer to value in the data model, which must hold it), `emissions`
 * (required on a step; the retained positions, unnamed ones counting 0), `created_emissions` (a
 * position created in the step; the recompositions after creation), `metadata_emissions` (retained
 * positions, as `emissions`), `same_nodes`, `events` and `errors` (lists, in order and length; an
 * event holds `name`, `source_component_id`, `context` and, when named, `metadata`; an error item
 * holds `code`, `surfaceId`, `message`, compared with the error as `A2uiMessageSerializer` encodes
 * it). Absent `events`, `errors` and destruction mean none; an outbound message that is neither an
 * expected action nor an expected error fails. [Invariant] The runner checks of
 * `node_resolution.md` are made where AnySDUI can: the live positions hold distinct nodes, and a
 * retained node that emitted last saw props equal to the surface's final props. Two are skipped:
 * sibling instance ids (AnySDUI has no instance ids) and unchanged binding snapshots (a
 * `JsonElement` is immutable). [Invariant] `destroyed`, `replaced_nodes` and `functions` are not
 * verified yet. [Invariant] A `ChildList` template field is not a child slot: its rows are the
 * positions `<parent>/<field>/<index>`, one per item, and the field's props value is the row count.
 * A prop whose catalog schema is a `DynamicBoolean` reference or a union with a `boolean` branch is
 * read as a boolean, as a renderer of that component would.
 */
@OptIn(ExperimentalTestApi::class)
object NodeResolutionAdapter {

    private val CASE_KEYS = setOf("name", "description", "action", "fixture", "expect", "steps")
    private val FIXTURE_KEYS = setOf("catalog", "data", "components", "surface")
    private val OPS = setOf("update_components", "invoke", "process_messages", "write", "set_data")
    private val STEP_KEYS =
        setOf(
            "op",
            "components",
            "messages",
            "node",
            "property",
            "metadata",
            "path",
            "value",
            "expect",
        )
    private val EXPECT_KEYS =
        setOf(
            "nodes",
            "emissions",
            "created_emissions",
            "metadata_emissions",
            "same_nodes",
            "data",
            "events",
            "errors",
        )
    private val NODE_KEYS = setOf("component_id", "type", "state", "data_path", "props", "metadata")
    private val ERROR_KEYS = setOf("code", "surfaceId", "message")
    private val EVENT_KEYS = setOf("name", "source_component_id", "context", "metadata")
    private const val SURFACE_ID = "s"
    private const val BASIC_CATALOG = "catalogs/basic/v1/catalog.json"
    private const val WARM_UP_POINTER = "/__anysdui_warm_up"

    fun run(case: ConformanceCase): CaseOutcome {
        val path =
            (case.raw["fixture"] as? JsonPrimitive)?.content
                ?: throw CaseFailure("case declares no fixture")
        val file =
            ConformanceSuite.resolveUpstreamPath(path)
                ?: throw CaseFailure("fixture '$path' is not vendored")
        val fixture =
            ConformanceSuite.parseYaml(file) as? JsonObject
                ?: throw CaseFailure("fixture '$path' is not an object")
        return run(case, fixture)
    }

    /**
     * [run] on an inline [fixture]; [afterStep] runs on the surface once a step has settled, before
     * its checks (for a test that needs the surface to disagree with what was rendered).
     */
    internal fun run(
        case: ConformanceCase,
        fixture: JsonObject,
        afterStep: (SurfaceState) -> Unit = {},
    ): CaseOutcome {
        val raw = case.raw
        ensure((raw.keys - CASE_KEYS).isEmpty()) {
            "case keys ${raw.keys - CASE_KEYS} cannot be verified"
        }
        ensure((fixture.keys - FIXTURE_KEYS).isEmpty()) {
            "fixture keys ${fixture.keys - FIXTURE_KEYS} cannot be verified"
        }
        val steps =
            (raw["steps"] as? JsonArray)?.map {
                it as? JsonObject ?: throw CaseFailure("step is not an object")
            } ?: emptyList()
        for ((index, step) in steps.withIndex()) {
            ensure((step.keys - STEP_KEYS).isEmpty()) {
                "step $index: keys ${step.keys - STEP_KEYS} cannot be verified"
            }
            val op = (step["op"] as? JsonPrimitive)?.content
            ensure(op in OPS) { "step $index: op '$op' cannot be verified" }
            val expect = step["expect"] as? JsonObject
            ensure(expect != null && "emissions" in expect) {
                "step $index: expect declares no emissions"
            }
            checkExpectKeys(expect!!, "step $index")
        }
        (raw["expect"] as? JsonObject)?.let { checkExpectKeys(it, "initial") }

        val createSurface =
            when ((fixture["surface"] as? JsonPrimitive)?.content) {
                null,
                "true" -> true
                "false" -> false
                else ->
                    throw CaseFailure("fixture surface ${fixture["surface"]} cannot be verified")
            }
        val document = catalogDocument(fixture)
        val catalogId = (document["catalogId"] as JsonPrimitive).content
        val validator =
            MessageScenarioAdapter.hostValidator(
                JsonObject(mapOf("catalogs" to JsonArray(listOf(document)))),
                fallbackToBasic = false,
            ) ?: throw CaseFailure("the fixture catalog could not be held")
        val data = fixture["data"] as? JsonObject
        val components =
            (fixture["components"] as? JsonArray).orEmpty().map {
                it as? JsonObject ?: throw CaseFailure("fixture component is not an object")
            }
        val recorder = NodeRecorder()
        val renderer =
            NodeRecordingRenderer(
                catalogId,
                (document["components"] as? JsonObject)?.keys.orEmpty(),
                booleanProps(document),
                validator,
                recorder,
            )
        val surface =
            RenderedSurface(
                listOf(renderer),
                validator,
                ValidationMode.STRICT,
                FunctionRegistry.default<SurfaceHost>(urlOpener = {}),
            )
        val previousHandler = SduiDiagnostics.handler
        SduiDiagnostics.handler = {}
        try {
            try {
                runComposeUiTest {
                    surface.mount(this)
                    if (createSurface) {
                        surface.host.apply(CreateSurface(SURFACE_ID, catalogId, dataModel = data))
                    }
                    val state = surface.host.surfaces[SURFACE_ID]
                    ensure(state != null || !createSurface) {
                        "the fixture's createSurface was refused: ${surface.sent}"
                    }
                    // A fixture with `surface: false` has no surface to watch until a step
                    // creates one, so its metadata emissions are not counted.
                    (state?.onMetadataChanged { id, _ ->
                            if (id != null) recorder.metadataCall(id)
                        } ?: AutoCloseable {})
                        .use {
                            if (state != null && components.isNotEmpty()) {
                                surface.host.apply(UpdateComponents(SURFACE_ID, components))
                            }
                            surface.test.waitForIdle()
                            recorder.failure?.let { throw CaseFailure(it) }
                            ensure(surface.sent.isEmpty()) { "the fixture raised ${surface.sent}" }
                            (raw["expect"] as? JsonObject)?.let {
                                checkNodes(it, recorder.live(), "initial")
                                checkData(it, state, "initial")
                            }
                            if (state != null) settlePathTracking(surface, state)
                            for ((index, step) in steps.withIndex()) {
                                runStep(surface, recorder, step, "step $index", afterStep)
                            }
                        }
                }
            } catch (e: AssertionError) {
                throw CaseFailure("${e::class.simpleName}: ${e.message}")
            }
            return CaseOutcome.Pass("")
        } finally {
            SduiDiagnostics.handler = previousHandler
            surface.close()
        }
    }

    /**
     * Publishes the fixture's tracked data paths before the first step, so a step's emissions show
     * only the nodes whose data changed. A newly tracked path depends on the whole tree until it is
     * published before a composition pass; three writes to a scratch pointer settle it, and the
     * pointer is deleted again, leaving no data a case can observe. Paths first bound by a later
     * step are not settled.
     */
    private fun settlePathTracking(surface: RenderedSurface, state: SurfaceState) {
        repeat(3) {
            state.dataModel[WARM_UP_POINTER] = JsonPrimitive(it)
            surface.test.waitForIdle()
        }
        state.dataModel.delete(WARM_UP_POINTER)
        surface.test.waitForIdle()
    }

    private fun checkExpectKeys(expect: JsonObject, label: String) {
        val unknown = expect.keys - EXPECT_KEYS
        ensure(unknown.isEmpty()) { "$label: expect keys $unknown cannot be verified" }
    }

    private fun catalogDocument(fixture: JsonObject): JsonObject {
        val catalog =
            (fixture["catalog"] as? JsonPrimitive)?.content
                ?: throw CaseFailure("fixture declares no catalog")
        val path = if (catalog == "basic") BASIC_CATALOG else catalog.removePrefix("../")
        return try {
            ConformanceSuite.readUpstreamJson(path) as JsonObject
        } catch (e: IllegalStateException) {
            throw CaseFailure("fixture catalog '$catalog' is not vendored")
        }
    }

    private fun runStep(
        surface: RenderedSurface,
        recorder: NodeRecorder,
        step: JsonObject,
        label: String,
        afterStep: (SurfaceState) -> Unit,
    ) {
        val before = recorder.live()
        val emissionsBefore = before.mapValues { it.value.emissions }
        val startIndex = recorder.instances.size
        val sentFrom = surface.sent.size
        recorder.metadataCalls.clear()
        when ((step["op"] as JsonPrimitive).content) {
            "update_components" -> {
                val list =
                    (step["components"] as? JsonArray)?.map {
                        it as? JsonObject ?: throw CaseFailure("$label: component is not an object")
                    } ?: throw CaseFailure("$label: update_components declares no components")
                surface.host.apply(UpdateComponents(SURFACE_ID, list))
            }
            "process_messages" -> processMessages(surface, step, label)
            "write" -> write(before, step, label)
            "set_data" -> {
                val path =
                    (step["path"] as? JsonPrimitive)?.content
                        ?: throw CaseFailure("$label: set_data declares no path")
                val value = step["value"] ?: throw CaseFailure("$label: set_data declares no value")
                surface.host.apply(UpdateDataModel(SURFACE_ID, path, value))
            }
            else -> invoke(before, step, label)
        }
        surface.test.waitForIdle()
        recorder.failure?.let { throw CaseFailure("$label: $it") }
        val state =
            surface.host.surfaces[SURFACE_ID]
                ?: throw CaseFailure("$label: the surface does not exist")
        afterStep(state)
        val after = recorder.live()
        val expect = step["expect"] as JsonObject
        val outbound = surface.sent.drop(sentFrom)

        val destroyed = before.filter { (position, instance) ->
            after[position] !== instance && !instance.live
        }
        ensure(destroyed.isEmpty()) {
            "$label: nodes at ${destroyed.keys.sorted()} were destroyed; destroyed cannot be verified"
        }
        checkNodes(expect, after, label)
        checkData(expect, state, label)
        val retained = after.filter { (position, instance) -> before[position] === instance }
        val emitted = retained.mapValues { (position, instance) ->
            instance.emissions - emissionsBefore.getValue(position)
        }
        checkCounts(expect["emissions"], emitted, "emissions", label)
        val metadataEmitted = retained.mapValues { recorder.metadataCalls[it.value.id] ?: 0 }
        checkCounts(expect["metadata_emissions"], metadataEmitted, "metadata_emissions", label)
        (expect["created_emissions"] as? JsonObject)?.forEach { (position, want) ->
            val instance = after[position]
            ensure(instance != null && recorder.instances.indexOf(instance) >= startIndex) {
                "$label: created_emissions names '$position', which was not created in this step"
            }
            ensure(instance!!.emissions == (want as JsonPrimitive).content.toInt()) {
                "$label: created_emissions '$position' is ${instance.emissions}, expected $want"
            }
        }
        (expect["same_nodes"] as? JsonArray)?.forEach { position ->
            val name = (position as JsonPrimitive).content
            ensure(before[name] != null && before[name] === after[name]) {
                "$label: node '$name' is not the same node as before the step"
            }
        }
        for ((position, instance) in retained) {
            if (emitted.getValue(position) > 0) {
                ensure(instance.lastProps == state.components[instance.id]?.props) {
                    "$label: node '$position' last saw props ${instance.lastProps}, the surface holds ${state.components[instance.id]?.props}"
                }
            }
        }
        ensure(after.values.toSet().size == after.size) { "$label: two positions hold one node" }
        checkOutbound(expect, outbound, label)
    }

    /**
     * Decodes and applies each envelope of the step in order, letting composition settle after each
     * one (L10), so a node created by an earlier message sees a later message as a change.
     */
    private fun processMessages(surface: RenderedSurface, step: JsonObject, label: String) {
        val messages =
            step["messages"] as? JsonArray
                ?: throw CaseFailure("$label: process_messages declares no messages")
        for ((index, message) in messages.withIndex()) {
            val refused = surface.apply(listOf(message))
            ensure(refused.isEmpty()) {
                "$label: message $index was refused: ${refused.map { it.message }}"
            }
        }
    }

    /** The `data` expectation: each pointer holds its value in the surface's data model. */
    private fun checkData(expect: JsonObject, state: SurfaceState?, label: String) {
        val data = expect["data"] ?: return
        ensure(data is JsonObject) { "$label: data is not an object" }
        ensure(state != null) { "$label: data is expected, but the surface does not exist" }
        for ((pointer, want) in data as JsonObject) {
            val observed = state!!.dataModel[pointer]
            ensure(observed != null && JsonCompare.equal(observed, want)) {
                "$label: data '$pointer' holds $observed, expected $want"
            }
        }
    }

    private fun invoke(live: Map<String, NodeInstance>, step: JsonObject, label: String) {
        val position =
            (step["node"] as? JsonPrimitive)?.content
                ?: throw CaseFailure("$label: invoke declares no node")
        val property =
            (step["property"] as? JsonPrimitive)?.content
                ?: throw CaseFailure("$label: invoke declares no property")
        val instance = live[position] ?: throw CaseFailure("$label: no node at '$position'")
        val metadata =
            step["metadata"]?.let {
                try {
                    A2uiJson.decodeFromJsonElement(A2uiMetadata.serializer(), it)
                } catch (e: IllegalArgumentException) {
                    throw CaseFailure("$label: metadata is not a metadata object: $it")
                }
            }
        instance.scope!!.action(instance.node!!, property, metadata = metadata)()
    }

    /** The `write` op: a scoped write of `value` through the property's `@path` binding. */
    private fun write(live: Map<String, NodeInstance>, step: JsonObject, label: String) {
        val position =
            (step["node"] as? JsonPrimitive)?.content
                ?: throw CaseFailure("$label: write declares no node")
        val property =
            (step["property"] as? JsonPrimitive)?.content
                ?: throw CaseFailure("$label: write declares no property")
        val value = step["value"] ?: throw CaseFailure("$label: write declares no value")
        val instance = live[position] ?: throw CaseFailure("$label: no node at '$position'")
        val path =
            ((instance.node!!.props[property] as? JsonObject)?.get("@path") as? JsonPrimitive)
                ?.content ?: throw CaseFailure("$label: '$position'.$property is not writable")
        ensure(instance.scope!!.writeScoped(path, value)) {
            "$label: the write to '$position'.$property was refused"
        }
    }

    private fun checkCounts(
        expected: JsonElement?,
        observed: Map<String, Int>,
        key: String,
        label: String,
    ) {
        val want =
            when (expected) {
                null -> JsonObject(emptyMap())
                is JsonObject -> expected
                else -> throw CaseFailure("$label: $key is not an object")
            }
        for ((position, count) in want) {
            ensure(position in observed) { "$label: $key names '$position', which is not retained" }
            val expectedCount = (count as JsonPrimitive).content.toInt()
            ensure(observed.getValue(position) == expectedCount) {
                "$label: $key '$position' is ${observed.getValue(position)}, expected $expectedCount"
            }
        }
        for ((position, count) in observed) {
            ensure(count == 0 || position in want) {
                "$label: $key '$position' is $count, expected none"
            }
        }
    }

    private fun checkNodes(
        expect: JsonObject,
        live: Map<String, NodeInstance>,
        label: String,
    ) {
        val nodes =
            expect["nodes"] as? JsonObject ?: throw CaseFailure("$label: expect declares no nodes")
        ensure(live.keys == nodes.keys) {
            "$label: the live nodes are ${live.keys.sorted()}, expected ${nodes.keys.sorted()}"
        }
        for ((position, spec) in nodes) {
            val want =
                spec as? JsonObject
                    ?: throw CaseFailure("$label: node '$position' is not an object")
            ensure((want.keys - NODE_KEYS).isEmpty()) {
                "$label: node '$position' keys ${want.keys - NODE_KEYS} cannot be verified"
            }
            val instance = live.getValue(position)
            val node = instance.node!!
            want["component_id"]?.let {
                ensure(node.id == (it as JsonPrimitive).content) {
                    "$label: node '$position' component_id is '${node.id}', expected $it"
                }
            }
            want["type"]?.let {
                ensure(node.component == (it as JsonPrimitive).content) {
                    "$label: node '$position' type is '${node.component}', expected $it"
                }
            }
            want["data_path"]?.let {
                val dataPath = instance.scope!!.pathPrefix ?: "/"
                ensure(dataPath == (it as JsonPrimitive).content) {
                    "$label: node '$position' data_path is '$dataPath', expected $it"
                }
            }
            want["state"]?.let {
                ensure((it as JsonPrimitive).content == "resolved") {
                    "$label: node '$position' state $it cannot be verified"
                }
            }
            (want["props"] as? JsonObject)?.forEach { (name, value) ->
                ensure(JsonCompare.equal(instance.props[name], value)) {
                    "$label: node '$position' props.$name is ${instance.props[name]}, expected $value"
                }
            }
            if ("metadata" in want) {
                val observed =
                    instance.metadata?.let {
                        A2uiJson.encodeToJsonElement(A2uiMetadata.serializer(), it)
                    }
                ensure(JsonCompare.equal(observed, want["metadata"])) {
                    "$label: node '$position' metadata is $observed, expected ${want["metadata"]}"
                }
            }
        }
    }

    private fun checkOutbound(expect: JsonObject, outbound: List<A2uiMessage>, label: String) {
        val others = outbound.filter { it !is Action && it !is A2uiError }
        ensure(others.isEmpty()) { "$label: unexpected outbound message(s) $others" }
        val events = outbound.filterIsInstance<Action>()
        val wantEvents = (expect["events"] as? JsonArray).orEmpty()
        ensure(events.size == wantEvents.size) {
            "$label: ${events.size} event(s), expected ${wantEvents.size}"
        }
        wantEvents.forEachIndexed { i, item ->
            val want = item as? JsonObject ?: throw CaseFailure("$label: event $i is not an object")
            ensure((want.keys - EVENT_KEYS).isEmpty()) {
                "$label: event $i keys ${want.keys - EVENT_KEYS} cannot be verified"
            }
            val event = events[i]
            ensure(event.name == (want["name"] as? JsonPrimitive)?.content) {
                "$label: event $i name is '${event.name}', expected ${want["name"]}"
            }
            ensure(
                event.sourceComponentId == (want["source_component_id"] as? JsonPrimitive)?.content
            ) {
                "$label: event $i source is '${event.sourceComponentId}', expected ${want["source_component_id"]}"
            }
            ensure(JsonCompare.equal(event.context, want["context"] ?: JsonObject(emptyMap()))) {
                "$label: event $i context is ${event.context}, expected ${want["context"]}"
            }
            if ("metadata" in want) {
                val observed =
                    event.metadata?.let {
                        A2uiJson.encodeToJsonElement(A2uiMetadata.serializer(), it)
                    }
                ensure(JsonCompare.equal(observed, want["metadata"])) {
                    "$label: event $i metadata is $observed, expected ${want["metadata"]}"
                }
            }
        }
        val errors = outbound.filterIsInstance<A2uiError>()
        val wantErrors = (expect["errors"] as? JsonArray).orEmpty()
        ensure(errors.size == wantErrors.size) {
            "$label: ${errors.size} error(s) ${errors.map { "${it.code}: ${it.message}" }}, expected ${wantErrors.size}"
        }
        wantErrors.forEachIndexed { i, item ->
            val want = item as? JsonObject ?: throw CaseFailure("$label: error $i is not an object")
            ensure((want.keys - ERROR_KEYS).isEmpty()) {
                "$label: error $i keys ${want.keys - ERROR_KEYS} cannot be verified"
            }
            val encoded =
                (A2uiJson.encodeToJsonElement(A2uiMessageSerializer, errors[i]) as JsonObject)[
                    "error"]
                    as JsonObject
            for ((key, value) in want) {
                ensure(JsonCompare.equal(encoded[key], value)) {
                    "$label: error $i $key is ${encoded[key]}, expected $value"
                }
            }
        }
    }
}
