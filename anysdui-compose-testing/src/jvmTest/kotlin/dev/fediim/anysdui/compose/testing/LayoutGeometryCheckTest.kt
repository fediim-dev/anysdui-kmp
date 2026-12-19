package dev.fediim.anysdui.compose.testing

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers

@OptIn(ExperimentalTestApi::class)
class LayoutGeometryCheckTest {

    private val phoneViewport = GeometryViewport(390, 844)
    private val tabletViewport = GeometryViewport(834, 1194)

    private fun inspectScene(
        viewport: GeometryViewport,
        minTouchTargetDp: Float = 48f,
        content: @Composable () -> Unit,
    ): List<GeometryFinding> {
        val scene =
            ImageComposeScene(
                width = viewport.widthPx,
                height = viewport.heightPx,
                density = Density(viewport.density),
                coroutineContext = Dispatchers.Unconfined,
                content = content,
            )
        try {
            scene.render(0).close()
            scene.render(16_000_000).close()
            val nodes: List<SemanticsNode> =
                scene.semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = false) }
            return LayoutGeometryCheck.inspectSemanticsNodes(
                nodes = nodes,
                viewport = viewport,
                density = viewport.density,
                minTouchTargetDp = minTouchTargetDp,
            )
        } finally {
            scene.close()
        }
    }

    @Test
    fun detectsZeroSizeVisibleTextAsHardDefectAcrossViewports() {
        for (viewport in listOf(phoneViewport, tabletViewport)) {
            val findings =
                inspectScene(viewport) {
                    Box(Modifier.size(0.dp)) { BasicText("Hidden label") }
                }
            assertTrue(
                findings.any {
                    it.kind == GeometryDefectKind.ZERO_SIZE_VISIBLE_TEXT &&
                        it.severity == GeometryDefectSeverity.HARD
                },
                "Expected ZERO_SIZE_VISIBLE_TEXT on $viewport, got $findings",
            )
        }

        runComposeUiTest {
            setContent { Box(Modifier.size(0.dp)) { BasicText("Hidden in test") } }
            waitForIdle()
            val findings = checkLayoutGeometry(viewport = phoneViewport)
            assertTrue(
                findings.any {
                    it.kind == GeometryDefectKind.ZERO_SIZE_VISIBLE_TEXT &&
                        it.severity == GeometryDefectSeverity.HARD
                },
                "Expected ZERO_SIZE_VISIBLE_TEXT via checkLayoutGeometry, got $findings",
            )
        }
    }

    @Test
    fun detectsClippedNonScrollableOverflowAsHardDefect() {
        val clippedParentFindings =
            inspectScene(phoneViewport) {
                Box(Modifier.size(100.dp, 40.dp)) {
                    Box(Modifier.wrapContentSize(unbounded = true).size(260.dp, 80.dp)) {
                        BasicText("Overflowing child")
                    }
                }
            }
        assertTrue(
            clippedParentFindings.any {
                it.kind == GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW &&
                    it.severity == GeometryDefectSeverity.HARD
            },
            "Expected CLIPPED_NON_SCROLLABLE_OVERFLOW for parent overflow, got $clippedParentFindings",
        )

        val phoneViewportOverflow =
            inspectScene(phoneViewport) {
                BasicText("Too wide for phone", Modifier.requiredSize(460.dp, 80.dp))
            }
        assertTrue(
            phoneViewportOverflow.any {
                it.kind == GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW &&
                    it.severity == GeometryDefectSeverity.HARD
            },
            "Expected CLIPPED_NON_SCROLLABLE_OVERFLOW on 390x844, got $phoneViewportOverflow",
        )

        val tabletClean =
            inspectScene(tabletViewport) {
                BasicText("Fits on tablet", Modifier.requiredSize(460.dp, 80.dp))
            }
        assertTrue(
            tabletClean.none { it.kind == GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW },
            "Expected 460dp box to fit on 834x1194, got $tabletClean",
        )
    }

    @Test
    fun ignoresScrollableContainerAndExplicitEllipsisTruncation() {
        for (viewport in listOf(phoneViewport, tabletViewport)) {
            val scrollableFindings =
                inspectScene(viewport) {
                    Column(Modifier.size(200.dp, 120.dp).verticalScroll(rememberScrollState())) {
                        Box(Modifier.size(180.dp, 400.dp)) { BasicText("Scrollable item") }
                    }
                }
            assertTrue(
                scrollableFindings.none {
                    it.kind == GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW
                },
                "Scrollable container must not trigger CLIPPED_NON_SCROLLABLE_OVERFLOW on $viewport: $scrollableFindings",
            )

            val ellipsisFindings =
                inspectScene(viewport) {
                    Box(Modifier.width(72.dp)) {
                        BasicText(
                            "A deliberately long label that truncates cleanly with ellipsis",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            assertTrue(
                ellipsisFindings.none {
                    it.kind == GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW
                },
                "Explicit TextOverflow.Ellipsis must not trigger CLIPPED_NON_SCROLLABLE_OVERFLOW on $viewport: $ellipsisFindings",
            )
        }
    }

    @Test
    fun detectsSmallTouchTargetAsSoftDefect() {
        for (viewport in listOf(phoneViewport, tabletViewport)) {
            val smallFindings =
                inspectScene(viewport, minTouchTargetDp = 48f) {
                    Box(Modifier.size(32.dp).clickable {}) { BasicText("Go") }
                }
            assertTrue(
                smallFindings.any {
                    it.kind == GeometryDefectKind.SMALL_TOUCH_TARGET &&
                        it.severity == GeometryDefectSeverity.SOFT
                },
                "Expected SMALL_TOUCH_TARGET on $viewport, got $smallFindings",
            )

            val accessibleFindings =
                inspectScene(viewport, minTouchTargetDp = 48f) {
                    Box(Modifier.size(120.dp, 48.dp).clickable {}) { BasicText("Accessible") }
                }
            assertTrue(
                accessibleFindings.none { it.kind == GeometryDefectKind.SMALL_TOUCH_TARGET },
                "48dp clickable must not trigger SMALL_TOUCH_TARGET on $viewport: $accessibleFindings",
            )
        }
    }

    @Test
    fun detectsSiblingOverlapAsSoftDefect() {
        for (viewport in listOf(phoneViewport, tabletViewport)) {
            val overlapFindings =
                inspectScene(viewport) {
                    Box(Modifier.size(240.dp)) {
                        Box(Modifier.size(80.dp).semantics { contentDescription = "Sibling A" })
                        Box(
                            Modifier.offset(24.dp, 24.dp).size(80.dp).semantics {
                                contentDescription = "Sibling B"
                            }
                        )
                    }
                }
            assertTrue(
                overlapFindings.any {
                    it.kind == GeometryDefectKind.SIBLING_OVERLAP &&
                        it.severity == GeometryDefectSeverity.SOFT
                },
                "Expected SIBLING_OVERLAP on $viewport, got $overlapFindings",
            )
        }
    }

    @Test
    fun cleanLayoutReturnsNoFindingsAcrossViewports() {
        for (viewport in listOf(phoneViewport, tabletViewport)) {
            val findings =
                inspectScene(viewport) {
                    Column(Modifier.padding(16.dp)) {
                        BasicText("Header")
                        Box(Modifier.padding(top = 12.dp).size(180.dp, 52.dp).clickable {}) {
                            BasicText("Continue")
                        }
                    }
                }
            assertEquals(emptyList(), findings, "Expected clean layout on $viewport")
        }

        runComposeUiTest {
            setContent {
                Column(Modifier.padding(16.dp)) {
                    BasicText("Clean Title")
                    Box(Modifier.padding(top = 12.dp).size(180.dp, 52.dp).clickable {}) {
                        BasicText("Submit")
                    }
                }
            }
            waitForIdle()
            assertEquals(emptyList(), checkLayoutGeometry(viewport = phoneViewport))
            assertEquals(emptyList(), checkLayoutGeometry(viewport = tabletViewport))
        }
    }

    @Test
    fun multiLineWrappedTextPassesWhileSingleLineOverflowClippedFails() {
        for (viewport in listOf(phoneViewport, tabletViewport)) {
            val wrappedFindings =
                inspectScene(viewport) {
                    Box(Modifier.width(120.dp)) {
                        BasicText(
                            "A reasonably long heading that wraps across multiple lines inside the card"
                        )
                    }
                }
            assertTrue(
                wrappedFindings.none {
                    it.kind == GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW
                },
                "Wrapped multi-line text must not trigger false clip on $viewport: $wrappedFindings",
            )

            val singleLineClipped =
                inspectScene(viewport) {
                    Box(Modifier.width(72.dp)) {
                        BasicText(
                            "A deliberately long single-line label clipped by maxLines without ellipsis",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip,
                        )
                    }
                }
            assertTrue(
                singleLineClipped.any {
                    it.kind == GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW &&
                        it.severity == GeometryDefectSeverity.HARD
                },
                "Expected HARD CLIPPED_NON_SCROLLABLE_OVERFLOW on $viewport, got $singleLineClipped",
            )
        }
    }

    @Test
    fun rangeControlAndSmallNonTextParentOverhangAreSoftWhileViewportAndLargeOrTextOverflowStayHard() {
        // 1. ProgressBarRangeInfo overhanging parent within viewport -> SOFT
        val rangeParentOverhang =
            inspectScene(phoneViewport) {
                Box(Modifier.padding(24.dp).size(120.dp, 24.dp)) {
                    Box(
                        Modifier.wrapContentSize(unbounded = true).size(144.dp, 40.dp).semantics {
                            progressBarRangeInfo = ProgressBarRangeInfo(0.5f, 0f..1f)
                        }
                    )
                }
            }
        val rangeFindings = rangeParentOverhang.filter {
            it.kind == GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW
        }
        assertTrue(rangeFindings.isNotEmpty(), "Expected overhang finding: $rangeParentOverhang")
        assertTrue(
            rangeFindings.all { it.severity == GeometryDefectSeverity.SOFT },
            "Range control parent overhang inside viewport must be SOFT, got $rangeFindings",
        )

        // 2. ProgressBarRangeInfo overflowing the viewport -> HARD
        val rangeViewportOverflow =
            inspectScene(phoneViewport) {
                Box(
                    Modifier.requiredSize(460.dp, 40.dp).semantics {
                        progressBarRangeInfo = ProgressBarRangeInfo(0.5f, 0f..1f)
                    }
                )
            }
        assertTrue(
            rangeViewportOverflow.any {
                it.kind == GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW &&
                    it.severity == GeometryDefectSeverity.HARD
            },
            "Range control overflowing viewport must stay HARD, got $rangeViewportOverflow",
        )

        // 3. Non-text parent overhang <= 16 px -> SOFT; > 16 px -> HARD
        val smallNonTextOverhang =
            inspectScene(phoneViewport) {
                Box(Modifier.padding(24.dp).size(100.dp, 40.dp)) {
                    Box(
                        Modifier.wrapContentSize(unbounded = true).size(116.dp, 40.dp).semantics {
                            contentDescription = "thumb"
                        }
                    )
                }
            }
        val smallFindings = smallNonTextOverhang.filter {
            it.kind == GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW
        }
        assertTrue(smallFindings.isNotEmpty(), "Expected small overhang finding")
        assertTrue(
            smallFindings.all { it.severity == GeometryDefectSeverity.SOFT },
            "<= 16 px non-text parent overhang must be SOFT, got $smallFindings",
        )

        val largeNonTextOverhang =
            inspectScene(phoneViewport) {
                Box(Modifier.padding(24.dp).size(100.dp, 40.dp)) {
                    Box(
                        Modifier.wrapContentSize(unbounded = true).size(160.dp, 40.dp).semantics {
                            contentDescription = "wide-card"
                        }
                    )
                }
            }
        assertTrue(
            largeNonTextOverhang.any {
                it.kind == GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW &&
                    it.severity == GeometryDefectSeverity.HARD
            },
            "> 16 px non-text parent overhang must stay HARD, got $largeNonTextOverhang",
        )

        // 4. Constrained height text clipping (didOverflowHeight) -> HARD
        val heightClippedText =
            inspectScene(phoneViewport) {
                Box(Modifier.size(90.dp, 18.dp)) {
                    BasicText(
                        "Line one\nLine two\nLine three\nLine four that overflows height",
                        overflow = TextOverflow.Clip,
                    )
                }
            }
        assertTrue(
            heightClippedText.any {
                it.kind == GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW &&
                    it.severity == GeometryDefectSeverity.HARD
            },
            "Height-clipped text must stay HARD, got $heightClippedText",
        )
    }
}
