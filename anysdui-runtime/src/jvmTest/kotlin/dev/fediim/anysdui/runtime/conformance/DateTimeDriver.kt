package dev.fediim.anysdui.runtime.conformance

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick

/**
 * Drives a `DateTimeInput` through its dialogs, as a user does: Pick, the day, OK, then (with a
 * time) AM or PM, the hour, the minute and OK.
 *
 * [Invariant] The minute is chosen on the clock dial, so it must be a multiple of five; any other
 * value fails the case.
 */
@OptIn(ExperimentalTestApi::class)
internal object DateTimeDriver {

    private val MONTHS =
        listOf(
            "January",
            "February",
            "March",
            "April",
            "May",
            "June",
            "July",
            "August",
            "September",
            "October",
            "November",
            "December",
        )

    fun pick(surface: RenderedSurface, id: String, value: String, label: String) {
        val test = surface.test
        val date = value.substringBefore('T')
        val time = value.substringAfter('T', "")
        val (year, month, day) = date.split('-').map { it.toInt() }
        val tag =
            test
                .onAllNodes(hasTestTag(placementTag(id)), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .single()
        fun below(sn: SemanticsNode): List<SemanticsNode> =
            listOf(sn) + sn.children.flatMap(::below)
        val pick =
            below(tag).firstOrNull {
                it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Pick") ==
                    true
            } ?: throw CaseFailure("$label: '$id' offers no Pick button")
        test
            .onNode(
                SemanticsMatcher("node ${pick.id}") { it.id == pick.id },
                useUnmergedTree = true,
            )
            .performClick()
        test.waitForIdle()
        // The dialog opens on the month of the current value; move to the wanted month.
        val header = Regex("([A-Z][a-z]+) (\\d{4})")
        val shown =
            test
                .onAllNodes(
                    hasText("January", substring = true).or(hasText("20", substring = true)),
                    true,
                )
                .fetchSemanticsNodes()
                .firstNotNullOfOrNull { n ->
                    n.config.getOrNull(SemanticsProperties.Text)?.firstNotNullOfOrNull {
                        header.matchEntire(it.text)
                    }
                } ?: throw CaseFailure("$label: the date dialog shows no month")
        val shownIndex = shown.groupValues[2].toInt() * 12 + MONTHS.indexOf(shown.groupValues[1])
        val delta = year * 12 + (month - 1) - shownIndex
        repeat(kotlin.math.abs(delta)) {
            test
                .onNode(
                    hasContentDescription(
                        if (delta > 0) "Change to next month" else "Change to previous month"
                    ) and hasClickAction(),
                    useUnmergedTree = false,
                )
                .performClick()
            test.waitForIdle()
        }
        test
            .onNode(
                hasText("${MONTHS[month - 1]} $day, $year", substring = true) and hasClickAction(),
                true,
            )
            .performClick()
        test.waitForIdle()
        clickOk(test)
        if (time.isEmpty()) return
        val (hour, minute) = time.split(':').map { it.toInt() }
        ensure(minute % 5 == 0) { "$label: minute $minute is not on the clock dial" }
        test
            .onNode(hasText(if (hour >= 12) "PM" else "AM") and hasClickAction(), false)
            .performClick()
        test.waitForIdle()
        val twelve = if (hour % 12 == 0) 12 else hour % 12
        test
            .onAllNodes(hasContentDescription("$twelve o'clock") and hasClickAction(), false)
            .onLast()
            .performClick()
        test.waitForIdle()
        // Choosing the hour leaves the dial on the hours; the minutes need their own selector.
        test
            .onNode(
                hasContentDescription("Select minutes", substring = true) and hasClickAction(),
                false,
            )
            .performClick()
        test.waitForIdle()
        test
            .onAllNodes(hasContentDescription("$minute minutes") and hasClickAction(), false)
            .onLast()
            .performClick()
        test.waitForIdle()
        clickOk(test)
    }

    private fun clickOk(test: androidx.compose.ui.test.ComposeUiTest) {
        test.onNode(hasText("OK") and hasClickAction(), useUnmergedTree = false).performClick()
        test.waitForIdle()
    }
}
