package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.v2.runComposeUiTest
import dev.fediim.anysdui.compose.cupertino.anysdui.generated.ComposeCupertinoRenderer
import dev.fediim.anysdui.compose.testing.SduiTestController
import dev.fediim.anysdui.compose.testing.SduiTestSurface
import dev.fediim.anysdui.validation.CatalogRegistration
import dev.fediim.anysdui.validation.CatalogValidator
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlin.time.TimeSource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * #1154: a tap or drag on the three bound controls writes back, a literal value never does, the
 * alert opens from its trigger and confirms only once armed, and the indicator announces itself.
 */
@OptIn(ExperimentalTestApi::class)
class CupertinoInteractionTest {

    private fun controller(): SduiTestController {
        val catalog =
            listOf(
                    File("../contract/catalogs/compose-cupertino-catalog.json"),
                    File("contract/catalogs/compose-cupertino-catalog.json"),
                )
                .first { it.exists() }
                .readText()
        return SduiTestController(
            listOf(
                CatalogRegistration(
                    ComposeCupertinoRenderer,
                    CatalogValidator.fromJsonString(catalog),
                )
            )
        )
    }

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    /** Shows [components] (the root first) over [data]; the alert's clock is [clock]. */
    private fun ComposeUiTest.show(
        controller: SduiTestController,
        vararg components: String,
        data: String = "{}",
        clock: TimeSource = TimeSource.Monotonic,
    ) {
        controller.createSurface(components.map(::json), json(data))
        setContent {
            CompositionLocalProvider(LocalAlertTimeSource provides clock) {
                SduiTestSurface(controller)
            }
        }
        waitForIdle()
        assertEquals(emptyList(), controller.errors)
    }

    private fun hasRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    // --- Switch --------------------------------------------------------------------------------

    private val switch =
        """{"id":"root","component":"CupertinoSwitch","label":"Wi-Fi","value":{"@path":"/settings/wifi"}}"""

    @Test
    fun aTapTogglesTheBoundSwitchBackAndForth() = runComposeUiTest {
        val controller = controller()
        show(controller, switch, data = """{"settings":{"wifi":true}}""")
        val node = onNodeWithText("Wi-Fi")
        node.assert(hasRole(Role.Switch))
        node.assertIsOn()

        node.performTouchInput { click() }
        waitForIdle()
        assertEquals(JsonPrimitive(false), controller.value("/settings/wifi"))
        node.assertIsOff()

        node.performTouchInput { click() }
        waitForIdle()
        assertEquals(JsonPrimitive(true), controller.value("/settings/wifi"))
        node.assertIsOn()
        controller.close()
    }

    @Test
    fun aLiteralSwitchIsNotEnabledAndATapWritesNothing() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            """{"id":"root","component":"CupertinoSwitch","label":"Wi-Fi","value":true}""",
            data = """{"settings":{"wifi":false}}""",
        )
        val node = onNodeWithText("Wi-Fi")
        node.assertIsNotEnabled()
        node.assertIsOn()
        node.performTouchInput { click() }
        waitForIdle()
        node.assertIsOn()
        assertEquals(JsonPrimitive(false), controller.value("/settings/wifi"))
        controller.close()
    }

    @Test
    fun aSwitchBoundToTheStringTrueShowsOnAndATapWritesJsonFalse() = runComposeUiTest {
        val controller = controller()
        show(controller, switch, data = """{"settings":{"wifi":"true"}}""")
        val node = onNodeWithText("Wi-Fi")
        node.assertIsOn()
        node.performTouchInput { click() }
        waitForIdle()
        assertEquals(JsonPrimitive(false), controller.value("/settings/wifi"))
        node.assertIsOff()
        controller.close()
    }

    // --- Segmented control ---------------------------------------------------------------------

    private val segments =
        """{"id":"root","component":"CupertinoSegmentedControl","options":[{"label":"Day","value":"day"},{"label":"Week","value":"week"},{"label":"Month","value":"month"}],"value":{"@path":"/stats/range"}}"""

    @Test
    fun theStoredSegmentIsSelectedAndATapStoresTheTappedValue() = runComposeUiTest {
        val controller = controller()
        show(controller, segments, data = """{"stats":{"range":"week"}}""")
        onNodeWithText("Week").assertIsSelected()
        onNodeWithText("Week").assert(hasRole(Role.Tab))

        onNodeWithText("Month").performTouchInput { click() }
        waitForIdle()
        assertEquals(JsonPrimitive("month"), controller.value("/stats/range"))
        onNodeWithText("Month").assertIsSelected()
        controller.close()
    }

    @Test
    fun aLiteralSegmentValueIsNotEnabledAndATapWritesNothing() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            segments.replace("""{"@path":"/stats/range"}""", "\"week\""),
            data = """{"stats":{"range":"day"}}""",
        )
        onNodeWithText("Month").assertIsNotEnabled()
        onNodeWithText("Month").performTouchInput { click() }
        waitForIdle()
        assertEquals(JsonPrimitive("day"), controller.value("/stats/range"))
        controller.close()
    }

    // --- Slider --------------------------------------------------------------------------------

    private fun slider(
        min: Int = 0,
        max: Int = 100,
        value: String = """{"@path":"/player/volume"}""",
    ) = """{"id":"root","component":"CupertinoSlider","value":$value,"min":$min,"max":$max}"""

    private val hasRange = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    private fun SemanticsNodeInteraction.setProgress(target: Float) {
        performSemanticsAction(SemanticsActions.SetProgress) { it(target) }
    }

    @Test
    fun setProgressStoresTheValueAsADouble() = runComposeUiTest {
        val controller = controller()
        show(controller, slider(), data = """{"player":{"volume":40}}""")
        val node = onNode(hasRange)
        assertEquals(
            40f,
            node.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current,
        )

        node.setProgress(75f)
        waitForIdle()
        assertEquals(JsonPrimitive(75.0), controller.value("/player/volume"))
        controller.close()
    }

    @Test
    fun aSwipeToTheRightEdgeStoresTheHighEnd() = runComposeUiTest {
        val controller = controller()
        show(controller, slider(), data = """{"player":{"volume":40}}""")
        onNode(hasRange).performTouchInput {
            swipe(Offset(left + 4f, centerY), Offset(right + 40f, centerY))
        }
        waitForIdle()
        assertEquals(JsonPrimitive(100.0), controller.value("/player/volume"))
        controller.close()
    }

    @Test
    fun aTapOnTheTrackStoresTheValueAtThePoint() = runComposeUiTest {
        val controller = controller()
        show(controller, slider(), data = """{"player":{"volume":40}}""")
        onNode(hasRange).performTouchInput { click(Offset(right, centerY)) }
        waitForIdle()
        val stored = (controller.value("/player/volume") as JsonPrimitive).content.toDouble()
        assertTrue(stored > 95.0, "stored $stored")
        controller.close()
    }

    @Test
    fun anUndrawableRangeIsZeroToOneAndSetProgressStoresInIt() = runComposeUiTest {
        val controller = controller()
        show(controller, slider(min = 10, max = 0), data = """{"player":{"volume":0}}""")
        onNode(hasRange).setProgress(0.5f)
        waitForIdle()
        assertEquals(JsonPrimitive(0.5), controller.value("/player/volume"))
        controller.close()
    }

    @Test
    fun aLiteralSliderValueHasNoSetProgressAction() = runComposeUiTest {
        val controller = controller()
        show(controller, slider(value = "40"))
        onNode(hasRange).assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetProgress))
        onNode(hasRange).assertIsNotEnabled()
        controller.close()
    }

    @Test
    fun setProgressWithNanReturnsFalseAndStoresNothing() = runComposeUiTest {
        val controller = controller()
        show(controller, slider(), data = """{"player":{"volume":40}}""")
        val action =
            assertNotNull(
                onNode(hasRange).fetchSemanticsNode().config[SemanticsActions.SetProgress].action
            )
        var result: Boolean? = null
        runOnUiThread { result = action(Float.NaN) }
        waitForIdle()
        assertEquals(false, result)
        assertEquals(JsonPrimitive(40), controller.value("/player/volume"))
        controller.close()
    }

    // --- Button --------------------------------------------------------------------------------

    @Test
    fun oneClickOnAButtonSendsOneEvent() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            """{"id":"root","component":"CupertinoButton","label":"Continue","filled":true,"onClick":{"event":{"name":"continue_tapped"}}}""",
        )
        onNodeWithText("Continue").assert(hasRole(Role.Button))
        onNodeWithText("Continue").performTouchInput { click() }
        waitForIdle()
        assertEquals(listOf("continue_tapped"), controller.actions.map { it.name })
        controller.close()
    }

    // --- Alert ---------------------------------------------------------------------------------

    private fun alert(extra: String = "", trigger: String = "delete_button") =
        """{"id":"root","component":"CupertinoAlertDialog","trigger":"$trigger","title":"Delete note?","message":"This cannot be undone.","confirmLabel":"Delete","cancelLabel":"Cancel","destructive":true,"onConfirm":{"event":{"name":"delete_confirmed"}}$extra}"""

    private fun deleteButton(modifier: String = "") =
        """{"id":"delete_button","component":"CupertinoButton","label":"Delete","onClick":{"event":{"name":"delete_tapped"}}$modifier}"""

    private fun ComposeUiTest.openByTap(node: SemanticsNodeInteraction) {
        node.performTouchInput { click() }
        waitForIdle()
    }

    @Test
    fun aTapOnTheTriggerShowsTheAlertAndSendsTheTriggersOwnActionOnce() = runComposeUiTest {
        val controller = controller()
        show(controller, alert(), deleteButton())
        onNodeWithText("Delete note?").assertDoesNotExist()

        openByTap(onNodeWithText("Delete"))
        onNodeWithText("Delete note?").assertExists()
        onNodeWithText("This cannot be undone.").assertExists()
        assertEquals(listOf("delete_tapped"), controller.actions.map { it.name })
        controller.close()
    }

    @Test
    fun confirmSendsTheConfirmEventOnceAndClosesTheAlert() = runComposeUiTest {
        val clock = TestTimeSource()
        val controller = controller()
        show(controller, alert(), deleteButton(), clock = clock)
        openByTap(onNodeWithText("Delete"))
        clock += 600.milliseconds

        onAllNodesWithText("Delete").onLast().performSemanticsAction(SemanticsActions.OnClick) {
            it()
        }
        waitForIdle()
        assertEquals(
            listOf("delete_tapped", "delete_confirmed"),
            controller.actions.map { it.name },
        )
        onNodeWithText("Delete note?").assertDoesNotExist()
        controller.close()
    }

    @Test
    fun confirmDoesNothingUntilFiveHundredMillisecondsHavePassed() = runComposeUiTest {
        val clock = TestTimeSource()
        val controller = controller()
        show(controller, alert(), deleteButton(), clock = clock)
        openByTap(onNodeWithText("Delete"))

        clock += 100.milliseconds
        onAllNodesWithText("Delete").onLast().performSemanticsAction(SemanticsActions.OnClick) {
            it()
        }
        waitForIdle()
        assertEquals(listOf("delete_tapped"), controller.actions.map { it.name })
        onNodeWithText("Delete note?").assertExists()

        clock += 500.milliseconds
        onAllNodesWithText("Delete").onLast().performSemanticsAction(SemanticsActions.OnClick) {
            it()
        }
        waitForIdle()
        assertEquals(
            listOf("delete_tapped", "delete_confirmed"),
            controller.actions.map { it.name },
        )
        controller.close()
    }

    private val cancelEvent = ""","onCancel":{"event":{"name":"delete_cancelled"}}"""

    @Test
    fun cancelSendsOnlyTheCancelEventAndClosesTheAlert() = runComposeUiTest {
        val clock = TestTimeSource()
        val controller = controller()
        show(controller, alert(cancelEvent), deleteButton(), clock = clock)
        openByTap(onNodeWithText("Delete"))
        clock += 600.milliseconds

        onNodeWithText("Cancel").performSemanticsAction(SemanticsActions.OnClick) { it() }
        waitForIdle()
        assertEquals(
            listOf("delete_tapped", "delete_cancelled"),
            controller.actions.map { it.name },
        )
        onNodeWithText("Delete note?").assertDoesNotExist()
        controller.close()
    }

    /** A trigger that is plain text: no click handler of its own, so the alert owns the tap. */
    private fun ComposeUiTest.showWithTextTrigger(
        controller: SduiTestController,
        clock: TimeSource = TimeSource.Monotonic,
    ) {
        controller.stubById("label_trigger") { BasicText("Open sesame") }
        show(
            controller,
            alert(cancelEvent, trigger = "label_trigger"),
            """{"id":"label_trigger","component":"CupertinoActivityIndicator"}""",
            clock = clock,
        )
    }

    @Test
    fun aTextTriggerOpensTheAlertByTap() = runComposeUiTest {
        val controller = controller()
        showWithTextTrigger(controller)
        openByTap(onNodeWithText("Open sesame"))
        onNodeWithText("Delete note?").assertExists()
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    @Test
    fun aTextTriggerOpensTheAlertByTheClickSemanticsAction() = runComposeUiTest {
        val controller = controller()
        showWithTextTrigger(controller)
        val node = onNodeWithText("Open sesame")
        node.assert(hasRole(Role.Button))
        node.performSemanticsAction(SemanticsActions.OnClick) { it() }
        waitForIdle()
        onNodeWithText("Delete note?").assertExists()
        controller.close()
    }

    @Test
    fun aPressDraggedOffTheTriggerOpensNothingAndSendsNothing() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            alert(),
            deleteButton(""","modifier":[{"type":"size","width":160,"height":60}]"""),
        )
        onNodeWithText("Delete").performTouchInput {
            down(center)
            moveBy(Offset(300f, 0f))
            up()
        }
        waitForIdle()
        onNodeWithText("Delete note?").assertDoesNotExist()
        assertEquals(emptyList(), controller.actions)
        controller.close()
    }

    @Test
    fun aPressPastTheSlopThatEndsInsideRunsTheTriggersActionButOpensNothing() = runComposeUiTest {
        val controller = controller()
        show(
            controller,
            alert(),
            deleteButton(""","modifier":[{"type":"size","width":200,"height":60}]"""),
        )
        onNodeWithText("Delete").performTouchInput {
            down(center - Offset(60f, 0f))
            moveBy(Offset(120f, 0f))
            up()
        }
        waitForIdle()
        onNodeWithText("Delete note?").assertDoesNotExist()
        // Stricter than clickable (L7): the clickable trigger still runs its own action.
        assertEquals(listOf("delete_tapped"), controller.actions.map { it.name })
        controller.close()
    }

    @Test
    fun activatingAClickableTriggerBySemanticsRunsOnlyItsOwnAction() = runComposeUiTest {
        val controller = controller()
        show(controller, alert(), deleteButton())
        onNodeWithText("Delete").performSemanticsAction(SemanticsActions.OnClick) { it() }
        waitForIdle()
        // The known ceiling (L7): the alert opens from a tap or a Text trigger, not from this.
        assertEquals(listOf("delete_tapped"), controller.actions.map { it.name })
        onNodeWithText("Delete note?").assertDoesNotExist()
        controller.close()
    }

    @Test
    fun dismissingTheAlertSendsTheCancelEventAndClosesIt() = runComposeUiTest {
        val clock = TestTimeSource()
        val controller = controller()
        show(controller, alert(cancelEvent), deleteButton(), clock = clock)
        openByTap(onNodeWithText("Delete"))
        clock += 600.milliseconds

        // A touch outside the dialog content: the trigger lies under the scrim, away from the
        // centred dialog.
        onAllNodesWithText("Delete").onFirst().performTouchInput { click(Offset(2f, 2f)) }
        waitForIdle()
        assertEquals(
            listOf("delete_tapped", "delete_cancelled"),
            controller.actions.map { it.name },
        )
        onNodeWithText("Delete note?").assertDoesNotExist()
        controller.close()
    }

    // --- Indicator -----------------------------------------------------------------------------

    private val indeterminate =
        SemanticsMatcher.expectValue(
            SemanticsProperties.ProgressBarRangeInfo,
            ProgressBarRangeInfo.Indeterminate,
        )

    @Test
    fun theIndicatorIsIndeterminateWhileAnimatingAndAbsentWhenStopped() = runComposeUiTest {
        mainClock.autoAdvance = false
        val controller = controller()
        show(
            controller,
            """{"id":"root","component":"CupertinoActivityIndicator","animating":{"@path":"/loading/busy"}}""",
            data = """{"loading":{"busy":true}}""",
        )
        mainClock.advanceTimeByFrame()
        onNode(indeterminate).assertExists()

        controller.updateDataModel("/loading/busy", JsonPrimitive(false))
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        onNode(indeterminate).assertDoesNotExist()
        controller.close()
    }

    // --- Accessibility -----------------------------------------------------------------

    private fun labelled(component: String, label: String) =
        component.replaceFirst(
            """{"id":"root",""",
            """{"id":"root","accessibility":{"label":"$label"},""",
        )

    @Test
    fun aSwitchLabelLandsOnTheSwitchNodeWithItsRoleAndState() = runComposeUiTest {
        val controller = controller()
        show(controller, labelled(switch, "Wireless"), data = """{"settings":{"wifi":true}}""")
        val node = onNodeWithContentDescription("Wireless")
        node.assert(hasRole(Role.Switch))
        node.assert(
            SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On)
        )

        node.performTouchInput { click() }
        waitForIdle()
        assertEquals(JsonPrimitive(false), controller.value("/settings/wifi"))
        controller.close()
    }

    @Test
    fun aSegmentedControlLabelLandsOnTheControlAndTheSegmentsKeepTheirRole() = runComposeUiTest {
        val controller = controller()
        show(controller, labelled(segments, "Range"), data = """{"stats":{"range":"week"}}""")
        onNodeWithContentDescription("Range")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
        onNodeWithText("Week").assert(hasRole(Role.Tab))
        controller.close()
    }

    @Test
    fun aSliderLabelLandsOnTheNodeWithTheRange() = runComposeUiTest {
        val controller = controller()
        show(controller, labelled(slider(), "Volume"), data = """{"player":{"volume":40}}""")
        onNodeWithContentDescription("Volume").assert(hasRange)
        controller.close()
    }

    @Test
    fun anAlertLabelLandsOnTheTriggerWhichStillOpensTheAlert() = runComposeUiTest {
        val controller = controller()
        show(controller, labelled(alert(), "Delete the note"), deleteButton())
        val node = onNodeWithContentDescription("Delete the note")
        node.assert(hasRole(Role.Button))

        openByTap(node)
        onNodeWithText("Delete note?").assertExists()
        controller.close()
    }
}
