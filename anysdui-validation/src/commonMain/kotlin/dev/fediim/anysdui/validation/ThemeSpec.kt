package dev.fediim.anysdui.validation

import dev.fediim.anysdui.protocol.SduiState
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** Display mode for runtime theme token resolution. */
enum class ThemeMode {
    LIGHT,
    DARK,
    SYSTEM;

    companion object {
        /** Resolves a case-insensitive mode string to [ThemeMode], defaulting to [SYSTEM]. */
        fun fromString(value: String?): ThemeMode =
            when (value?.lowercase()) {
                "light" -> LIGHT
                "dark" -> DARK
                "system" -> SYSTEM
                else -> SYSTEM
            }
    }
}

/**
 * Precedence policy governing how agent-supplied themes interact with the host theme: the
 * `createSurface` theme and the agent-callable `setTheme` and `setThemeMode`. Host calls to
 * `SurfaceState.updateTheme` and `SurfaceState.updateMode` are not subject to it.
 */
enum class ThemePolicy {
    /**
     * Agent theme is completely ignored; only the host theme is applied, and
     * `setTheme`/`setThemeMode` fail.
     */
    HOST_ONLY,

    /**
     * Agent theme tokens override matching host tokens while inheriting unoverridden base tokens.
     *
     * [Invariant] The merge is [ThemeSpec.mergeWith]: `stateLayers` stay the host's unless the
     * agent's differ from the defaults, the `schemaVersion` is the agent theme's, and a component's
     * default modifier operations are the host's followed by the agent's.
     */
    MERGE,

    /** Agent theme completely replaces the host theme when provided. */
    AGENT_WINS,
}

/**
 * Design token representing a color role, supporting light/dark mode pairs or aliasing.
 *
 * [Invariant] At least one of [light], [dark], or [ref] should be non-null in valid specs.
 */
data class ColorToken(
    val light: String? = null,
    val dark: String? = null,
    val ref: String? = null,
)

/**
 * Design token representing a typography scale entry or alias.
 *
 * [Invariant] Dimensions [fontSize], [lineHeight], and [letterSpacing] are in sp units. [Invariant]
 * [fontWeight] integer represents standard font weight in the range 100..900.
 */
data class TypographyToken(
    val fontFamily: String? = null,
    val fontSize: Float? = null,
    val fontWeight: Int? = null,
    val lineHeight: Float? = null,
    val letterSpacing: Float? = null,
    val ref: String? = null,
)

/**
 * Design token representing a shape definition (uniform radius, individual corners, or alias).
 *
 * [Invariant] Corner radius dimensions ([all], [topStart], [topEnd], [bottomEnd], [bottomStart])
 * are in dp.
 */
data class ShapeToken(
    val all: Float? = null,
    val topStart: Float? = null,
    val topEnd: Float? = null,
    val bottomEnd: Float? = null,
    val bottomStart: Float? = null,
    val ref: String? = null,
)

/** Design token representing a dimension or spacing distance in dp. */
data class DimenToken(
    val value: Float? = null,
    val ref: String? = null,
)

/** Design token representing an elevation depth in dp. */
data class ElevationToken(
    val value: Float? = null,
    val ref: String? = null,
)

/** Opacity multipliers for interactive state layers conforming to Material 3 baseline tokens. */
data class StateLayers(
    val hovered: Float = 0.08f,
    val focused: Float = 0.10f,
    val pressed: Float = 0.10f,
    val dragged: Float = 0.16f,
    val disabledContent: Float = 0.38f,
    val disabledContainer: Float = 0.12f,
) {
    /**
     * Resolves the default opacity multiplier for the given interactive or model [state].
     *
     * [Invariant] Conforms to Material 3 baseline state layer token specifications.
     */
    fun opacityFor(state: SduiState): Float =
        when (state) {
            SduiState.HOVERED -> hovered
            SduiState.FOCUSED -> focused
            SduiState.PRESSED -> pressed
            SduiState.DRAGGED -> dragged
            SduiState.DISABLED -> disabledContent
            else -> 0f
        }
}

/**
 * Styling specification for a component, defining modifier operations and property overrides.
 *
 * [Invariant] [modifier] holds wire modifier operations in sequential order. [modifierOrder] is
 * read on a component's defaults and variants only; the active variant's value wins over the
 * defaults', and null means [ModifierOrder.APPEND].
 */
data class ComponentStyleSpec(
    val modifier: List<JsonElement> = emptyList(),
    val properties: JsonObject = JsonObject(emptyMap()),
    val stateLayer: JsonObject? = null,
    val modifierOrder: ModifierOrder? = null,
)

/**
 * Component-level styling overrides declared in a [ThemeSpec].
 *
 * Captures theme-level defaults, named variant presets, and interactive state blocks per RFC-0002
 * §5.3.
 */
data class ComponentOverrideSpec(
    val defaults: ComponentStyleSpec? = null,
    val variants: Map<String, ComponentStyleSpec> = emptyMap(),
    val states: Map<String, ComponentStyleSpec> = emptyMap(),
)

/**
 * Resolves a `stateLayer` sugar declaration in a state styling block to a synthetic
 * `ModifierOp.Background` JSON payload.
 *
 * [Invariant] Returns `null` if [stateLayer] is null or contains no usable `color` reference.
 * [Invariant] If `opacity` is omitted in [stateLayer], inherits default opacity from
 * [defaultStateLayers.opacityFor].
 */
fun resolveStateLayerBackgroundOp(
    state: SduiState,
    stateLayer: JsonObject?,
    defaultStateLayers: StateLayers = StateLayers(),
): JsonObject? {
    if (stateLayer == null) return null
    val colorElement = stateLayer["color"] ?: return null
    val explicitOpacity = (stateLayer["opacity"] as? JsonPrimitive)?.decimalOrNull()?.toFloat()
    val opacity = (explicitOpacity ?: defaultStateLayers.opacityFor(state)).toDouble()

    val colorObject: JsonObject =
        when (colorElement) {
            is JsonPrimitive ->
                buildJsonObject {
                    put("type", "color")
                    put("value", colorElement.content)
                    put("alpha", opacity)
                }
            is JsonObject ->
                buildJsonObject {
                    colorElement.forEach { (k, v) -> put(k, v) }
                    put("type", (colorElement["type"] as? JsonPrimitive)?.content ?: "color")
                    put("alpha", opacity)
                }
            else -> return null
        }

    return buildJsonObject {
        put("type", "background")
        put("color", colorObject)
    }
}

/**
 * Runtime specification of design tokens, theme mode, and component styling overrides.
 *
 * [Invariant] All token lookups traverse alias chains up to 8 hops, returning null when unresolved;
 * fallback to `ResourceResolver` is handled by caller. [Invariant] Pure data model; decoupled from
 * platform composition contexts. [Invariant] [motion] is the optional RFC-0006 section; decoding
 * clamps it and never fails on it. [Recipe] Constructing a minimal ThemeSpec
 *
 * ```kotlin
 * val theme = ThemeSpec(
 *     mode = ThemeMode.DARK,
 *     colors = mapOf("primary" to ColorToken(light = "#FF6750A4", dark = "#FFD0BCFF"))
 * )
 * ```
 */
data class ThemeSpec(
    val schemaVersion: String = "1.0.0",
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val colors: Map<String, ColorToken> = emptyMap(),
    val typography: Map<String, TypographyToken> = emptyMap(),
    val fontFamilies: Map<String, String> = emptyMap(),
    val shapes: Map<String, ShapeToken> = emptyMap(),
    val spacing: Map<String, DimenToken> = emptyMap(),
    val elevation: Map<String, ElevationToken> = emptyMap(),
    val stateLayers: StateLayers = StateLayers(),
    val components: Map<String, ComponentOverrideSpec> = emptyMap(),
    val motion: ThemeMotion? = null,
) {
    /**
     * Checks whether this theme declares interactive or model state overrides for [component].
     *
     * [Invariant] Returns true if [component] has a non-empty `states` mapping.
     */
    fun hasStateOverrides(component: String): Boolean =
        components[component]?.states?.isNotEmpty() == true

    /**
     * The color token the alias chain from [name] ends at, or null for an unknown name, a cycle or
     * more than [MAX_ALIAS_HOPS] hops; start with `hops = 0` and an empty [visited].
     */
    @AnysduiInternalApi
    fun resolveColorToken(name: String, hops: Int, visited: MutableSet<String>): ColorToken? {
        if (hops > MAX_ALIAS_HOPS || !visited.add(name)) return null
        val entry = colors[name] ?: return null
        if (entry.ref != null) {
            return resolveColorToken(entry.ref, hops + 1, visited)
        }
        return entry
    }

    /**
     * The typography token the alias chain from [name] ends at, or null for an unknown name, a
     * cycle or more than [MAX_ALIAS_HOPS] hops; start with `hops = 0` and an empty [visited].
     */
    @AnysduiInternalApi
    fun resolveTypographyToken(
        name: String,
        hops: Int,
        visited: MutableSet<String>,
    ): TypographyToken? {
        if (hops > MAX_ALIAS_HOPS || !visited.add(name)) return null
        val entry = typography[name] ?: return null
        if (entry.ref != null) {
            return resolveTypographyToken(entry.ref, hops + 1, visited)
        }
        return entry
    }

    /**
     * The shape token the alias chain from [name] ends at, or null for an unknown name, a cycle or
     * more than [MAX_ALIAS_HOPS] hops; start with `hops = 0` and an empty [visited].
     */
    @AnysduiInternalApi
    fun resolveShapeToken(name: String, hops: Int, visited: MutableSet<String>): ShapeToken? {
        if (hops > MAX_ALIAS_HOPS || !visited.add(name)) return null
        val entry = shapes[name] ?: return null
        if (entry.ref != null) {
            return resolveShapeToken(entry.ref, hops + 1, visited)
        }
        return entry
    }

    /**
     * The spacing token the alias chain from [name] ends at, or null for an unknown name, a cycle
     * or more than [MAX_ALIAS_HOPS] hops; start with `hops = 0` and an empty [visited].
     */
    @AnysduiInternalApi
    fun resolveDimenToken(name: String, hops: Int, visited: MutableSet<String>): DimenToken? {
        if (hops > MAX_ALIAS_HOPS || !visited.add(name)) return null
        val entry = spacing[name] ?: return null
        if (entry.ref != null) {
            return resolveDimenToken(entry.ref, hops + 1, visited)
        }
        return entry
    }

    /**
     * The elevation token the alias chain from [name] ends at, or null for an unknown name, a cycle
     * or more than [MAX_ALIAS_HOPS] hops; start with `hops = 0` and an empty [visited].
     */
    @AnysduiInternalApi
    fun resolveElevationToken(
        name: String,
        hops: Int,
        visited: MutableSet<String>,
    ): ElevationToken? {
        if (hops > MAX_ALIAS_HOPS || !visited.add(name)) return null
        val entry = elevation[name] ?: return null
        if (entry.ref != null) {
            return resolveElevationToken(entry.ref, hops + 1, visited)
        }
        return entry
    }

    /**
     * Combines this host specification with an overriding [other] agent specification.
     *
     * [Invariant] Token entries in [other] take precedence over entries in this instance.
     * [Invariant] Component overrides deep-merge defaults, variants, and states across instances; a
     * component's `defaults.modifier` is this instance's operations followed by [other]'s, and its
     * `defaults.modifierOrder` is [other]'s unless that is null. [Invariant] [stateLayers] stay
     * this instance's unless [other]'s differ from the default [StateLayers]; layers that differ
     * replace them whole. A decoded theme with no `stateLayers`, or with the default values written
     * out, has the default, so both count as left out. [Invariant] [schemaVersion] is [other]'s,
     * `"1.0.0"` when its JSON had none. [Invariant] [motion] merges per [ThemeMotion.mergeWith];
     * either side's alone is kept.
     */
    fun mergeWith(other: ThemeSpec?): ThemeSpec {
        if (other == null) return this
        val mergedComponents = this.components.toMutableMap()
        for ((compName, otherOverride) in other.components) {
            val baseOverride = mergedComponents[compName]
            if (baseOverride == null) {
                mergedComponents[compName] = otherOverride
            } else {
                val mergedDefaults =
                    when {
                        baseOverride.defaults == null -> otherOverride.defaults
                        otherOverride.defaults == null -> baseOverride.defaults
                        else -> {
                            val combinedProps = baseOverride.defaults.properties.toMutableMap()
                            for ((k, v) in otherOverride.defaults.properties) {
                                combinedProps[k] = v
                            }
                            ComponentStyleSpec(
                                modifier =
                                    baseOverride.defaults.modifier +
                                        otherOverride.defaults.modifier,
                                properties = JsonObject(combinedProps),
                                stateLayer =
                                    otherOverride.defaults.stateLayer
                                        ?: baseOverride.defaults.stateLayer,
                                modifierOrder =
                                    otherOverride.defaults.modifierOrder
                                        ?: baseOverride.defaults.modifierOrder,
                            )
                        }
                    }
                mergedComponents[compName] =
                    ComponentOverrideSpec(
                        defaults = mergedDefaults,
                        variants = baseOverride.variants + otherOverride.variants,
                        states = baseOverride.states + otherOverride.states,
                    )
            }
        }
        return ThemeSpec(
            schemaVersion = other.schemaVersion,
            mode = if (other.mode != ThemeMode.SYSTEM) other.mode else this.mode,
            colors = this.colors + other.colors,
            typography = this.typography + other.typography,
            fontFamilies = this.fontFamilies + other.fontFamilies,
            shapes = this.shapes + other.shapes,
            spacing = this.spacing + other.spacing,
            elevation = this.elevation + other.elevation,
            stateLayers =
                if (other.stateLayers == StateLayers()) this.stateLayers else other.stateLayers,
            components = mergedComponents,
            motion = this.motion?.mergeWith(other.motion) ?: other.motion,
        )
    }

    companion object {
        /**
         * Maximum allowed alias reference traversals before detecting an invalid cycle or chain.
         */
        const val MAX_ALIAS_HOPS: Int = 8
    }
}

/**
 * Pure decoder parsing an incoming JSON element into a strongly-typed [ThemeSpec].
 *
 * [Invariant] Never throws; returns [Result.failure] on structural defects.
 */
fun decodeThemeSpec(element: JsonElement?): Result<ThemeSpec> = runCatching {
    val obj =
        when (element) {
            null -> return@runCatching ThemeSpec()
            is JsonObject -> element
            else -> throw SduiDecodeException("ThemeSpec must be a JSON object, found: $element")
        }

    val schemaVersion = (obj["schemaVersion"] as? JsonPrimitive)?.content ?: "1.0.0"
    val mode = ThemeMode.fromString((obj["mode"] as? JsonPrimitive)?.content)

    val colors =
        (obj["colors"] as? JsonObject)?.mapValues { (_, value) ->
            decodeColorToken(value)
        } ?: emptyMap()

    val typography =
        (obj["typography"] as? JsonObject)?.mapValues { (_, value) ->
            decodeTypographyToken(value)
        } ?: emptyMap()

    val fontFamilies =
        (obj["fontFamilies"] as? JsonObject)?.mapValues { (_, value) ->
            (value as? JsonPrimitive)?.content ?: ""
        } ?: emptyMap()

    val shapes =
        (obj["shapes"] as? JsonObject)?.mapValues { (_, value) ->
            decodeShapeToken(value)
        } ?: emptyMap()

    val spacing =
        (obj["spacing"] as? JsonObject)?.mapValues { (_, value) ->
            decodeDimenToken(value)
        } ?: emptyMap()

    val elevation =
        (obj["elevation"] as? JsonObject)?.mapValues { (_, value) ->
            decodeElevationToken(value)
        } ?: emptyMap()

    val stateLayers =
        (obj["stateLayers"] as? JsonObject)?.let { decodeStateLayers(it) } ?: StateLayers()

    val components =
        (obj["components"] as? JsonObject)?.mapValues { (_, v) ->
            decodeComponentOverrideSpec(v)
        } ?: emptyMap()

    ThemeSpec(
        schemaVersion = schemaVersion,
        mode = mode,
        colors = colors,
        typography = typography,
        fontFamilies = fontFamilies,
        shapes = shapes,
        spacing = spacing,
        elevation = elevation,
        stateLayers = stateLayers,
        components = components,
        motion = decodeThemeMotion(obj["motion"]),
    )
}

/**
 * Pure decoder parsing a component-level override specification.
 *
 * [Invariant] Never throws; gracefully returns an empty [ComponentOverrideSpec] on unexpected JSON
 * shapes.
 */
fun decodeComponentOverrideSpec(element: JsonElement?): ComponentOverrideSpec {
    val obj = element as? JsonObject ?: return ComponentOverrideSpec()
    val defaults = obj["defaults"]?.let { decodeComponentStyleSpec(it) }
    val variants =
        (obj["variants"] as? JsonObject)?.mapValues { (_, v) ->
            decodeComponentStyleSpec(v)
        } ?: emptyMap()
    val states =
        (obj["states"] as? JsonObject)?.mapValues { (_, v) ->
            decodeComponentStyleSpec(v)
        } ?: emptyMap()
    return ComponentOverrideSpec(
        defaults = defaults,
        variants = variants,
        states = states,
    )
}

/**
 * Pure decoder parsing a style specification block (modifier ops and properties).
 *
 * [Invariant] Never throws; supports modifier as a `JsonArray` or a single `JsonObject`.
 */
fun decodeComponentStyleSpec(element: JsonElement?): ComponentStyleSpec {
    val obj = element as? JsonObject ?: return ComponentStyleSpec()
    val modifierList =
        when (val modElem = obj["modifier"]) {
            is JsonArray -> modElem.toList()
            is JsonObject -> listOf(modElem)
            else -> emptyList()
        }
    val propertiesObj = obj["properties"] as? JsonObject ?: JsonObject(emptyMap())
    val stateLayerObj = obj["stateLayer"] as? JsonObject
    return ComponentStyleSpec(
        modifier = modifierList,
        properties = propertiesObj,
        stateLayer = stateLayerObj,
        modifierOrder =
            ModifierOrder.fromWireName((obj["modifierOrder"] as? JsonPrimitive)?.contentOrNull),
    )
}

/**
 * Pure encoder serializing a strongly-typed [ThemeSpec] into an RFC-0002 compliant JSON object.
 *
 * [Invariant] Round-trips losslessly through [decodeThemeSpec]. [Invariant] Omits empty or
 * unconfigured token categories to minimize payload size.
 */
fun encodeThemeSpec(theme: ThemeSpec): JsonObject = buildJsonObject {
    put("schemaVersion", theme.schemaVersion)
    if (theme.mode != ThemeMode.SYSTEM) {
        val modeStr =
            when (theme.mode) {
                ThemeMode.LIGHT -> "light"
                ThemeMode.DARK -> "dark"
                ThemeMode.SYSTEM -> "system"
            }
        put("mode", modeStr)
    }
    if (theme.colors.isNotEmpty()) {
        put(
            "colors",
            buildJsonObject {
                theme.colors.forEach { (k, v) -> put(k, encodeColorToken(v)) }
            },
        )
    }
    if (theme.typography.isNotEmpty()) {
        put(
            "typography",
            buildJsonObject {
                theme.typography.forEach { (k, v) -> put(k, encodeTypographyToken(v)) }
            },
        )
    }
    if (theme.fontFamilies.isNotEmpty()) {
        put(
            "fontFamilies",
            buildJsonObject {
                theme.fontFamilies.forEach { (k, v) -> put(k, v) }
            },
        )
    }
    if (theme.shapes.isNotEmpty()) {
        put(
            "shapes",
            buildJsonObject {
                theme.shapes.forEach { (k, v) -> put(k, encodeShapeToken(v)) }
            },
        )
    }
    if (theme.spacing.isNotEmpty()) {
        put(
            "spacing",
            buildJsonObject {
                theme.spacing.forEach { (k, v) -> put(k, encodeDimenToken(v)) }
            },
        )
    }
    if (theme.elevation.isNotEmpty()) {
        put(
            "elevation",
            buildJsonObject {
                theme.elevation.forEach { (k, v) -> put(k, encodeElevationToken(v)) }
            },
        )
    }
    val defaultLayers = StateLayers()
    if (theme.stateLayers != defaultLayers) {
        put(
            "stateLayers",
            buildJsonObject {
                put("hovered", theme.stateLayers.hovered)
                put("focused", theme.stateLayers.focused)
                put("pressed", theme.stateLayers.pressed)
                put("dragged", theme.stateLayers.dragged)
                put("disabledContent", theme.stateLayers.disabledContent)
                put("disabledContainer", theme.stateLayers.disabledContainer)
            },
        )
    }
    if (theme.components.isNotEmpty()) {
        put(
            "components",
            buildJsonObject {
                theme.components.forEach { (k, v) -> put(k, encodeComponentOverrideSpec(v)) }
            },
        )
    }
    theme.motion?.let { put("motion", encodeThemeMotion(it)) }
}

/**
 * Pure encoder serializing a component-level override specification into a JSON object.
 *
 * [Invariant] Omits defaults, variants, or states when empty or unconfigured.
 */
fun encodeComponentOverrideSpec(override: ComponentOverrideSpec): JsonObject = buildJsonObject {
    override.defaults?.let { put("defaults", encodeComponentStyleSpec(it)) }
    if (override.variants.isNotEmpty()) {
        put(
            "variants",
            buildJsonObject {
                override.variants.forEach { (name, spec) ->
                    put(name, encodeComponentStyleSpec(spec))
                }
            },
        )
    }
    if (override.states.isNotEmpty()) {
        put(
            "states",
            buildJsonObject {
                override.states.forEach { (name, spec) ->
                    put(name, encodeComponentStyleSpec(spec))
                }
            },
        )
    }
}

/**
 * Pure encoder serializing a component style specification into a JSON object.
 *
 * [Invariant] Omits empty or null fields to produce minimal JSON representations.
 */
fun encodeComponentStyleSpec(spec: ComponentStyleSpec): JsonObject = buildJsonObject {
    if (spec.modifier.isNotEmpty()) {
        put("modifier", JsonArray(spec.modifier))
    }
    if (spec.properties.isNotEmpty()) {
        put("properties", spec.properties)
    }
    spec.stateLayer?.let { put("stateLayer", it) }
    spec.modifierOrder?.let { put("modifierOrder", it.wireName) }
}

private fun encodeColorToken(token: ColorToken): JsonElement =
    when {
        token.ref != null -> buildJsonObject { put("ref", token.ref) }
        token.light != null && token.dark != null && token.light == token.dark ->
            JsonPrimitive(token.light)
        token.light != null || token.dark != null ->
            buildJsonObject {
                token.light?.let { put("light", it) }
                token.dark?.let { put("dark", it) }
            }
        else -> buildJsonObject {}
    }

private fun encodeTypographyToken(token: TypographyToken): JsonElement =
    when {
        token.ref != null -> buildJsonObject { put("ref", token.ref) }
        else ->
            buildJsonObject {
                token.fontFamily?.let { put("fontFamily", it) }
                token.fontSize?.let { put("fontSize", it) }
                token.fontWeight?.let { put("fontWeight", it) }
                token.lineHeight?.let { put("lineHeight", it) }
                token.letterSpacing?.let { put("letterSpacing", it) }
            }
    }

private fun encodeShapeToken(token: ShapeToken): JsonElement =
    when {
        token.ref != null -> buildJsonObject { put("ref", token.ref) }
        token.all != null &&
            token.topStart == null &&
            token.topEnd == null &&
            token.bottomEnd == null &&
            token.bottomStart == null -> JsonPrimitive(token.all)
        else ->
            buildJsonObject {
                token.all?.let { put("all", it) }
                token.topStart?.let { put("topStart", it) }
                token.topEnd?.let { put("topEnd", it) }
                token.bottomEnd?.let { put("bottomEnd", it) }
                token.bottomStart?.let { put("bottomStart", it) }
            }
    }

private fun encodeDimenToken(token: DimenToken): JsonElement =
    when {
        token.ref != null -> buildJsonObject { put("ref", token.ref) }
        token.value != null -> JsonPrimitive(token.value)
        else -> buildJsonObject {}
    }

private fun encodeElevationToken(token: ElevationToken): JsonElement =
    when {
        token.ref != null -> buildJsonObject { put("ref", token.ref) }
        token.value != null -> JsonPrimitive(token.value)
        else -> buildJsonObject {}
    }

private fun decodeColorToken(element: JsonElement): ColorToken =
    when (element) {
        is JsonPrimitive -> {
            val str = element.content
            ColorToken(light = str, dark = str)
        }
        is JsonObject -> {
            val ref = (element["ref"] as? JsonPrimitive)?.content
            if (ref != null) {
                ColorToken(ref = ref)
            } else {
                val light = (element["light"] as? JsonPrimitive)?.content
                val dark = (element["dark"] as? JsonPrimitive)?.content
                ColorToken(light = light, dark = dark)
            }
        }
        else -> throw SduiDecodeException("Invalid color token: $element")
    }

private fun decodeTypographyToken(element: JsonElement): TypographyToken =
    when (element) {
        is JsonObject -> {
            val ref = (element["ref"] as? JsonPrimitive)?.content
            if (ref != null) {
                TypographyToken(ref = ref)
            } else {
                TypographyToken(
                    fontFamily = (element["fontFamily"] as? JsonPrimitive)?.content,
                    fontSize = (element["fontSize"] as? JsonPrimitive)?.decimalOrNull()?.toFloat(),
                    fontWeight = (element["fontWeight"] as? JsonPrimitive)?.intOrNull,
                    lineHeight =
                        (element["lineHeight"] as? JsonPrimitive)?.decimalOrNull()?.toFloat(),
                    letterSpacing =
                        (element["letterSpacing"] as? JsonPrimitive)?.decimalOrNull()?.toFloat(),
                )
            }
        }
        else -> throw SduiDecodeException("Invalid typography token: $element")
    }

private fun decodeShapeToken(element: JsonElement): ShapeToken =
    when (element) {
        is JsonPrimitive -> {
            val num =
                element.decimalOrNull()?.toFloat()
                    ?: throw SduiDecodeException(
                        "Shape token number must be numeric, found: $element"
                    )
            ShapeToken(all = num)
        }
        is JsonObject -> {
            val ref = (element["ref"] as? JsonPrimitive)?.content
            if (ref != null) {
                ShapeToken(ref = ref)
            } else {
                ShapeToken(
                    all = (element["all"] as? JsonPrimitive)?.decimalOrNull()?.toFloat(),
                    topStart = (element["topStart"] as? JsonPrimitive)?.decimalOrNull()?.toFloat(),
                    topEnd = (element["topEnd"] as? JsonPrimitive)?.decimalOrNull()?.toFloat(),
                    bottomEnd =
                        (element["bottomEnd"] as? JsonPrimitive)?.decimalOrNull()?.toFloat(),
                    bottomStart =
                        (element["bottomStart"] as? JsonPrimitive)?.decimalOrNull()?.toFloat(),
                )
            }
        }
        else -> throw SduiDecodeException("Invalid shape token: $element")
    }

private fun decodeDimenToken(element: JsonElement): DimenToken =
    when (element) {
        is JsonPrimitive -> {
            val num =
                element.decimalOrNull()?.toFloat()
                    ?: throw SduiDecodeException(
                        "Dimen token number must be numeric, found: $element"
                    )
            DimenToken(value = num)
        }
        is JsonObject -> {
            val ref = (element["ref"] as? JsonPrimitive)?.content
            if (ref != null) {
                DimenToken(ref = ref)
            } else {
                DimenToken(value = (element["value"] as? JsonPrimitive)?.decimalOrNull()?.toFloat())
            }
        }
        else -> throw SduiDecodeException("Invalid dimen token: $element")
    }

private fun decodeElevationToken(element: JsonElement): ElevationToken =
    when (element) {
        is JsonPrimitive -> {
            val num =
                element.decimalOrNull()?.toFloat()
                    ?: throw SduiDecodeException(
                        "Elevation token number must be numeric, found: $element"
                    )
            ElevationToken(value = num)
        }
        is JsonObject -> {
            val ref = (element["ref"] as? JsonPrimitive)?.content
            if (ref != null) {
                ElevationToken(ref = ref)
            } else {
                ElevationToken(
                    value = (element["value"] as? JsonPrimitive)?.decimalOrNull()?.toFloat()
                )
            }
        }
        else -> throw SduiDecodeException("Invalid elevation token: $element")
    }

private fun decodeStateLayers(obj: JsonObject): StateLayers {
    val defaultLayers = StateLayers()
    return StateLayers(
        hovered =
            (obj["hovered"] as? JsonPrimitive)?.decimalOrNull()?.toFloat() ?: defaultLayers.hovered,
        focused =
            (obj["focused"] as? JsonPrimitive)?.decimalOrNull()?.toFloat() ?: defaultLayers.focused,
        pressed =
            (obj["pressed"] as? JsonPrimitive)?.decimalOrNull()?.toFloat() ?: defaultLayers.pressed,
        dragged =
            (obj["dragged"] as? JsonPrimitive)?.decimalOrNull()?.toFloat() ?: defaultLayers.dragged,
        disabledContent =
            (obj["disabledContent"] as? JsonPrimitive)?.decimalOrNull()?.toFloat()
                ?: defaultLayers.disabledContent,
        disabledContainer =
            (obj["disabledContainer"] as? JsonPrimitive)?.decimalOrNull()?.toFloat()
                ?: defaultLayers.disabledContainer,
    )
}
