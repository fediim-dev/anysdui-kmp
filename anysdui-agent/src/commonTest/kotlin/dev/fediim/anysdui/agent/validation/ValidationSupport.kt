package dev.fediim.anysdui.agent.validation

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.protocol.A2uiError
import dev.fediim.anysdui.protocol.A2uiMetadata
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.protocol.UpdateComponents
import dev.fediim.anysdui.validation.catalog.RcCatalog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal const val BASIC = "test/basic"
internal const val CUSTOM = "test/custom"
internal const val FUNCTIONS = "test/functions"
internal const val OTHER_FUNCTIONS = "test/other"
internal const val ACTIVATION = "test/activation"

/** `Text` (required `text`), `Card` (one `child`) and `Column` (`children`). */
internal val basicCatalog: RcCatalog =
    RcCatalog.fromJson(
        Json.parseToJsonElement(
            """
        {"catalogId": "test/basic", "protocolVersion": "1.0", "components": {
          "Text": {"type": "object", "properties": {"component": {"const": "Text"},
            "text": {"REF": "common_types.json#/DEFS/DynamicString"}}, "required": ["component", "text"]},
          "Card": {"type": "object", "properties": {"component": {"const": "Card"},
            "child": {"REF": "common_types.json#/DEFS/Child"}}, "required": ["component", "child"]},
          "Column": {"type": "object", "properties": {"component": {"const": "Column"},
            "children": {"REF": "common_types.json#/DEFS/ChildList"}}, "required": ["component", "children"]}
        }}
        """
                .replace("REF", "\$ref")
                .replace("DEFS", "\$defs")
        ) as JsonObject
    )

/** `Chart` (required `values`), a name the basic catalog does not have. */
internal val customCatalog: RcCatalog =
    RcCatalog.fromJson(
        Json.parseToJsonElement(
            """
        {"catalogId": "test/custom", "protocolVersion": "1.0", "components": {
          "Chart": {"type": "object", "properties": {"component": {"const": "Chart"},
            "values": {"type": "array", "items": {"type": "number"}}}, "required": ["component", "values"]}
        }}
        """
        ) as JsonObject
    )

private fun functionsCatalogOf(catalogId: String, functions: String): RcCatalog =
    RcCatalog.fromJson(
        Json.parseToJsonElement(
            """{"catalogId": "$catalogId", "protocolVersion": "1.0", "components": {}, "functions": {$functions}}"""
        ) as JsonObject
    )

private fun closedArgs(name: String) =
    """"properties": {"args": {"type": "object", "properties": {"$name": {}}, "unevaluatedProperties": false}}"""

/**
 * `notify` (rendererOrAgent, closed args `{message}`), `record` (rendererOrAgent, `{value}`),
 * `peek` (agentOnly), `fmt` (no allowedCallers) and `open` (rendererOnly, requiresUserActivation:
 * [RcCatalog.fromJson] allows no other kind; [activationCatalog] is built by hand to get one).
 */
internal val functionsCatalog: RcCatalog =
    functionsCatalogOf(
        FUNCTIONS,
        """
        "notify": {"allowedCallers": "rendererOrAgent", ${closedArgs("message")}},
        "record": {"allowedCallers": "rendererOrAgent", ${closedArgs("value")}},
        "peek": {"allowedCallers": "agentOnly"},
        "fmt": {},
        "open": {"requiresUserActivation": true}
        """,
    )

/**
 * `tap` (rendererOrAgent, requiresUserActivation), built with the [RcCatalog] constructor, which,
 * unlike [RcCatalog.fromJson], does not refuse activation on a function the agent may call.
 */
internal val activationCatalog: RcCatalog =
    RcCatalog(
        catalogId = ACTIVATION,
        protocolVersion = "1.0",
        components = emptyMap(),
        functions =
            mapOf(
                "tap" to
                    Json.parseToJsonElement(
                        """{"allowedCallers": "rendererOrAgent", "requiresUserActivation": true}"""
                    ) as JsonObject
            ),
        theme = JsonObject(emptyMap()),
        definitions = JsonObject(emptyMap()),
        instructions = null,
    )

/** `ping` (rendererOrAgent): a second catalog with a function the first does not declare. */
internal val otherFunctionsCatalog: RcCatalog =
    functionsCatalogOf(OTHER_FUNCTIONS, """"ping": {"allowedCallers": "rendererOrAgent"}""")

internal fun validator(
    vararg catalogs: RcCatalog = arrayOf(basicCatalog),
    limits: AgentLimits = AgentLimits(),
) = AgentMessageValidator(catalogs.toList(), limits)

internal fun component(
    id: String,
    name: String,
    vararg properties: Pair<String, JsonElement>,
): JsonObject =
    JsonObject(mapOf("id" to JsonPrimitive(id), "component" to JsonPrimitive(name)) + properties)

internal fun text(id: String, vararg more: Pair<String, JsonElement>) =
    component(id, "Text", "text" to JsonPrimitive("hello"), *more)

internal fun card(id: String, child: String) =
    component(id, "Card", "child" to JsonPrimitive(child))

internal fun column(id: String, vararg children: String) =
    component(id, "Column", "children" to JsonArray(children.map(::JsonPrimitive)))

internal fun chart(id: String, vararg more: Pair<String, JsonElement>) =
    component(id, "Chart", "values" to JsonArray(listOf(JsonPrimitive(1))), *more)

/** [this] with an explicit `catalogId`: all a surface the validator does not hold can offer. */
internal fun JsonObject.inCatalog(catalogId: String = BASIC): JsonObject =
    JsonObject(this + ("catalogId" to JsonPrimitive(catalogId)))

internal fun create(
    surfaceId: String,
    vararg components: JsonObject,
    catalogId: String? = BASIC,
    theme: JsonElement? = null,
) =
    CreateSurface(
        surfaceId,
        catalogId,
        components = components.toList(),
        metadata =
            theme?.let { A2uiMetadata(JsonObject(mapOf(CreateSurface.ANYSDUI_THEME to it))) },
    )

internal fun update(surfaceId: String, vararg components: JsonObject) =
    UpdateComponents(surfaceId, components.toList())

internal fun List<A2uiError>.paths(): List<String> = map {
    (it as? A2uiError.Validation)?.path.orEmpty()
}

/** A character by its code, so that no test source holds an invisible one. */
internal fun ch(code: Int): String = code.toChar().toString()
