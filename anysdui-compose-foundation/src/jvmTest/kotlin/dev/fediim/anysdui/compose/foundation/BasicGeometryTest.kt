package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
class BasicGeometryTest {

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
    fun detectsZeroSizeVisibleTextInBasicSurface() = runComposeUiTest {
        val controller = controller()
        controller.createSurface(
            json(
                """{"id":"root","component":"Row","children":["img1","img2","img3","img4","ico","collapsed"]}""",
                """{"id":"img1","component":"Image","url":"https://example.com/1.png","variant":"smallFeature"}""",
                """{"id":"img2","component":"Image","url":"https://example.com/2.png","variant":"smallFeature"}""",
                """{"id":"img3","component":"Image","url":"https://example.com/3.png","variant":"smallFeature"}""",
                """{"id":"img4","component":"Image","url":"https://example.com/4.png","variant":"smallFeature"}""",
                """{"id":"ico","component":"Icon","name":"info"}""",
                """{"id":"collapsed","component":"Text","text":"Hidden Basic text"}""",
            )
        )
        setContent {
            Box(Modifier.width(phoneViewport.widthPx.dp)) { SduiTestSurface(controller) }
        }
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
    fun detectsClippedNonScrollableOverflowAndAllowsScrollableListInBasicSurface() =
        runComposeUiTest {
            val overflowController = controller()
            overflowController.createSurface(
                json(
                    """{"id":"root","component":"Row","children":["img1","img2","img3","img4","img5"]}""",
                    """{"id":"img1","component":"Image","url":"https://example.com/1.png","variant":"smallFeature"}""",
                    """{"id":"img2","component":"Image","url":"https://example.com/2.png","variant":"smallFeature"}""",
                    """{"id":"img3","component":"Image","url":"https://example.com/3.png","variant":"smallFeature"}""",
                    """{"id":"img4","component":"Image","url":"https://example.com/4.png","variant":"smallFeature"}""",
                    """{"id":"img5","component":"Image","url":"https://example.com/5.png","variant":"smallFeature"}""",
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
                "Expected CLIPPED_NON_SCROLLABLE_OVERFLOW on 390x844, got $overflowFindings",
            )
            overflowController.close()

            val listController = controller()
            listController.createSurface(
                json(
                    """{"id":"root","component":"List","direction":"horizontal","children":["img1","img2","img3","img4","img5"]}""",
                    """{"id":"img1","component":"Image","url":"https://example.com/1.png","variant":"smallFeature"}""",
                    """{"id":"img2","component":"Image","url":"https://example.com/2.png","variant":"smallFeature"}""",
                    """{"id":"img3","component":"Image","url":"https://example.com/3.png","variant":"smallFeature"}""",
                    """{"id":"img4","component":"Image","url":"https://example.com/4.png","variant":"smallFeature"}""",
                    """{"id":"img5","component":"Image","url":"https://example.com/5.png","variant":"smallFeature"}""",
                )
            )
            setContent {
                Box(Modifier.width(phoneViewport.widthPx.dp)) { SduiTestSurface(listController) }
            }
            waitForIdle()
            assertEquals(emptyList(), listController.errors)

            val listFindings = checkLayoutGeometry(viewport = phoneViewport)
            assertTrue(
                listFindings.none {
                    it.kind == GeometryDefectKind.CLIPPED_NON_SCROLLABLE_OVERFLOW
                },
                "Scrollable List must not trigger CLIPPED_NON_SCROLLABLE_OVERFLOW: $listFindings",
            )
            listController.close()
        }

    @Test
    fun detectsSmallTouchTargetInBasicSurface() = runComposeUiTest {
        val controller = controller()
        controller.createSurface(
            json(
                """{"id":"root","component":"Modal","trigger":"tiny_trigger","content":"dialog_body"}""",
                """{"id":"tiny_trigger","component":"Text","text":"Go"}""",
                """{"id":"dialog_body","component":"Text","text":"Modal content"}""",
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
            "Expected SMALL_TOUCH_TARGET for tiny Modal trigger, got $findings",
        )
        controller.close()
    }

    @Test
    fun detectsSiblingOverlapInBasicSurface() = runComposeUiTest {
        val controller = controller()
        controller.stubById("overlap_host") {
            Box(Modifier.size(200.dp)) {
                Box(Modifier.size(80.dp).semantics { contentDescription = "First" }) {
                    BasicText("First")
                }
                Box(
                    Modifier.offset(16.dp, 16.dp).size(80.dp).semantics {
                        contentDescription = "Second"
                    }
                ) {
                    BasicText("Second")
                }
            }
        }
        controller.createSurface(
            json(
                """{"id":"root","component":"Column","children":["overlap_host"]}""",
                """{"id":"overlap_host","component":"Card","child":"placeholder"}""",
                """{"id":"placeholder","component":"Text","text":"Placeholder"}""",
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
    fun cleanBasicSurfaceReturnsNoFindingsAcrossViewports() = runComposeUiTest {
        val controller = controller()
        controller.createSurface(
            json(
                """{"id":"root","component":"Column","children":["heading","summary_card"]}""",
                """{"id":"heading","component":"Text","text":"Welcome to AnySDUI"}""",
                """{"id":"summary_card","component":"Card","child":"summary_text"}""",
                """{"id":"summary_text","component":"Text","text":"Clean Basic surface layout"}""",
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
