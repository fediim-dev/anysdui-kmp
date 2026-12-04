package dev.fediim.anysdui.validation

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/**
 * A colour carried by [ModifierOp.Background] and [ModifierOp.Border], in the two forms the catalog
 * admits.
 *
 * [Invariant] A hex literal is parsed during decoding, so [Literal] always holds a usable colour.
 * [Invariant] A named token is *not* resolved during decoding — resolution reads the active theme
 * and is therefore `@Composable`, which cannot run inside a pure decoder.
 */
sealed interface ColorSpec {

    /**
     * A colour already parsed from a `#RRGGBB` or `#AARRGGBB` literal, with optional alpha
     * multiplier applied.
     *
     * [argb] is an sRGB colour as `0xAARRGGBB`, alpha not premultiplied. A renderer reads it as a
     * Compose colour through the `color` extension in `anysdui-runtime`.
     */
    data class Literal(val argb: Int) : ColorSpec

    /**
     * A theme token to be resolved in composition, such as `primary`, with optional alpha
     * multiplier.
     */
    data class Token(val token: String, val alpha: Float? = null) : ColorSpec
}

/**
 * Geometric shape specification for border, clip, shadow, and background modifiers.
 *
 * [Invariant] Literal radii are non-negative dp values. Token references resolve at composition
 * time.
 */
sealed interface ShapeSpec {

    /**
     * Corner radii in dp. When [all] is set it is the radius of every corner and the four explicit
     * corners are ignored.
     */
    data class RoundedCorner(
        val all: Float? = null,
        val topStart: Float? = null,
        val topEnd: Float? = null,
        val bottomEnd: Float? = null,
        val bottomStart: Float? = null,
    ) : ShapeSpec

    /** Circle shape bounding the composable geometry. */
    data object Circle : ShapeSpec

    /** Sharp rectangular shape geometry. */
    data object Rectangle : ShapeSpec

    /**
     * A theme shape token (e.g. "small", "medium", "large") resolved via
     * [ResourceResolver.resolveShape].
     */
    data class Token(val token: String) : ShapeSpec
}

/**
 * Shadow elevation depth specification in dp or design token.
 *
 * [Invariant] Literal elevation is non-negative dp. Token references resolve via
 * [ResourceResolver.resolveElevation].
 */
sealed interface ElevationSpec {

    /** Literal elevation depth in dp. */
    data class Literal(val value: Float) : ElevationSpec

    /**
     * A theme elevation token (e.g. "level1", "level2") resolved via
     * [ResourceResolver.resolveElevation].
     */
    data class Token(val token: String) : ElevationSpec
}

/**
 * Brush specification for solid colors, gradients, mesh gradients, built-in shader presets and
 * custom shader source ([CustomShader]).
 *
 * [Invariant] Gradient color stops, when present, must match colors count and have values in
 * `0.0..1.0`.
 */
sealed interface BrushSpec {

    /** Single solid color brush. */
    data class Solid(val color: ColorSpec) : BrushSpec

    /** Linear gradient brush with angle or explicit start/end points. */
    data class LinearGradient(
        val colors: List<ColorSpec>,
        val stops: List<Float>? = null,
        val angleDegrees: Float? = null,
        val startX: Float? = null,
        val startY: Float? = null,
        val endX: Float? = null,
        val endY: Float? = null,
    ) : BrushSpec

    /**
     * Radial gradient brush with center coordinates and radius in 0.0..1.0 relative coordinates.
     */
    data class RadialGradient(
        val colors: List<ColorSpec>,
        val stops: List<Float>? = null,
        val radius: Float? = null,
        val centerX: Float? = null,
        val centerY: Float? = null,
    ) : BrushSpec

    /** Sweep angular gradient brush with center coordinates. */
    data class SweepGradient(
        val colors: List<ColorSpec>,
        val stops: List<Float>? = null,
        val centerX: Float? = null,
        val centerY: Float? = null,
    ) : BrushSpec

    /**
     * Built-in runtime-shader brush named by [preset] (see [ShaderPresets]).
     *
     * [uniforms] are in each uniform's own unit (fractions, degrees or counts) and a missing one
     * takes its default. [speed] multiplies seconds of frame time; 0 draws a static frame.
     * [Invariant] When the platform cannot run the shader, the brush draws [fallback] as a solid
     * color, else a linear gradient of [colors], and reports one diagnostic.
     */
    data class Shader(
        val preset: String,
        val colors: List<ColorSpec>,
        val uniforms: Map<String, Float> = emptyMap(),
        val speed: Float = 0f,
        val fallback: ColorSpec? = null,
    ) : BrushSpec

    /**
     * Brush drawn by agent-supplied SkSL/AGSL [source] (`half4 main(float2 p)`) with
     * [floatUniforms] (one float each) and [colorUniforms] (premultiplied `half4` each).
     *
     * [Invariant] [fallback] is a [Solid] or a linear, radial or sweep gradient. The source runs
     * only when the host opts in and it fits the caps and compiles; otherwise the brush draws
     * [fallback] and reports one diagnostic. The decoder does not cut the caps; the renderer
     * refuses an over-cap shader.
     */
    data class CustomShader(
        val source: String,
        val fallback: BrushSpec,
        val floatUniforms: Map<String, Float> = emptyMap(),
        val colorUniforms: Map<String, ColorSpec> = emptyMap(),
    ) : BrushSpec

    /**
     * Mesh gradient of [rows] by [columns] patches, so `(rows + 1) * (columns + 1)` vertices.
     *
     * [colors] holds one color per vertex, row-major. [positions], when given, holds one `(x, y)`
     * per vertex in the same order, in `0.0..1.0` of the box; when omitted the vertices lie on an
     * even grid. [Invariant] A coordinate that is not finite means that vertex's even-grid
     * position. A color that does not resolve is transparent at its own vertex. [bicubic] smooths
     * the mixing between vertices.
     */
    data class MeshGradient(
        val rows: Int,
        val columns: Int,
        val colors: List<ColorSpec>,
        val positions: List<Pair<Float, Float>>? = null,
        val bicubic: Boolean = false,
    ) : BrushSpec
}

/**
 * Border specification carrying stroke width in dp and optional color or brush styling.
 *
 * [Invariant] width is non-negative dp. Requires at least one of [color] or [brush] to be non-null.
 */
data class BorderSpec(
    val width: Float,
    val color: ColorSpec? = null,
    val brush: BrushSpec? = null,
)

/**
 * Dimension specification in dp literal or design token string.
 *
 * [Invariant] Literal values are non-negative dp. Tokens resolve via
 * [ResourceResolver.resolveDimen].
 */
sealed interface DimenSpec {
    /** Dimension literal in dp. */
    data class Literal(val value: Float) : DimenSpec

    /** Theme dimension token (e.g. "xs", "sm", "md", "lg", "xl", "xxl"). */
    data class Token(val token: String) : DimenSpec
}

/**
 * Text style specification carrying an optional base typography token and font/styling overrides.
 *
 * [Invariant] [fontSize], [lineHeight], and [letterSpacing] are in sp. [fontWeight] is in 100..900.
 */
data class TextStyleSpec(
    val base: String? = null,
    val color: ColorSpec? = null,
    val fontSize: Float? = null,
    val fontWeight: Int? = null,
    val lineHeight: Float? = null,
    val letterSpacing: Float? = null,
    val fontFamily: String? = null,
    val textAlign: String? = null,
    val textDecoration: String? = null,
)

/**
 * One decoded entry of a `ModifierOps` array, mirroring the ops the renderer applies.
 *
 * [Invariant] Order is significant and preserved: the array is a Compose modifier chain, so
 * `background` before `padding` differs from the reverse. [Invariant] Every fallible check — op
 * shape, field types, hex format — has already run by the time an instance exists. Applying these
 * ops cannot fail on malformed input.
 *
 * [Recipe] Decode before composing, then apply inside it
 *
 * ```kotlin
 * val ops = decodeModifierOps(node["modifier"]).getOrElse { return scope.RenderErrorComponent(node, it) }
 * Box(modifier = scope.modifier(node, ops))
 * ```
 */
sealed interface ModifierOp {

    /** Insets. `all` wins over `horizontal`/`vertical`, which win over the per-side values. */
    data class Padding(
        val all: Float? = null,
        val horizontal: Float? = null,
        val vertical: Float? = null,
        val top: Float? = null,
        val bottom: Float? = null,
        val start: Float? = null,
        val end: Float? = null,
    ) : ModifierOp

    /**
     * Constrains maximum width to a fraction of incoming width measurement in range 0.0..1.0,
     * defaulting to 1.0.
     */
    open class FillMaxWidth(val fraction: Float = 1f) : ModifierOp {
        override fun equals(other: Any?): Boolean =
            other is FillMaxWidth && fraction == other.fraction

        override fun hashCode(): Int = fraction.hashCode()

        override fun toString(): String = "FillMaxWidth(fraction=$fraction)"

        companion object : FillMaxWidth(1f) {
            operator fun invoke(fraction: Float = 1f): FillMaxWidth =
                if (fraction == 1f) this else FillMaxWidth(fraction)
        }
    }

    /**
     * Constrains maximum height to a fraction of incoming height measurement in range 0.0..1.0,
     * defaulting to 1.0.
     */
    open class FillMaxHeight(val fraction: Float = 1f) : ModifierOp {
        override fun equals(other: Any?): Boolean =
            other is FillMaxHeight && fraction == other.fraction

        override fun hashCode(): Int = fraction.hashCode()

        override fun toString(): String = "FillMaxHeight(fraction=$fraction)"

        companion object : FillMaxHeight(1f) {
            operator fun invoke(fraction: Float = 1f): FillMaxHeight =
                if (fraction == 1f) this else FillMaxHeight(fraction)
        }
    }

    /**
     * Constrains maximum width and height to fractions of incoming measurements in range 0.0..1.0,
     * defaulting to 1.0.
     */
    open class FillMaxSize(val fraction: Float = 1f) : ModifierOp {
        override fun equals(other: Any?): Boolean =
            other is FillMaxSize && fraction == other.fraction

        override fun hashCode(): Int = fraction.hashCode()

        override fun toString(): String = "FillMaxSize(fraction=$fraction)"

        companion object : FillMaxSize(1f) {
            operator fun invoke(fraction: Float = 1f): FillMaxSize =
                if (fraction == 1f) this else FillMaxSize(fraction)
        }
    }

    /** Fixed dimensions in dp. A null side is left unconstrained. */
    data class Size(val width: Float? = null, val height: Float? = null) : ModifierOp

    /** Minimum and maximum dimension bounds in dp. */
    data class SizeIn(
        val minWidth: Float? = null,
        val maxWidth: Float? = null,
        val minHeight: Float? = null,
        val maxHeight: Float? = null,
    ) : ModifierOp

    /**
     * Positions content within incoming width bounds, allowing natural measurement when unbounded
     * is false.
     */
    data class WrapContentWidth(
        val align: String? = null,
        val unbounded: Boolean = false,
    ) : ModifierOp

    /**
     * Positions content within incoming height bounds, allowing natural measurement when unbounded
     * is false.
     */
    data class WrapContentHeight(
        val align: String? = null,
        val unbounded: Boolean = false,
    ) : ModifierOp

    /**
     * Positions content within incoming dimension bounds, allowing natural measurement when
     * unbounded is false.
     */
    data class WrapContentSize(
        val align: String? = null,
        val unbounded: Boolean = false,
    ) : ModifierOp

    /** Constrains aspect ratio (width / height). */
    data class AspectRatio(
        val ratio: Float,
        val matchHeightConstraintsFirst: Boolean = false,
    ) : ModifierOp

    /** Offsets layout position in dp without affecting neighboring measurements. */
    data class Offset(val x: Float = 0f, val y: Float = 0f) : ModifierOp

    /** Rotates content in degrees clockwise. */
    data class Rotate(val degrees: Float) : ModifierOp

    /** Scales horizontal and vertical dimensions by multiplier factors. */
    data class Scale(val scaleX: Float = 1f, val scaleY: Float = 1f) : ModifierOp

    /** Draws content with reordered stacking layer elevation. */
    data class ZIndex(val z: Float) : ModifierOp

    /** Modulates content opacity in range 0.0..1.0. */
    data class Alpha(val alpha: Float) : ModifierOp

    /** Identifies component in UI test tree. */
    data class TestTag(val tag: String) : ModifierOp

    /**
     * Draws a colored or brushed border with optional shape clipping.
     *
     * [Invariant] width is in dp. Requires at least one of [color] or [brush] to be non-null.
     */
    data class Border(
        val width: Float,
        val color: ColorSpec? = null,
        val brush: BrushSpec? = null,
        val shape: ShapeSpec? = null,
    ) : ModifierOp

    /** Clips composable content to geometric shape. */
    data class Clip(val shape: ShapeSpec) : ModifierOp

    /** Draws drop shadow with elevation, ambient, and spot lighting colors. */
    data class Shadow(
        val elevation: ElevationSpec,
        val shape: ShapeSpec? = null,
        val clip: Boolean = false,
        val ambientColor: ColorSpec? = null,
        val spotColor: ColorSpec? = null,
    ) : ModifierOp

    /**
     * Paints background color or brush with optional shape clipping.
     *
     * [Invariant] Requires at least one of [color] or [brush] to be non-null.
     */
    data class Background(
        val color: ColorSpec? = null,
        val brush: BrushSpec? = null,
        val shape: ShapeSpec? = null,
    ) : ModifierOp {
        constructor(color: ColorSpec) : this(color = color, brush = null, shape = null)
    }

    /**
     * Carries the raw A2UI `Action`, interaction enablement, semantics role, and indication
     * styling.
     *
     * [Invariant] Setting indication to "none" disables visual ripple/indication. Role accepts
     * standard accessibility role names.
     */
    data class Clickable(
        val action: JsonObject?,
        val enabled: Boolean = true,
        val role: String? = null,
        val indication: String? = null,
    ) : ModifierOp {
        constructor(
            action: JsonObject?
        ) : this(action = action, enabled = true, role = null, indication = null)
    }

    /** Proportionally sizes content within parent Row or Column layout, with optional fill flag. */
    data class Weight(val weight: Float, val fill: Boolean) : ModifierOp

    /** Applies only inside a `ColumnScope`; ignored with a diagnostic elsewhere. */
    data class AlignHorizontally(val alignment: String) : ModifierOp

    /** Applies only inside a `RowScope`; ignored with a diagnostic elsewhere. */
    data class AlignVertically(val alignment: String) : ModifierOp

    /** Applies only inside a `BoxScope`; ignored with a diagnostic elsewhere. */
    data class Align(val alignment: String) : ModifierOp

    /**
     * Applies one graphics layer: 2D and 3D transforms, opacity, a shadow and a compositing
     * strategy, in a single op.
     *
     * [Invariant] Rotations are in degrees, and [rotationZ] is clockwise like [Rotate]. [Invariant]
     * [translationX], [translationY] and [shadowElevation] are in dp. The origin is a fraction of
     * the content size, `0.5` being the centre. [cameraDistance] is in Compose's graphicsLayer unit
     * and drawn at Compose's default when not above zero. [alpha] is drawn clamped to 0.0..1.0, and
     * STRICT validation accepts only that range. [Invariant] A null shadow colour means the
     * platform default shadow colour, and a null [shape] means a rectangle. [compositingStrategy]
     * is one of `auto`, `offscreen` or `modulateAlpha`; any other name reads as `auto`. [Invariant]
     * The defaults leave the content unchanged.
     */
    data class GraphicsLayer(
        val scaleX: Float = 1f,
        val scaleY: Float = 1f,
        val rotationX: Float = 0f,
        val rotationY: Float = 0f,
        val rotationZ: Float = 0f,
        val translationX: Float = 0f,
        val translationY: Float = 0f,
        val alpha: Float = 1f,
        val shadowElevation: ElevationSpec = ElevationSpec.Literal(0f),
        val ambientShadowColor: ColorSpec? = null,
        val spotShadowColor: ColorSpec? = null,
        val cameraDistance: Float = 8f,
        val transformOriginX: Float = 0.5f,
        val transformOriginY: Float = 0.5f,
        val shape: ShapeSpec? = null,
        val clip: Boolean = false,
        val compositingStrategy: String = "auto",
    ) : ModifierOp

    /**
     * An op this renderer does not implement, retained so decoding stays forward-compatible.
     *
     * [Invariant] Non-fatal by design: a payload naming an op a newer catalog defines still renders
     * on an older client. Rejecting unknown ops is STRICT validation's job at ingress, where the
     * offending index can be reported, not the renderer's.
     */
    data class Unknown(val type: String?) : ModifierOp
}

/**
 * Decodes a `ModifierOps` value into ops that can be applied without failing.
 *
 * Accepts the array form and the single-object shorthand. A structural defect — an op that is not
 * an object, or an op missing required fields — is a failure, so the caller can render an error
 * component in place. An *unrecognised* op type is not: it decodes to [ModifierOp.Unknown] and is
 * reported.
 *
 * [Invariant] Never throws. Every failure is carried in the returned [Result], so this stays safe
 * to call from inside a `runCatching` decode step or directly. [Invariant] No decoded op holds an
 * infinite float: a number that is not finite as a 32-bit float (`1e39`) is read as a missing one,
 * on every target, and an `aspectRatio` whose ratio is not above zero is a failure. [Invariant]
 * Decodes at most [CatalogValidator.MAX_MODIFIER_OPS] + 1 ops of an array: a longer one still shows
 * its caller that it is over the cap, and an op past those is not read, so a malformed one there is
 * no failure.
 */
fun decodeModifierOps(element: JsonElement?): Result<List<ModifierOp>> = runCatching {
    val ops =
        when (element) {
            null -> return@runCatching emptyList()
            is JsonArray -> element.take(CatalogValidator.MAX_MODIFIER_OPS + 1)
            is JsonObject -> listOf(element)
            else -> return@runCatching emptyList()
        }

    ops.map { opElement ->
        val op =
            opElement as? JsonObject
                ?: throw SduiDecodeException(
                    "modifier",
                    "expected an object in the modifier ops array",
                )
        decodeOp(op)
    }
}

/**
 * Decodes the `ModifierOps` value stored at [prop] on [node].
 *
 * [Invariant] Keeps `kotlinx.serialization` off the caller's compile classpath, which is why
 * generated renderers use this overload rather than the [JsonElement] one — their modules depend on
 * `anysdui-runtime` without inheriting its serialization dependency.
 */
fun decodeModifierOps(node: ComponentNode, prop: String): Result<List<ModifierOp>> =
    decodeModifierOps(node[prop])

private fun decodeOp(op: JsonObject): ModifierOp {
    return when (val type = (op["type"] as? JsonPrimitive)?.content) {
        "padding" ->
            ModifierOp.Padding(
                all = op.float("all"),
                horizontal = op.float("horizontal"),
                vertical = op.float("vertical"),
                top = op.float("top"),
                bottom = op.float("bottom"),
                start = op.float("start"),
                end = op.float("end"),
            )
        "fillMaxWidth" -> ModifierOp.FillMaxWidth(op.float("fraction") ?: 1f)
        "fillMaxHeight" -> ModifierOp.FillMaxHeight(op.float("fraction") ?: 1f)
        "fillMaxSize" -> ModifierOp.FillMaxSize(op.float("fraction") ?: 1f)
        "size" -> ModifierOp.Size(width = op.float("width"), height = op.float("height"))
        "sizeIn" ->
            ModifierOp.SizeIn(
                minWidth = op.float("minWidth"),
                maxWidth = op.float("maxWidth"),
                minHeight = op.float("minHeight"),
                maxHeight = op.float("maxHeight"),
            )
        "wrapContentWidth" ->
            ModifierOp.WrapContentWidth(
                align = op.string("align"),
                unbounded = (op["unbounded"] as? JsonPrimitive)?.booleanOrNull ?: false,
            )
        "wrapContentHeight" ->
            ModifierOp.WrapContentHeight(
                align = op.string("align"),
                unbounded = (op["unbounded"] as? JsonPrimitive)?.booleanOrNull ?: false,
            )
        "wrapContentSize" ->
            ModifierOp.WrapContentSize(
                align = op.string("align"),
                unbounded = (op["unbounded"] as? JsonPrimitive)?.booleanOrNull ?: false,
            )
        "aspectRatio" ->
            ModifierOp.AspectRatio(
                // Compose's aspectRatio() throws on a ratio that is not above zero (#1067).
                ratio =
                    op.float("ratio")?.takeIf { narrowToFloat32(it) > 0f }
                        ?: throw SduiDecodeException(
                            "aspectRatio",
                            "missing 'ratio', or one that is not a finite number above zero",
                        ),
                matchHeightConstraintsFirst =
                    (op["matchHeightConstraintsFirst"] as? JsonPrimitive)?.booleanOrNull ?: false,
            )
        "offset" ->
            ModifierOp.Offset(
                x = op.float("x") ?: 0f,
                y = op.float("y") ?: 0f,
            )
        "rotate" ->
            ModifierOp.Rotate(
                degrees =
                    op.float("degrees") ?: throw SduiDecodeException("rotate", "missing 'degrees'")
            )
        "scale" -> {
            val s = op.float("scale")
            ModifierOp.Scale(
                scaleX = op.float("scaleX") ?: s ?: 1f,
                scaleY = op.float("scaleY") ?: s ?: 1f,
            )
        }
        "zIndex" ->
            ModifierOp.ZIndex(
                z = op.float("z") ?: throw SduiDecodeException("zIndex", "missing 'z'")
            )
        "alpha" ->
            ModifierOp.Alpha(
                alpha = op.float("alpha") ?: throw SduiDecodeException("alpha", "missing 'alpha'")
            )
        "testTag" ->
            ModifierOp.TestTag(
                tag = op.string("tag") ?: throw SduiDecodeException("testTag", "missing 'tag'")
            )
        "border" -> {
            val width = op.float("width") ?: throw SduiDecodeException("border", "missing 'width'")
            val color = op["color"]?.let { decodeColorSpec(it) }
            val brush = op["brush"]?.let { decodeBrushSpec(it) }
            val shape = op["shape"]?.let { decodeShapeSpec(it) }
            if (color == null && brush == null) {
                throw SduiDecodeException("border", "border requires 'color' or 'brush'")
            }
            ModifierOp.Border(width = width, color = color, brush = brush, shape = shape)
        }
        "clip" -> {
            val shapeElem = op["shape"] ?: throw SduiDecodeException("clip", "missing 'shape'")
            ModifierOp.Clip(decodeShapeSpec(shapeElem))
        }
        "shadow" -> {
            val elevationElem =
                op["elevation"] ?: throw SduiDecodeException("shadow", "missing 'elevation'")
            val elevation = decodeElevationSpec(elevationElem)
            val shape = op["shape"]?.let { decodeShapeSpec(it) }
            val clip = (op["clip"] as? JsonPrimitive)?.booleanOrNull ?: false
            val ambientColor = op["ambientColor"]?.let { decodeColorSpec(it) }
            val spotColor = op["spotColor"]?.let { decodeColorSpec(it) }
            ModifierOp.Shadow(
                elevation = elevation,
                shape = shape,
                clip = clip,
                ambientColor = ambientColor,
                spotColor = spotColor,
            )
        }
        "background" -> {
            val color = op["color"]?.let { decodeColorSpec(it) }
            val brush = op["brush"]?.let { decodeBrushSpec(it) }
            val shape = op["shape"]?.let { decodeShapeSpec(it) }
            if (color == null && brush == null) {
                throw SduiDecodeException(
                    "background",
                    "background modifier requires 'color' or 'brush'",
                )
            }
            ModifierOp.Background(color = color, brush = brush, shape = shape)
        }
        "clickable" ->
            ModifierOp.Clickable(
                action = op["action"] as? JsonObject,
                enabled = (op["enabled"] as? JsonPrimitive)?.booleanOrNull ?: true,
                role = op.string("role"),
                indication = op.string("indication"),
            )
        "weight" ->
            ModifierOp.Weight(
                weight = op.float("weight") ?: 1f,
                fill = (op["fill"] as? JsonPrimitive)?.booleanOrNull ?: true,
            )
        "alignHorizontally" -> ModifierOp.AlignHorizontally(op.string("alignment").orEmpty())
        "alignVertically" -> ModifierOp.AlignVertically(op.string("alignment").orEmpty())
        "align" -> ModifierOp.Align(op.string("alignment").orEmpty())
        "graphicsLayer" -> decodeGraphicsLayer(op)
        else -> ModifierOp.Unknown(type)
    }
}

/**
 * Decodes color specifications from reference objects or hex/token string primitives.
 *
 * [Invariant] Literal hex values are parsed into an ARGB value, with any `alpha` applied; tokens
 * remain unresolved. [Invariant] An `alpha` that is not written as a JSON number (`"+0.5"`, `".5"`,
 * `0.5f`), quoted or not, is read as absent on every target. Throws [SduiDecodeException] on
 * malformed hex literals or missing values.
 */
fun decodeColorSpec(colorElement: JsonElement?): ColorSpec {
    val (token, alpha) =
        when (colorElement) {
            is JsonObject -> {
                val v = (colorElement["value"] as? JsonPrimitive)?.content
                val a = (colorElement["alpha"] as? JsonPrimitive)?.decimalOrNull()?.toFloat()
                Pair(v, a)
            }
            is JsonPrimitive -> Pair(colorElement.content, null)
            else -> Pair(null, null)
        }

    val tokenStr = token ?: throw SduiDecodeException("color", "missing a usable 'color' value")
    if (!tokenStr.startsWith("#")) return ColorSpec.Token(tokenStr, alpha)

    val parsed =
        parseHexArgbOrNull(tokenStr)
            ?: throw SduiDecodeException("color", tokenStr, "#RRGGBB or #AARRGGBB")
    return ColorSpec.Literal(if (alpha != null) scaledAlpha(parsed, alpha) else parsed)
}

/**
 * [argb] with its alpha multiplied by [factor], red, green and blue kept.
 *
 * [Invariant] The alpha byte is what Compose gives for `color.copy(alpha = color.alpha * factor)`
 * on an sRGB colour on the same target: the product is clamped to 0..1 and rounded half up to a
 * byte, so no factor throws (`ColorAlphaParityTest`). [Invariant] Not the same byte on every
 * target: the product is not narrowed to a 32-bit float, so on Kotlin/JS, where a Float is a JS
 * number, 264 of 256,256 in-range results differed by one from the 32-bit result (measured). Parity
 * with Compose on the target is the contract.
 */
@AnysduiInternalApi
fun scaledAlpha(argb: Int, factor: Float): Int {
    val alpha = (((argb ushr 24) / 255f * factor).coerceIn(0f, 1f) * 255f + 0.5f).toInt()
    return (alpha shl 24) or (argb and 0x00FFFFFF)
}

/**
 * Decodes geometric shape specifications from token objects, primitives, or rounded-corner
 * definitions.
 *
 * Throws [SduiDecodeException] on missing required fields or unknown shape types.
 */
fun decodeShapeSpec(shapeElement: JsonElement?): ShapeSpec {
    return when (shapeElement) {
        is JsonObject -> {
            val type = (shapeElement["type"] as? JsonPrimitive)?.content
            when (type) {
                "circle" -> ShapeSpec.Circle
                "rectangle" -> ShapeSpec.Rectangle
                "shape" -> {
                    val token =
                        (shapeElement["value"] as? JsonPrimitive)?.content
                            ?: throw SduiDecodeException(
                                "shape",
                                "shape token object missing 'value'",
                            )
                    ShapeSpec.Token(token)
                }
                "roundedCorner" ->
                    ShapeSpec.RoundedCorner(
                        all = shapeElement.float("all"),
                        topStart = shapeElement.float("topStart"),
                        topEnd = shapeElement.float("topEnd"),
                        bottomEnd = shapeElement.float("bottomEnd"),
                        bottomStart = shapeElement.float("bottomStart"),
                    )
                else -> throw SduiDecodeException("shape", "unknown shape type '$type'")
            }
        }
        is JsonPrimitive -> {
            when (shapeElement.content) {
                "circle" -> ShapeSpec.Circle
                "rectangle" -> ShapeSpec.Rectangle
                else -> ShapeSpec.Token(shapeElement.content)
            }
        }
        else -> throw SduiDecodeException("shape", "expected object or string for shape")
    }
}

/**
 * Decodes shadow elevation specifications from numeric dp literals or typed token objects.
 *
 * [Invariant] A [ElevationSpec.Literal] is finite: a number that is not finite as a 32-bit float
 * (`1e39`) is read as a token of that text, which no theme declares, so it resolves to the
 * fallback. Throws [SduiDecodeException] on missing required fields or unexpected types.
 */
fun decodeElevationSpec(elevationElement: JsonElement?): ElevationSpec {
    return when (elevationElement) {
        is JsonPrimitive -> {
            val num = elevationElement.float32OrNull()
            if (num != null) {
                ElevationSpec.Literal(num)
            } else {
                ElevationSpec.Token(elevationElement.content)
            }
        }
        is JsonObject -> {
            val type = (elevationElement["type"] as? JsonPrimitive)?.content
            if (type == "elevation") {
                val token =
                    (elevationElement["value"] as? JsonPrimitive)?.content
                        ?: throw SduiDecodeException(
                            "elevation",
                            "elevation token object missing 'value'",
                        )
                ElevationSpec.Token(token)
            } else {
                throw SduiDecodeException("elevation", "expected type 'elevation', got '$type'")
            }
        }
        else -> throw SduiDecodeException("elevation", "expected number or elevation token object")
    }
}

/**
 * Decodes brush specifications for solid colors, linear, radial, and sweep gradients, mesh
 * gradients, shader presets and custom shader source.
 *
 * [Invariant] No coordinate, radius or stop is infinite: one that is not finite as a 32-bit float
 * is read as absent, and such a stop is left out, so `stops` can be shorter than `colors`. Throws
 * [SduiDecodeException] on missing required fields, non-object input, or unknown brush types.
 */
fun decodeBrushSpec(brushElement: JsonElement?): BrushSpec {
    val obj =
        brushElement as? JsonObject
            ?: throw SduiDecodeException("brush", "expected object for brush")
    val type =
        (obj["type"] as? JsonPrimitive)?.content
            ?: throw SduiDecodeException("brush", "missing 'type' in brush")

    return when (type) {
        "solid" -> {
            val colorElem =
                obj["color"] ?: throw SduiDecodeException("brush", "solid brush missing 'color'")
            BrushSpec.Solid(decodeColorSpec(colorElem))
        }
        "linearGradient" -> {
            val colorsArray =
                obj["colors"] as? JsonArray
                    ?: throw SduiDecodeException("brush", "linearGradient missing 'colors' array")
            val colors = colorsArray.map { decodeColorSpec(it) }
            val stops =
                (obj["stops"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.float32OrNull() }
            BrushSpec.LinearGradient(
                colors = colors,
                stops = stops,
                angleDegrees = obj.float("angleDegrees"),
                startX = obj.float("startX"),
                startY = obj.float("startY"),
                endX = obj.float("endX"),
                endY = obj.float("endY"),
            )
        }
        "radialGradient" -> decodeRadialGradientBrush(obj)
        "sweepGradient" -> decodeSweepGradientBrush(obj)
        "shader" -> decodeShaderBrush(obj)
        "meshGradient" -> decodeMeshGradientBrush(obj)
        else -> throw SduiDecodeException("brush", "unknown brush type '$type'")
    }
}

/**
 * Decodes dimension specifications from a numeric dp literal or typed token object
 * `{"type":"dimen","value":…}`.
 *
 * [Invariant] A [DimenSpec.Literal] is finite: a number that is not finite as a 32-bit float
 * (`1e39`) is read as a token of that text, which no theme declares, so it resolves to the
 * fallback. Throws [SduiDecodeException] on malformed dimension input.
 */
fun decodeDimenSpec(dimenElement: JsonElement?): DimenSpec {
    return when (dimenElement) {
        is JsonPrimitive -> {
            val num = dimenElement.float32OrNull()
            if (num != null) {
                DimenSpec.Literal(num)
            } else {
                DimenSpec.Token(dimenElement.content)
            }
        }
        is JsonObject -> {
            val type = (dimenElement["type"] as? JsonPrimitive)?.content
            if (type == "dimen") {
                val valuePrimitive =
                    dimenElement["value"] as? JsonPrimitive
                        ?: throw SduiDecodeException("dimen", "dimen token object missing 'value'")
                val num = valuePrimitive.float32OrNull()
                if (num != null) {
                    DimenSpec.Literal(num)
                } else {
                    DimenSpec.Token(valuePrimitive.content)
                }
            } else {
                throw SduiDecodeException("dimen", "expected type 'dimen', got '$type'")
            }
        }
        else -> throw SduiDecodeException("dimen", "expected number or dimen token object")
    }
}

/**
 * Decodes dimension specification at [prop] on [node].
 *
 * [Invariant] Returns null when [prop] is absent from [node]. Throws [SduiDecodeException] if
 * present but malformed.
 */
fun decodeDimenSpec(node: ComponentNode, prop: String): DimenSpec? =
    node[prop]?.let { decodeDimenSpec(it) }

/**
 * Decodes border specifications with required width in dp and optional color or brush styling.
 *
 * Throws [SduiDecodeException] on missing required width or when neither color nor brush is
 * provided.
 */
fun decodeBorderSpec(borderElement: JsonElement?): BorderSpec {
    val obj =
        borderElement as? JsonObject
            ?: throw SduiDecodeException("border", "expected object for border")
    val width =
        obj.float("width") ?: throw SduiDecodeException("border", "missing required 'width'")
    val color = obj["color"]?.let { decodeColorSpec(it) }
    val brush = obj["brush"]?.let { decodeBrushSpec(it) }
    if (color == null && brush == null) {
        throw SduiDecodeException("border", "border requires 'color' or 'brush'")
    }
    return BorderSpec(width = width, color = color, brush = brush)
}

/**
 * Decodes border specification at [prop] on [node].
 *
 * [Invariant] Returns null when [prop] is absent from [node]. Throws [SduiDecodeException] if
 * present but malformed.
 */
fun decodeBorderSpec(node: ComponentNode, prop: String): BorderSpec? =
    node[prop]?.let { decodeBorderSpec(it) }

/**
 * Decodes text style specifications carrying base typography token and font/styling overrides.
 *
 * [Invariant] A `fontWeight` that is not an integer literal is rounded to a 32-bit float and then
 * truncated, on every target: `399.99999999` is 400 on Kotlin/JS too. It is not range-checked here
 * (`1e39` is `Int.MAX_VALUE`). [Invariant] A `fontWeight` that is neither an integer to
 * kotlinx-serialization's lexer (`"0400"`, `" 400"` and `"4e2"` are 400) nor written as a JSON
 * number (`"+400"`, `"400."`, `"400f"`) is read as absent on every target, and so is a `fontSize`,
 * `lineHeight` or `letterSpacing` that is not written as a JSON number. [Invariant] `fontSize`,
 * `lineHeight` and `letterSpacing` are finite or null: a number that is not finite as a 32-bit
 * float is read as absent. Throws [SduiDecodeException] on unexpected element shapes.
 */
fun decodeTextStyleSpec(styleElement: JsonElement?): TextStyleSpec {
    return when (styleElement) {
        is JsonPrimitive -> TextStyleSpec(base = styleElement.content)
        is JsonObject -> {
            val base =
                when (val baseElem = styleElement["base"]) {
                    is JsonPrimitive -> baseElem.content
                    is JsonObject -> (baseElem["value"] as? JsonPrimitive)?.content
                    else -> null
                }
            val color = styleElement["color"]?.let { decodeColorSpec(it) }
            val fontSize = styleElement.float("fontSize")
            val fontWeight =
                (styleElement["fontWeight"] as? JsonPrimitive)?.intOrNull
                    ?: (styleElement["fontWeight"] as? JsonPrimitive)
                        ?.decimalOrNull()
                        ?.toFloat()
                        ?.let(::narrowToFloat32)
                        ?.toInt()
            val lineHeight = styleElement.float("lineHeight")
            val letterSpacing = styleElement.float("letterSpacing")
            val fontFamily = styleElement.string("fontFamily")
            val textAlign = styleElement.string("textAlign")
            val textDecoration = styleElement.string("textDecoration")
            TextStyleSpec(
                base = base,
                color = color,
                fontSize = fontSize,
                fontWeight = fontWeight,
                lineHeight = lineHeight,
                letterSpacing = letterSpacing,
                fontFamily = fontFamily,
                textAlign = textAlign,
                textDecoration = textDecoration,
            )
        }
        else -> throw SduiDecodeException("textStyle", "expected string token or textStyle object")
    }
}

/**
 * Decodes text style specification at [prop] on [node].
 *
 * [Invariant] Returns null when [prop] is absent from [node]. Throws [SduiDecodeException] if
 * present but malformed.
 */
fun decodeTextStyleSpec(node: ComponentNode, prop: String): TextStyleSpec? =
    node[prop]?.let { decodeTextStyleSpec(it) }

/**
 * Decodes shape specification at [prop] on [node].
 *
 * [Invariant] Returns null when [prop] is absent from [node]. Throws [SduiDecodeException] if
 * present but malformed.
 */
fun decodeShapeSpec(node: ComponentNode, prop: String): ShapeSpec? =
    node[prop]?.let { decodeShapeSpec(it) }

/**
 * Decodes brush specification at [prop] on [node].
 *
 * [Invariant] Returns null when [prop] is absent from [node]. Throws [SduiDecodeException] if
 * present but malformed.
 */
fun decodeBrushSpec(node: ComponentNode, prop: String): BrushSpec? =
    node[prop]?.let { decodeBrushSpec(it) }

/**
 * Decodes elevation specification at [prop] on [node].
 *
 * [Invariant] Returns null when [prop] is absent from [node]. Throws [SduiDecodeException] if
 * present but malformed.
 */
fun decodeElevationSpec(node: ComponentNode, prop: String): ElevationSpec? =
    node[prop]?.let { decodeElevationSpec(it) }

// Null for a number that is not finite as a 32-bit float, as for a missing one (#1067).
internal fun JsonObject.float(name: String): Float? =
    (this[name] as? JsonPrimitive)?.float32OrNull()

private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.content
