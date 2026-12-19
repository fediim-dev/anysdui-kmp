package dev.fediim.anysdui.processor.emit

import dev.fediim.anysdui.processor.scan.CatalogModel
import dev.fediim.anysdui.processor.scan.SchemaStyle
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Adds the optional `modifier` property (a `ModifierOps` reference into the types file, with
 * [MODIFIER_DESCRIPTION]) to a component's properties when the catalog is `a2ui-basic` and
 * `anysdui.componentModifier` is true; otherwise adds nothing.
 */
internal fun JsonObjectBuilder.putComponentModifier(model: CatalogModel) {
    if (model.schemaStyle != SchemaStyle.A2UI_BASIC || !model.componentModifier) return
    put(
        "modifier",
        buildJsonObject {
            put("\$ref", JsonPrimitive("${model.typesFileName}#/\$defs/ModifierOps"))
            put("description", JsonPrimitive(MODIFIER_DESCRIPTION))
        },
    )
}

/** The injected `modifier` property's description, so catalog docs and prompts can explain it. */
internal const val MODIFIER_DESCRIPTION: String =
    "Layout and styling modifiers to apply to the component, such as padding, size, border and " +
        "clickable; an AnySDUI extension beyond the upstream A2UI properties."
