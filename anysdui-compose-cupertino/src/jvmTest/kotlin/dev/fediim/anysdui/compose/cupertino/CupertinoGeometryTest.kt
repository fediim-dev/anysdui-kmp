package dev.fediim.anysdui.compose.cupertino

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.cupertino.anysdui.generated.ComposeCupertinoRenderer
import dev.fediim.anysdui.compose.testing.GeometryDefectKind
import dev.fediim.anysdui.compose.testing.GeometryDefectSeverity
import dev.fediim.anysdui.compose.testing.GeometryViewport
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.compose.testing.checkLayoutGeometry
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

@OptIn(ExperimentalTestApi::class)
class CupertinoGeometryTest {

    private val phoneViewport = GeometryViewport(390, 844)
    private val tabletViewport = GeometryViewport(834, 1194)

    private fun catalog(name: String): String =
        listOf(File("../contract/catalogs/$name"), File("contract/catalogs/$name"))
            .first { it.exists() }
            .readText()

    private fun controller(): SduiTestController =
        SduiTestController(
            listOf(
                CatalogRegistration(
                    ComposeCupertinoRenderer,
                    CatalogValidator.fromJsonString(catalog("compose-cupertino-catalog.json")),
                )
            )
        )

    private fun json(vararg components: String): List<JsonObject> = components.map {
        Json.parseToJsonElement(it) as JsonObject
    }

    @Test
    fun detectsZeroSizeVisibleTextInCupertinoSurface() = runComposeUiTest {
        val controller = controller()
        controller.createSurface(
            json(
                """{"id":"root","component":"CupertinoButton","label":"Hidden Cupertino","modifier":[{"type":"size","width":0,"height":0}],"onClick":{"event":{"name":"tap"}}}"""
            )
        )
        setContent { SduiTestSurface(controller) }
        waitForIdle()
        assertEquals(emptyList(), controller.errors)

        val findings = checkLayoutGeometry(viewport = phoneViewport)
        assertTrue(
            findings.any {
                it.kind == GeometryDefectKind.ZERO_SIZE_VISIBLE_TEXT &&
                    it.severity == GeometryDefectSeverity.HARD
            },
            "Expected ZERO_SIZE_VISIBLE_TEXT, got $findings",
        )
        controller.close()
    }

    @Test
    fun detectsClippedNonScrollableOverflowAndAllowsListRowEllipsisInCupertinoSurface() =
        runComposeUiTest {
            val overflowController = controller()
            overflowController.createSurface(
                json(
                    """{"id":"root","component":"CupertinoScaffold","modifier":[{"type":"size","width":120,"height":80}],"content":"wide"}""",
                    """{"id":"wide","component":"CupertinoButton","label":"Overflowing Cupertino","modifier":[{"type":"wrapContentSize","unbounded":true},{"type":"size","width":280,"height":160}],"onClick":{"event":{"name":"tap"}}}""",
                )
            )
            setContent { SduiTestSurface(overflowController) }
            waitForIdle()
            assertEquals(emptyList(), overflowController.errors)

            val overflowFindings = checkLayoutGeometry(viewport = phoneViewport)
            assertTrue(
                overflowFindings.any {
                    it.kind == GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW &&
                        it.severity == GeometryDefectSeverity.HARD
                },
                "Expected CLIPPED_NON_SCROLLABLE_OVERFLOW, got $overflowFindings",
            )
            overflowController.close()

            val rowController = controller()
            rowController.createSurface(
                json(
                    """{"id":"root","component":"CupertinoListRow","title":"A very long iOS settings row title that truncates with ellipsis","modifier":[{"type":"size","width":180,"height":48}]}"""
                )
            )
            setContent { SduiTestSurface(rowController) }
            waitForIdle()
            assertEquals(emptyList(), rowController.errors)

            val rowFindings = checkLayoutGeometry(viewport = phoneViewport)
            assertTrue(
                rowFindings.none {
                    it.kind == GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW
                },
                "CupertinoListRow with TextOverflow.Ellipsis must not trigger CLIPPED_NON_SCROLLABLE_OVERFLOW: $rowFindings",
            )
            rowController.close()
        }

    @Test
    fun detectsSmallTouchTargetInCupertinoSurface() = runComposeUiTest {
        val controller = controller()
        controller.createSurface(
            json(
                """{"id":"root","component":"CupertinoChip","label":"Tag","onClick":{"event":{"name":"chip_tapped"}}}"""
            )
        )
        setContent { SduiTestSurface(controller) }
        waitForIdle()
        assertEquals(emptyList(), controller.errors)

        val findings = checkLayoutGeometry(viewport = phoneViewport)
        assertTrue(
            findings.any {
                it.kind == GeometryDefectKind.SMALL_TOUCH_TARGET &&
                    it.severity == GeometryDefectSeverity.SOFT
            },
            "Expected SMALL_TOUCH_TARGET for 32dp CupertinoChip, got $findings",
        )
        controller.close()
    }

    @Test
    fun detectsSiblingOverlapInCupertinoSurface() = runComposeUiTest {
        val controller = controller()
        controller.createSurface(
            json(
                """{"id":"root","component":"CupertinoTabBar","value":{"@path":"/nav/page"},"modifier":[{"type":"size","width":360,"height":56}],"content":["home","inbox"]}""",
                """{"id":"home","component":"CupertinoTabBarItem","key":"home","label":"Home"}""",
                """{"id":"inbox","component":"CupertinoTabBarItem","key":"inbox","label":"Inbox","modifier":[{"type":"offset","x":-100,"y":0}]}""",
            ),
            Json.parseToJsonElement("""{"nav":{"page":"home"}}""") as JsonObject,
        )
        setContent { SduiTestSurface(controller) }
        waitForIdle()
        assertEquals(emptyList(), controller.errors)

        val findings = checkLayoutGeometry(viewport = phoneViewport)
        assertTrue(
            findings.any {
                it.kind == GeometryDefectKind.SIBLING_OVERLAP &&
                    it.severity == GeometryDefectSeverity.SOFT
            },
            "Expected SIBLING_OVERLAP, got $findings",
        )
        controller.close()
    }

    @Test
    fun cleanCupertinoSurfaceReturnsNoFindingsAcrossViewports() = runComposeUiTest {
        val controller = controller()
        controller.createSurface(
            json(
                """{"id":"root","component":"CupertinoButton","label":"Continue","filled":true,"modifier":[{"type":"size","width":200,"height":52}],"onClick":{"event":{"name":"continue_tapped"}}}"""
            )
        )
        setContent { SduiTestSurface(controller) }
        waitForIdle()
        assertEquals(emptyList(), controller.errors)

        assertEquals(emptyList(), checkLayoutGeometry(viewport = phoneViewport))
        assertEquals(emptyList(), checkLayoutGeometry(viewport = tabletViewport))
        controller.close()
    }
}
