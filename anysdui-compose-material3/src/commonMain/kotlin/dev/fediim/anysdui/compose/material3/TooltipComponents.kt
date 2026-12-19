// Material3 1.13.0 marks TooltipBox, TooltipScope and the tooltip defaults experimental again.
@file:OptIn(ExperimentalMaterial3Api::class)

package dev.fediim.anysdui.compose.material3

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip as ComposePlainTooltip
import androidx.compose.material3.RichTooltip as ComposeRichTooltip
import androidx.compose.material3.Text as ComposeText
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox as ComposeTooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TooltipScope
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import dev.fediim.anysdui.annotations.SduiAllowedParents
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.runtime.LocalRenderScope
import kotlinx.serialization.json.JsonPrimitive

/** The scope of the [M3TooltipBox] being composed; null outside one. */
internal val LocalTooltipScope: ProvidableCompositionLocal<TooltipScope?> = compositionLocalOf {
    null
}

/**
 * Whether the `tooltip` child of the current node is an [M3RichTooltip] that carries an `action`.
 *
 * [Invariant] False outside a surface, for a missing child and for a literal that is no id.
 */
@Composable
private fun tooltipHasAction(): Boolean {
    val scope = LocalRenderScope.current ?: return false
    val id = (currentEffectiveNode()?.get("tooltip") as? JsonPrimitive)?.content ?: return false
    val child = scope.state.components[id] ?: return false
    return child.component == "M3RichTooltip" && child["action"] != null
}

/**
 * Material 3 tooltip box: wraps [content] and shows [tooltip] on a long press, on mouse hover or on
 * keyboard focus.
 *
 * [Invariant] [tooltip] must be an [M3PlainTooltip] or an [M3RichTooltip]; either one anywhere
 * outside the tooltip slot of a box shows an error box naming it. Touch targets show the tooltip on
 * a long press.
 *
 * [Invariant] A tooltip is local to the renderer: it has no `open` property and no event. A plain
 * tooltip hides itself after a short time. A rich tooltip that carries an `action` stays until a
 * tap outside it, so that its action can be reached.
 *
 * @param modifier Layout and styling modifiers to apply to the box.
 * @param tooltip Component id of the tooltip, an [M3PlainTooltip] or an [M3RichTooltip].
 * @param content Component id that the tooltip points at.
 */
@SduiExample(
    name = "m3-tooltip-box",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "doc"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "doc", "components": [
    {"id": "root", "component": "M3TooltipBox", "tooltip": "tip", "content": "save"},
    {"id": "tip", "component": "M3PlainTooltip", "text": "Save the file"},
    {"id": "save", "component": "Text", "text": "Save"}
  ]}}
]""",
)
@SduiComponent
@Composable
fun M3TooltipBox(
    modifier: Modifier = Modifier,
    @SduiChild tooltip: @Composable () -> Unit,
    @SduiChild content: @Composable () -> Unit,
) {
    val persistent = tooltipHasAction()
    ComposeTooltipBox(
        positionProvider =
            TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { CompositionLocalProvider(LocalTooltipScope provides this) { tooltip() } },
        state = rememberTooltipState(isPersistent = persistent),
        modifier = modifier,
        hasAction = persistent,
        content = content,
    )
}

/**
 * Material 3 plain tooltip: a short label in a small dark bubble.
 *
 * [Invariant] Must be the `tooltip` of an [M3TooltipBox]; anywhere else it shows an error box
 * naming it.
 *
 * @param text Text of the tooltip.
 * @param modifier Layout and styling modifiers to apply to the tooltip.
 */
@SduiExample(
    name = "m3-plain-tooltip",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "doc"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "doc", "components": [
    {"id": "root", "component": "M3TooltipBox", "tooltip": "tip", "content": "save"},
    {"id": "tip", "component": "M3PlainTooltip", "text": "Save the file"},
    {"id": "save", "component": "Text", "text": "Save"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.OVERLAY)
@SduiAllowedParents("M3TooltipBox")
@Composable
fun M3PlainTooltip(text: String, modifier: Modifier = Modifier) {
    val scope = LocalTooltipScope.current
    if (scope == null) {
        RenderMisplaced("M3PlainTooltip must be the tooltip of an M3TooltipBox")
        return
    }
    with(scope) { ComposePlainTooltip(modifier = modifier) { ComposeText(text) } }
}

/**
 * Material 3 rich tooltip: a longer explanation with an optional heading and an action.
 *
 * [Invariant] Must be the `tooltip` of an [M3TooltipBox]; anywhere else it shows an error box
 * naming it. With an [action] the box keeps the tooltip until a tap outside it.
 *
 * @param text Text of the tooltip.
 * @param title Heading above the text; omit for none.
 * @param modifier Layout and styling modifiers to apply to the tooltip.
 * @param action Component id of the action below the text, such as a text button; omit for none.
 */
@SduiExample(
    name = "m3-rich-tooltip",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "doc"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "doc", "components": [
    {"id": "root", "component": "M3TooltipBox", "tooltip": "tip", "content": "sync"},
    {"id": "tip", "component": "M3RichTooltip", "title": "Sync", "text": "Keeps the files on all devices the same."},
    {"id": "sync", "component": "Text", "text": "Sync"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.OVERLAY)
@SduiAllowedParents("M3TooltipBox")
@Composable
fun M3RichTooltip(
    text: String,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"Heading above the text; omit for none."}"""
    )
    @SduiDefault("null")
    title: String? = null,
    modifier: Modifier = Modifier,
    @SduiChild @SduiDefault("{}") action: @Composable () -> Unit = {},
) {
    val scope = LocalTooltipScope.current
    if (scope == null) {
        RenderMisplaced("M3RichTooltip must be the tooltip of an M3TooltipBox")
        return
    }
    val hasAction = slotGiven("action")
    with(scope) {
        ComposeRichTooltip(
            modifier = modifier,
            title = title?.let { { ComposeText(it) } },
            action = if (hasAction) action else null,
        ) {
            ComposeText(text)
        }
    }
}
