package dev.fediim.anysdui.protocol

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/**
 * Color value reference representing either a palette token name or a direct hex color literal.
 *
 * [Recipe] Instantiating color references
 *
 * ```kotlin
 * val tokenColor = ColorRef(value = "primary", alpha = 0.8)
 * val hexColor = ColorRef(value = "#FF6750A4")
 * ```
 *
 * [Invariant] [type] is always "color". [alpha] is an optional multiplier in the range `0.0..1.0`.
 */
@Serializable
data class ColorRef(
    val type: String = TYPE,
    val value: String,
    val alpha: Double? = null,
) {
    init {
        alpha?.let {
            require(it.isFinite() && it in 0.0..1.0) {
                "ColorRef alpha multiplier must be between 0.0 and 1.0 and finite, was $it"
            }
        }
    }

    companion object {
        const val TYPE = "color"
    }
}

/**
 * Typography token reference resolving to a design system style scale entry.
 *
 * [Recipe] Instantiating typography reference
 *
 * ```kotlin
 * val typeRef = TypographyRef(value = "title")
 * ```
 *
 * [Invariant] [type] is always "typography".
 */
@Serializable
data class TypographyRef(
    val type: String = TYPE,
    val value: String,
) {
    companion object {
        const val TYPE = "typography"
    }
}

/**
 * Icon token reference resolving to a catalog-declared symbol name.
 *
 * [Recipe] Instantiating icon reference
 *
 * ```kotlin
 * val iconRef = IconRef(value = "settings")
 * ```
 *
 * [Invariant] [type] is always "icon".
 */
@Serializable
data class IconRef(
    val type: String = TYPE,
    val value: String,
) {
    companion object {
        const val TYPE = "icon"
    }
}

/**
 * Dimension reference resolving either from a raw dp number or a spacing token name.
 *
 * [Recipe] Instantiating dimension references
 *
 * ```kotlin
 * val dpDimen = DimenRef.Literal(16.0)
 * val tokenDimen = DimenRef.Token("lg")
 * ```
 *
 * [Invariant] Encodes as a bare number for [Literal] and as a typed object `{"type": "dimen",
 * "value": ...}` for [Token].
 */
@Serializable(with = DimenRefSerializer::class)
sealed interface DimenRef {
    /**
     * Literal dimension value in dp.
     *
     * [Invariant] [value] must be non-negative and finite.
     */
    @Serializable
    data class Literal(val value: Double) : DimenRef {
        init {
            require(value.isFinite() && value >= 0.0) {
                "DimenRef literal value must be non-negative and finite, was $value"
            }
        }
    }

    /**
     * Spacing token reference resolving to a catalog dimension entry.
     *
     * [Invariant] [type] is always "dimen".
     */
    @Serializable
    data class Token(val value: String, val type: String = TYPE) : DimenRef {
        companion object {
            const val TYPE = "dimen"
        }
    }

    companion object {
        fun dp(value: Number): DimenRef = Literal(value.toDouble())

        fun token(name: String): DimenRef = Token(name)
    }
}

/** Serializer for [DimenRef] supporting raw numeric dp literals and typed token objects. */
object DimenRefSerializer : KSerializer<DimenRef> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("DimenRef")

    override fun serialize(encoder: Encoder, value: DimenRef) {
        val jsonEncoder =
            encoder as? JsonEncoder
                ?: throw SerializationException("DimenRefSerializer only supports JSON encoding")
        when (value) {
            is DimenRef.Literal -> {
                val num = value.value
                val elem = if (num % 1.0 == 0.0) JsonPrimitive(num.toLong()) else JsonPrimitive(num)
                jsonEncoder.encodeJsonElement(elem)
            }
            is DimenRef.Token -> {
                jsonEncoder.encodeJsonElement(
                    buildJsonObject {
                        put("type", DimenRef.Token.TYPE)
                        put("value", value.value)
                    }
                )
            }
        }
    }

    override fun deserialize(decoder: Decoder): DimenRef {
        val jsonDecoder =
            decoder as? JsonDecoder
                ?: throw SerializationException("DimenRefSerializer only supports JSON decoding")
        val element = jsonDecoder.decodeJsonElement()
        return when (element) {
            is JsonPrimitive -> {
                if (element.isString || element.booleanOrNull != null) {
                    throw SerializationException(
                        "Expected numeric literal for DimenRef, got: ${echoedJson(element)}"
                    )
                }
                val num = element.doubleOrNull
                if (num == null || !num.isFinite() || num < 0.0) {
                    throw SerializationException(
                        "Expected non-negative finite number for DimenRef, got: ${echoedJson(element)}"
                    )
                }
                DimenRef.Literal(num)
            }
            is JsonObject -> {
                val type = (element["type"] as? JsonPrimitive)?.content
                if (type != DimenRef.Token.TYPE) {
                    throw SerializationException(
                        "Expected DimenRef object with type '${DimenRef.Token.TYPE}', got: ${echoed(type.toString())}"
                    )
                }
                val tokenPrim = element["value"] as? JsonPrimitive
                if (tokenPrim == null || !tokenPrim.isString || tokenPrim.content.isEmpty()) {
                    throw SerializationException(
                        "Expected non-empty string 'value' in DimenRef object, got: ${echoedJson(element["value"])}"
                    )
                }
                jsonDecoder.json.decodeFromJsonElement(DimenRef.Token.serializer(), element)
            }
            else ->
                throw SerializationException(
                    "Expected number or dimen token object, got: ${echoedJson(element)}"
                )
        }
    }
}

/**
 * Shape reference defining geometry via a design system token or direct geometric primitive.
 *
 * [Recipe] Instantiating shape references
 *
 * ```kotlin
 * val tokenShape = ShapeRef.Token("medium")
 * val roundedShape = ShapeRef.RoundedCorner(all = 12.0)
 * val circleShape = ShapeRef.Circle()
 * val rectShape = ShapeRef.Rectangle()
 * ```
 *
 * [Invariant] [type] discriminator must be one of "shape", "roundedCorner", "circle", or
 * "rectangle".
 */
@Serializable(with = ShapeRefSerializer::class)
sealed interface ShapeRef {
    val type: String

    /**
     * Shape token reference resolving to a design system shape scale entry.
     *
     * [Invariant] [type] is always "shape".
     */
    @Serializable
    data class Token(val value: String, override val type: String = TYPE) : ShapeRef {
        companion object {
            const val TYPE = "shape"
        }
    }

    /**
     * Rounded corner shape with radii specified in dp.
     *
     * [Invariant] Corner radii are in dp and non-negative. Individual corner properties override
     * [all].
     */
    @Serializable
    data class RoundedCorner(
        val all: Double? = null,
        val topStart: Double? = null,
        val topEnd: Double? = null,
        val bottomEnd: Double? = null,
        val bottomStart: Double? = null,
        override val type: String = TYPE,
    ) : ShapeRef {
        init {
            listOfNotNull(all, topStart, topEnd, bottomEnd, bottomStart).forEach {
                require(it.isFinite() && it >= 0.0) {
                    "Corner radius must be non-negative and finite, was $it"
                }
            }
        }

        companion object {
            const val TYPE = "roundedCorner"
        }
    }

    /**
     * Circle shape geometry.
     *
     * [Invariant] [type] is always "circle".
     */
    @Serializable
    data class Circle(override val type: String = TYPE) : ShapeRef {
        companion object {
            const val TYPE = "circle"
        }
    }

    /**
     * Sharp rectangular shape geometry.
     *
     * [Invariant] [type] is always "rectangle".
     */
    @Serializable
    data class Rectangle(override val type: String = TYPE) : ShapeRef {
        companion object {
            const val TYPE = "rectangle"
        }
    }
}

/** Serializer for [ShapeRef] polymorphic hierarchy based on the 'type' discriminator. */
object ShapeRefSerializer : KSerializer<ShapeRef> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("ShapeRef")

    override fun serialize(encoder: Encoder, value: ShapeRef) {
        val jsonEncoder =
            encoder as? JsonEncoder
                ?: throw SerializationException("ShapeRefSerializer only supports JSON encoding")
        val json = jsonEncoder.json
        val elem =
            when (value) {
                is ShapeRef.Token -> json.encodeToJsonElement(ShapeRef.Token.serializer(), value)
                is ShapeRef.RoundedCorner ->
                    json.encodeToJsonElement(ShapeRef.RoundedCorner.serializer(), value)
                is ShapeRef.Circle -> json.encodeToJsonElement(ShapeRef.Circle.serializer(), value)
                is ShapeRef.Rectangle ->
                    json.encodeToJsonElement(ShapeRef.Rectangle.serializer(), value)
            }
        jsonEncoder.encodeJsonElement(elem)
    }

    override fun deserialize(decoder: Decoder): ShapeRef {
        val jsonDecoder =
            decoder as? JsonDecoder
                ?: throw SerializationException("ShapeRefSerializer only supports JSON decoding")
        val element = jsonDecoder.decodeJsonElement()
        if (element !is JsonObject) {
            throw SerializationException(
                "Expected JSON object for ShapeRef, got: ${echoedJson(element)}"
            )
        }
        val type =
            (element["type"] as? JsonPrimitive)?.content
                ?: throw SerializationException(
                    "Missing 'type' property in ShapeRef object: ${echoedJson(element)}"
                )
        val json = jsonDecoder.json
        return when (type) {
            ShapeRef.Token.TYPE -> json.decodeFromJsonElement(ShapeRef.Token.serializer(), element)
            ShapeRef.RoundedCorner.TYPE ->
                json.decodeFromJsonElement(ShapeRef.RoundedCorner.serializer(), element)
            ShapeRef.Circle.TYPE ->
                json.decodeFromJsonElement(ShapeRef.Circle.serializer(), element)
            ShapeRef.Rectangle.TYPE ->
                json.decodeFromJsonElement(ShapeRef.Rectangle.serializer(), element)
            else ->
                throw SerializationException(
                    "Unknown ShapeRef type: '${echoed(type)}' in ${echoedJson(element)}"
                )
        }
    }
}

/**
 * Elevation reference defining shadow depth in dp or via a catalog elevation token.
 *
 * [Recipe] Instantiating elevation references
 *
 * ```kotlin
 * val dpElevation = ElevationRef.Literal(4.0)
 * val tokenElevation = ElevationRef.Token("level2")
 * ```
 *
 * [Invariant] Encodes as a bare number for [Literal] and as a typed object `{"type": "elevation",
 * "value": ...}` for [Token].
 */
@Serializable(with = ElevationRefSerializer::class)
sealed interface ElevationRef {
    /**
     * Literal shadow elevation depth in dp.
     *
     * [Invariant] [value] must be non-negative and finite.
     */
    @Serializable
    data class Literal(val value: Double) : ElevationRef {
        init {
            require(value.isFinite() && value >= 0.0) {
                "ElevationRef literal value must be non-negative and finite, was $value"
            }
        }
    }

    /**
     * Elevation token reference resolving to a catalog shadow level entry.
     *
     * [Invariant] [type] is always "elevation".
     */
    @Serializable
    data class Token(val value: String, val type: String = TYPE) : ElevationRef {
        companion object {
            const val TYPE = "elevation"
        }
    }

    companion object {
        fun dp(value: Number): ElevationRef = Literal(value.toDouble())

        fun token(name: String): ElevationRef = Token(name)
    }
}

/** Serializer for [ElevationRef] supporting raw numeric dp literals and typed token objects. */
object ElevationRefSerializer : KSerializer<ElevationRef> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("ElevationRef")

    override fun serialize(encoder: Encoder, value: ElevationRef) {
        val jsonEncoder =
            encoder as? JsonEncoder
                ?: throw SerializationException(
                    "ElevationRefSerializer only supports JSON encoding"
                )
        when (value) {
            is ElevationRef.Literal -> {
                val num = value.value
                val elem = if (num % 1.0 == 0.0) JsonPrimitive(num.toLong()) else JsonPrimitive(num)
                jsonEncoder.encodeJsonElement(elem)
            }
            is ElevationRef.Token -> {
                jsonEncoder.encodeJsonElement(
                    buildJsonObject {
                        put("type", ElevationRef.Token.TYPE)
                        put("value", value.value)
                    }
                )
            }
        }
    }

    override fun deserialize(decoder: Decoder): ElevationRef {
        val jsonDecoder =
            decoder as? JsonDecoder
                ?: throw SerializationException(
                    "ElevationRefSerializer only supports JSON decoding"
                )
        val element = jsonDecoder.decodeJsonElement()
        return when (element) {
            is JsonPrimitive -> {
                if (element.isString || element.booleanOrNull != null) {
                    throw SerializationException(
                        "Expected numeric literal for ElevationRef, got boolean: ${echoedJson(element)}"
                    )
                }
                val num = element.doubleOrNull
                if (num == null || !num.isFinite() || num < 0.0) {
                    throw SerializationException(
                        "Expected non-negative finite number for ElevationRef, got: ${echoedJson(element)}"
                    )
                }
                ElevationRef.Literal(num)
            }
            is JsonObject -> {
                val type = (element["type"] as? JsonPrimitive)?.content
                if (type != ElevationRef.Token.TYPE) {
                    throw SerializationException(
                        "Expected ElevationRef object with type '${ElevationRef.Token.TYPE}', got: ${echoed(type.toString())}"
                    )
                }
                val tokenPrim = element["value"] as? JsonPrimitive
                if (tokenPrim == null || !tokenPrim.isString || tokenPrim.content.isEmpty()) {
                    throw SerializationException(
                        "Expected non-empty string 'value' in ElevationRef object, got: ${echoedJson(element["value"])}"
                    )
                }
                jsonDecoder.json.decodeFromJsonElement(ElevationRef.Token.serializer(), element)
            }
            else ->
                throw SerializationException(
                    "Expected number or elevation token object, got: ${echoedJson(element)}"
                )
        }
    }
}

/**
 * Brush reference for rendering solid colors, linear/radial/sweep gradients, and visual effects.
 *
 * [Recipe] Instantiating a linear gradient brush
 *
 * ```kotlin
 * val brush = BrushRef.LinearGradient(
 *     colors = listOf(ColorRef(value = "primary"), ColorRef(value = "surface")),
 *     angleDegrees = 90.0
 * )
 * val solidBrush = BrushRef.Solid(color = ColorRef(value = "primary"))
 * ```
 *
 * [Invariant] Gradients require at least 2 colors. Optional [stops] must have `stops.size ==
 * colors.size` with finite values in `0.0..1.0`. Coordinates and angles must be finite.
 */
@Serializable(with = BrushRefSerializer::class)
sealed interface BrushRef {
    val type: String
    val colors: List<ColorRef>
    val stops: List<Double>?

    /**
     * Solid color brush reference.
     *
     * [Invariant] [type] is always "solid".
     */
    @Serializable
    data class Solid(
        val color: ColorRef,
        override val type: String = TYPE,
    ) : BrushRef {
        override val colors: List<ColorRef>
            get() = listOf(color)

        override val stops: List<Double>?
            get() = null

        companion object {
            const val TYPE = "solid"
        }
    }

    /**
     * Linear gradient brush: colors blend from ([startX], [startY]) to ([endX], [endY]);
     * [angleDegrees] applies only when all four coordinates are absent.
     *
     * [Invariant] Same rules as [BrushRef]: at least 2 colors, [stops] size equal to colors, finite
     * values.
     */
    @Serializable
    data class LinearGradient(
        override val colors: List<ColorRef>,
        override val stops: List<Double>? = null,
        val angleDegrees: Double? = null,
        val startX: Double? = null,
        val startY: Double? = null,
        val endX: Double? = null,
        val endY: Double? = null,
        override val type: String = TYPE,
    ) : BrushRef {
        init {
            require(colors.size >= 2) {
                "LinearGradient requires at least 2 colors, got ${colors.size}"
            }
            stops?.let {
                require(it.size == colors.size) {
                    "LinearGradient stops size (${it.size}) must match colors size (${colors.size})"
                }
                it.forEach { stop ->
                    require(stop.isFinite() && stop in 0.0..1.0) {
                        "LinearGradient stop must be a finite number in 0.0..1.0, got $stop"
                    }
                }
            }
            angleDegrees?.let { require(it.isFinite()) { "angleDegrees must be finite, was $it" } }
            startX?.let { require(it.isFinite()) { "startX must be finite, was $it" } }
            startY?.let { require(it.isFinite()) { "startY must be finite, was $it" } }
            endX?.let { require(it.isFinite()) { "endX must be finite, was $it" } }
            endY?.let { require(it.isFinite()) { "endY must be finite, was $it" } }
        }

        companion object {
            const val TYPE = "linearGradient"
        }
    }

    /**
     * Radial gradient brush: colors blend outward from ([centerX], [centerY]) up to [radius]
     * (finite and non-negative).
     *
     * [Invariant] Same rules as [BrushRef]: at least 2 colors, [stops] size equal to colors, finite
     * values.
     */
    @Serializable
    data class RadialGradient(
        override val colors: List<ColorRef>,
        override val stops: List<Double>? = null,
        val radius: Double? = null,
        val centerX: Double? = null,
        val centerY: Double? = null,
        override val type: String = TYPE,
    ) : BrushRef {
        init {
            require(colors.size >= 2) {
                "RadialGradient requires at least 2 colors, got ${colors.size}"
            }
            radius?.let {
                require(it.isFinite() && it >= 0.0) {
                    "RadialGradient radius must be non-negative and finite, got $it"
                }
            }
            stops?.let {
                require(it.size == colors.size) {
                    "RadialGradient stops size (${it.size}) must match colors size (${colors.size})"
                }
                it.forEach { stop ->
                    require(stop.isFinite() && stop in 0.0..1.0) {
                        "RadialGradient stop must be a finite number in 0.0..1.0, got $stop"
                    }
                }
            }
            centerX?.let { require(it.isFinite()) { "centerX must be finite, was $it" } }
            centerY?.let { require(it.isFinite()) { "centerY must be finite, was $it" } }
        }

        companion object {
            const val TYPE = "radialGradient"
        }
    }

    /**
     * Sweep (angular) gradient brush: colors blend around ([centerX], [centerY]).
     *
     * [Invariant] Same rules as [BrushRef]: at least 2 colors, [stops] size equal to colors, finite
     * values.
     */
    @Serializable
    data class SweepGradient(
        override val colors: List<ColorRef>,
        override val stops: List<Double>? = null,
        val centerX: Double? = null,
        val centerY: Double? = null,
        override val type: String = TYPE,
    ) : BrushRef {
        init {
            require(colors.size >= 2) {
                "SweepGradient requires at least 2 colors, got ${colors.size}"
            }
            stops?.let {
                require(it.size == colors.size) {
                    "SweepGradient stops size (${it.size}) must match colors size (${colors.size})"
                }
                it.forEach { stop ->
                    require(stop.isFinite() && stop in 0.0..1.0) {
                        "SweepGradient stop must be a finite number in 0.0..1.0, got $stop"
                    }
                }
            }
            centerX?.let { require(it.isFinite()) { "centerX must be finite, was $it" } }
            centerY?.let { require(it.isFinite()) { "centerY must be finite, was $it" } }
        }

        companion object {
            const val TYPE = "sweepGradient"
        }
    }
}

/** Serializer for [BrushRef] polymorphic hierarchy based on the 'type' discriminator. */
object BrushRefSerializer : KSerializer<BrushRef> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("BrushRef")

    override fun serialize(encoder: Encoder, value: BrushRef) {
        val jsonEncoder =
            encoder as? JsonEncoder
                ?: throw SerializationException("BrushRefSerializer only supports JSON encoding")
        val json = jsonEncoder.json
        val elem =
            when (value) {
                is BrushRef.Solid -> json.encodeToJsonElement(BrushRef.Solid.serializer(), value)
                is BrushRef.LinearGradient ->
                    json.encodeToJsonElement(BrushRef.LinearGradient.serializer(), value)
                is BrushRef.RadialGradient ->
                    json.encodeToJsonElement(BrushRef.RadialGradient.serializer(), value)
                is BrushRef.SweepGradient ->
                    json.encodeToJsonElement(BrushRef.SweepGradient.serializer(), value)
            }
        jsonEncoder.encodeJsonElement(elem)
    }

    override fun deserialize(decoder: Decoder): BrushRef {
        val jsonDecoder =
            decoder as? JsonDecoder
                ?: throw SerializationException("BrushRefSerializer only supports JSON decoding")
        val element = jsonDecoder.decodeJsonElement()
        if (element !is JsonObject) {
            throw SerializationException(
                "Expected JSON object for BrushRef, got: ${echoedJson(element)}"
            )
        }
        val type =
            (element["type"] as? JsonPrimitive)?.content
                ?: throw SerializationException(
                    "Missing 'type' property in BrushRef object: ${echoedJson(element)}"
                )
        val json = jsonDecoder.json
        return when (type) {
            BrushRef.Solid.TYPE -> json.decodeFromJsonElement(BrushRef.Solid.serializer(), element)
            BrushRef.LinearGradient.TYPE ->
                json.decodeFromJsonElement(BrushRef.LinearGradient.serializer(), element)
            BrushRef.RadialGradient.TYPE ->
                json.decodeFromJsonElement(BrushRef.RadialGradient.serializer(), element)
            BrushRef.SweepGradient.TYPE ->
                json.decodeFromJsonElement(BrushRef.SweepGradient.serializer(), element)
            else ->
                throw SerializationException(
                    "Unknown BrushRef type: '${echoed(type)}' in ${echoedJson(element)}"
                )
        }
    }
}

/**
 * Typography override model allowing fine-grained text styling adjustments over an optional base
 * token.
 *
 * [Recipe] Instantiating text style override
 *
 * ```kotlin
 * val override = TextStyleOverride(
 *     base = TypographyRef(value = "title"),
 *     color = ColorRef(value = "primary"),
 *     fontSize = 18.0,
 *     fontWeight = 700,
 *     fontFamily = "brandSans",
 *     maxLines = 2
 * )
 * ```
 *
 * [Invariant] fontSize, lineHeight, and letterSpacing are in sp. [fontWeight] must be in
 * `100..900`, [fontSize] > 0.0, [lineHeight] > 0.0, and [maxLines] >= 1.
 */
@Serializable
data class TextStyleOverride(
    val base: TypographyRef? = null,
    val color: ColorRef? = null,
    val fontSize: Double? = null,
    val fontWeight: Int? = null,
    val lineHeight: Double? = null,
    val letterSpacing: Double? = null,
    val fontFamily: String? = null,
    val textAlign: String? = null,
    val textDecoration: String? = null,
    val maxLines: Int? = null,
    val overflow: String? = null,
) {
    init {
        fontSize?.let {
            require(it.isFinite() && it > 0.0) {
                "fontSize must be strictly positive and finite, was $it"
            }
        }
        lineHeight?.let {
            require(it.isFinite() && it > 0.0) {
                "lineHeight must be strictly positive and finite, was $it"
            }
        }
        letterSpacing?.let { require(it.isFinite()) { "letterSpacing must be finite, was $it" } }
        fontWeight?.let { require(it in 100..900) { "fontWeight must be in 100..900, was $it" } }
        maxLines?.let { require(it >= 1) { "maxLines must be at least 1, was $it" } }
    }
}
