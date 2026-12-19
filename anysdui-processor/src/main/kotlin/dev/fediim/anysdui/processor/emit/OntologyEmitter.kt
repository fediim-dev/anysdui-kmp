package dev.fediim.anysdui.processor.emit

import dev.fediim.anysdui.processor.scan.ResolvedComponent
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

// Emit helpers for component-level ontology, containment constraints, and scoped weight properties.

/** Emits `allowedChildren`, `allowedParents`, and `metadata.extensions.anysdui_ontology`. */
internal fun JsonObjectBuilder.putComponentOntology(component: ResolvedComponent) {
    component.allowedChildren?.let { children ->
        put("allowedChildren", JsonArray(children.map(::JsonPrimitive)))
    }
    component.allowedParents?.let { parents ->
        put("allowedParents", JsonArray(parents.map(::JsonPrimitive)))
    }
    component.ontology?.let { ontology ->
        put(
            "metadata",
            buildJsonObject {
                put(
                    "extensions",
                    buildJsonObject {
                        put(
                            "anysdui_ontology",
                            buildJsonObject {
                                put("role", JsonPrimitive(ontology.role))
                                put("traits", JsonArray(ontology.traits.map(::JsonPrimitive)))
                                ontology.valueType?.let { vt ->
                                    put("valueType", JsonPrimitive(vt))
                                }
                                if (ontology.paramOrder.isNotEmpty()) {
                                    put(
                                        "paramOrder",
                                        JsonArray(ontology.paramOrder.map(::JsonPrimitive)),
                                    )
                                }
                            },
                        )
                    },
                )
            },
        )
    }
}

/** Synthesizes the `a2ui-basic` `weight` property schema with `x-requiresScope`. */
internal fun weightPropertySchema(): JsonObject = buildJsonObject {
    put("\$ref", JsonPrimitive("#/\$defs/Weight"))
    put(
        "x-requiresScope",
        buildJsonArray {
            add(JsonPrimitive("ColumnScope"))
            add(JsonPrimitive("RowScope"))
        },
    )
}
