package dev.fediim.anysdui.processor.emit

import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import dev.fediim.anysdui.processor.scan.CatalogModel
import dev.fediim.anysdui.processor.scan.MAX_ECHO
import dev.fediim.anysdui.processor.scan.ResolvedComponent
import dev.fediim.anysdui.processor.scan.SchemaStyle
import dev.fediim.anysdui.processor.scan.echoedToken
import dev.fediim.anysdui.processor.scan.literalFault
import java.io.OutputStreamWriter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

// Emit step 4c: `@SduiExample` message lists. Checked here against the scan model only: the
// processor
// never imports the runtime validator, so STRICT validation of the emitted lists is a test's job.

/**
 * The catalog's checked examples.
 *
 * [files] maps an example name to its message list, in name order; each list is the author's, with
 * the catalog id written into `createSurface`. [nodeByComponent] maps a component name to its
 * `x-example`: its first node in its own example, else its first node across [files] in name order.
 */
internal class ResolvedExamples(
    val files: Map<String, JsonArray>,
    val nodeByComponent: Map<String, JsonObject>,
)

private const val A2UI_VERSION = "1.0"

private val EXAMPLE_NAME = Regex("^[a-z0-9]+(-[a-z0-9]+)*$")
private val FOLLOW_UP_ENVELOPES = listOf("updateComponents", "updateDataModel", "deleteSurface")
private val COMMON_NODE_KEYS = setOf("id", "component", "@accessibility", "@metadata")

/**
 * Checks every `@SduiExample` of [model] and resolves each component's `x-example`.
 *
 * Returns null after reporting every violation as a KSP error on the annotated function, in the
 * form `@SduiExample "<name>" on <Component>: <JSON Pointer>: expected <what>, got <value>`.
 * Returns empty maps when no component has an example.
 *
 * [Invariant] Structural checks only (envelope, ids, component names, declared and required
 * properties, enum literals, child ids, unquoted values that are not JSON, numbers no 64-bit float
 * holds); value shapes of bindings, tokens, modifiers, actions and checks are not checked.
 * [Invariant] In the `a2ui-basic` schema style a numeric `weight` counts as declared on every
 * component, as that style's schema declares it; in the other style, or with `componentWeight`
 * false, it is an undeclared property.
 */
internal fun resolveExamples(
    model: CatalogModel,
    environment: SymbolProcessorEnvironment,
): ResolvedExamples? {
    val componentsByName = model.validComponents.associateBy { it.name }
    val annotated =
        model.validComponents.filter { it.example != null }.sortedBy { it.example!!.name }
    val nameCounts = annotated.groupingBy { it.example!!.name }.eachCount()

    var failed = false
    val files = sortedMapOf<String, JsonArray>()
    val ownNodes = mutableMapOf<String, JsonObject>()
    val sharedNodes = mutableMapOf<String, JsonObject>()

    for (owner in annotated) {
        val example = owner.example!!
        val violations = mutableListOf<String>()
        if (!EXAMPLE_NAME.matches(example.name) || nameCounts.getValue(example.name) > 1) {
            violations +=
                "name: expected a kebab-case name used once, got ${JsonPrimitive(example.name.take(MAX_ECHO))}"
        }
        val checked =
            checkMessages(
                example.json,
                owner,
                componentsByName,
                model.includedCatalogs
                    .flatMap { it.components.entries }
                    .associate { it.key to it.value },
                model.schemaStyle == SchemaStyle.A2UI_BASIC && model.componentWeight,
                model.schemaStyle == SchemaStyle.A2UI_BASIC && model.componentModifier,
                model.finalCatalogId,
                violations,
            )

        if (checked == null || violations.isNotEmpty()) {
            failed = true
            violations.forEach {
                environment.logger.error(
                    "@SduiExample \"${example.name.take(MAX_ECHO)}\" on ${owner.name}: $it",
                    owner.declaration,
                )
            }
            continue
        }
        val messages = checked.messages
        files[example.name] =
            JsonArray(
                listOf(withCatalogId(messages[0] as JsonObject, model.finalCatalogId)) +
                    messages.drop(1)
            )
        for (node in checked.nodes) {
            val component = (node["component"] as JsonPrimitive).content
            if (component == owner.name) ownNodes.putIfAbsent(component, node)
            sharedNodes.putIfAbsent(component, node)
        }
    }

    return if (failed) null else ResolvedExamples(files, sharedNodes + ownNodes)
}

/** Writes each list of [examples] as the KSP resource `examples/<name>.json`, pretty-printed. */
internal fun emitExampleFiles(
    examples: ResolvedExamples,
    context: EmitContext,
    environment: SymbolProcessorEnvironment,
) {
    val prettyJson = Json { prettyPrint = true }
    examples.files.forEach { (name, messages) ->
        val stream =
            environment.codeGenerator.createNewFile(
                dependencies = context.dependencies,
                packageName = "examples",
                fileName = name,
                extensionName = "json",
            )
        OutputStreamWriter(stream, Charsets.UTF_8).use {
            it.write(prettyJson.encodeToString(JsonElement.serializer(), messages))
        }
    }
}

private fun withCatalogId(createSurfaceMessage: JsonObject, catalogId: String): JsonObject {
    val createSurface = createSurfaceMessage.getValue("createSurface") as JsonObject
    val stamped = buildMap {
        createSurface.forEach { (key, value) ->
            put(key, value)
            if (key == "surfaceId") put("catalogId", JsonPrimitive(catalogId))
        }
    }
    return JsonObject(createSurfaceMessage + ("createSurface" to JsonObject(stamped)))
}

private class CheckedExample(val messages: JsonArray, val nodes: List<JsonObject>)

/**
 * Applies the example rules to [json] and appends each violation to [violations]. Returns the
 * parsed list with its component nodes, or null when the list is too malformed to walk.
 */
private fun checkMessages(
    json: String,
    owner: ResolvedComponent,
    componentsByName: Map<String, ResolvedComponent>,
    includedSchemas: Map<String, JsonObject>,
    weightDeclared: Boolean,
    modifierDeclared: Boolean,
    ownCatalogId: String,
    violations: MutableList<String>,
): CheckedExample? {
    fun fail(pointer: String, expected: String, got: JsonElement? = null) {
        violations +=
            "${pointer.ifEmpty { "(root)" }}: expected $expected" +
                (got?.let { ", got ${echoedToken(it.toString(), MAX_ECHO)}" } ?: "")
    }

    val messages = runCatching {
        Json.parseToJsonElement(json)
    }
        .getOrElse {
            fail("", "a JSON array of messages")
            return null
        }
    if (messages !is JsonArray || messages.isEmpty() || messages.any { it !is JsonObject }) {
        fail("", "a non-empty JSON array of messages")
        return null
    }
    // An unquoted token the writer would print as something else, or cannot print ([literalFault]).
    fun checkLiterals(element: JsonElement, pointer: String) {
        when (element) {
            is JsonObject ->
                element.forEach { (key, value) ->
                    checkLiterals(value, "$pointer/${key.take(MAX_ECHO)}")
                }
            is JsonArray ->
                element.forEachIndexed { index, value -> checkLiterals(value, "$pointer/$index") }
            is JsonPrimitive ->
                if (!element.isString)
                    literalFault(element.content)?.let { fail(pointer, it, element) }
        }
    }
    checkLiterals(messages, "")

    val first = messages[0] as JsonObject
    val surfaceId =
        ((first["createSurface"] as? JsonObject)?.get("surfaceId") as? JsonPrimitive)?.takeIf {
            it.isString
        }
    if (surfaceId == null) {
        fail("/0", "a createSurface message with a surfaceId")
        return null
    }
    if ((first["createSurface"] as JsonObject).containsKey("catalogId")) {
        fail("/0/createSurface/catalogId", "no catalogId (the processor writes it)")
    }

    val nodes = mutableListOf<Pair<String, JsonObject>>()
    messages.forEachIndexed { index, element ->
        val message = element as JsonObject
        val allowed = if (index == 0) listOf("createSurface") else FOLLOW_UP_ENVELOPES
        if (message["version"] != JsonPrimitive(A2UI_VERSION)) {
            fail("/$index/version", "\"$A2UI_VERSION\"", message["version"])
        }
        val envelopes = message.keys.filter { it in allowed }
        (message.keys - "version" - envelopes.take(1).toSet()).forEach { key ->
            fail(
                "/$index/${key.take(MAX_ECHO)}",
                "only version and one of ${allowed.joinToString()}",
            )
        }
        val envelope = envelopes.firstOrNull()
        if (envelope == null) {
            fail("/$index", "one of ${allowed.joinToString()}")
            return@forEachIndexed
        }
        val body = message[envelope] as? JsonObject
        if (body == null) {
            fail("/$index/$envelope", "an object", message[envelope])
            return@forEachIndexed
        }
        if (body["surfaceId"] != surfaceId) {
            fail(
                "/$index/$envelope/surfaceId",
                surfaceId.toString().take(MAX_ECHO),
                body["surfaceId"],
            )
        }
        if (envelope != "createSurface" && envelope != "updateComponents") return@forEachIndexed
        val components = body["components"] ?: return@forEachIndexed
        if (components !is JsonArray || components.any { it !is JsonObject }) {
            fail("/$index/$envelope/components", "an array of component objects")
            return@forEachIndexed
        }
        components.forEachIndexed { position, node ->
            nodes += "/$index/$envelope/components/$position" to node as JsonObject
        }
    }

    val ids = mutableSetOf<String>()
    for ((pointer, node) in nodes) {
        val id = (node["id"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (id == null || !ids.add(id)) fail("$pointer/id", "a unique string id", node["id"])
    }
    if (nodes.isNotEmpty() && "root" !in ids) {
        fail(nodes.first().first.substringBeforeLast("/"), "a node with id root")
    }

    // A node naming another catalog is that catalog's to check; this processor cannot see it.
    fun isForeign(node: JsonObject): Boolean {
        val nodeCatalogId = node["@catalogId"] as? JsonPrimitive
        return nodeCatalogId != null &&
            nodeCatalogId.isString &&
            nodeCatalogId.content.isNotBlank() &&
            nodeCatalogId.content != ownCatalogId
    }

    for ((pointer, node) in nodes) {
        if (isForeign(node)) {
            if ((node["component"] as? JsonPrimitive)?.isString != true) {
                fail("$pointer/component", "a string component name", node["component"])
            }
            continue
        }
        val componentName = (node["component"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val component = componentsByName[componentName]
        val includedSchema = includedSchemas[componentName]
        if (component == null && includedSchema != null) {
            // An included component is checked by declared property keys only.
            val declaredNames = declaredPropertyNames(includedSchema)
            for (key in node.keys) {
                if (key in COMMON_NODE_KEYS || key == "@catalogId" || key in declaredNames) continue
                fail(
                    "$pointer/${key.take(MAX_ECHO)}",
                    "one of the declared properties ${declaredNames.sorted().joinToString()}",
                )
            }
            continue
        }
        if (component == null) {
            fail(
                "$pointer/component",
                "one of ${(componentsByName.keys + includedSchemas.keys).sorted().joinToString()}",
                node["component"],
            )
            continue
        }
        if (node.containsKey("@catalogId")) fail("$pointer/@catalogId", "no @catalogId on a node")

        val declared = component.parameters.associateBy { it.name }
        for ((key, value) in node) {
            if (key in COMMON_NODE_KEYS || key == "@catalogId") continue
            val parameter = declared[key]
            if (parameter == null) {
                // The basic schema style declares `weight` on every component, outside its
                // parameters.
                if (key == "weight" && weightDeclared) {
                    if (value !is JsonPrimitive || value.isString || value.doubleOrNull == null)
                        fail("$pointer/weight", "a number", value)
                    continue
                }
                // The modifier list's value shape is not checked here (see the invariant above).
                if (key == "modifier" && modifierDeclared) continue
                fail(
                    "$pointer/${key.take(MAX_ECHO)}",
                    "one of the declared properties ${declared.keys.sorted().joinToString()}",
                )
                continue
            }
            val enumValues =
                (parameter.schema["enum"] as? JsonArray)?.mapNotNull {
                    (it as? JsonPrimitive)?.content
                }
            if (enumValues != null && value is JsonPrimitive && value.content !in enumValues) {
                fail("$pointer/$key", "one of ${enumValues.joinToString()}", value)
            }
            val parameterRef = (parameter.schema["\$ref"] as? JsonPrimitive)?.content
            if (parameterRef?.endsWith("/Child") == true && value is JsonPrimitive) {
                val childId = value.takeIf { it.isString }?.content
                if (childId == null || childId !in ids)
                    fail("$pointer/$key", "the id of a component in this example", value)
            }
            if (parameterRef?.endsWith("/ChildList") == true) {
                val children =
                    when (value) {
                        is JsonArray ->
                            value.mapIndexed { position, child ->
                                "$pointer/$key/$position" to child
                            }
                        is JsonObject -> listOf("$pointer/$key/componentId" to value["componentId"])
                        else -> listOf("$pointer/$key" to value)
                    }
                for ((childPointer, child) in children) {
                    val childId = (child as? JsonPrimitive)?.takeIf { it.isString }?.content
                    if (childId == null || childId !in ids)
                        fail(childPointer, "the id of a component in this example", child)
                }
            }
        }
        component.parameters
            .filter { it.isRequired && it.name !in node }
            .forEach { fail(pointer, "required property ${it.name}") }
    }

    val ownNodes = nodes.map { it.second }.filterNot { isForeign(it) }
    if (
        violations.isEmpty() &&
            ownNodes.none { (it["component"] as JsonPrimitive).content == owner.name }
    ) {
        fail("", "a ${owner.name} node")
    }
    return CheckedExample(messages, ownNodes)
}
