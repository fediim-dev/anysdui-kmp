package dev.fediim.anysdui.agent.format.semantic

import dev.fediim.anysdui.agent.composite.CompositePropertyType
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.agent.validation.ModelErrorKind
import dev.fediim.anysdui.agent.validation.ModelReadableError
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Lowers bespoke uncovered catalog components (`custom`) and user-installed `OntologyOverlay`
 * declarative section templates (`archetype`) into bounded Nested Structure IR.
 */
internal object SemanticOverlayLowering {

    private const val MAX_ECHO = 64

    fun lowerCustomSection(
        secIdx: Int,
        sec: SemanticSection.Custom,
        ctx: SemanticSynthContext,
    ): JsonObject {
        val adapter = ctx.adapter
        val safeComp = sanitizeEchoed(sec.component, MAX_ECHO)
        val safeCatalog = sanitizeEchoed(adapter.primaryCatalogId, MAX_ECHO)
        val def =
            adapter.schemaIndex.definitionOf(adapter.primaryCatalogId, sec.component)
                ?: throw SemanticDecodeException(
                    ModelReadableError(
                        path = "/sections/$secIdx/component",
                        kind = ModelErrorKind.UNKNOWN_COMPONENT,
                        unknownName = safeComp,
                        expected =
                            "Unknown custom component '$safeComp' in catalog '$safeCatalog'.",
                    )
                )
        val node = LinkedHashMap<String, JsonElement>(sec.props.size + 4)
        node["id"] = JsonPrimitive("sec_${secIdx}_custom")
        node["component"] = JsonPrimitive(sec.component)
        for ((pIdx, prop) in sec.props.withIndex()) {
            if (prop.key !in def.properties) {
                val safeKey = sanitizeEchoed(prop.key, MAX_ECHO)
                throw SemanticDecodeException(
                    ModelReadableError(
                        path = "/sections/$secIdx/props/$pIdx/key",
                        kind = ModelErrorKind.UNKNOWN_PROPERTY,
                        unknownName = safeKey,
                        expected = "Unknown property '$safeKey' on custom component '$safeComp'.",
                    )
                )
            }
            node[prop.key] = propToIrElement(prop, ctx)
        }
        adapter.fillMissingRequiredPrimitives(adapter.primaryCatalogId, sec.component, node)
        return JsonObject(node)
    }

    fun lowerArchetypeSection(
        secIdx: Int,
        sec: SemanticSection.Archetype,
        ctx: SemanticSynthContext,
    ): JsonObject {
        val safeName = sanitizeEchoed(sec.name, MAX_ECHO)
        val def =
            ctx.adapter.overlay.archetypes[sec.name]
                ?: throw SemanticDecodeException(
                    ModelReadableError(
                        path = "/sections/$secIdx/name",
                        kind = ModelErrorKind.UNKNOWN_COMPONENT,
                        unknownName = safeName,
                        expected = "Unknown overlay archetype '$safeName'.",
                    )
                )
        val node = LinkedHashMap<String, JsonElement>(4)
        node["id"] = JsonPrimitive("sec_${secIdx}_arch")
        node["\$composite"] = JsonPrimitive(sec.name)
        val propMap = LinkedHashMap<String, JsonElement>(sec.props.size)
        for ((pIdx, prop) in sec.props.withIndex()) {
            if (def.properties.isNotEmpty() && prop.key !in def.properties) {
                val safeKey = sanitizeEchoed(prop.key, MAX_ECHO)
                throw SemanticDecodeException(
                    ModelReadableError(
                        path = "/sections/$secIdx/props/$pIdx/key",
                        kind = ModelErrorKind.UNKNOWN_PROPERTY,
                        unknownName = safeKey,
                        expected = "Unknown property '$safeKey' on archetype '$safeName'.",
                    )
                )
            }
            val propDef = def.properties[prop.key]
            propMap[prop.key] =
                if (prop.bindPath != null && propDef?.type == CompositePropertyType.DATA_PATH) {
                    val ptr =
                        if (prop.bindPath.startsWith("/")) prop.bindPath else "/${prop.bindPath}"
                    JsonPrimitive(ptr)
                } else {
                    propToIrElement(prop, ctx)
                }
        }
        if (propMap.isNotEmpty()) node["props"] = JsonObject(propMap)
        return JsonObject(node)
    }

    private fun propToIrElement(prop: SemanticCustomProp, ctx: SemanticSynthContext): JsonElement =
        when {
            prop.bindPath != null -> {
                val ptr = if (prop.bindPath.startsWith("/")) prop.bindPath else "/${prop.bindPath}"
                JsonObject(mapOf("\$bind" to JsonPrimitive(ptr)))
            }
            prop.numberValue != null -> JsonPrimitive(prop.numberValue)
            prop.booleanValue != null -> JsonPrimitive(prop.booleanValue)
            else -> JsonPrimitive(prop.stringValue.orEmpty())
        }
}
