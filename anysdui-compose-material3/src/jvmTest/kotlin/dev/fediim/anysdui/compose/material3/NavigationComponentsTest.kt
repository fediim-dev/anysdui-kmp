package dev.fediim.anysdui.compose.material3

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * Renders the navigation tier (issue #1185): the vendored examples, the app bars and scaffold, the
 * selection convention of the four selection containers (the drawer is in [DrawerComponentsTest]).
 */
@OptIn(ExperimentalTestApi::class)
class NavigationComponentsTest {

    private val exampleNames =
        listOf(
            "m3-top-app-bar",
            "m3-center-aligned-top-app-bar",
            "m3-medium-top-app-bar",
            "m3-large-top-app-bar",
            "m3-bottom-app-bar",
            "m3-primary-tab-row",
            "m3-secondary-tab-row",
            "m3-tab",
            "m3-navigation-bar",
            "m3-navigation-bar-item",
            "m3-navigation-rail",
            "m3-navigation-rail-item",
            "m3-modal-navigation-drawer",
            "m3-modal-drawer-sheet",
            "m3-navigation-drawer-item",
            "m3-scaffold",
        )

    @Test
    fun everyVendoredExampleRendersWithoutErrors() {
        for (name in exampleNames) {
            runComposeUiTest {
                val components =
                    Json.parseToJsonElement(
                            contract("compose-material3/examples/$name.json").readText()
                        )
                        .jsonArray
                        .map { it.jsonObject }
                        .first { "updateComponents" in it }
                        .getValue("updateComponents")
                        .jsonObject
                        .getValue("components")
                        .jsonArray
                        .map { it.jsonObject }
                val controller = controller()
                controller.createSurface(components)
                setContent { SduiTestSurface(controller) }
                waitForIdle()
                assertEquals(emptyList(), controller.errors, name)
                onNodeWithText("Error rendering component", substring = true).assertDoesNotExist()
                controller.close()
            }
        }
    }

    // --- app bars and scaffold -----------------------------------------------------------------

    @Test
    fun topBarDrawsItsTitleActionsAndNavigationIcon() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            listOf(
                """{"id":"root","component":"M3TopAppBar","title":"t","navigationIcon":"n","actions":["a"]}""",
                text("t", "Heading"),
                """{"id":"n","component":"M3Icon","image":{"type":"icon","value":"menu"}}""",
                text("a", "Action"),
            ),
        )
        onNodeWithText("Heading").assertIsDisplayed()
        onNodeWithText("Action").assertIsDisplayed()
        assertEquals(emptyList(), controller.errors)
        controller.close()
    }

    private val scaffoldWithBar =
        listOf(
            """{"id":"root","component":"M3Scaffold","topBar":"bar","content":"body"}""",
            """{"id":"bar","component":"M3TopAppBar","title":"t"}""",
            text("t", "Heading"),
            text("body", "Page"),
        )

    @Test
    fun scaffoldPlacesTheTopBarAboveTheContent() = runComposeUiTest {
        val controller = controller()
        show(controller, scaffoldWithBar)
        val bar = onNodeWithText("Heading").getBoundsInRoot()
        val page = onNodeWithText("Page").getBoundsInRoot()
        assertTrue(bar.bottom <= page.top, "bar $bar must end above the page $page")
        assertEquals(emptyList(), controller.errors)
        controller.close()
    }

    @Test
    fun scaffoldWithAnEnterAlwaysBarSurvivesAScroll() = runComposeUiTest {
        // The catalog has no scrolling component to push the bar, so this pins that the scroll link
        // wiring renders and takes a swipe without an error.
        val controller = controller()
        val renderErrors = mutableListOf<String>()
        show(
            controller,
            listOf(
                """{"id":"root","component":"M3Scaffold","topBar":"bar","content":"col"}""",
                """{"id":"bar","component":"M3TopAppBar","title":"t","scrollBehavior":"enterAlways"}""",
                text("t", "Heading"),
                """{"id":"col","component":"M3Column","content":["body"]}""",
                text("body", "Page"),
            ),
            renderErrors = renderErrors,
        )
        onRoot().performTouchInput { swipeUp() }
        waitForIdle()
        assertEquals(emptyList(), renderErrors)
        assertEquals(emptyList(), controller.errors)
        controller.close()
    }

    private fun unbounded(inner: String, vararg nodes: String) =
        listOf(
            """{"id":"root","component":"M3Box","modifier":[{"type":"wrapContentHeight","unbounded":true}],"content":["inner"]}""",
            inner,
            *nodes,
        )

    @Test
    fun scaffoldWithoutABoundedHeightShowsTheErrorAndDoesNotCrash() = runComposeUiTest {
        val controller = controller()
        val renderErrors = mutableListOf<String>()
        show(
            controller,
            unbounded(
                """{"id":"inner","component":"M3Scaffold","content":"body"}""",
                text("body", "Page"),
            ),
            renderErrors = renderErrors,
        )
        assertTrue(renderErrors.single().contains("bounded height"), renderErrors.toString())
        controller.close()
    }

    @Test
    fun drawerWithoutABoundedHeightShowsTheErrorAndDoesNotCrash() = runComposeUiTest {
        val controller = controller()
        val renderErrors = mutableListOf<String>()
        show(
            controller,
            unbounded(
                """{"id":"inner","component":"M3ModalNavigationDrawer","drawerContent":"sheet","content":"body"}""",
                """{"id":"sheet","component":"M3ModalDrawerSheet","value":{"@path":"/nav"},"content":[]}""",
                text("body", "Page"),
            ),
            renderErrors = renderErrors,
        )
        assertTrue(renderErrors.single().contains("bounded height"), renderErrors.toString())
        controller.close()
    }

    // --- selection containers ------------------------------------------------------------------

    private class Kind(
        val container: String,
        val item: String,
        val itemProps: String,
        val wrongContainer: String,
        val wrongItem: String,
        val wrongItemProps: String,
        val named: List<String>,
    )

    private val kinds =
        listOf(
            Kind(
                "M3PrimaryTabRow",
                "M3Tab",
                """"text":"%s"""",
                "M3NavigationBar",
                "M3NavigationBarItem",
                """"label":"%s","icon":"ic"""",
                listOf("M3PrimaryTabRow", "M3SecondaryTabRow"),
            ),
            Kind(
                "M3SecondaryTabRow",
                "M3Tab",
                """"text":"%s"""",
                "M3NavigationRail",
                "M3NavigationRailItem",
                """"label":"%s","icon":"ic"""",
                listOf("M3PrimaryTabRow", "M3SecondaryTabRow"),
            ),
            Kind(
                "M3NavigationBar",
                "M3NavigationBarItem",
                """"label":"%s","icon":"ic"""",
                "M3PrimaryTabRow",
                "M3Tab",
                """"text":"%s"""",
                listOf("M3NavigationBar"),
            ),
            Kind(
                "M3NavigationRail",
                "M3NavigationRailItem",
                """"label":"%s","icon":"ic"""",
                "M3NavigationBar",
                "M3NavigationBarItem",
                """"label":"%s","icon":"ic"""",
                listOf("M3NavigationRail"),
            ),
            Kind(
                "M3ModalDrawerSheet",
                "M3NavigationDrawerItem",
                """"label":"%s"""",
                "M3NavigationBar",
                "M3NavigationBarItem",
                """"label":"%s","icon":"ic"""",
                listOf("M3ModalDrawerSheet"),
            ),
        )

    private fun Kind.components(value: String): List<String> =
        listOf(
            """{"id":"root","component":"$container","value":$value,"content":["a","b"]}""",
            """{"id":"a","component":"$item","key":"a",${itemProps.format("Alpha")}}""",
            """{"id":"b","component":"$item","key":"b","onClick":{"event":{"name":"b_clicked"}},${itemProps.format("Beta")}}""",
            text("ic", "x"),
        )

    @Test
    fun clickWritesTheKeyThenSendsTheItemEvent() {
        for (kind in kinds) {
            runComposeUiTest {
                val controller = controller()
                show(
                    controller,
                    kind.components("""{"@path":"/nav/page"}"""),
                    mapOf("/nav" to """{"page":"a"}"""),
                )
                onNodeWithText("Beta").performClick()
                waitForIdle()
                assertEquals(JsonPrimitive("b"), controller.value("/nav/page"), kind.container)
                assertEquals("b_clicked", controller.actions.single().name, kind.container)
                controller.close()
            }
        }
    }

    @Test
    fun literalValueDisablesTheItems() {
        for (kind in kinds) {
            runComposeUiTest {
                val controller = controller()
                show(controller, kind.components("\"a\""))
                onNodeWithText("Beta").performClick()
                waitForIdle()
                assertEquals(emptyList(), controller.actions, kind.container)
                assertEquals(null, controller.value("/nav/page"), kind.container)
                controller.close()
            }
        }
    }

    @Test
    fun valueMatchingNoKeyRendersWithoutAnError() {
        for (kind in kinds) {
            runComposeUiTest {
                val controller = controller()
                val renderErrors = mutableListOf<String>()
                show(
                    controller,
                    kind.components("""{"@path":"/nav/page"}"""),
                    mapOf("/nav" to """{"page":"missing"}"""),
                    renderErrors,
                )
                onNodeWithText("Alpha").assertIsDisplayed()
                assertEquals(emptyList(), renderErrors, kind.container)
                assertEquals(emptyList(), controller.errors, kind.container)
                controller.close()
            }
        }
    }

    @Test
    fun tabRowWithAListedIdThatIsNotOnTheSurfaceRendersWithoutCrashing() {
        for (row in listOf("M3PrimaryTabRow", "M3SecondaryTabRow")) {
            runComposeUiTest {
                val controller = controller()
                show(
                    controller,
                    listOf(
                        """{"id":"root","component":"$row","value":{"@path":"/nav/page"},"content":["a","b","c"]}""",
                        """{"id":"a","component":"M3Tab","key":"a","text":"Alpha"}""",
                        """{"id":"c","component":"M3Tab","key":"c","text":"Gamma"}""",
                    ),
                    mapOf("/nav" to """{"page":"c"}"""),
                    // A loading slot that draws nothing: the row lays out two tabs for three ids.
                    loadingComponent = {},
                )
                onNodeWithText("Gamma").assertIsDisplayed()
                controller.close()
            }
        }
    }

    @Test
    fun itemOutsideItsContainerShowsTheErrorNamingTheContainers() {
        for (kind in kinds) {
            runComposeUiTest {
                val controller = controller()
                val renderErrors = mutableListOf<String>()
                show(
                    controller,
                    listOf(
                        """{"id":"root","component":"${kind.item}","key":"a",${kind.itemProps.format("Alpha")}}""",
                        text("ic", "x"),
                    ),
                    renderErrors = renderErrors,
                )
                val message = renderErrors.single()
                kind.named.forEach { assertTrue(message.contains(it), "$message / $it") }
                controller.close()
            }
        }
    }

    @Test
    fun itemInTheWrongContainerShowsTheErrorNamingItsContainers() {
        for (kind in kinds) {
            runComposeUiTest {
                val controller = controller()
                val renderErrors = mutableListOf<String>()
                show(
                    controller,
                    listOf(
                        """{"id":"root","component":"${kind.wrongContainer}","value":{"@path":"/nav/page"},"content":["a"]}""",
                        """{"id":"a","component":"${kind.item}","key":"a",${kind.itemProps.format("Alpha")}}""",
                        text("ic", "x"),
                    ),
                    renderErrors = renderErrors,
                )
                val message = renderErrors.single()
                kind.named.forEach { assertTrue(message.contains(it), "$message / $it") }
                controller.close()
            }
        }
    }
}
