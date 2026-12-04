package dev.fediim.anysdui.runtime.conformance

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.RenderScope
import dev.fediim.anysdui.runtime.SurfaceState
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.SduiValidator
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The position of the node being rendered; `root` outside any child slot. */
internal val LocalNodePosition = compositionLocalOf { "root" }

/** True while rendering the rows of a template field: a row's position adds its index. */
internal val LocalTemplateRows = compositionLocalOf { false }

/**
 * The node a composition remembers at one position (ledger #1579/L11); [live] is true from the
 * moment it is remembered until it is forgotten.
 */
internal class NodeInstance(val position: String) : RememberObserver {
    var live = false
        private set

    var node: ComponentNode? = null
    var scope: RenderScope? = null
    var props: JsonObject = JsonObject(emptyMap())

    /** The props of the node as it was last seen, for the final-props check. */
    var lastProps: JsonObject? = null
    var metadata: A2uiMetadata? = null

    /** Props recompositions after the one that created the node. */
    var emissions = 0
    private var seen = false

    val id: String
        get() = node!!.id

    fun recordProps(node: ComponentNode, scope: RenderScope, props: JsonObject) {
        this.node = node
        this.scope = scope
        this.props = props
        lastProps = node.props
        if (seen) emissions++ else seen = true
    }

    override fun onRemembered() {
        live = true
    }

    override fun onForgotten() {
        live = false
    }

    override fun onAbandoned() {
        live = false
    }
}

/** What the renderer recorded of one case. */
internal class NodeRecorder {
    val instances = mutableListOf<NodeInstance>()
    val metadataCalls = mutableMapOf<String, Int>()

    /** Set when the fixture needs what the adapter cannot verify; read after each step. */
    var failure: String? = null

    fun metadataCall(id: String) {
        metadataCalls[id] = (metadataCalls[id] ?: 0) + 1
    }

    /** The live nodes by position. */
    fun live(): Map<String, NodeInstance> {
        val byPosition = LinkedHashMap<String, NodeInstance>()
        for (instance in instances) {
            if (!instance.live || instance.node == null) continue
            ensure(instance.position !in byPosition) {
                "two live nodes at '${instance.position}'"
            }
            byPosition[instance.position] = instance
        }
        return byPosition
    }
}

internal class ChildSlot(val field: String, val childId: String)

internal class NodeRecordingRenderer(
    override val catalogId: String,
    override val supportedComponentNames: Set<String>,
    private val booleanProps: Map<String, Set<String>>,
    private val validator: SduiValidator,
    private val recorder: NodeRecorder,
) : CatalogRenderer {

    @Composable
    override fun Render(node: ComponentNode, scope: RenderScope) {
        val index = scope.index
        val position =
            if (LocalTemplateRows.current && index != null) "${LocalNodePosition.current}/$index"
            else LocalNodePosition.current
        val instance = remember { NodeInstance(position).also(recorder.instances::add) }
        val templates = remember(node) { templateFields(node) }
        val slots = remember(node) { childSlots(node, scope.state.catalogId, templates.keys) }
        PropsReader(instance, node, scope, slots, templates)
        MetadataReader(instance, node.id, scope.state)
        for (slot in slots) {
            CompositionLocalProvider(
                LocalNodePosition provides "$position/${slot.field}",
                LocalTemplateRows provides false,
            ) {
                scope.RenderChild(slot.childId)
            }
        }
        for (field in templates.keys) {
            CompositionLocalProvider(
                LocalNodePosition provides "$position/$field",
                LocalTemplateRows provides true,
            ) {
                scope.RenderChildren(node, field)
            }
        }
    }

    @Composable
    private fun PropsReader(
        instance: NodeInstance,
        node: ComponentNode,
        scope: RenderScope,
        slots: List<ChildSlot>,
        templates: Map<String, String>,
    ) {
        val position = instance.position
        val sizes = templates.mapValues { (_, path) -> templateSize(scope, path) }
        val booleans = booleanProps[node.component].orEmpty()
        val props = buildJsonObject {
            for ((name, raw) in node.props) {
                if (name == "id" || name == "component") continue
                val slot = slots.firstOrNull { it.field == name }
                when {
                    slot != null -> put(name, buildJsonObject { put("node", "$position/$name") })
                    name in sizes ->
                        put(
                            name,
                            JsonArray(
                                List(sizes.getValue(name)) {
                                    buildJsonObject { put("node", "$position/$name/$it") }
                                }
                            ),
                        )
                    raw is JsonObject && ("event" in raw || "functionCall" in raw) ->
                        put(name, buildJsonObject { put("action", true) })
                    else ->
                        put(
                            name,
                            buildJsonObject {
                                put(
                                    "value",
                                    if (name in booleans) JsonPrimitive(scope.boolean(node, name))
                                    else
                                        scope.resolveValue(raw)
                                            ?: kotlinx.serialization.json.JsonNull,
                                )
                                put("writable", raw is JsonObject && "@path" in raw)
                            },
                        )
                }
            }
        }
        SideEffect { instance.recordProps(node, scope, props) }
    }

    @Composable
    private fun MetadataReader(instance: NodeInstance, id: String, state: SurfaceState) {
        val metadata = state.componentMetadata(id)
        SideEffect { instance.metadata = metadata }
    }

    /**
     * The rows a template field has: only the list's size is observed, as the runtime's own
     * template does, so an item write recomposes the row, not the parent.
     */
    @Composable
    private fun templateSize(scope: RenderScope, path: String): Int {
        val size by
            remember(scope, path) {
                derivedStateOf {
                    (scope.readPath(path)?.let(scope::observe) as? JsonArray)?.size ?: 0
                }
            }
        return size
    }

    /** The template fields of [node] (`{componentId, path}`), each to its list path. */
    private fun templateFields(node: ComponentNode): Map<String, String> =
        node.props
            .filterValues { it is JsonObject && it.keys == setOf("componentId", "path") }
            .mapValues { ((it.value as JsonObject)["path"] as JsonPrimitive).content }

    private fun childSlots(
        node: ComponentNode,
        catalogId: String?,
        templates: Set<String>,
    ): List<ChildSlot> {
        val ids = validator.childReferences(node.props, catalogId).orEmpty()
        return ids.mapNotNull { childId ->
            val field = validator.childReferenceField(node.props, childId, catalogId)
            if (field != null && field.substringBefore('.') in templates) {
                null
            } else if (field == null || '[' in field || '.' in field) {
                recorder.failure =
                    "child slot '${field ?: "?"}' of '${node.id}' is a list or nested slot, which cannot be verified"
                null
            } else ChildSlot(field, childId)
        }
    }
}
