package com.acme.chat.agent

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.acme.sdui.AcmeTheme
import com.acme.sdui.anysdui.generated.BrandRenderer
import dev.fediim.anysdui.agent.parser.A2uiPart
import dev.fediim.anysdui.compose.basic.anysdui.generated.ComposeBasicRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.runtime.CatalogRenderer
import dev.fediim.anysdui.runtime.SduiSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Draws every surface of the scripted conversation with the KMP variant of the design system. */
@OptIn(ExperimentalTestApi::class)
class ScriptedSurfacesRenderTest {
    private val brandComponents =
        setOf(
            "AcmeText",
            "AcmeIcon",
            "AcmeCard",
            "AcmeButton",
            "AcmeQuickReplies",
            "AcmeProductCard",
            "AcmeOrderStatus",
            "AcmeTextField",
        )

    private fun testRegistrations(): List<CatalogRegistration<CatalogRenderer>> {
        val catalog =
            readFile(
                systemProperty("acme.catalog.kmp"),
                ":acme-sdui-kmp:kspCommonMainKotlinMetadata",
            )
        val types =
            readFile(
                systemProperty("acme.types.kmp"),
                ":acme-sdui-kmp:kspCommonMainKotlinMetadata",
            )
        val basicCatalog =
            readFile(
                systemProperty("acme.catalog.basic"),
                ":acme-sdui-kmp:kspCommonMainKotlinMetadata",
            )
        return listOf(
            CatalogRegistration(BrandRenderer, CatalogValidator.fromJsonString(catalog, types)),
            CatalogRegistration(
                ComposeBasicRenderer,
                CatalogValidator.fromJsonString(basicCatalog),
            ),
        )
    }

    @Test
    fun scriptedSurfacesRenderAndBuyYieldsTheActionTheAgentGets() = runComposeUiTest {
        val registrations = testRegistrations()
        val answers = scriptedConversation()
        val parts = answers.flatten().filterIsInstance<A2uiPart>()
        val controllers = parts.map { part ->
            SduiTestController(registrations, surfaceIdOf(part.a2ui)).also { controller ->
                part.a2ui.forEach { controller.host.apply(it) }
            }
        }

        setContent { AcmeTheme { Column { controllers.forEach { SduiTestSurface(it) } } } }
        waitForIdle()

        controllers.forEach { assertEquals(emptyList(), it.errors) }
        onAllNodesWithText("Unknown component", substring = true).assertCountEquals(0)
        // The runtime's own fallback texts (RenderScope).
        onAllNodesWithText("Error rendering component", substring = true).assertCountEquals(0)
        onAllNodesWithText("Error component id=", substring = true).assertCountEquals(0)
        val drawn =
            parts
                .flatMap { componentsOf(it.a2ui) }
                .map { it["component"]!!.jsonPrimitive.content }
                .toSet()
        assertEquals(brandComponents + "Divider", drawn)
        listOf(
                "Running shoes",
                "Trail Runner",
                "Delivery note",
                "Placed",
                "Order A-1001-trail-runner - note: ",
                "Add a delivery note",
            )
            .forEach { onNodeWithText(it).assertExists() }

        controllers.last().updateDataModel("/note", JsonPrimitive("Leave at door"))
        waitForIdle()
        onNodeWithText("Order A-1001-trail-runner - note: Leave at door").assertExists()
        onAllNodesWithText("Add a delivery note").assertCountEquals(0)

        onNodeWithText("Buy").performClick()
        waitForIdle()
        val (name, context) =
            buyEventOf(answers[1].filterIsInstance<A2uiPart>().flatMap { it.a2ui })
        val taken = controllers.flatMap { it.actions }.single()
        assertEquals(name, taken.name)
        assertEquals(context, taken.context)
        controllers.forEach { it.close() }
    }

    @Test
    fun readinessGateShowsLoadingSlotUntilOrderIdResolves() = runComposeUiTest {
        val controller = SduiTestController(testRegistrations(), "pending-order")
        val node =
            Json.parseToJsonElement(
                    """{"id": "root", "component": "AcmeOrderStatus", "orderId": {"@path": "/pendingId"}, "status": "placed"}"""
                )
                .jsonObject
        controller.createSurface(listOf(node))

        setContent {
            val loadingSlot: @Composable (String) -> Unit = remember {
                { id -> BasicText("Loading $id...") }
            }
            AcmeTheme {
                SduiSurface(
                    host = controller.host,
                    surfaceId = controller.surfaceId,
                    renderer = checkNotNull(controller.host.registeredRenderer),
                    loadingComponent = loadingSlot,
                )
            }
        }
        waitForIdle()

        onNodeWithText("Loading root...").assertExists()
        onAllNodesWithText("Placed").assertCountEquals(0)

        controller.updateDataModel("/pendingId", JsonPrimitive("A-2002"))
        waitForIdle()

        onAllNodesWithText("Loading root...").assertCountEquals(0)
        onNodeWithText("Order A-2002").assertExists()
        onNodeWithText("Placed").assertExists()
        controller.close()
    }
}
