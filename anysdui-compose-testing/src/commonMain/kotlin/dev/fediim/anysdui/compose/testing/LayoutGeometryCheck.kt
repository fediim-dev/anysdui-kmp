package dev.fediim.anysdui.compose.testing

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.max
import kotlin.math.min

/** Severity classification for layout geometry inspection findings. */
enum class GeometryDefectSeverity {
    /** Blocking defect that renders content unreadable, clipped, or missing. */
    HARD,

    /** Non-blocking usability heuristic reported as a warning. */
    SOFT,
}

/** Categories of layout geometry defects detected from a semantics tree. */
enum class GeometryDefectKind {
    /** A semantics node with non-blank text measured zero width or zero height. */
    ZERO_SIZE_VISIBLE_TEXT,

    /** A non-scrollable node overflows its parent or viewport without explicit ellipsis. */
    CLIPPED_NON_SCROLLABLE_OVERFLOW,

    /** An enabled interactive control is smaller than the minimum touch-target size in dp. */
    SMALL_TOUCH_TARGET,

    /** Two sibling semantics nodes under the same parent intersect in layout space. */
    SIBLING_OVERLAP,
}

/**
 * Target viewport dimensions in pixels and pixel density for geometry verification.
 *
 * @property widthPx Viewport width in physical pixels.
 * @property heightPx Viewport height in physical pixels.
 * @property density Display density scale factor used to convert pixels to dp.
 */
data class GeometryViewport(
    val widthPx: Int,
    val heightPx: Int,
    val density: Float = 1f,
) {
    init {
        require(widthPx > 0) { "widthPx must be positive, got $widthPx" }
        require(heightPx > 0) { "heightPx must be positive, got $heightPx" }
        require(density > 0f) { "density must be positive, got $density" }
    }
}

/**
 * Axis-aligned bounding box in root pixel coordinates.
 *
 * @property left Left coordinate in pixels.
 * @property top Top coordinate in pixels.
 * @property right Right coordinate in pixels.
 * @property bottom Bottom coordinate in pixels.
 */
data class GeometryBounds(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/**
 * A single geometry defect or heuristic warning found on a semantics node.
 *
 * @property kind Category of defect detected.
 * @property severity Whether the finding is blocking ([GeometryDefectSeverity.HARD]) or advisory.
 * @property nodeId Semantics node identifier where the finding occurred.
 * @property bounds Root-space bounding box of the affected node in pixels.
 * @property detail Human-readable diagnostic describing the measurements and threshold.
 */
data class GeometryFinding(
    val kind: GeometryDefectKind,
    val severity: GeometryDefectSeverity,
    val nodeId: Int,
    val bounds: GeometryBounds,
    val detail: String,
)

/**
 * Stateless Compose semantics geometry inspector for detecting hard layout defects and soft
 * usability heuristics without platform-specific views.
 */
object LayoutGeometryCheck {
    private const val OVERFLOW_EPSILON_PX = 1f
    private const val NON_TEXT_PARENT_OVERFLOW_SOFT_MAX_PX = 16f
    private const val OVERLAP_EPSILON_PX = 1f

    /**
     * Inspects unmerged [nodes] against [viewport] at [density] and [minTouchTargetDp].
     *
     * [Invariant] Scrollable containers and their descendants are excluded from
     * [GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW], as are text nodes configured with
     * [TextOverflow.Ellipsis].
     */
    fun inspectSemanticsNodes(
        nodes: List<SemanticsNode>,
        viewport: GeometryViewport,
        density: Float = viewport.density,
        minTouchTargetDp: Float = 48f,
    ): List<GeometryFinding> {
        require(density > 0f) { "density must be positive, got $density" }
        require(minTouchTargetDp > 0f) {
            "minTouchTargetDp must be positive, got $minTouchTargetDp"
        }
        val findings = mutableListOf<GeometryFinding>()
        val uniqueNodes = nodes.distinctBy { it.id }

        for (node in uniqueNodes) {
            val layoutRect = node.unclippedRootRect()
            val bounds = layoutRect.toGeometryBounds()

            checkZeroSizeText(node, layoutRect, bounds, findings)
            checkNonScrollableOverflow(node, layoutRect, bounds, viewport, findings)
            checkSmallTouchTarget(node, layoutRect, bounds, density, minTouchTargetDp, findings)
        }

        checkSiblingOverlaps(uniqueNodes, findings)
        return findings
    }

    private fun checkZeroSizeText(
        node: SemanticsNode,
        layoutRect: Rect,
        bounds: GeometryBounds,
        out: MutableList<GeometryFinding>,
    ) {
        val texts = node.config.getOrNull(SemanticsProperties.Text).orEmpty()
        if (texts.none { it.text.isNotBlank() }) return
        if (layoutRect.width <= 0f || layoutRect.height <= 0f) {
            out +=
                GeometryFinding(
                    kind = GeometryDefectKind.ZERO_SIZE_VISIBLE_TEXT,
                    severity = GeometryDefectSeverity.HARD,
                    nodeId = node.id,
                    bounds = bounds,
                    detail =
                        "Visible text node ${node.id} collapsed to ${layoutRect.width}x${layoutRect.height} px",
                )
        }
    }

    private fun checkNonScrollableOverflow(
        node: SemanticsNode,
        layoutRect: Rect,
        bounds: GeometryBounds,
        viewport: GeometryViewport,
        out: MutableList<GeometryFinding>,
    ) {
        if (layoutRect.width <= 0f || layoutRect.height <= 0f) return
        if (node.isScrollable() || node.hasScrollableAncestor()) return

        val textLayout = node.firstTextLayoutResultOrNull()
        if (textLayout?.layoutInput?.overflow == TextOverflow.Ellipsis) return

        val overflowsViewport =
            layoutRect.left < -OVERFLOW_EPSILON_PX ||
                layoutRect.top < -OVERFLOW_EPSILON_PX ||
                layoutRect.right > viewport.widthPx + OVERFLOW_EPSILON_PX ||
                layoutRect.bottom > viewport.heightPx + OVERFLOW_EPSILON_PX

        val maxParentOverflowPx = maxNonScrollableLayoutAncestorOverflowPx(node, layoutRect)
        val parentOverflow = maxParentOverflowPx > OVERFLOW_EPSILON_PX
        val unclippedTextOverflow =
            textLayout != null &&
                textLayout.layoutInput.overflow != TextOverflow.Ellipsis &&
                isConstrainedTextClipped(textLayout)

        if (overflowsViewport || parentOverflow || unclippedTextOverflow) {
            val hasVisibleText =
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any {
                    it.text.isNotBlank()
                }
            val isRangeControl =
                node.config.contains(SemanticsProperties.ProgressBarRangeInfo) ||
                    node.config.contains(SemanticsActions.SetProgress)
            val isSoftParentOnlyOverhang =
                !overflowsViewport &&
                    !unclippedTextOverflow &&
                    !hasVisibleText &&
                    (isRangeControl || maxParentOverflowPx <= NON_TEXT_PARENT_OVERFLOW_SOFT_MAX_PX)
            val reason =
                when {
                    parentOverflow ->
                        "node ${node.id} (${layoutRect.width}x${layoutRect.height} px) exceeds non-scrollable parent"
                    overflowsViewport ->
                        "node ${node.id} ($bounds) overflows viewport ${viewport.widthPx}x${viewport.heightPx}"
                    else -> "text node ${node.id} visually overflows without ellipsis"
                }
            out +=
                GeometryFinding(
                    kind = GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW,
                    severity =
                        if (isSoftParentOnlyOverhang) GeometryDefectSeverity.SOFT
                        else GeometryDefectSeverity.HARD,
                    nodeId = node.id,
                    bounds = bounds,
                    detail = reason,
                )
        }
    }

    private fun checkSmallTouchTarget(
        node: SemanticsNode,
        layoutRect: Rect,
        bounds: GeometryBounds,
        density: Float,
        minTouchTargetDp: Float,
        out: MutableList<GeometryFinding>,
    ) {
        if (!node.config.contains(SemanticsActions.OnClick)) return
        if (node.config.contains(SemanticsProperties.Disabled)) return
        val widthDp = layoutRect.width / density
        val heightDp = layoutRect.height / density
        if (widthDp < minTouchTargetDp || heightDp < minTouchTargetDp) {
            out +=
                GeometryFinding(
                    kind = GeometryDefectKind.SMALL_TOUCH_TARGET,
                    severity = GeometryDefectSeverity.SOFT,
                    nodeId = node.id,
                    bounds = bounds,
                    detail =
                        "Interactive node ${node.id} is ${widthDp}x${heightDp} dp (< $minTouchTargetDp dp)",
                )
        }
    }

    private fun checkSiblingOverlaps(
        nodes: List<SemanticsNode>,
        out: MutableList<GeometryFinding>,
    ) {
        val byParent = nodes.filter { it.parent != null }.groupBy { it.parent!!.id }
        for (siblings in byParent.values) {
            if (siblings.size < 2) continue
            for (i in siblings.indices) {
                val a = siblings[i]
                val rectA = a.unclippedRootRect()
                if (rectA.width <= 0f || rectA.height <= 0f) continue
                for (j in i + 1 until siblings.size) {
                    val b = siblings[j]
                    val rectB = b.unclippedRootRect()
                    if (rectB.width <= 0f || rectB.height <= 0f) continue
                    val overlapW = min(rectA.right, rectB.right) - max(rectA.left, rectB.left)
                    val overlapH = min(rectA.bottom, rectB.bottom) - max(rectA.top, rectB.top)
                    if (overlapW > OVERLAP_EPSILON_PX && overlapH > OVERLAP_EPSILON_PX) {
                        out +=
                            GeometryFinding(
                                kind = GeometryDefectKind.SIBLING_OVERLAP,
                                severity = GeometryDefectSeverity.SOFT,
                                nodeId = b.id,
                                bounds = rectB.toGeometryBounds(),
                                detail =
                                    "Sibling nodes ${a.id} and ${b.id} overlap by ${overlapW}x${overlapH} px",
                            )
                    }
                }
            }
        }
    }

    private fun SemanticsNode.unclippedRootRect(): Rect {
        val pos = positionInRoot
        return Rect(pos.x, pos.y, pos.x + size.width.toFloat(), pos.y + size.height.toFloat())
    }

    private fun maxNonScrollableLayoutAncestorOverflowPx(
        node: SemanticsNode,
        childRect: Rect,
    ): Float {
        var maxOverflow = 0f
        var ancestor: LayoutInfo? = node.layoutInfo.parentInfo
        while (ancestor != null) {
            val coords = ancestor.coordinates
            if (coords.isAttached && coords.size.width > 0 && coords.size.height > 0) {
                val pos = coords.positionInRoot()
                val parentRight = pos.x + coords.size.width.toFloat()
                val parentBottom = pos.y + coords.size.height.toFloat()
                maxOverflow =
                    max(
                        maxOverflow,
                        max(
                            max(pos.x - childRect.left, pos.y - childRect.top),
                            max(childRect.right - parentRight, childRect.bottom - parentBottom),
                        ),
                    )
            }
            ancestor = ancestor.parentInfo
        }
        return maxOverflow
    }

    private fun SemanticsNode.isScrollable(): Boolean =
        config.contains(SemanticsProperties.HorizontalScrollAxisRange) ||
            config.contains(SemanticsProperties.VerticalScrollAxisRange) ||
            config.contains(SemanticsActions.ScrollBy)

    private fun SemanticsNode.hasScrollableAncestor(): Boolean {
        var current = parent
        while (current != null) {
            if (current.isScrollable()) return true
            current = current.parent
        }
        return false
    }

    private fun isConstrainedTextClipped(textLayout: TextLayoutResult): Boolean {
        val constraints = textLayout.layoutInput.constraints
        val widthClipped =
            constraints.hasBoundedWidth &&
                textLayout.size.width >= constraints.maxWidth - 2 &&
                textLayout.didOverflowWidth
        val heightClipped =
            (constraints.hasBoundedHeight &&
                textLayout.size.height >= constraints.maxHeight - 2 &&
                textLayout.didOverflowHeight) || textLayout.multiParagraph.didExceedMaxLines
        return widthClipped || heightClipped
    }

    private fun SemanticsNode.firstTextLayoutResultOrNull(): TextLayoutResult? {
        val action = config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action ?: return null
        val results = mutableListOf<TextLayoutResult>()
        if (!action(results)) return null
        return results.firstOrNull()
    }

    private fun Rect.toGeometryBounds(): GeometryBounds =
        GeometryBounds(left = left, top = top, right = right, bottom = bottom)
}

/**
 * Inspects the unmerged semantics tree of this [ComposeUiTest] host for layout geometry defects
 * against [viewport] and [minTouchTargetDp].
 */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.checkLayoutGeometry(
    viewport: GeometryViewport = GeometryViewport(390, 844),
    minTouchTargetDp: Float = 48f,
): List<GeometryFinding> {
    val nodes =
        onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true)
            .fetchSemanticsNodes(atLeastOneRootRequired = false)
    return LayoutGeometryCheck.inspectSemanticsNodes(
        nodes = nodes,
        viewport = viewport,
        density = viewport.density,
        minTouchTargetDp = minTouchTargetDp,
    )
}
