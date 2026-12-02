package dev.fediim.anysdui.protocol

import dev.fediim.anysdui.contract.A2uiSchemas
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * LLM-05: each vendored `<slug>.generation-profile.json` is the processor's output, a
 * self-contained document in the strict JSON Schema subset, and a subset of its catalog: the
 * components and properties the `@SduiPreferred` marks select (everything when nothing is marked),
 * the functions an agent may write, and the same examples.
 */
class GenerationProfileTest {

    private data class Profiled(val module: String, val slug: String)

    private val catalogs =
        listOf(
            Profiled("sample-designsystem", "sample-designsystem"),
            Profiled("anysdui-compose-material", "compose-material"),
            Profiled("anysdui-compose-material3", "compose-material3"),
            Profiled("anysdui-compose-foundation", "compose-foundation"),
            Profiled("anysdui-compose-3d", "compose-3d"),
            Profiled("anysdui-compose-charts", "compose-charts"),
            Profiled("anysdui-compose-cupertino", "compose-cupertino"),
            Profiled("anysdui-compose-markdown", "compose-markdown"),
            Profiled("anysdui-compose-basic", "compose-basic"),
            Profiled("anysdui-compose-mcp", "compose-mcp"),
            Profiled("anysdui-compose-xr", "compose-xr"),
        )

    private val root = A2uiSchemas.repoRoot

    private fun repoFile(relative: String) = File(root, relative)

    private fun profileFile(slug: String) =
        repoFile("contract/catalogs/$slug.generation-profile.json")

    private fun json(file: File): JsonObject = Json.parseToJsonElement(file.readText()).jsonObject

    private fun profile(slug: String) = json(profileFile(slug))

    private fun catalog(slug: String) = json(repoFile("contract/catalogs/$slug-catalog.json"))

    /** Optional properties a profile omits because the strict subset has no map, by component. */
    private val omittedMaps: Map<String, Set<String>> =
        mapOf("McpApp" to setOf("allowedFunctions", "data"))

    /**
     * Every schema node of [profile] with its path, not entering data (`default`, `x-example`,
     * ...).
     */
    private fun schemaNodes(profile: JsonObject): List<Pair<String, JsonObject>> {
        val out = mutableListOf<Pair<String, JsonObject>>()
        fun walk(node: JsonElement, path: String) {
            val schema = node as? JsonObject ?: return
            out += path to schema
            schema["properties"]?.jsonObject?.forEach { (name, child) ->
                walk(child, "$path/$name")
            }
            schema["items"]?.let { walk(it, "$path/items") }
            schema["anyOf"]?.jsonArray?.forEachIndexed { index, branch ->
                walk(branch, "$path/anyOf[$index]")
            }
        }
        for (section in listOf("components", "functions", "\$defs")) {
            profile.getValue(section).jsonObject.forEach { (name, schema) ->
                walk(schema, "$section/$name")
            }
        }
        return out
    }

    private fun isPreferred(schema: JsonElement?) =
        (schema as? JsonObject)?.get("x-preferred") == JsonPrimitive(true)

    private fun strings(element: JsonElement?): List<String> =
        (element as? JsonArray).orEmpty().map { it.jsonPrimitive.content }

    @Test
    fun everyVendoredProfileMatchesTheProcessorOutput() {
        val stale = catalogs.flatMap { catalog ->
            val vendored = profileFile(catalog.slug)
            val generated =
                repoFile(
                    "${catalog.module}/build/generated/ksp/metadata/commonMain/resources/${catalog.slug}.generation-profile.json"
                )
            listOfNotNull(
                "${catalog.slug}: not generated, run make ksp".takeUnless { generated.isFile },
                "${catalog.slug}.generation-profile.json differs from ${catalog.module}'s"
                    .takeIf {
                        generated.isFile &&
                            vendored.isFile &&
                            !generated.readBytes().contentEquals(vendored.readBytes())
                    },
                "${catalog.slug}.generation-profile.json is not vendored"
                    .takeUnless { vendored.isFile },
            )
        }
        assertTrue(stale.isEmpty(), "Re-vendor with `make ksp`:\n" + stale.joinToString("\n"))
    }

    @Test
    fun everyProfileUsesOnlyTheStrictSubsetKeywordsAndAnnotations() {
        val allowed =
            setOf(
                "type",
                "enum",
                "const",
                "default",
                "description",
                "properties",
                "required",
                "items",
                "anyOf",
                "\$ref",
                "format",
                "additionalProperties",
                "x-example",
                "x-enumDescriptions",
                "x-scope",
                "returnType",
            )
        for (catalog in catalogs) {
            val profile = profile(catalog.slug)
            assertEquals(
                setOf(
                    "\$schema",
                    "\$comment",
                    "x-nonNormative",
                    "catalogId",
                    "protocolVersion",
                    "instructions",
                    "components",
                    "functions",
                    "\$defs",
                ),
                profile.keys,
                catalog.slug,
            )
            assertEquals(JsonPrimitive(true), profile["x-nonNormative"], catalog.slug)
            for ((path, node) in schemaNodes(profile)) {
                val extra = node.keys - allowed
                assertTrue(extra.isEmpty(), "${catalog.slug}: $path has $extra")
                assertTrue("x-preferred" !in node, "${catalog.slug}: $path has x-preferred")
            }
        }
    }

    @Test
    fun everyObjectIsClosedEveryRefResolvesAndTheRefGraphIsAcyclic() {
        for (catalog in catalogs) {
            val profile = profile(catalog.slug)
            val definitions = profile.getValue("\$defs").jsonObject
            val functions = profile.getValue("functions").jsonObject
            for ((path, node) in schemaNodes(profile)) {
                val isObject = node["type"] == JsonPrimitive("object") || "properties" in node
                if (isObject && "anyOf" !in node) {
                    assertEquals(
                        JsonPrimitive(false),
                        node["additionalProperties"],
                        "${catalog.slug}: $path is not closed",
                    )
                }
            }
            // The ref graph: node names are "d:<def>", "f:<function>" and "c:<component>".
            fun refs(node: JsonElement): List<String> =
                when (node) {
                    is JsonObject ->
                        node.flatMap { (key, value) ->
                            if (key == "\$ref" && value is JsonPrimitive) {
                                val ref = value.content
                                val target =
                                    when {
                                        ref.startsWith("#/\$defs/") &&
                                            ref.removePrefix("#/\$defs/") in definitions ->
                                            "d:" + ref.removePrefix("#/\$defs/")
                                        ref.startsWith("#/functions/") &&
                                            ref.removePrefix("#/functions/") in functions ->
                                            "f:" + ref.removePrefix("#/functions/")
                                        else -> error("${catalog.slug}: unresolved \$ref $ref")
                                    }
                                listOf(target)
                            } else if (
                                key in
                                    setOf(
                                        "x-example",
                                        "default",
                                        "const",
                                        "enum",
                                        "x-enumDescriptions",
                                    )
                            ) {
                                emptyList()
                            } else {
                                refs(value)
                            }
                        }
                    is JsonArray -> node.flatMap(::refs)
                    else -> emptyList()
                }
            val edges = HashMap<String, List<String>>()
            definitions.forEach { (name, schema) -> edges["d:$name"] = refs(schema) }
            functions.forEach { (name, schema) -> edges["f:$name"] = refs(schema) }
            profile.getValue("components").jsonObject.forEach { (name, schema) ->
                edges["c:$name"] = refs(schema)
            }
            val done = HashSet<String>()
            val onPath = LinkedHashSet<String>()
            fun visit(node: String) {
                if (node in done) return
                assertTrue(onPath.add(node), "${catalog.slug}: ref cycle through $onPath -> $node")
                edges.getValue(node).forEach(::visit)
                onPath.remove(node)
                done += node
            }
            edges.keys.forEach(::visit)
        }
    }

    @Test
    fun everyProfileIsASubsetOfItsCatalogAsTheMarksSelect() {
        for (catalog in catalogs) {
            val source = catalog(catalog.slug)
            val profile = profile(catalog.slug)
            assertEquals(source["catalogId"], profile["catalogId"], catalog.slug)
            assertEquals(source["protocolVersion"], profile["protocolVersion"], catalog.slug)
            assertEquals(source["instructions"], profile["instructions"], catalog.slug)

            val live =
                source.getValue("components").jsonObject.filterValues {
                    it.jsonObject["deprecated"] != JsonPrimitive(true)
                }
            val marked = live.filterValues(::isPreferred)
            val selected = marked.ifEmpty { live }
            val components = profile.getValue("components").jsonObject
            assertEquals(selected.keys, components.keys, "${catalog.slug}: components")
            when (catalog.slug) {
                "compose-material3",
                "compose-basic" -> assertEquals(17, components.size, catalog.slug)
                else -> assertEquals(live.size, components.size, catalog.slug)
            }

            for ((name, raw) in selected) {
                val component = raw.jsonObject
                val parts = (component["allOf"] as? JsonArray).orEmpty().map { it.jsonObject }
                val own = listOf(component) + parts.filter { "\$ref" !in it }
                val ownProperties =
                    own.flatMap { (it["properties"] as? JsonObject)?.entries.orEmpty() }
                        .associate { it.key to it.value }
                val ownRequired = own.flatMap { strings(it["required"]) }
                val cut = ownProperties.values.any(::isPreferred)
                val kept =
                    ownProperties
                        .filter { (property, schema) ->
                            (!cut || property in ownRequired || isPreferred(schema)) &&
                                property !in omittedMaps[name].orEmpty()
                        }
                        .keys
                val checkable = parts.any {
                    it["\$ref"]?.jsonPrimitive?.content?.endsWith("/Checkable") == true
                }
                val expected =
                    kept +
                        setOf("id", "@accessibility") +
                        (if (checkable) setOf("@checks") else emptySet())
                val actual = components.getValue(name).jsonObject
                assertEquals(
                    expected,
                    actual.getValue("properties").jsonObject.keys,
                    "${catalog.slug}/$name",
                )

                // `required` is a subsequence of the flattened catalog list: the common `id`, then
                // the parts.
                val flattened = listOf("id") + ownRequired
                var position = 0
                for (entry in strings(actual["required"])) {
                    val index = flattened.drop(position).indexOf(entry)
                    assertTrue(
                        index >= 0,
                        "${catalog.slug}/$name: required '$entry' out of order in $flattened",
                    )
                    position += index + 1
                }
                assertEquals(
                    component["x-example"],
                    actual["x-example"],
                    "${catalog.slug}/$name: x-example",
                )
            }

            val sourceFunctions =
                source.getValue("functions").jsonObject.filterValues {
                    it.jsonObject["allowedCallers"] != JsonPrimitive("agentOnly")
                }
            assertEquals(
                sourceFunctions.keys,
                profile.getValue("functions").jsonObject.keys,
                "${catalog.slug}: functions",
            )
        }
    }
}
