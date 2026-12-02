package dev.fediim.anysdui.runtime

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.fediim.anysdui.protocol.CreateSurface
import dev.fediim.anysdui.validation.ComponentNode
import dev.fediim.anysdui.validation.ModifierOp
import dev.fediim.anysdui.validation.SduiDiagnostics
import dev.fediim.anysdui.validation.ShapeSpec
import dev.fediim.anysdui.validation.ShapeToken
import dev.fediim.anysdui.validation.TextStyleSpec
import dev.fediim.anysdui.validation.ThemeSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Layout values that Compose throws on do not reach it from a host that decodes without STRICT
 *. Before, in Compose 1.12.0: a negative padding threw "Padding must be non-negative" and a
 * negative line height "lineHeight can't be negative" while composing, and a `size` or `sizeIn` of
 * 32 767 px or more in both dimensions (262 143 px in one) threw "Can't represent a width of … and
 * height of … in Constraints" while measuring.
 */
class LayoutValueGuardsTest {

    private class UnitApplier : Applier<Unit> {
        override val current: Unit = Unit

        override fun down(node: Unit) {}

        override fun up() {}

        override fun insertTopDown(index: Int, instance: Unit) {}

        override fun insertBottomUp(index: Int, instance: Unit) {}

        override fun remove(index: Int, count: Int) {}

        override fun move(from: Int, to: Int, count: Int) {}

        override fun clear() {}

        override fun onEndChanges() {}
    }

    private object NoRenderer : CatalogRenderer {
        override val catalogId = "urn:anysdui:test:guards"
        override val supportedComponentNames = setOf("Box")

        @Composable override fun Render(node: ComponentNode, scope: RenderScope) = Unit
    }

    /** What [block] returns when composed once with a scope over a one-component surface. */
    private fun <T> composed(block: @Composable (RenderScope, ComponentNode) -> T): T {
        val state = SurfaceState("s", NoRenderer.catalogId)
        state.apply(
            CreateSurface(
                "s",
                NoRenderer.catalogId,
                components =
                    listOf(
                        Json.parseToJsonElement("""{"id":"root","component":"Box"}""") as JsonObject
                    ),
            )
        )
        val scope = RenderScope(state, NoRenderer)
        val node = state.components.getValue("root")
        val recomposer = Recomposer(Dispatchers.Unconfined)
        val composition = Composition(applier = UnitApplier(), parent = recomposer)
        var result: Result<T>? = null
        try {
            composition.setContent { result = Result.success(block(scope, node)) }
        } finally {
            composition.dispose()
            recomposer.cancel()
        }
        return result!!.getOrThrow()
    }

    private fun modifierOf(op: ModifierOp): Modifier = composed { scope, node ->
        scope.modifier(node, listOf(op))
    }

    @Test
    fun aNegativeOrNaNPaddingSideIsDrawnAsZero() {
        assertEquals(Modifier.padding(0.dp), modifierOf(ModifierOp.Padding(all = -1f)))
        assertEquals(Modifier.padding(0.dp), modifierOf(ModifierOp.Padding(all = Float.NaN)))
        assertEquals(
            Modifier.padding(horizontal = 0.dp, vertical = 4.dp),
            modifierOf(ModifierOp.Padding(horizontal = -1f, vertical = 4f)),
        )
        assertEquals(
            Modifier.padding(top = 2.dp),
            modifierOf(ModifierOp.Padding(start = -1f, top = 2f)),
        )
        assertEquals(
            Modifier.padding(start = 1.dp, top = 2.dp, end = 0.dp, bottom = 0.dp),
            modifierOf(ModifierOp.Padding(start = 1f, top = 2f, end = -3f, bottom = -4f)),
        )
    }

    /**
     * Security review 1 of PR #1071. Before: two opposite sides of 2^30 px or more overflowed the
     * `Int` they are added in, and measuring threw "Can't represent a width of … in Constraints"
     * (`all` 1e9 at density 2, 1.5e9 at 1). The bound is in dp alone: at 8000 dp a side reaches
     * 2^30 px only past density 134 000.
     */
    @Test
    fun aPaddingSideAboveTheBoundIsDrawnAtTheBound() {
        assertEquals(Modifier.padding(8000.dp), modifierOf(ModifierOp.Padding(all = 1e9f)))
        assertEquals(
            Modifier.padding(8000.dp),
            modifierOf(ModifierOp.Padding(all = Float.POSITIVE_INFINITY)),
        )
        assertEquals(
            Modifier.padding(horizontal = 8000.dp, vertical = 4.dp),
            modifierOf(ModifierOp.Padding(horizontal = 1.5e9f, vertical = 4f)),
        )
        assertEquals(
            Modifier.padding(start = 8000.dp, top = 0.dp, end = 8000.dp, bottom = 3.dp),
            modifierOf(ModifierOp.Padding(start = 6e8f, end = 2e9f, bottom = 3f)),
        )
        assertEquals(Modifier.padding(8000.dp), modifierOf(ModifierOp.Padding(all = 8000f)))
    }

    @Test
    fun aPaddingThatIsNotNegativeIsUnchanged() {
        assertEquals(Modifier.padding(16.dp), modifierOf(ModifierOp.Padding(all = 16f)))
        assertEquals(
            Modifier.padding(horizontal = 8.dp, vertical = 0.dp),
            modifierOf(ModifierOp.Padding(horizontal = 8f)),
        )
    }

    /**
     * PR review 1 of #1071. Before: a negative corner radius reached `RoundedCornerShape`, which
     * throws "Corner size in Px can't be negative" when the outline is made, while drawing.
     */
    @Test
    fun aCornerRadiusIsDrawnBetweenZeroAndTheBound() {
        fun shapeOf(spec: ShapeSpec) = composed { scope, _ -> scope.shape(spec) }
        assertEquals(RoundedCornerShape(0.dp), shapeOf(ShapeSpec.RoundedCorner(all = -5f)))
        assertEquals(RoundedCornerShape(0.dp), shapeOf(ShapeSpec.RoundedCorner(all = Float.NaN)))
        assertEquals(
            RoundedCornerShape(
                topStart = 0.dp,
                topEnd = 4.dp,
                bottomEnd = 0.dp,
                bottomStart = 0.dp,
            ),
            shapeOf(ShapeSpec.RoundedCorner(topStart = -1f, topEnd = 4f, bottomStart = -2f)),
        )
        assertEquals(RoundedCornerShape(12.dp), shapeOf(ShapeSpec.RoundedCorner(all = 12f)))
        // Security review 2 of PR #1071: none above the bound either. A payload can hold 1e30; an
        // infinite one comes
        // only from a host that builds the spec itself.
        assertEquals(
            RoundedCornerShape(8000.dp),
            shapeOf(ShapeSpec.RoundedCorner(all = Float.POSITIVE_INFINITY)),
        )
        assertEquals(
            RoundedCornerShape(
                topStart = 8000.dp,
                topEnd = 0.dp,
                bottomEnd = 0.dp,
                bottomStart = 0.dp,
            ),
            shapeOf(ShapeSpec.RoundedCorner(topStart = 1e30f)),
        )
    }

    /**
     * #1072. Before: a theme's corner radius went to `RoundedCornerShape` as it was, and a
     * negative, NaN or infinite one threw "Corner size in Px can't be negative" while drawing, as
     * did `3.4e38` at density 3.
     */
    @Test
    fun aThemeCornerRadiusIsDrawnBetweenZeroAndTheBound() {
        fun shapeOf(token: ShapeToken) = ThemeSpec(shapes = mapOf("t" to token)).resolveShape("t")
        for (radius in listOf(-5f, Float.NaN, Float.NEGATIVE_INFINITY)) assertEquals(
            RoundedCornerShape(0.dp),
            shapeOf(ShapeToken(all = radius)),
            "$radius",
        )
        for (radius in listOf(1e30f, Float.MAX_VALUE, Float.POSITIVE_INFINITY)) assertEquals(
            RoundedCornerShape(8000.dp),
            shapeOf(ShapeToken(all = radius)),
            "$radius",
        )
        assertEquals(RoundedCornerShape(12.dp), shapeOf(ShapeToken(all = 12f)))
        assertEquals(
            RoundedCornerShape(
                topStart = 0.dp,
                topEnd = 4.dp,
                bottomEnd = 0.dp,
                bottomStart = 8000.dp,
            ),
            shapeOf(
                ShapeToken(topStart = -1f, topEnd = 4f, bottomEnd = Float.NaN, bottomStart = 1e30f)
            ),
        )
    }

    /**
     * #1072: when `all` is set it is the radius of every corner, in a payload's shape and in a
     * theme's.
     */
    @Test
    fun allWinsOverTheExplicitCorners() {
        assertEquals(
            RoundedCornerShape(8.dp),
            composed { scope, _ -> scope.shape(ShapeSpec.RoundedCorner(all = 8f, topStart = 16f)) },
        )
        assertEquals(
            RoundedCornerShape(8.dp),
            ThemeSpec(shapes = mapOf("t" to ShapeToken(all = 8f, topStart = 16f)))
                .resolveShape("t"),
        )
    }

    private fun lineHeightOf(lineHeight: Float): TextUnit = composed { scope, _ ->
        scope.textStyle(TextStyleSpec(lineHeight = lineHeight))
    }
        .lineHeight

    @Test
    fun aNegativeOrNaNLineHeightIsLeftOutOfTheStyle() {
        assertEquals(TextUnit.Unspecified, lineHeightOf(-1f))
        assertEquals(TextUnit.Unspecified, lineHeightOf(Float.NaN))
        assertEquals(0.sp, lineHeightOf(0f))
        assertEquals(20.sp, lineHeightOf(20f))
    }

    @Test
    fun aSizeIsBoundedInDpAndInPixels() {
        for (density in listOf(1f, 3f, 4f, 5f, 10f)) {
            for (value in listOf(100f, 8000f, 8001f, 1e9f, 3.4e38f)) {
                val bounded = boundedSizeDp(value, density)
                assertTrue(
                    bounded <= value && bounded <= 8000f && bounded * density <= 32_000f,
                    "$value at $density: $bounded",
                )
            }
            assertEquals(100f, boundedSizeDp(100f, density))
            assertEquals(
                -5f,
                boundedSizeDp(-5f, density),
                "a negative size does not throw and is not touched",
            )
            assertTrue(boundedSizeDp(Float.NaN, density).isNaN(), "NaN is Dp.Unspecified")
        }
        assertEquals(8000f, boundedSizeDp(8000f, 4f))
        assertEquals(8000f, boundedSizeDp(1e9f, 1f))
        assertEquals(6400f, boundedSizeDp(8000f, 5f))
    }

    private fun modifierAt(density: Float, op: ModifierOp): Modifier = composed { scope, node ->
        var modifier: Modifier = Modifier
        CompositionLocalProvider(LocalDensity provides Density(density)) {
            modifier = scope.modifier(node, listOf(op))
        }
        modifier
    }

    @Test
    fun aSizeOpAboveTheBoundIsDrawnAtTheBound() {
        assertEquals(Modifier.size(6400.dp, 6400.dp), modifierAt(5f, ModifierOp.Size(1e6f, 1e6f)))
        assertEquals(Modifier.size(8000.dp, 8000.dp), modifierAt(1f, ModifierOp.Size(1e6f, 1e6f)))
        assertEquals(
            Modifier.sizeIn(minWidth = 6400.dp, maxHeight = 6400.dp),
            modifierAt(5f, ModifierOp.SizeIn(minWidth = 1e6f, maxHeight = 1e6f)),
        )
        assertEquals(Modifier.size(120.dp, 40.dp), modifierAt(3f, ModifierOp.Size(120f, 40f)))
    }

    /**
     * Compose's own limit, so that an upgrade that moves it shows here: two sizes share 31 bits of
     * a `Constraints`.
     */
    @Test
    fun composeHoldsTwoDimensionsOfTheBoundAndNotOf32767Pixels() {
        Constraints.fixed(32_000, 32_000)
        assertFailsWith<IllegalArgumentException> { Constraints.fixed(32_767, 32_767) }
    }

    /**
     * #1072. Before: `aspectRatio(8000)` on a 50 dp box threw "Can't represent a width of 400000
     * and height of 50 in Constraints" while measuring, and so did a ratio of 10 on a 16 000 px
     * box. When no size of the ratio fits its constraints, Compose takes one bound times or divided
     * by the ratio.
     */
    @Test
    fun anAspectRatioIsDrawnBetweenAnEighthAnd8() {
        for (ratio in listOf(8000f, 1e30f, Float.MAX_VALUE, Float.POSITIVE_INFINITY, 32f, 9f)) {
            assertEquals(
                Modifier.then(AspectRatioBounds).aspectRatio(8f),
                modifierOf(ModifierOp.AspectRatio(ratio)),
                "$ratio",
            )
        }
        for (ratio in listOf(1e-30f, Float.MIN_VALUE, 0.03125f, 0.1f)) {
            assertEquals(
                Modifier.then(AspectRatioBounds).aspectRatio(0.125f),
                modifierOf(ModifierOp.AspectRatio(ratio)),
                "$ratio",
            )
        }
        assertEquals(
            Modifier.then(AspectRatioBounds).aspectRatio(2f, true),
            modifierOf(ModifierOp.AspectRatio(2f, matchHeightConstraintsFirst = true)),
        )
        assertEquals(
            Modifier.then(AspectRatioBounds).aspectRatio(0.125f),
            modifierOf(ModifierOp.AspectRatio(0.125f)),
        )
        assertEquals(
            Modifier.then(AspectRatioBounds).aspectRatio(8f),
            modifierOf(ModifierOp.AspectRatio(8f)),
        )
        // The decoder drops these; a host can still build the op, and Compose's aspectRatio throws
        // on them when called.
        for (ratio in listOf(Float.NaN, 0f, -0f, -2f, Float.NEGATIVE_INFINITY)) assertEquals(
            Modifier,
            modifierOf(ModifierOp.AspectRatio(ratio)),
            "$ratio",
        )
    }

    /**
     * PR review 1 of #1074. Before, with a ratio of up to 32: the side the ratio makes was up to
     * 262 080 px, which a `Constraints` holds only beside one of at most 8190 px, so a `size` op of
     * 16 000 px after the `aspectRatio` op (behind a `wrapContentWidth` with `unbounded`) threw
     * "Can't represent a width of 16000 and height of 262080".
     */
    @Test
    fun theSideAnAspectRatioMakesFitsBesideTheLargestSizeTheRendererDraws() {
        val longest = (MAX_ASPECT_RATIO_SIDE_PX * MAX_ASPECT_RATIO).toInt()
        Constraints.fixed(MAX_LAYOUT_SIZE_PX.toInt(), longest)
        Constraints.fixed(longest, MAX_LAYOUT_SIZE_PX.toInt())
        Constraints.fixed(32_766, longest)
    }

    @Test
    fun theFiniteBoundsOfAComponentWithAnAspectRatioAreAtMost8190Pixels() {
        assertEquals(
            Constraints.fixed(8190, 8190),
            aspectRatioConstraints(Constraints.fixed(32_000, 32_000)),
        )
        assertEquals(
            Constraints(minWidth = 8190, minHeight = 0, maxHeight = 300),
            aspectRatioConstraints(Constraints(minWidth = 20_000, maxHeight = 300)),
        )
        assertEquals(
            Constraints(maxWidth = 8190, maxHeight = 8190),
            aspectRatioConstraints(Constraints(maxWidth = 262_142, maxHeight = 8190)),
        )
        assertEquals(
            Constraints(maxWidth = 400, maxHeight = 300),
            aspectRatioConstraints(Constraints(maxWidth = 400, maxHeight = 300)),
        )
        assertEquals(Constraints(), aspectRatioConstraints(Constraints()))
        assertTrue(AspectRatioBounds != Modifier, "the op measures through the bound")
    }

    /**
     * Compose's own limit, so that an upgrade that moves it shows here: a side under 65 535 px
     * beside one under 32 767 px.
     */
    @Test
    fun composeHoldsASideOf65534WithOneOf32766AndNoMore() {
        Constraints.fixed(65_534, 32_766)
        Constraints.fixed(32_766, 65_534)
        assertFailsWith<IllegalArgumentException> { Constraints.fixed(65_535, 32_766) }
        assertFailsWith<IllegalArgumentException> { Constraints.fixed(65_534, 32_767) }
    }

    /**
     * #1072. Before: every op of the list was applied, and one component with 384 `alpha` ops (896
     * padding ops) overflowed the stack while the frame was drawn. STRICT refuses a list of more
     * than 32.
     */
    @Test
    fun onlyTheFirst32OpsOfAListAreApplied() {
        fun paddings(count: Int): Modifier =
            (1..count).fold(Modifier as Modifier) { modifier, _ -> modifier.padding(1.dp) }
        val reported = mutableListOf<String>()
        val original = SduiDiagnostics.handler
        SduiDiagnostics.handler = { reported += it }
        try {
            assertEquals(
                paddings(32),
                composed { scope, node ->
                    scope.modifier(node, List(32) { ModifierOp.Padding(all = 1f) })
                },
            )
            assertEquals(emptyList(), reported, "a list STRICT accepts is drawn whole")
            assertEquals(
                paddings(32),
                composed { scope, node ->
                    scope.modifier(node, List(40) { ModifierOp.Padding(all = 1f) })
                },
            )
            assertEquals(
                paddings(32),
                composed { scope, node ->
                    scope.modifier(node, List(1200) { ModifierOp.Padding(all = 1f) })
                },
            )
            assertEquals(
                listOf(
                    "AnySDUI: a component has more than 32 modifier ops; the renderer applies the first 32"
                ),
                reported,
            )
        } finally {
            SduiDiagnostics.handler = original
        }
    }
}
