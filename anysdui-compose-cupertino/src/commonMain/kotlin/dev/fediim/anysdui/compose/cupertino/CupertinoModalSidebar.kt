@file:OptIn(AnysduiInternalApi::class)

package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.fediim.anysdui.annotations.SduiChild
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

private const val DEFAULT_PANE_TITLE = "Sidebar"
private const val DEFAULT_CLOSE_LABEL = "Close sidebar"

/**
 * What a sidebar item may do to the CupertinoModalSidebar around it: close it.
 *
 * [Invariant] State only, sends no event. Does nothing to a modal whose `open` is literal. Null
 * outside the `sidebar` slot of a modal.
 */
internal val LocalModalSidebarClose = compositionLocalOf<(() -> Unit)?> { null }

/**
 * An iOS-style modal sidebar: a panel that slides over the content from the start edge, with a
 * scrim between them.
 *
 * [Invariant] Needs a bounded height: in a parent that gives none, such as a vertically scrolling
 * column, it shows an error box. Stays inside its own bounds. [open] has three modes. Absent, the
 * modal keeps its own state: it starts closed and opens on a swipe to the end. A `{"@path"}`
 * binding makes the data model the state: the modal follows it, and a swipe or a close writes it. A
 * literal boolean is shown as given and never moved by the user.
 *
 * [Invariant] A close by the user (scrim, swipe, Escape or Back key, or the screen reader dismiss
 * action) on a bound or local modal closes it, then sends [onDismissRequest] once. On a literal
 * modal only the scrim and the screen reader dismiss action send the event: the keys are not
 * handled and a swipe does nothing. A tap on an item of the `sidebar` slot closes the modal without
 * an event. While open, the panel takes focus; the content and its focus, taps and screen reader
 * nodes are blocked, and the closed panel is not part of the tree. Motion follows the surface's
 * reduced motion setting. A swipe moves the panel with the finger; released at about half or
 * further it settles open, otherwise closed.
 *
 * @param open Whether the sidebar is open: a boolean, or a `{"@path"}` binding the modal writes;
 *   omit to let the modal keep its own state.
 * @param gesturesEnabled Whether swipes move the panel; the scrim, the dismiss action and, on a
 *   bound or local modal, the keys still close it. With no `open` and this false, the sidebar
 *   cannot be opened.
 * @param onDismissRequest Action handler executed when the user asks to close the sidebar.
 * @param label The name screen readers announce for the open panel; blank gives "Sidebar".
 * @param closeLabel The description of the scrim button; blank gives "Close sidebar".
 * @param modifier Layout and styling modifiers to apply to the modal.
 * @param sidebar Component id of the panel, usually a CupertinoSidebar.
 * @param content Component id of the page behind the panel.
 */
@SduiExample(
    name = "cupertino-modal-sidebar-mail",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "mail_modal"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "mail_modal", "components": [
    {"id": "root", "component": "CupertinoModalSidebar", "open": {"@path": "/nav/open"}, "onDismissRequest": {"event": {"name": "sidebar_dismissed"}}, "sidebar": "bar", "content": "menu"},
    {"id": "bar", "component": "CupertinoSidebar", "value": {"@path": "/nav/page"}, "content": ["inbox"]},
    {"id": "inbox", "component": "CupertinoSidebarItem", "key": "inbox", "label": "Inbox"},
    {"id": "menu", "component": "CupertinoButton", "label": "Menu", "onClick": {"event": {"name": "menu_tapped"}}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "mail_modal", "path": "/nav", "value": {"open": false, "page": "inbox"}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.OVERLAY)
@Composable
fun CupertinoModalSidebar(
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicBoolean","x-twoWay":true,"description":"Whether the sidebar is open. Omit it for a sidebar that keeps its own state; bind it with a path so the sidebar follows and writes that boolean."}"""
    )
    @SduiDefault("null")
    open: JsonElement? = null,
    @SduiDefault("true") gesturesEnabled: Boolean = true,
    @SduiDefault("{}") onDismissRequest: () -> Unit = {},
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The name screen readers announce for the open panel; blank gives Sidebar."}"""
    )
    @SduiDefault("null")
    label: JsonElement? = null,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The description of the scrim button that closes the sidebar; blank gives Close sidebar."}"""
    )
    @SduiDefault("null")
    closeLabel: JsonElement? = null,
    modifier: Modifier = Modifier,
    @SduiChild sidebar: @Composable () -> Unit,
    @SduiChild content: @Composable () -> Unit,
) {
    val paneName = boundValue(label, TwoWayCodec.Text).value.ifBlank { DEFAULT_PANE_TITLE }
    val closeName = boundValue(closeLabel, TwoWayCodec.Text).value.ifBlank { DEFAULT_CLOSE_LABEL }
    val state = rememberModalOpen(open, onDismissRequest)

    BoxWithConstraints(modifier) {
        if (!constraints.hasBoundedHeight) {
            RenderComponentError(
                "CupertinoModalSidebar needs a bounded height; do not put it in a scrolling parent"
            )
            return@BoxWithConstraints
        }
        ModalSlideBody(
            edge = ModalEdge.Start,
            state = state,
            swipeable = gesturesEnabled && state.mode != OpenMode.Literal,
            paneName = paneName,
            closeName = closeName,
            pane = {
                CompositionLocalProvider(LocalModalSidebarClose provides state.close) { sidebar() }
            },
            content = content,
        )
    }
}
