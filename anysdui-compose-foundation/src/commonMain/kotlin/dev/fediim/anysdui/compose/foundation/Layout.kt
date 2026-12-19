package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column as ComposeColumn
import androidx.compose.foundation.layout.Row as ComposeRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card as M3Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text as M3Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiPreferred
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiScope
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.runtime.ActionInterceptor
import dev.fediim.anysdui.runtime.LocalBoxScope
import dev.fediim.anysdui.runtime.LocalColumnScope
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.LocalRowScope
import dev.fediim.anysdui.runtime.rememberTemplateRows
import dev.fediim.anysdui.runtime.templateRows
import dev.fediim.anysdui.validation.AnysduiInternalApi
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal fun RowJustify.toArrangement(): Arrangement.Horizontal =
    when (this) {
        RowJustify.Center -> Arrangement.Center
        RowJustify.End -> Arrangement.End
        RowJustify.SpaceAround -> Arrangement.SpaceAround
        RowJustify.SpaceBetween -> Arrangement.SpaceBetween
        RowJustify.SpaceEvenly -> Arrangement.SpaceEvenly
        RowJustify.Start,
        RowJustify.Stretch -> Arrangement.Start
    }

internal fun ColumnJustify.toArrangement(): Arrangement.Vertical =
    when (this) {
        ColumnJustify.Center -> Arrangement.Center
        ColumnJustify.End -> Arrangement.Bottom
        ColumnJustify.SpaceBetween -> Arrangement.SpaceBetween
        ColumnJustify.SpaceAround -> Arrangement.SpaceAround
        ColumnJustify.SpaceEvenly -> Arrangement.SpaceEvenly
        ColumnJustify.Start,
        ColumnJustify.Stretch -> Arrangement.Top
    }

internal fun CrossAlign.toVertical(): Alignment.Vertical =
    when (this) {
        CrossAlign.Center -> Alignment.CenterVertically
        CrossAlign.End -> Alignment.Bottom
        CrossAlign.Start,
        CrossAlign.Stretch -> Alignment.Top
    }

internal fun CrossAlign.toHorizontal(): Alignment.Horizontal =
    when (this) {
        CrossAlign.Center -> Alignment.CenterHorizontally
        CrossAlign.End -> Alignment.End
        CrossAlign.Start,
        CrossAlign.Stretch -> Alignment.Start
    }

internal fun ColumnAlign.toHorizontal(): Alignment.Horizontal =
    when (this) {
        ColumnAlign.Center -> Alignment.CenterHorizontally
        ColumnAlign.End -> Alignment.End
        ColumnAlign.Start,
        ColumnAlign.Stretch -> Alignment.Start
    }

/**
 * Children of a container that is neither a Row nor a Column: `weight` has no scope to apply in.
 * They fill an axis only when the container passes a [stretch] request.
 */
@Composable
internal fun WithoutLayoutScope(content: @Composable () -> Unit) =
    WithoutLayoutScope(null, content = content)

/** As [WithoutLayoutScope], with the container's [stretch] request for its children. */
@Composable
internal fun WithoutLayoutScope(
    stretch: StretchRequest?,
    session: StretchSession = rememberStretchSession(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalStretchSession provides session,
        LocalRowScope provides null,
        LocalColumnScope provides null,
        LocalBoxScope provides null,
        LocalStretch provides stretch,
        content = content,
    )
}

/**
 * Lays its children out in a horizontal line. With `align: stretch`, the default, the children are
 * as tall as the tallest one.
 *
 * @param children Ids of the child components, or a template over a list in the data model.
 * @param justify Placement of the children along the row.
 * @param align Vertical placement of the children.
 */
@SduiExample(
    name = "basic-confirmation",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "confirm_delete"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "confirm_delete", "components": [
    {"id": "root", "component": "Card", "child": "body"},
    {"id": "body", "component": "Column", "children": ["heading", "question", "choices"]},
    {"id": "heading", "component": "Row", "align": "center", "children": ["heading_icon", "heading_text"]},
    {"id": "heading_icon", "component": "Icon", "name": "warning"},
    {"id": "heading_text", "component": "Text", "text": "**Delete this project?**"},
    {"id": "question", "component": "Text", "text": {"@path": "/project/summary"}},
    {"id": "choices", "component": "Row", "justify": "end", "children": ["cancel", "confirm"]},
    {"id": "confirm", "component": "Button", "child": "confirm_label", "variant": "primary", "action": {"event": {"name": "confirm_delete", "context": {"projectId": {"@path": "/project/id"}}}}},
    {"id": "confirm_label", "component": "Text", "text": "Delete"},
    {"id": "cancel", "component": "Button", "child": "cancel_label", "variant": "borderless", "action": {"event": {"name": "cancel_delete"}}},
    {"id": "cancel_label", "component": "Text", "text": "Keep it"}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "confirm_delete", "path": "/project", "value": {"id": "p_42", "summary": "Atlas and its 12 files will be removed. This cannot be undone."}}}
]""",
)
@SduiPreferred
@SduiComponent
@Composable
fun Row(
    @SduiScope("RowScope") children: @Composable () -> Unit,
    @SduiDefault("RowJustify.Start") justify: RowJustify = RowJustify.Start,
    @SduiDefault("CrossAlign.Stretch") align: CrossAlign = CrossAlign.Stretch,
) {
    val session = rememberStretchSession()
    val (stretch, sizing) =
        rememberStretch(StretchAxis.Height, align == CrossAlign.Stretch, session)
    ComposeRow(nodeModifier().then(sizing), justify.toArrangement(), align.toVertical()) {
        CompositionLocalProvider(
            LocalRowScope provides this,
            LocalColumnScope provides null,
            LocalBoxScope provides null,
            LocalStretch provides stretch,
            LocalStretchSession provides session,
        ) {
            children()
        }
    }
}

/**
 * Lays its children out in a vertical line. With `align: stretch`, the default, the children are as
 * wide as the column.
 *
 * @param children Ids of the child components, or a template over a list in the data model.
 * @param justify Placement of the children along the column.
 * @param align Horizontal placement of the children.
 */
@SduiExample(
    name = "basic-article",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "article"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "article", "components": [
    {"id": "root", "component": "Column", "children": ["header", "rule", "hero", "body_card", "tags"]},
    {"id": "header", "component": "Row", "align": "center", "children": ["header_icon", "title"]},
    {"id": "header_icon", "component": "Icon", "name": "info"},
    {"id": "title", "component": "Text", "text": {"@path": "/article/title"}},
    {"id": "rule", "component": "Divider"},
    {"id": "hero", "component": "Image", "url": {"@path": "/article/heroUrl"}, "description": "A mountain lake at sunrise", "variant": "header"},
    {"id": "body_card", "component": "Card", "child": "body"},
    {"id": "body", "component": "Text", "text": "Plain text with **strong** and *emphasised* words.", "variant": "body"},
    {"id": "tags", "component": "List", "direction": "horizontal", "children": {"componentId": "tag", "path": "/article/tags"}},
    {"id": "tag", "component": "Text", "text": {"@path": "label"}, "variant": "caption"}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "article", "path": "/article", "value": {"title": "Weekend hikes", "heroUrl": "https://example.com/images/hero.png", "tags": [{"label": "outdoors"}, {"label": "travel"}]}}}
]""",
)
@SduiPreferred
@SduiComponent
@Composable
fun Column(
    @SduiScope("ColumnScope") children: @Composable () -> Unit,
    @SduiDefault("ColumnJustify.Start") justify: ColumnJustify = ColumnJustify.Start,
    @SduiDefault("ColumnAlign.Stretch") align: ColumnAlign = ColumnAlign.Stretch,
) {
    val session = rememberStretchSession()
    val (stretch, sizing) =
        rememberStretch(StretchAxis.Width, align == ColumnAlign.Stretch, session)
    ComposeColumn(nodeModifier().then(sizing), justify.toArrangement(), align.toHorizontal()) {
        CompositionLocalProvider(
            LocalColumnScope provides this,
            LocalRowScope provides null,
            LocalBoxScope provides null,
            LocalStretch provides stretch,
            LocalStretchSession provides session,
        ) {
            children()
        }
    }
}

/**
 * A scrolling list of children, usually a template over a list in the data model. It scrolls in its
 * direction when its items do not fit; inside another scrolling list of the same direction it is
 * laid out at full length. With `align: stretch`, the default, the items fill the list across its
 * direction.
 *
 * @param children Ids of the child components, or a template over a list in the data model.
 * @param direction Whether the items run top to bottom or start to end.
 * @param align Placement of the items across the list's direction.
 */
@SduiExample(
    name = "basic-list",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "inbox"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "inbox", "components": [
    {"id": "root", "component": "List", "children": {"componentId": "message_card", "path": "/inbox/messages"}},
    {"id": "message_card", "component": "Card", "child": "message_row"},
    {"id": "message_row", "component": "Row", "align": "center", "children": ["message_icon", "message_text", "message_open"]},
    {"id": "message_icon", "component": "Icon", "name": "mail"},
    {"id": "message_text", "component": "Column", "weight": 1, "children": ["message_sender", "message_subject"]},
    {"id": "message_sender", "component": "Text", "text": {"@path": "sender"}},
    {"id": "message_subject", "component": "Text", "text": {"@path": "subject"}, "variant": "caption"},
    {"id": "message_open", "component": "Button", "child": "message_open_label", "variant": "borderless", "action": {"event": {"name": "open_message", "context": {"id": {"@path": "id"}}}}},
    {"id": "message_open_label", "component": "Text", "text": "Open"}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "inbox", "path": "/inbox", "value": {"messages": [{"id": "m1", "sender": "Ada", "subject": "Notes from Tuesday"}, {"id": "m2", "sender": "Grace", "subject": "Release checklist"}]}}}
]""",
)
@OptIn(AnysduiInternalApi::class)
@SduiPreferred
@SduiComponent
@SduiRole(SduiSemanticRole.CONTAINER, "has_children", "scrollable")
@Composable
fun List(
    children: @Composable () -> Unit,
    @SduiDefault("ListDirection.Vertical") direction: ListDirection = ListDirection.Vertical,
    @SduiDefault("CrossAlign.Stretch") align: CrossAlign = CrossAlign.Stretch,
) {
    val vertical = direction != ListDirection.Horizontal
    val session = rememberStretchSession()
    val (stretch, sizing) =
        rememberStretch(
            if (vertical) StretchAxis.Width else StretchAxis.Height,
            align == CrossAlign.Stretch,
            session,
        )
    val modifier = nodeModifier().then(sizing).boundedForScroll(vertical)
    val rows = currentNode()?.let { (scope, node) -> scope.rememberTemplateRows(node, "children") }
    if (rows != null) {
        // A template child composes only the rows in view.
        WithoutLayoutScope(stretch, session) {
            if (vertical) {
                LazyColumn(modifier, horizontalAlignment = align.toHorizontal()) {
                    templateRows(rows)
                }
            } else {
                LazyRow(modifier, verticalAlignment = align.toVertical()) { templateRows(rows) }
            }
        }
    } else if (vertical) {
        ComposeColumn(
            modifier.verticalScroll(rememberScrollState()),
            horizontalAlignment = align.toHorizontal(),
        ) {
            WithoutLayoutScope(stretch, session, children)
        }
    } else {
        ComposeRow(
            modifier.horizontalScroll(rememberScrollState()),
            verticalAlignment = align.toVertical(),
        ) {
            WithoutLayoutScope(stretch, session, children)
        }
    }
}

/**
 * A Material 3 card around one child.
 *
 * @param child Id of the component drawn inside the card.
 */
@SduiPreferred
@SduiComponent
@SduiRole(SduiSemanticRole.CONTAINER, "card", "card_container")
@Composable
fun Card(@SduiChild child: @Composable () -> Unit) {
    // A stretched card hands the request on, so its content fills it; a card of its own size asks
    // for nothing.
    val stretch =
        stretchAxis()?.let { axis ->
            StretchRequest(
                axis,
                currentNode()
                    ?.let { (scope, node) -> childIds(scope.resolveEffectiveNode(node)["child"]) }
                    .orEmpty(),
            )
        }
    M3Card(nodeModifier()) { WithoutLayoutScope(stretch, content = child) }
}

/**
 * A thin line that separates content.
 *
 * @param axis Orientation of the line.
 */
@SduiComponent
@Composable
fun Divider(@SduiDefault("DividerAxis.Horizontal") axis: DividerAxis = DividerAxis.Horizontal) {
    // Material's dividers fill their own axis; a stretch request for the other one would widen the
    // line's box.
    val modifier = nodeModifier(stretch = false)
    if (axis == DividerAxis.Vertical) VerticalDivider(modifier) else HorizontalDivider(modifier)
}

/** Most tabs a Tabs draws; the rest are dropped with one diagnostic (C6: `tabs` is agent-sized). */
internal const val MAX_TABS: Int = 200

/**
 * A row of tab titles above the selected tab's child; the first tab starts selected.
 *
 * @param tabs The tabs, each with a title and the id of the component it shows; at most 200 are
 *   drawn.
 */
@SduiExample(
    name = "basic-media-tabs",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "media"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "media", "components": [
    {"id": "root", "component": "Tabs", "tabs": [{"title": "Watch", "child": "trailer"}, {"title": "Listen", "child": "podcast"}, {"title": "About", "child": "credits"}]},
    {"id": "trailer", "component": "Video", "url": {"@path": "/media/trailerUrl"}},
    {"id": "podcast", "component": "AudioPlayer", "url": {"@path": "/media/episodeUrl"}, "description": "Episode 1: Getting started"},
    {"id": "credits", "component": "Modal", "trigger": "credits_link", "content": "credits_text"},
    {"id": "credits_link", "component": "Text", "text": "Show credits"},
    {"id": "credits_text", "component": "Text", "text": "Produced by the example team."}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "media", "path": "/media", "value": {"trailerUrl": "https://example.com/media/trailer.mp4", "episodeUrl": "https://example.com/media/episode-1.mp3"}}}
]""",
)
@SduiPreferred
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION, "has_children")
@Composable
fun Tabs(
    @SduiSchema(
        """{"type":"array","description":"The tabs, each with a title and the id of the component it shows. At most 200 are drawn.","minItems":1,"items":{"type":"object","properties":{"title":{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The tab's title."},"child":{"${'$'}ref":"common_types.json#/${'$'}defs/Child","description":"Id of the component shown when the tab is selected."}},"required":["title","child"],"additionalProperties":false}}"""
    )
    tabs: JsonArray
) {
    val renderScope = LocalRenderScope.current ?: return
    if (tabs.isEmpty()) return
    // Once per tab count, when the pass is applied.
    SideEffect(tabs.size) {
        if (tabs.size > MAX_TABS)
            SduiDiagnostics.report("AnySDUI: Tabs draws the first $MAX_TABS of ${tabs.size} tabs.")
    }
    val shown = tabs.take(MAX_TABS)
    var selectedIndex by remember { mutableStateOf(0) }
    val safeIndex = selectedIndex.coerceIn(0, shown.size - 1)

    ComposeColumn(nodeModifier().then(TakesGivenWidth)) {
        PrimaryTabRow(selectedTabIndex = safeIndex) {
            shown.forEachIndexed { index, tab ->
                val title =
                    (renderScope.resolveValue((tab as? JsonObject)?.get("title")) as? JsonPrimitive)
                        ?.content ?: "Tab $index"
                Tab(
                    selected = safeIndex == index,
                    onClick = { selectedIndex = index },
                    text = { M3Text(title) },
                )
            }
        }
        val childId = ((shown[safeIndex] as? JsonObject)?.get("child") as? JsonPrimitive)?.content
        if (childId != null) {
            // Through the guarded entry point, so a Tabs reference cycle draws a placeholder
            // instead of recursing.
            // A tab's page is as wide as the tab row, as a block is on the web.
            WithoutLayoutScope(StretchRequest(StretchAxis.Width, setOf(childId))) {
                renderScope.RenderChild(childId)
            }
        }
    }
}

/**
 * Shows its trigger; tapping the trigger opens the content in a dialog.
 *
 * @param trigger Id of the component that opens the dialog when tapped.
 * @param content Id of the component shown inside the dialog.
 */
@SduiPreferred
@SduiComponent
@SduiRole(SduiSemanticRole.OVERLAY, "dialog_overlay")
@Composable
fun Modal(@SduiChild trigger: @Composable () -> Unit, @SduiChild content: @Composable () -> Unit) {
    val open = remember { mutableStateOf(false) }
    var isOpen by open
    // A trigger with an action of its own takes the tap, so the action opens the dialog too and
    // goes on to the agent unchanged.
    val opensDialog =
        remember(open) {
            ActionInterceptor { action ->
                open.value = true
                action
            }
        }
    val renderScope = LocalRenderScope.current
    // The dialog's body fills the dialog's width; the trigger keeps its own size.
    val body =
        StretchRequest(
            StretchAxis.Width,
            currentNode()
                ?.let { (scope, node) -> childIds(scope.resolveEffectiveNode(node)["content"]) }
                .orEmpty(),
        )
    Box(nodeModifier()) {
        Box(Modifier.clickable { isOpen = true }) {
            if (renderScope != null)
                renderScope.WithActionInterceptor(opensDialog) { WithoutLayoutScope(trigger) }
            else WithoutLayoutScope(trigger)
        }
        if (isOpen) {
            AlertDialog(
                onDismissRequest = { isOpen = false },
                text = { WithoutLayoutScope(body, content = content) },
                confirmButton = { TextButton(onClick = { isOpen = false }) { M3Text("Close") } },
            )
        }
    }
}
