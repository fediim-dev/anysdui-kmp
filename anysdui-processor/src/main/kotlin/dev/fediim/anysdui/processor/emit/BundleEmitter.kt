package dev.fediim.anysdui.processor.emit

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// Emit step 4c: the self-contained catalog bundle (RFC-0003 §12.2, LLM-02 #345).

/**
 * Where a definition comes from: the A2UI `common_types.json` or the catalog's
 * `anysdui_types.<slug>.json`.
 */
private enum class DefinitionSource {
    COMMON,
    EXTENSION,
}

/**
 * Builds `catalog.bundle.json`: [catalog] with every reference to `common_types.json` and to the
 * extension types file inlined, so the bundle is itself a v1.0 catalog definition an agent can take
 * as an `inlineCatalogs` entry with no other file.
 *
 * Layout: each reached definition is stored once, in the `$defs` of its owner component, and every
 * reference to it becomes `#/components/<owner>/$defs/<Name>`. The owner is the first component by
 * name that reaches the definition; a definition only functions reach goes to the catalog's first
 * component, because a function definition may not carry `$defs`. `catalog.json#/$defs/anyFunction`
 * (from `common_types.json`) becomes `#/$defs/anyFunction`. A copy per component would put the
 * Material 3 bundle at about 475 KB, over RFC-0004 B.6's 256 KB, and a shared block is what §12.2
 * forbids. A consumer that keeps only some components must keep their owners too.
 *
 * [Invariant] The top-level `$defs` stays the catalog's (`anyComponent`, `anyFunction`) and no
 * top-level key is added; every `$ref` in the result starts with `#/`. Keys are sorted recursively.
 *
 * @param catalog the generated `catalog.json` document.
 * @param extensionTypes the generated `anysdui_types.<slug>.json` document; its `$id` is the file
 *   name the catalog's references use.
 * @param commonTypes the pinned A2UI `common_types.json` document.
 * @throws IllegalStateException when a definition name exists in both files, a reference has any
 *   other form, a referenced definition is missing, the catalog has no component, or a component
 *   already carries `$defs`.
 */
internal fun buildCatalogBundle(
    catalog: JsonObject,
    extensionTypes: JsonObject,
    commonTypes: JsonObject,
): JsonObject {
    val common = commonTypes["\$defs"]?.jsonObject ?: error("common_types.json has no \$defs")
    val extension =
        extensionTypes["\$defs"]?.jsonObject ?: error("the extension types file has no \$defs")
    val extensionId =
        extensionTypes["\$id"]?.jsonPrimitive?.content
            ?: error("the extension types file has no \$id")
    val shared = common.keys intersect extension.keys
    check(shared.isEmpty()) {
        "Definitions ${shared.sorted()} exist in both common_types.json and $extensionId"
    }

    val components = catalog["components"]?.jsonObject.orEmpty()
    val functions = catalog["functions"]?.jsonObject.orEmpty()
    val componentNames = components.keys.sorted()
    check(componentNames.isNotEmpty()) { "A catalog bundle needs at least one component" }

    fun definition(source: DefinitionSource, name: String): JsonElement =
        (if (source == DefinitionSource.COMMON) common else extension)[name]
            ?: error(
                "Definition $name is missing from ${if (source == DefinitionSource.COMMON) "common_types.json" else extensionId}"
            )

    fun unsupported(ref: String, from: DefinitionSource?): Nothing =
        error("Unsupported \$ref '$ref' in ${from?.let { "a $it definition" } ?: "the catalog"}")

    // The definition a reference names, or null for a reference that stays as it is. Only a whole
    // definition (`…#/$defs/<Name>`) can be inlined; a pointer into one is refused.
    fun target(ref: String, from: DefinitionSource?): Pair<DefinitionSource, String>? {
        val source =
            when {
                ref.startsWith("common_types.json#/\$defs/") -> DefinitionSource.COMMON
                ref.startsWith("$extensionId#/\$defs/") -> DefinitionSource.EXTENSION
                from != null && ref.startsWith("#/\$defs/") -> from
                from == DefinitionSource.COMMON && ref == "catalog.json#/\$defs/anyFunction" ->
                    return null
                from == null && ref.startsWith("#/") -> return null
                else -> unsupported(ref, from)
            }
        val name = ref.substringAfter("#/\$defs/")
        if (name.isEmpty() || '/' in name || '~' in name) unsupported(ref, from)
        return source to name
    }

    fun collect(
        node: JsonElement,
        from: DefinitionSource?,
        reached: MutableMap<String, DefinitionSource>,
    ) {
        when (node) {
            is JsonObject ->
                node.forEach { (key, value) ->
                    val ref =
                        (value as? JsonPrimitive)?.takeIf { key == "\$ref" && it.isString }?.content
                    if (ref == null) {
                        collect(value, from, reached)
                    } else {
                        val (source, name) = target(ref, from) ?: return@forEach
                        if (reached.put(name, source) == null)
                            collect(definition(source, name), source, reached)
                    }
                }
            is JsonArray -> node.forEach { collect(it, from, reached) }
            else -> Unit
        }
    }

    // Owner per definition: the first component by name that reaches it, else the first component.
    val owners = linkedMapOf<String, String>()
    val sources = mutableMapOf<String, DefinitionSource>()
    componentNames.forEach { component ->
        val reached = mutableMapOf<String, DefinitionSource>()
        collect(components.getValue(component), null, reached)
        reached.forEach { (name, source) ->
            owners.putIfAbsent(name, component)
            sources[name] = source
        }
    }
    functions.keys.sorted().forEach { function ->
        val reached = mutableMapOf<String, DefinitionSource>()
        collect(functions.getValue(function), null, reached)
        reached.forEach { (name, source) ->
            owners.putIfAbsent(name, componentNames.first())
            sources[name] = source
        }
    }

    fun rewrite(node: JsonElement, from: DefinitionSource?): JsonElement =
        when (node) {
            is JsonObject ->
                JsonObject(
                    node.mapValues { (key, value) ->
                        val ref =
                            (value as? JsonPrimitive)
                                ?.takeIf { key == "\$ref" && it.isString }
                                ?.content
                        when {
                            ref == null -> rewrite(value, from)
                            ref == "catalog.json#/\$defs/anyFunction" &&
                                from == DefinitionSource.COMMON ->
                                JsonPrimitive("#/\$defs/anyFunction")
                            else ->
                                target(ref, from)?.let { (_, name) ->
                                    val owner =
                                        owners[name]
                                            ?: error(
                                                "\$ref '$ref' is outside every component and function"
                                            )
                                    JsonPrimitive("#/components/$owner/\$defs/$name")
                                } ?: value
                        }
                    }
                )
            is JsonArray -> JsonArray(node.map { rewrite(it, from) })
            else -> node
        }

    val bundledComponents =
        JsonObject(
            componentNames.associateWith { component ->
                val schema = rewrite(components.getValue(component), null).jsonObject
                check("\$defs" !in schema) { "Component $component already carries \$defs" }
                val owned = owners.filterValues { it == component }.keys.sorted()
                if (owned.isEmpty()) schema
                else
                    JsonObject(
                        schema +
                            ("\$defs" to
                                JsonObject(
                                    owned.associateWith {
                                        rewrite(
                                            definition(sources.getValue(it), it),
                                            sources.getValue(it),
                                        )
                                    }
                                ))
                    )
            }
        )
    val bundledFunctions = JsonObject(functions.mapValues { (_, schema) -> rewrite(schema, null) })

    val bundle =
        JsonObject(
            catalog.mapValues { (key, value) ->
                when (key) {
                    "components" -> bundledComponents
                    "functions" -> bundledFunctions
                    else -> rewrite(value, null)
                }
            }
        )
    return bundle.sortKeys() as JsonObject
}
