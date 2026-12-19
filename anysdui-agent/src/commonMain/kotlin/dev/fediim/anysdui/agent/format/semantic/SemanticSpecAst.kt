package dev.fediim.anysdui.agent.format.semantic

import dev.fediim.anysdui.agent.AgentLimits
import dev.fediim.anysdui.agent.sanitizeEchoed
import dev.fediim.anysdui.agent.validation.ModelErrorKind
import dev.fediim.anysdui.agent.validation.ModelReadableError
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

internal data class SemanticScreenSpec(
    val title: String,
    val kind: String,
    val sections: List<SemanticSection>,
    val requirements: List<String> = emptyList(),
    val explanation: String = "",
    val refusal: String? = null,
)

internal sealed interface SemanticSection {
    val type: String

    data class Header(
        val title: String,
        val subtitle: String? = null,
        val icon: String? = null,
        val avatarUrl: String? = null,
        val badge: String? = null,
    ) : SemanticSection {
        override val type: String = "header"
    }

    data class Fields(
        val fields: List<SemanticField>,
        val title: String? = null,
    ) : SemanticSection {
        override val type: String = "fields"
    }

    data class Metrics(val items: List<SemanticMetric>) : SemanticSection {
        override val type: String = "metrics"
    }

    data class ListBlock(
        val dataPath: String,
        val titlePath: String,
        val sampleItems: List<SemanticListItem>,
        val subtitlePath: String? = null,
        val checkable: Boolean = false,
        val icon: String? = null,
        val trailingAction: String? = null,
    ) : SemanticSection {
        override val type: String = "list"
    }

    data class Content(
        val body: String? = null,
        val imageUrl: String? = null,
        val videoUrl: String? = null,
        val audioUrl: String? = null,
        val caption: String? = null,
    ) : SemanticSection {
        override val type: String = "content"
    }

    data class Actions(val items: List<SemanticAction>) : SemanticSection {
        override val type: String = "actions"
    }

    data class Tabs(val tabs: List<SemanticTab>) : SemanticSection {
        override val type: String = "tabs"
    }

    data class Overlay(
        val triggerLabel: String,
        val title: String,
        val body: String,
        val confirmLabel: String? = null,
        val dismissLabel: String? = null,
    ) : SemanticSection {
        override val type: String = "overlay"
    }

    data class Model3D(val src: String, val alt: String? = null) : SemanticSection {
        override val type: String = "model3d"
    }

    data class Chart(
        val chartKind: String,
        val title: String,
        val series: List<SemanticChartPoint>,
    ) : SemanticSection {
        override val type: String = "chart"
    }

    data class Markdown(val text: String) : SemanticSection {
        override val type: String = "markdown"
    }

    data class McpApp(
        val title: String,
        val htmlContent: String,
    ) : SemanticSection {
        override val type: String = "mcpApp"
    }

    data class XrOrbiter(val childTitle: String, val edge: String = "bottom") : SemanticSection {
        override val type: String = "xrOrbiter"
    }

    data class Custom(val component: String, val props: List<SemanticCustomProp>) :
        SemanticSection {
        override val type: String = "custom"
    }

    data class Archetype(val name: String, val props: List<SemanticCustomProp>) : SemanticSection {
        override val type: String = "archetype"
    }
}

internal data class SemanticField(
    val id: String,
    val label: String,
    val kind: String,
    val placeholder: String? = null,
    val defaultValue: JsonPrimitive? = null,
    val options: List<String> = emptyList(),
    val range: String? = null,
    val required: Boolean = false,
)

internal data class SemanticMetric(
    val label: String,
    val value: String,
    val trend: String? = null,
)

internal data class SemanticListItem(
    val title: String,
    val subtitle: String? = null,
)

internal data class SemanticAction(
    val label: String,
    val emphasis: String,
    val submitsForm: Boolean = false,
    val disabled: Boolean = false,
    val icon: String? = null,
)

internal data class SemanticTab(
    val title: String,
    val items: List<SemanticTabCard>,
)

internal data class SemanticTabCard(val title: String, val body: String)

internal data class SemanticChartPoint(val label: String, val value: Double)

internal data class SemanticCustomProp(
    val key: String,
    val stringValue: String? = null,
    val numberValue: Double? = null,
    val booleanValue: Boolean? = null,
    val bindPath: String? = null,
)

internal class SemanticDecodeException(val error: ModelReadableError) :
    IllegalArgumentException(error.expected)

internal object SemanticSpecDecoder {
    fun decode(root: JsonObject, limits: AgentLimits): SemanticScreenSpec {
        val refusal = optStr(root["refusal"])?.takeIf { it.isNotBlank() }
        val requirements = strList(root["requirements"])
        val explanation = optStr(root["explanation"]).orEmpty()
        if (refusal != null && "sections" !in root) {
            return SemanticScreenSpec(
                title = optStr(root["title"]).orEmpty(),
                kind = optStr(root["kind"]) ?: "detail",
                sections = emptyList(),
                requirements = requirements,
                explanation = explanation,
                refusal = refusal,
            )
        }
        val title = optStr(root["title"]) ?: ""
        val kind = optStr(root["kind"]) ?: "detail"
        val rawSections =
            root["sections"] as? JsonArray
                ?: fail("/sections", ModelErrorKind.MISSING_REQUIRED, "sections array is required.")
        if (rawSections.size > limits.maxComponentsPerSurface) {
            fail(
                "/sections",
                ModelErrorKind.INVALID_VALUE,
                "sections exceeds maxComponentsPerSurface (${limits.maxComponentsPerSurface}).",
            )
        }
        val sections = rawSections.mapIndexed { idx, el ->
            val obj =
                el as? JsonObject
                    ?: fail(
                        "/sections/$idx",
                        ModelErrorKind.INVALID_VALUE,
                        "Each section must be an object.",
                    )
            decodeSection(obj, "/sections/$idx", limits)
        }
        return SemanticScreenSpec(
            title = title,
            kind = kind,
            sections = sections,
            requirements = requirements,
            explanation = explanation,
            refusal = refusal,
        )
    }

    private fun decodeSection(
        obj: JsonObject,
        ptr: String,
        limits: AgentLimits,
    ): SemanticSection {
        val type =
            optStr(obj["type"])
                ?: fail("$ptr/type", ModelErrorKind.MISSING_REQUIRED, "section requires 'type'.")
        return when (type) {
            "header" ->
                SemanticSection.Header(
                    title = reqStr(obj, "title", ptr),
                    subtitle = optStr(obj["subtitle"]),
                    icon = optStr(obj["icon"]),
                    avatarUrl = optStr(obj["avatarUrl"]),
                    badge = optStr(obj["badge"]),
                )
            "fields" -> {
                val arr = reqArr(obj, "fields", ptr)
                SemanticSection.Fields(
                    title = optStr(obj["title"]),
                    fields =
                        arr.mapIndexed { i, el ->
                            val f = asObj(el, "$ptr/fields/$i")
                            SemanticField(
                                id = reqStr(f, "id", "$ptr/fields/$i"),
                                label = reqStr(f, "label", "$ptr/fields/$i"),
                                kind = optStr(f["kind"]) ?: "text",
                                placeholder = optStr(f["placeholder"]),
                                defaultValue = optPrim(f["defaultValue"]),
                                options = strList(f["options"]),
                                range = optStr(f["range"]),
                                required = optBool(f["required"]) ?: false,
                            )
                        },
                )
            }
            "metrics" -> {
                val arr = reqArr(obj, "items", ptr)
                SemanticSection.Metrics(
                    items =
                        arr.mapIndexed { i, el ->
                            val m = asObj(el, "$ptr/items/$i")
                            SemanticMetric(
                                label = reqStr(m, "label", "$ptr/items/$i"),
                                value = optStr(m["value"]) ?: m["value"]?.toString().orEmpty(),
                                trend = optStr(m["trend"]),
                            )
                        }
                )
            }
            "list" -> {
                val arr = reqArr(obj, "sampleItems", ptr)
                SemanticSection.ListBlock(
                    dataPath = reqStr(obj, "dataPath", ptr),
                    titlePath = optStr(obj["titlePath"]) ?: "title",
                    sampleItems =
                        arr.mapIndexed { i, el ->
                            if (el is JsonPrimitive && el.isString) {
                                SemanticListItem(title = el.content)
                            } else {
                                val item = asObj(el, "$ptr/sampleItems/$i")
                                SemanticListItem(
                                    title = reqStr(item, "title", "$ptr/sampleItems/$i"),
                                    subtitle = optStr(item["subtitle"]),
                                )
                            }
                        },
                    subtitlePath = optStr(obj["subtitlePath"]),
                    checkable = optBool(obj["checkable"]) ?: false,
                    icon = optStr(obj["icon"]),
                    trailingAction = optStr(obj["trailingAction"]),
                )
            }
            "content" ->
                SemanticSection.Content(
                    body = optStr(obj["body"]),
                    imageUrl = optStr(obj["imageUrl"]),
                    videoUrl = optStr(obj["videoUrl"]),
                    audioUrl = optStr(obj["audioUrl"]),
                    caption = optStr(obj["caption"]),
                )
            "actions" -> {
                val arr = reqArr(obj, "items", ptr)
                SemanticSection.Actions(
                    items =
                        arr.mapIndexed { i, el ->
                            val a = asObj(el, "$ptr/items/$i")
                            SemanticAction(
                                label = reqStr(a, "label", "$ptr/items/$i"),
                                emphasis = optStr(a["emphasis"]) ?: "primary",
                                submitsForm = optBool(a["submitsForm"]) ?: false,
                                disabled = optBool(a["disabled"]) ?: false,
                                icon = optStr(a["icon"])?.takeIf { it.isNotBlank() },
                            )
                        }
                )
            }
            "tabs" -> {
                val arr = reqArr(obj, "tabs", ptr)
                SemanticSection.Tabs(
                    tabs =
                        arr.mapIndexed { i, el ->
                            val t = asObj(el, "$ptr/tabs/$i")
                            val itemsArr = t["items"] as? JsonArray ?: JsonArray(emptyList())
                            SemanticTab(
                                title = reqStr(t, "title", "$ptr/tabs/$i"),
                                items =
                                    itemsArr.mapIndexed { j, cel ->
                                        val c = asObj(cel, "$ptr/tabs/$i/items/$j")
                                        SemanticTabCard(
                                            title = reqStr(c, "title", "$ptr/tabs/$i/items/$j"),
                                            body = optStr(c["body"]).orEmpty(),
                                        )
                                    },
                            )
                        }
                )
            }
            "overlay" ->
                SemanticSection.Overlay(
                    triggerLabel = reqStr(obj, "triggerLabel", ptr),
                    title = reqStr(obj, "title", ptr),
                    body = optStr(obj["body"]).orEmpty(),
                    confirmLabel = optStr(obj["confirmLabel"]),
                    dismissLabel = optStr(obj["dismissLabel"]),
                )
            "model3d" -> SemanticSection.Model3D(reqStr(obj, "src", ptr), optStr(obj["alt"]))
            "chart" -> {
                val arr = reqArr(obj, "series", ptr)
                SemanticSection.Chart(
                    chartKind = optStr(obj["chartKind"]) ?: "bar",
                    title = reqStr(obj, "title", ptr),
                    series =
                        arr.mapIndexed { i, el ->
                            val pt = asObj(el, "$ptr/series/$i")
                            val num =
                                optDouble(pt["value"])
                                    ?: fail(
                                        "$ptr/series/$i/value",
                                        ModelErrorKind.INVALID_VALUE,
                                        "chart point value must be a number.",
                                    )
                            SemanticChartPoint(reqStr(pt, "label", "$ptr/series/$i"), num)
                        },
                )
            }
            "markdown" -> SemanticSection.Markdown(reqStr(obj, "text", ptr))
            "mcpApp" -> {
                if (
                    "permissions" in obj ||
                        "allowedTools" in obj ||
                        "allowedFunctions" in obj ||
                        "csp" in obj
                ) {
                    fail(
                        ptr,
                        ModelErrorKind.UNKNOWN_PROPERTY,
                        "mcpApp section must not declare permissions, allowedTools, allowedFunctions, or csp.",
                    )
                }
                SemanticSection.McpApp(
                    title = reqStr(obj, "title", ptr),
                    htmlContent = reqStr(obj, "htmlContent", ptr),
                )
            }
            "xrOrbiter" ->
                SemanticSection.XrOrbiter(
                    childTitle = optStr(obj["childTitle"]) ?: optStr(obj["title"]).orEmpty(),
                    edge = optStr(obj["edge"]) ?: "bottom",
                )
            "custom" ->
                SemanticSection.Custom(
                    component = reqStr(obj, "component", ptr),
                    props = decodeProps(reqArr(obj, "props", ptr), "$ptr/props", limits),
                )
            "archetype" ->
                SemanticSection.Archetype(
                    name = reqStr(obj, "name", ptr),
                    props = decodeProps(reqArr(obj, "props", ptr), "$ptr/props", limits),
                )
            else -> {
                val safeType = sanitizeEchoed(type, 64)
                fail(
                    "$ptr/type",
                    ModelErrorKind.INVALID_ENUM,
                    "Unknown semantic section type '$safeType'.",
                )
            }
        }
    }

    private fun decodeProps(
        arr: JsonArray,
        ptr: String,
        limits: AgentLimits,
    ): List<SemanticCustomProp> {
        if (arr.size > limits.maxComponentsPerSurface) {
            fail(ptr, ModelErrorKind.INVALID_VALUE, "Too many custom props at $ptr.")
        }
        return arr.mapIndexed { i, el ->
            val p = asObj(el, "$ptr/$i")
            val key = reqStr(p, "key", "$ptr/$i")
            val kind = optStr(p["kind"])
            val rawVal = optStr(p["value"])
            if (kind != null && rawVal != null) {
                when (kind) {
                    "number" ->
                        SemanticCustomProp(key, numberValue = rawVal.toDoubleOrNull() ?: 0.0)
                    "boolean" -> SemanticCustomProp(key, booleanValue = rawVal.equals("true", true))
                    "bind" -> SemanticCustomProp(key, bindPath = rawVal)
                    else -> SemanticCustomProp(key, stringValue = rawVal)
                }
            } else {
                SemanticCustomProp(
                    key = key,
                    stringValue = optStr(p["stringValue"]),
                    numberValue = optDouble(p["numberValue"]),
                    booleanValue = optBool(p["booleanValue"]),
                    bindPath = optStr(p["bindPath"]),
                )
            }
        }
    }

    private fun asObj(el: JsonElement, ptr: String): JsonObject =
        el as? JsonObject ?: fail(ptr, ModelErrorKind.INVALID_VALUE, "Expected object at $ptr.")

    private fun reqArr(obj: JsonObject, key: String, ptr: String): JsonArray =
        obj[key] as? JsonArray
            ?: fail("$ptr/$key", ModelErrorKind.MISSING_REQUIRED, "$ptr requires array '$key'.")

    private fun reqStr(obj: JsonObject, key: String, ptr: String): String =
        optStr(obj[key])
            ?: fail("$ptr/$key", ModelErrorKind.MISSING_REQUIRED, "$ptr requires string '$key'.")

    private fun optStr(el: JsonElement?): String? =
        (el as? JsonPrimitive)?.takeIf { it.isString && it !is JsonNull }?.content

    private fun optBool(el: JsonElement?): Boolean? =
        (el as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull

    private fun optDouble(el: JsonElement?): Double? =
        (el as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull

    private fun optPrim(el: JsonElement?): JsonPrimitive? =
        (el as? JsonPrimitive)?.takeIf { it !is JsonNull }

    private fun strList(el: JsonElement?): List<String> =
        (el as? JsonArray)?.mapNotNull(::optStr).orEmpty()

    private fun fail(ptr: String, kind: ModelErrorKind, expected: String): Nothing =
        throw SemanticDecodeException(
            ModelReadableError(path = ptr, kind = kind, expected = expected)
        )
}
