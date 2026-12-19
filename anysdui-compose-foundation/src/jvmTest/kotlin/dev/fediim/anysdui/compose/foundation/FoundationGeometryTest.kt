package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.compose.foundation.anysdui.generated.ComposeFoundationRenderer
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
class FoundationGeometryTest {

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
                    ComposeFoundationRenderer,
                    CatalogValidator.fromJsonString(catalog("compose-foundation-catalog.json")),
                )
            )
        )

    private fun json(vararg components: String): List<JsonObject> = components.map {
        Json.parseToJsonElement(it) as JsonObject
    }

    @Test
    fun detectsZeroSizeVisibleTextInFoundationSurface() = runComposeUiTest {
        val controller = controller()
        controller.createSurface(
            json(
                """{"id":"root","component":"Text","text":"Hidden text","modifier":[{"type":"size","width":0,"height":0}]}"""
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
    fun detectsClippedNonScrollableOverflowAndAllowsScrollableListInFoundationSurface() =
        runComposeUiTest {
            val overflowController = controller()
            overflowController.createSurface(
                json(
                    """{"id":"root","component":"Box","modifier":[{"type":"size","width":100,"height":40}],"children":["wide"]}""",
                    """{"id":"wide","component":"Text","text":"Overflowing foundation label","modifier":[{"type":"wrapContentSize","unbounded":true},{"type":"size","width":260,"height":80}]}""",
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

            val listController = controller()
            listController.createSurface(
                json(
                    """{"id":"root","component":"List","direction":"vertical","modifier":[{"type":"size","width":200,"height":120}],"children":["item1","item2"]}""",
                    """{"id":"item1","component":"Text","text":"First item","modifier":[{"type":"size","width":180,"height":180}]}""",
                    """{"id":"item2","component":"Text","text":"Second item","modifier":[{"type":"size","width":180,"height":180}]}""",
                )
            )
            setContent { SduiTestSurface(listController) }
            waitForIdle()
            assertEquals(emptyList(), listController.errors)

            val listFindings = checkLayoutGeometry(viewport = phoneViewport)
            assertTrue(
                listFindings.none {
                    it.kind == GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW
                },
                "Scrollable Foundation List must not trigger CLIPPED_NON_SCROLLABLE_OVERFLOW: $listFindings",
            )
            listController.close()
        }

    @Test
    fun detectsSmallTouchTargetInFoundationSurface() = runComposeUiTest {
        val controller = controller()
        controller.createSurface(
            json(
                """{"id":"root","component":"Box","modifier":[{"type":"size","width":28,"height":28},{"type":"clickable","action":{"event":{"name":"tap"}}}],"children":["lbl"]}""",
                """{"id":"lbl","component":"Text","text":"Go"}""",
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
            "Expected SMALL_TOUCH_TARGET, got $findings",
        )
        controller.close()
    }

    @Test
    fun detectsSiblingOverlapInFoundationSurface() = runComposeUiTest {
        val controller = controller()
        controller.createSurface(
            json(
                """{"id":"root","component":"Box","modifier":[{"type":"size","width":200,"height":200}],"children":["first","second"]}""",
                """{"id":"first","component":"Text","text":"First","modifier":[{"type":"size","width":80,"height":80}]}""",
                """{"id":"second","component":"Text","text":"Second","modifier":[{"type":"offset","x":20,"y":20},{"type":"size","width":80,"height":80}]}""",
            )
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
    fun cleanFoundationSurfaceReturnsNoFindingsAcrossViewports() = runComposeUiTest {
        val controller = controller()
        controller.createSurface(
            json(
                """{"id":"root","component":"Column","modifier":[{"type":"padding","all":16}],"children":["title","cta"]}""",
                """{"id":"title","component":"Text","text":"Foundation Title"}""",
                """{"id":"cta","component":"Box","modifier":[{"type":"size","width":160,"height":52},{"type":"clickable","action":{"event":{"name":"submit"}}}],"children":["cta_label"]}""",
                """{"id":"cta_label","component":"Text","text":"Continue"}""",
            )
        )
        setContent {
            Box(Modifier.width(phoneViewport.widthPx.dp)) { SduiTestSurface(controller) }
        }
        waitForIdle()
        assertEquals(emptyList(), controller.errors)

        assertEquals(emptyList(), checkLayoutGeometry(viewport = phoneViewport))
        assertEquals(emptyList(), checkLayoutGeometry(viewport = tabletViewport))
        controller.close()
    }
}
