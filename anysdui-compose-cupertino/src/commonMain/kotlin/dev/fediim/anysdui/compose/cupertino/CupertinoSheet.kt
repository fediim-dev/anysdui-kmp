@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.runtime.OpenMode
import dev.fediim.anysdui.runtime.TwoWayCodec
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlinx.serialization.json.JsonElement

private const val DEFAULT_SHEET_TITLE = "Sheet"
private const val DEFAULT_SHEET_CLOSE_LABEL = "Close sheet"

/**
 * An iOS-style sheet: a panel that slides up over the content from the bottom edge, with a scrim
 * between them.
 *
 * [Invariant] Needs a bounded height: in a parent that gives none, such as a vertically scrolling
 * column, it shows an error box. Stays inside its own bounds. It opens from its [trigger] or from
 * its data; a swipe cannot open it. [open] has three modes. Absent, the sheet keeps its own state
 * and starts closed. A `{"@path"}` binding makes the data model the state. A literal boolean is
 * shown as given and never moved by the user.
 *
 * @param open Whether the sheet is open: a boolean, or a `{"@path"}` binding the sheet writes; omit
 *   to let the sheet keep its own state.
 * @param onDismissRequest Action handler executed when the user asks to close the sheet.
 * @param showDragHandle Whether a drag handle is drawn at the top of the panel.
 * @param label The name screen readers announce for the open panel; blank gives "Sheet".
 * @param closeLabel The description of the scrim button; blank gives "Close sheet".
 * @param modifier Layout and styling modifiers to apply to the sheet.
 * @param trigger Component id that opens the sheet when tapped.
 * @param content Component id of the page behind the panel.
 * @param sheet The panel's components, from top to bottom.
 */
@SduiExample(
    name = "cupertino-sheet-share",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "share_sheet"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "share_sheet", "components": [
    {"id": "root", "component": "CupertinoSheet", "open": {"@path": "/ui/sheet"}, "trigger": "share_button", "sheet": ["copy_row"]},
    {"id": "share_button", "component": "CupertinoButton", "label": "Share", "onClick": {"event": {"name": "share_tapped"}}},
    {"id": "copy_row", "component": "CupertinoListRow", "title": "Copy link"}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "share_sheet", "path": "/ui", "value": {"sheet": false}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.OVERLAY, "sheet_overlay")
@Composable
fun CupertinoSheet(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicBoolean","x-twoWay":true,"description":"Whether the sheet is open. Omit it for a sheet that keeps its own state; bind it with a path so the sheet follows and writes that boolean."}"""
    )
    @SduiDefault("null")
    open: JsonElement? = null,
    @SduiDefault("{}") onDismissRequest: () -> Unit = {},
    @SduiDefault("true") showDragHandle: Boolean = true,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The name screen readers announce for the open panel; blank gives Sheet."}"""
    )
    @SduiDefault("null")
    label: JsonElement? = null,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The description of the scrim button that closes the sheet; blank gives Close sheet."}"""
    )
    @SduiDefault("null")
    closeLabel: JsonElement? = null,
    modifier: Modifier = Modifier,
    @SduiChild @SduiDefault("{}") trigger: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") content: @Composable () -> Unit = {},
    @SduiChildren sheet: @Composable () -> Unit,
) {
    val paneName = boundValue(label, TwoWayCodec.Text).value.ifBlank { DEFAULT_SHEET_TITLE }
    val closeName =
        boundValue(closeLabel, TwoWayCodec.Text).value.ifBlank { DEFAULT_SHEET_CLOSE_LABEL }
    val state = rememberModalOpen(open, onDismissRequest)
    val hasTrigger = slotGiven("trigger")

    BoxWithConstraints(modifier) {
        if (!constraints.hasBoundedHeight) {
            RenderComponentError(
                "CupertinoSheet needs a bounded height; do not put it in a scrolling parent"
            )
            return@BoxWithConstraints
        }
        ModalSlideBody(
            edge = ModalEdge.Bottom,
            state = state,
            swipeable = state.mode != OpenMode.Literal,
            paneName = paneName,
            closeName = closeName,
            pane = { SheetPanel(showDragHandle, sheet) },
            content = {
                Column {
                    if (hasTrigger) {
                        TriggerBox(
                            armed = { true },
                            onOpen = state.show,
                            modifier = Modifier,
                            trigger = trigger,
                        )
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) { content() }
                }
            },
        )
    }
}

private const val HANDLE_WIDTH_DP = 36
private const val HANDLE_HEIGHT_DP = 5

@Composable
private fun SheetPanel(showDragHandle: Boolean, sheet: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
            .background(CupertinoColor.AlertSurface.resolved())
            .windowInsetsPadding(barInsets(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
    ) {
        if (showDragHandle) {
            Box(
                Modifier.align(Alignment.CenterHorizontally)
                    .padding(vertical = 6.dp)
                    .size(HANDLE_WIDTH_DP.dp, HANDLE_HEIGHT_DP.dp)
                    .clip(RoundedCornerShape(50))
                    .background(CupertinoColor.SecondaryLabel.resolved())
            )
        }
        Column(Modifier.fillMaxWidth().verticalScroll(scroll, enabled = scroll.maxValue > 0)) {
            sheet()
        }
    }
}
