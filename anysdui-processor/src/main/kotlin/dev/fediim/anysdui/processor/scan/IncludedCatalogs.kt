package dev.fediim.anysdui.processor.scan

import com.google.devtools.ksp.processing.KSPLogger
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * A catalog merged into this one through the `anysdui.includeCatalogs` KSP option.
 *
 * [components] are the included catalog's component schemas by name and [defs] its `$defs` without
 * `anyComponent` and `anyFunction`. [Invariant] Refs that named the included catalog's own
 * `anysdui_types.<slug>.json` now name the host's types file; local and `common_types.json` refs
 * are unchanged.
 */
internal data class IncludedCatalog(
    val rendererFqn: String,
    val path: String,
    val components: Map<String, JsonObject>,
    val defs: Map<String, JsonElement>,
)

private const val OPTION = "anysdui.includeCatalogs"

/** The non-blank, trimmed entries of the `anysdui.includeCatalogs` option; none when unset. */
internal fun includeCatalogEntries(environment: SymbolProcessorEnvironment): List<String> =
    environment.options[OPTION].orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }

/**
 * Reads every `<rendererFqn>=<path to catalog.json>` entry of the `anysdui.includeCatalogs` option.
 *
 * A bad entry is a compile error naming the entry and is left out of the result: an entry with no
 * `=`, a renderer class [resolver] does not find, a missing or unreadable file, or a document
 * without a `components` object. Compare the result's size with [includeCatalogEntries] to see
 * whether any entry failed.
 */
internal fun scanIncludedCatalogs(
    resolver: Resolver,
    environment: SymbolProcessorEnvironment,
    typesFileName: String,
): List<IncludedCatalog> {
    val logger = environment.logger
    return includeCatalogEntries(environment).mapNotNull { entry ->
        if ('=' !in entry) {
            logger.error("$OPTION entry '$entry' is not <rendererFqn>=<path to catalog.json>")
            return@mapNotNull null
        }
        val rendererFqn = entry.substringBefore('=').trim()
        val path = entry.substringAfter('=').trim()
        if (rendererFqn.isEmpty() || path.isEmpty()) {
            logger.error("$OPTION entry '$entry' is not <rendererFqn>=<path to catalog.json>")
            return@mapNotNull null
        }
        if (resolver.getClassDeclarationByName(resolver.getKSNameFromString(rendererFqn)) == null) {
            logger.error("$OPTION entry '$entry': renderer class '$rendererFqn' was not found")
            return@mapNotNull null
        }
        val document = runCatching {
            Json.parseToJsonElement(File(path).readText()).jsonObject
        }
            .getOrElse {
                logger.error("$OPTION entry '$entry': cannot read catalog '$path': ${it.message}")
                return@mapNotNull null
            }
        val components = document["components"] as? JsonObject
        if (components == null) {
            logger.error("$OPTION entry '$entry': '$path' has no 'components' object")
            return@mapNotNull null
        }
        val defs = (document["\$defs"] as? JsonObject).orEmpty()
        IncludedCatalog(
            rendererFqn = rendererFqn,
            path = path,
            components =
                components.mapValues { (it.value.rewriteTypesRefs(typesFileName)) as JsonObject },
            defs =
                defs
                    .filterKeys { it != "anyComponent" && it != "anyFunction" }
                    .mapValues { it.value.rewriteTypesRefs(typesFileName) },
        )
    }
}

private val TYPES_REF_PREFIX = Regex("^anysdui_types\\.[^#]*\\.json")

private fun JsonElement.rewriteTypesRefs(typesFileName: String): JsonElement =
    when (this) {
        is JsonObject ->
            JsonObject(
                mapValues { (key, value) ->
                    if (key == "\$ref" && value is JsonPrimitive && value.isString) {
                        JsonPrimitive(value.content.replace(TYPES_REF_PREFIX, typesFileName))
                    } else {
                        value.rewriteTypesRefs(typesFileName)
                    }
                }
            )
        is JsonArray -> JsonArray(map { it.rewriteTypesRefs(typesFileName) })
        else -> this
    }

/**
 * Reports every name clash between [hostComponents] and [included], and every `$defs` key two
 * included catalogs share with different content, as one error each; false when any was reported.
 *
 * A host clash is reported on the host declaration and names the host function and the included
 * renderer and path; two included catalogs declaring one name are both named.
 */
internal fun checkIncludedNameClashes(
    hostComponents: List<ResolvedComponent>,
    included: List<IncludedCatalog>,
    logger: KSPLogger,
): Boolean {
    var ok = true
    val hostByName = hostComponents.associateBy { it.name }
    val firstByName = mutableMapOf<String, IncludedCatalog>()
    for (catalog in included) {
        for (name in catalog.components.keys.sorted()) {
            val host = hostByName[name]
            if (host != null) {
                logger.error(
                    "Component '$name' is declared by " +
                        "${host.declaration.qualifiedName?.asString() ?: host.name} and included " +
                        "from ${catalog.rendererFqn} (${catalog.path})",
                    host.declaration,
                )
                ok = false
                continue
            }
            val first = firstByName.putIfAbsent(name, catalog)
            if (first != null) {
                logger.error(
                    "Component '$name' is declared by both included catalogs: included from " +
                        "both ${first.rendererFqn} (${first.path}) and " +
                        "${catalog.rendererFqn} (${catalog.path})"
                )
                ok = false
            }
        }
    }
    val firstDef = mutableMapOf<String, Pair<IncludedCatalog, JsonElement>>()
    for (catalog in included) {
        for ((key, value) in catalog.defs) {
            val first = firstDef.putIfAbsent(key, catalog to value) ?: continue
            if (first.second != value) {
                logger.error(
                    "Definition '$key' differs between included ${first.first.rendererFqn} " +
                        "(${first.first.path}) and ${catalog.rendererFqn} (${catalog.path})"
                )
                ok = false
            }
        }
    }
    return ok
}
