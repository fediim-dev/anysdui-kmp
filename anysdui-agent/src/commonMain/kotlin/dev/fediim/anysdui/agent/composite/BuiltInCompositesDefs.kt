package dev.fediim.anysdui.agent.composite

import dev.fediim.anysdui.agent.composite.SduiTreeBuilder.h
import dev.fediim.anysdui.agent.composite.SduiTreeBuilder.propMarker
import dev.fediim.anysdui.agent.composite.SduiTreeBuilder.slotMarker
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal object BuiltInCompositesDefs {

    private val fillWidth: JsonElement = buildJsonArray {
        add(buildJsonObject { put("type", "fillMaxWidth") })
    }

    private fun paddedWidth(allDp: Int): JsonElement = buildJsonArray {
        add(buildJsonObject { put("type", "fillMaxWidth") })
        add(
            buildJsonObject {
                put("type", "padding")
                put("all", allDp)
            }
        )
    }

    private fun hPad(dp: Int): JsonElement = buildJsonArray {
        add(
            buildJsonObject {
                put("type", "padding")
                put("horizontal", dp)
            }
        )
    }

    private fun text(prop: String, variant: String? = null, mod: JsonElement? = null): SduiNode =
        h(
            "Text",
            props =
                buildMap {
                    put("text", propMarker(prop))
                    if (variant != null) put("variant", JsonPrimitive(variant))
                    if (mod != null) put("modifier", mod)
                },
        )

    private fun spacerH(dp: Int) = h("Spacer", props = mapOf("height" to JsonPrimitive(dp)))

    private fun spacerW(dp: Int) = h("Spacer", props = mapOf("width" to JsonPrimitive(dp)))

    private fun basicCard(padDp: Int, children: List<SduiElement>): SduiNode =
        h(
            component = "Card",
            props = mapOf("modifier" to fillWidth),
            namedSlots =
                mapOf(
                    "child" to
                        h(
                            "Column",
                            props = mapOf("modifier" to paddedWidth(padDp)),
                            children = children,
                        )
                ),
        )

    private fun m3Card(padDp: Int, children: List<SduiElement>): SduiNode =
        h(
            component = "M3ElevatedCard",
            props = mapOf("modifier" to fillWidth),
            childrenSlot = "content",
            children =
                listOf(
                    h(
                        "Column",
                        props = mapOf("modifier" to paddedWidth(padDp)),
                        children = children,
                    )
                ),
        )

    private fun metricChildren(): List<SduiElement> =
        listOf(
            text("label", "caption"),
            spacerH(4),
            text("value", "body"),
            spacerH(4),
            text("delta", "caption"),
        )

    private fun mediaChildren(): List<SduiElement> =
        listOf(
            text("title", "body"),
            text("subtitle", "caption"),
            spacerH(8),
            h(
                "AudioPlayer",
                props =
                    mapOf(
                        "url" to propMarker("url"),
                        "description" to propMarker("description"),
                        "modifier" to fillWidth,
                    ),
            ),
        )

    private val formProps =
        listOf(
            textProp("title", "Sign in", "Heading displayed at the top of the form card."),
            textProp("subtitle", "Enter your details below.", "Supporting description text."),
            textProp("submitLabel", "Submit", "Label inside the primary submit button."),
            actionProp("submitAction", "submit_form", "Action fired when submit is clicked."),
            slotProp(
                "fields",
                "Optional child components inserted between subtitle and submit button.",
            ),
        )

    private val profileProps =
        listOf(
            textProp("name", "Alex Morgan", "User display name."),
            textProp("role", "Product Designer", "Role or handle shown under the name."),
            textProp("bio", "Designing accessible multiplatform interfaces.", "Short bio line."),
            textProp("iconName", "accountCircle", "Named icon shown as the profile avatar."),
        )

    private val metricProps =
        listOf(
            textProp("label", "Active Users", "Short metric title."),
            textProp("value", "12,480", "Primary KPI value."),
            textProp("delta", "+8.4% this week", "Trend or comparison subtitle."),
        )

    private val switchProps =
        listOf(
            textProp("label", "Push notifications", "Primary setting label."),
            textProp("description", "Receive alerts for updates.", "Supporting explanation."),
            boolProp("checked", true, "Initial boolean toggle state."),
        )

    private val mediaProps =
        listOf(
            textProp("title", "Episode 12: Reliable UIs", "Track or episode title."),
            textProp("subtitle", "AnySDUI Engineering Podcast", "Artist or show subtitle."),
            textProp("url", "https://media.anysdui.dev/audio/episode-12.mp3", "Audio stream URL."),
            textProp("description", "Episode 12 audio player", "Accessible audio description."),
        )

    fun basicDefinitions(): List<JsonObject> =
        listOf(
            composite(
                "FormCard",
                "Structured card with title, subtitle, optional form fields slot, and primary submit button.",
                "form",
                listOf("interactive", "container"),
                formProps,
                basicCard(
                    16,
                    listOf(
                        text("title", "body"),
                        text("subtitle", "caption"),
                        slotMarker("fields"),
                        spacerH(8),
                        h(
                            "Button",
                            props =
                                mapOf(
                                    "variant" to JsonPrimitive("primary"),
                                    "action" to propMarker("submitAction"),
                                    "modifier" to fillWidth,
                                ),
                            namedSlots = mapOf("child" to text("submitLabel")),
                        ),
                    ),
                ),
            ),
            composite(
                "ProfileHeader",
                "User profile header card with avatar icon, display name, role subtitle, and bio.",
                "display",
                listOf("card", "profile"),
                profileProps,
                basicCard(
                    16,
                    listOf(
                        h(
                            "Row",
                            props =
                                mapOf("align" to JsonPrimitive("center"), "modifier" to fillWidth),
                            children =
                                listOf(
                                    h("Icon", props = mapOf("name" to propMarker("iconName"))),
                                    spacerW(12),
                                    h(
                                        "Column",
                                        props = mapOf("weight" to JsonPrimitive(1.0)),
                                        children =
                                            listOf(text("name", "body"), text("role", "caption")),
                                    ),
                                ),
                        ),
                        spacerH(8),
                        text("bio", "caption"),
                    ),
                ),
            ),
            composite(
                "MetricCard",
                "KPI summary card displaying a metric label, prominent value, and trend delta.",
                "display",
                listOf("card", "metric"),
                metricProps,
                basicCard(16, metricChildren()),
            ),
            composite(
                "SettingsSwitchRow",
                "Setting toggle row pairing a labelled checkbox with supporting description.",
                "input",
                listOf("interactive", "settings"),
                switchProps,
                basicCard(
                    12,
                    listOf(
                        h(
                            "CheckBox",
                            props =
                                mapOf(
                                    "label" to propMarker("label"),
                                    "value" to propMarker("checked"),
                                ),
                        ),
                        text("description", "caption"),
                    ),
                ),
            ),
            composite(
                "MediaPlayerCard",
                "Media card with episode title, subtitle, and built-in AudioPlayer control.",
                "display",
                listOf("card", "media"),
                mediaProps,
                basicCard(16, mediaChildren()),
            ),
        )

    fun material3Definitions(): List<JsonObject> =
        listOf(
            composite(
                "FormCard",
                "Material 3 elevated card with title, subtitle, optional form fields slot, and submit button.",
                "form",
                listOf("interactive", "container"),
                formProps,
                m3Card(
                    16,
                    listOf(
                        text("title", "body"),
                        text("subtitle", "caption"),
                        slotMarker("fields"),
                        spacerH(8),
                        h(
                            "M3ElevatedButton",
                            props =
                                mapOf(
                                    "onClick" to propMarker("submitAction"),
                                    "modifier" to fillWidth,
                                ),
                            childrenSlot = "content",
                            children = listOf(text("submitLabel")),
                        ),
                    ),
                ),
            ),
            composite(
                "ProfileHeader",
                "Material 3 elevated profile header card using M3ListItem with avatar icon, name, role, and bio.",
                "display",
                listOf("card", "profile"),
                profileProps,
                m3Card(
                    12,
                    listOf(
                        h(
                            "M3ListItem",
                            props = mapOf("modifier" to fillWidth),
                            namedSlots =
                                mapOf(
                                    "leadingContent" to
                                        h("Icon", props = mapOf("name" to propMarker("iconName"))),
                                    "headlineContent" to text("name", "body"),
                                    "supportingContent" to text("role", "caption"),
                                ),
                        ),
                        text("bio", "caption", hPad(16)),
                    ),
                ),
            ),
            composite(
                "MetricCard",
                "Material 3 elevated KPI card displaying a metric label, value, and trend delta.",
                "display",
                listOf("card", "metric"),
                metricProps,
                m3Card(16, metricChildren()),
            ),
            composite(
                "SettingsSwitchRow",
                "Material 3 setting row pairing M3ListItem with a trailing M3Switch.",
                "input",
                listOf("interactive", "settings"),
                switchProps,
                h(
                    "M3ListItem",
                    props = mapOf("modifier" to fillWidth),
                    namedSlots =
                        mapOf(
                            "headlineContent" to text("label", "body"),
                            "supportingContent" to text("description", "caption"),
                            "trailingContent" to
                                h("M3Switch", props = mapOf("value" to propMarker("checked"))),
                        ),
                ),
            ),
            composite(
                "MediaPlayerCard",
                "Material 3 elevated media card with episode title, subtitle, and AudioPlayer control.",
                "display",
                listOf("card", "media"),
                mediaProps,
                m3Card(16, mediaChildren()),
            ),
        )

    private fun composite(
        name: String,
        description: String,
        role: String,
        traits: List<String>,
        properties: List<JsonObject>,
        root: SduiNode,
    ): JsonObject = buildJsonObject {
        put("name", name)
        put("description", description)
        putJsonObject("ontology") {
            put("role", role)
            put("traits", JsonArray(traits.map(::JsonPrimitive)))
        }
        put("properties", JsonArray(properties))
        put("body", JsonArray(SduiTreeBuilder.flatten(root, rootId = "root")))
    }

    private fun textProp(name: String, default: String, desc: String) = buildJsonObject {
        put("name", name)
        put("type", CompositePropertyType.TEXT.name)
        put("default", default)
        put("description", desc)
    }

    private fun boolProp(name: String, default: Boolean, desc: String) = buildJsonObject {
        put("name", name)
        put("type", CompositePropertyType.BOOLEAN.name)
        put("default", default)
        put("description", desc)
    }

    private fun actionProp(name: String, eventName: String, desc: String) = buildJsonObject {
        put("name", name)
        put("type", CompositePropertyType.ACTION.name)
        putJsonObject("default") { putJsonObject("event") { put("name", eventName) } }
        put("description", desc)
    }

    private fun slotProp(name: String, desc: String) = buildJsonObject {
        put("name", name)
        put("type", CompositePropertyType.SLOT.name)
        put("description", desc)
    }
}
