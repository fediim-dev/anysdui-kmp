package dev.fediim.anysdui.processor.emit

import dev.fediim.anysdui.processor.scan.IncludedCatalog
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder

/** Adds each included component schema to [builder] under its name. */
internal fun putIncludedComponents(builder: JsonObjectBuilder, included: List<IncludedCatalog>) {
    included.forEach { catalog ->
        catalog.components.forEach { (name, schema) -> builder.put(name, schema) }
    }
}

/**
 * Adds the included `$defs` to [builder] once each; a key in [hostDefKeys] is the host's own and is
 * not written again.
 */
internal fun putIncludedDefs(
    builder: JsonObjectBuilder,
    included: List<IncludedCatalog>,
    hostDefKeys: Set<String>,
) {
    val written = hostDefKeys.toMutableSet()
    included.forEach { catalog ->
        catalog.defs.forEach { (key, value) -> if (written.add(key)) builder.put(key, value) }
    }
}

/**
 * The property names an included component schema declares: its own `properties` or those inside
 * its `allOf` entries.
 */
internal fun declaredPropertyNames(schema: JsonObject): Set<String> {
    val own = (schema["properties"] as? JsonObject)?.keys.orEmpty()
    val composed =
        (schema["allOf"] as? JsonArray).orEmpty().flatMap {
            (it as? JsonObject)?.let(::declaredPropertyNames).orEmpty()
        }
    return own + composed
}
