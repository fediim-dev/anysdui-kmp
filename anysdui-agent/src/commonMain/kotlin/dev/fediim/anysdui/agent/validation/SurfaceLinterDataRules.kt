package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.sanitizeForPrompt
import dev.fediim.anysdui.agent.sanitizePathForPrompt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal const val CREATE = "createSurface"
internal const val UPDATE = "updateComponents"
internal const val DATA = "updateDataModel"

/** A component one message of the call sends: where, so a finding can point at it. */
internal class Incoming(
    val messageIndex: Int,
    val wireKey: String,
    val index: Int,
    val component: JsonObject,
) {
    fun base(): String = "/$messageIndex/$wireKey/components/$index"
}

/** A write to a surface's data model: [segments] empty replaces the whole model. */
internal class DataWrite(
    val messageIndex: Int,
    val wireKey: String,
    val segments: List<String>,
    val value: JsonElement,
)

/** One surface as the call sees it: what is held, what the call sends, what it writes. */
internal class SurfaceTurn(
    val known: Boolean,
    val catalogId: String?,
    private val held: Map<String, JsonObject>,
) {
    val incoming = ArrayList<Incoming>()
    val writes = ArrayList<DataWrite>()

    /** Index of the first `updateComponents` for this surface; -1 when there is none. */
    var firstUpdate: Int = -1

    private var mergedCache: Map<String, JsonObject>? = null

    /** Held components, then the ones sent; the last of an id wins. */
    fun merged(): Map<String, JsonObject> =
        mergedCache
            ?: HashMap(held)
                .also { all ->
                    incoming.forEach { c -> idOf(c.component)?.let { all[it] = c.component } }
                }
                .also { mergedCache = it }
}

/** The words of a finding, built only when the finding is kept. */
internal class FindingText(val pointer: String, val message: String, val hint: String)

/**
 * Collects findings: per severity the first `maxReportedErrors` in message order, every string
 * sanitised. A finding that cannot be kept is not built.
 */
internal class FindingSink(private val limits: AgentLimits) {
    private val kept = Array(LintSeverity.entries.size) { ArrayList<LintFinding>() }

    fun add(
        code: String,
        severity: LintSeverity,
        messageIndex: Int,
        text: () -> FindingText,
    ) {
        val list = kept[severity.ordinal]
        if (limits.maxReportedErrors <= 0) return
        if (list.size >= limits.maxReportedErrors && list.last().messageIndex <= messageIndex)
            return
        val built = text()
        val finding =
            LintFinding(
                code,
                severity,
                sanitizePathForPrompt(built.pointer, MAX_PATH_CHARS),
                sanitizeForPrompt(built.message, MAX_EXPECTED_CHARS),
                sanitizeForPrompt(built.hint, MAX_EXPECTED_CHARS),
            )
        var at = list.size
        while (at > 0 && list[at - 1].messageIndex > finding.messageIndex) at--
        list.add(at, finding)
        if (list.size > limits.maxReportedErrors) list.removeAt(list.size - 1)
    }

    fun results(): List<LintFinding> = kept.flatMap { it }.sortedBy { it.messageIndex }
}

/** Keys every component carries; never a property to move or to offer. */
internal val STRUCTURAL_KEYS = setOf("component", "id")

/** The `$ref` types of a property that holds component ids. */
internal val SLOT_TYPES = setOf("Child", "ChildList", "ComponentId")

/** A step of a path into a component, linked to its parent so a pointer is built only on demand. */
internal class Frame(val parent: Frame?, val segment: String)

/** Visits [root] and everything under it, breadth first, without recursion. */
internal fun walk(root: JsonElement, visit: (JsonElement, Frame?) -> Unit) {
    val open = ArrayDeque<Pair<JsonElement, Frame?>>()
    open.addLast(root to null)
    while (open.isNotEmpty()) {
        val (element, frame) = open.removeFirst()
        visit(element, frame)
        when (element) {
            is JsonObject -> for ((key, child) in element) open.addLast(child to Frame(frame, key))
            is JsonArray ->
                for ((at, child) in element.withIndex()) open.addLast(child to Frame(frame, "$at"))
            else -> Unit
        }
    }
}

/** An RFC 6901 key segment, cut and escaped. */
internal fun pointerSegment(key: String, maxKeyChars: Int): String =
    sanitizeForPrompt(key, maxKeyChars).replace("~", "~0").replace("/", "~1")

internal fun pointerOf(base: String, frame: Frame?, maxKeyChars: Int): String {
    val segments = ArrayList<String>()
    var step = frame
    while (step != null) {
        segments += step.segment
        step = step.parent
    }
    return buildString {
        append(base)
        for (at in segments.indices.reversed()) append('/')
            .append(pointerSegment(segments[at], maxKeyChars))
    }
}

/** The keys of an RFC 6901 pointer; `/` and the empty pointer address the whole model. */
internal fun parsePointer(path: String): List<String>? =
    when {
        path.isEmpty() || path == "/" -> emptyList()
        path[0] != '/' -> null
        else -> path.substring(1).split('/').map { it.replace("~1", "/").replace("~0", "~") }
    }

internal fun stringOf(element: JsonElement?): String? =
    (element as? JsonPrimitive)?.takeIf { it.isString }?.content

internal fun idOf(component: JsonObject): String? = (component["id"] as? JsonPrimitive)?.content

/** The type name of a `$ref`, `DynamicString` for `…#/$defs/DynamicString`. */
internal fun typeOf(ref: String?): String? = ref?.substringAfterLast("/")

/** The path of a `{"@path": "/…"}` binding; null for anything else or a relative path. */
internal fun absolutePath(element: JsonElement): String? =
    stringOf((element as? JsonObject)?.get("@path"))?.takeIf { it.startsWith("/") }

internal fun reach(from: Collection<String>, next: (String) -> Collection<String>): Set<String> {
    val visited = HashSet<String>()
    val open = ArrayDeque(from)
    while (open.isNotEmpty()) {
        val id = open.removeLast()
        if (!visited.add(id)) continue
        open.addAll(next(id))
    }
    return visited
}

/**
 * What the components say about each other, as the renderer reads it: an edge is any string at any
 * depth that names a component; a template root is the `componentId` of a top-level `{componentId,
 * path}` property; [usedKeys] are the first segments of absolute `@path`s and template paths.
 */
internal class ComponentGraph(components: Map<String, JsonObject>, maxKeyChars: Int) {
    val edges = HashMap<String, List<String>>()
    val templateRoots = ArrayList<String>()
    val usedKeys = HashSet<String>()

    init {
        for ((id, component) in components) {
            val targets = ArrayList<String>()
            walk(component) { element, frame ->
                val topLevel = frame != null && frame.parent == null
                if (topLevel && frame?.segment in STRUCTURAL_KEYS) return@walk
                if (element is JsonPrimitive && element.isString) {
                    if (element.content != id && element.content in components)
                        targets += element.content
                }
                if (element is JsonObject) {
                    absolutePath(element)?.let { usedKeys.addFirst(it) }
                    val template = stringOf(element["componentId"])
                    val path = stringOf(element["path"])
                    if (template != null && path != null) {
                        if (topLevel && template in components) templateRoots += template
                        usedKeys.addFirst(path)
                    }
                }
            }
            edges[id] = targets
        }
    }

    private fun MutableSet<String>.addFirst(path: String) {
        if (path.startsWith("/")) parsePointer(path)?.firstOrNull()?.let { add(it) }
    }
}

/** An expected JSON shape of a bound value. */
internal class JsonShape(val text: String, val accepts: (JsonElement) -> Boolean)

internal val JSON_TYPES: Map<String, JsonShape> =
    mapOf(
        "DynamicBoolean" to
            JsonShape("a boolean") {
                it is JsonPrimitive && !it.isString && it.content in BOOLEANS
            },
        "DynamicNumber" to
            JsonShape("a number") {
                it is JsonPrimitive && !it.isString && it.content.toDoubleOrNull() != null
            },
        "DynamicString" to JsonShape("a string") { it is JsonPrimitive },
        "DynamicStringList" to
            JsonShape("an array of strings") {
                it is JsonArray && it.all { e -> stringOf(e) != null }
            },
    )

private val BOOLEANS = setOf("true", "false")

/** The kind of [value] in words, for a message. */
internal fun kindOf(value: JsonElement): String =
    when {
        value is JsonObject -> "an object"
        value is JsonArray -> "an array"
        value is JsonPrimitive && value.isString -> "a string"
        value is JsonPrimitive && value.content in BOOLEANS -> "a boolean"
        else -> "a number"
    }

/** Stands for a value that is there but whose shape no write shows. */
private val UNKNOWN_SHAPE: JsonElement = JsonPrimitive("")

/** Whether [value], from [lookup], is there with a shape no write shows. */
internal fun isUnknownShape(value: JsonElement): Boolean = value === UNKNOWN_SHAPE

/**
 * The value the call's writes leave at [segments], or null when none does (or it is `null`). The
 * last write that covers the path decides. A later write below the path leaves it present: it keeps
 * the container type of the covering write, and when no write covers it the result is an unknown
 * shape ([isUnknownShape]).
 */
internal fun lookup(writes: List<DataWrite>, segments: List<String>): JsonElement? {
    var below = false
    for (write in writes.asReversed()) {
        val own = write.segments
        if (own.size <= segments.size && segments.subList(0, own.size) == own) {
            var current: JsonElement? = write.value
            for (at in own.size until segments.size) {
                current =
                    when (val node = current) {
                        is JsonObject -> node[segments[at]]
                        is JsonArray -> segments[at].toIntOrNull()?.let { node.getOrNull(it) }
                        else -> null
                    }
            }
            return current.takeIf { it != null && it !is JsonNull }
                ?: UNKNOWN_SHAPE.takeIf { below }
        }
        if (
            own.size > segments.size &&
                own.subList(0, segments.size) == segments &&
                write.value !is JsonNull
        )
            below = true
    }
    return UNKNOWN_SHAPE.takeIf { below }
}
