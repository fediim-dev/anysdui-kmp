package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.LayoutModifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.validation.SduiDiagnostics
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Standard A2UI List component conforming to basic catalog schema.
 *
 * Supports vertical/horizontal orientation, alignment, and dynamic child templates.
 *
 * @param children Composable slot for the list children.
 * @param direction Layout orientation of the list ("vertical" or "horizontal").
 * @param align Alignment of children perpendicular to the scroll direction ("start", "center",
 *   "end", or "stretch").
 * @param modifier Layout and styling modifiers to apply to the list.
 */
@SduiComponent
@Composable
fun List(
    @SduiChildren children: @Composable () -> Unit,
    @SduiDefault("\"vertical\"") direction: String = "vertical",
    @SduiDefault("\"stretch\"") align: String = "stretch",
    modifier: Modifier = Modifier,
) {
    if (direction == "horizontal") {
        Row(
            modifier = modifier,
            verticalAlignment =
                when (align) {
                    "start" -> Alignment.Top
                    "center" -> Alignment.CenterVertically
                    "end" -> Alignment.Bottom
                    else -> Alignment.Top
                },
        ) {
            children()
        }
    } else {
        Column(
            modifier = modifier,
            horizontalAlignment =
                when (align) {
                    "start" -> Alignment.Start
                    "center" -> Alignment.CenterHorizontally
                    "end" -> Alignment.End
                    else -> Alignment.Start
                },
        ) {
            children()
        }
    }
}

/**
 * How wide the tab row of [Tabs] is measured where its parent sets no maximum width; the basic
 * catalog's `Tabs` uses the same width.
 */
private val TAB_ROW_WIDTH_WITHOUT_A_LIMIT = 360.dp

/**
 * Gives Material's tab row a maximum width where its parent sets none (a host that scrolls the
 * surface horizontally, `wrapContentWidth` or `wrapContentSize` with `unbounded`): the row divides
 * the width it is given among its tabs and throws `IllegalArgumentException` when that width is
 * `Constraints.Infinity`. The row is then measured [TAB_ROW_WIDTH_WITHOUT_A_LIMIT] wide, or the
 * minimum width when that is more; the selected tab's child is measured as it is given. With a
 * maximum width it changes nothing.
 *
 * [Invariant] Answers an intrinsic width question itself, with zero and
 * [TAB_ROW_WIDTH_WITHOUT_A_LIMIT], and never asks the row: asked, the row is measured with no
 * maximum width and throws the same.
 */
private object TabRowWidthLimit : LayoutModifier {
    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val limited =
            if (constraints.hasBoundedWidth) constraints
            else {
                val width =
                    TAB_ROW_WIDTH_WITHOUT_A_LIMIT.roundToPx().coerceAtLeast(constraints.minWidth)
                Constraints.fitPrioritizingWidth(
                    constraints.minWidth,
                    width,
                    constraints.minHeight,
                    constraints.maxHeight,
                )
            }
        val placeable = measurable.measure(limited)
        return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ) = 0

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(
        measurable: IntrinsicMeasurable,
        height: Int,
    ) = TAB_ROW_WIDTH_WITHOUT_A_LIMIT.roundToPx()
}

/**
 * Most entries of `tabs` or `options` a placement reads and draws; the rest are left out, with one
 * diagnostic per count (C6: an array property is agent-sized).
 */
internal const val MAX_ARRAY_ENTRIES: Int = 200

/**
 * Standard A2UI Tabs navigation row conforming to basic catalog schema.
 *
 * Renders tab headers with dynamic titles and displays the active tab child component.
 *
 * @param tabs Array of tab descriptor objects containing title and child component reference. At
 *   most 200 are drawn.
 * @param enabled Whether tab navigation is enabled.
 * @param modifier Layout and styling modifiers to apply to the tabs container.
 */
@SduiExample(
    name = "podcast-tabs",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "podcast"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "podcast", "components": [
    {"id": "root", "component": "Tabs", "tabs": [{"title": "Episodes", "child": "episode_list"}, {"title": "Topics", "child": "topic_flow"}]},
    {"id": "episode_list", "component": "List", "children": {"componentId": "episode_player", "path": "/podcast/episodes"}},
    {"id": "episode_player", "component": "AudioPlayer", "url": {"@path": "url"}, "description": {"@path": "title"}},
    {"id": "topic_flow", "component": "FlowColumn", "maxItemsInEachColumn": 2, "horizontalSpacing": 16, "verticalSpacing": 8, "content": ["topic_design", "topic_code", "topic_ops"]},
    {"id": "topic_design", "component": "BasicText", "text": "Design"},
    {"id": "topic_code", "component": "BasicText", "text": "Code review"},
    {"id": "topic_ops", "component": "BasicText", "text": "Operations"}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "podcast", "path": "/podcast", "value": {"episodes": [{"title": "Episode 1: Getting started", "url": "https://example.com/media/episode-1.mp3"}, {"title": "Episode 2: Going further", "url": "https://example.com/media/episode-2.mp3"}]}}}
]""",
)
@SduiComponent
@Composable
fun Tabs(
    @SduiSchema(
        """{"type":"array","description":"Array of tab descriptor objects containing title and child component reference. At most 200 are drawn.","items":{"type":"object","properties":{"title":{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The tab's title."},"child":{"type":"string","description":"Id of the component shown when the tab is selected."}}}}"""
    )
    @SduiDefault("kotlinx.serialization.json.JsonArray(emptyList())")
    tabs: JsonArray = JsonArray(emptyList()),
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val renderScope = LocalRenderScope.current ?: return
    if (tabs.isEmpty()) return
    // Once per tab count, when the pass is applied.
    SideEffect(tabs.size) {
        if (tabs.size > MAX_ARRAY_ENTRIES)
            SduiDiagnostics.report(
                "AnySDUI: Tabs draws the first $MAX_ARRAY_ENTRIES of ${tabs.size} tabs."
            )
    }
    val shown = tabs.take(MAX_ARRAY_ENTRIES)
    var selectedIndex by remember { mutableStateOf(0) }
    val safeIndex = selectedIndex.coerceIn(0, shown.size - 1)

    Column(modifier = modifier) {
        PrimaryTabRow(selectedTabIndex = safeIndex, modifier = TabRowWidthLimit) {
            shown.forEachIndexed { index, tabElem ->
                val tabObj = tabElem as? JsonObject
                val titleElem = tabObj?.get("title")
                val title =
                    (renderScope.resolveValue(titleElem) as? JsonPrimitive)?.content ?: "Tab $index"
                Tab(
                    selected = safeIndex == index,
                    onClick = { if (enabled) selectedIndex = index },
                    enabled = enabled,
                    text = { Text(title) },
                )
            }
        }

        val currentTabObj = shown.getOrNull(safeIndex) as? JsonObject
        val childId = (currentTabObj?.get("child") as? JsonPrimitive)?.content
        if (childId != null) {
            // Through the guarded entry point, so a Tabs reference cycle draws a placeholder
            // instead of recursing.
            renderScope.RenderChild(childId)
        }
    }
}

/**
 * Standard A2UI Modal dialog container conforming to basic catalog schema.
 *
 * Displays interactive trigger element and overlay dialog content on interaction.
 *
 * @param trigger Composable slot for the trigger component that opens the modal.
 * @param content Composable slot for the modal dialog content.
 * @param enabled Whether the modal trigger is interactive.
 * @param modifier Layout and styling modifiers to apply to the modal trigger wrapper.
 */
@SduiComponent
@Composable
fun Modal(
    @SduiChildren trigger: @Composable () -> Unit,
    @SduiChildren content: @Composable () -> Unit,
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var isOpen by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Box(modifier = Modifier.clickable(enabled = enabled) { isOpen = true }) {
            trigger()
        }

        if (isOpen) {
            AlertDialog(
                onDismissRequest = { isOpen = false },
                text = { content() },
                confirmButton = {
                    TextButton(onClick = { isOpen = false }) {
                        Text("Close")
                    }
                },
            )
        }
    }
}

/**
 * Standard A2UI ChoicePicker single/multi option selector conforming to basic catalog schema.
 *
 * Supports structured options array, filterable search query, chips and checkbox display styles.
 *
 * @param options Array of selectable option objects each specifying a value and label. At most 200
 *   are drawn.
 * @param value Currently selected option value or bound data model path reference.
 * @param label Optional text label displayed above the choice picker.
 * @param variant Selection behavior variant ("mutuallyExclusive" for single select or
 *   "multipleSelection").
 * @param displayStyle Visual presentation style ("checkbox" or "chips").
 * @param filterable Whether to display a search text box to filter available options.
 * @param enabled Whether the choice picker is interactive; it is also read-only when [value] is not
 *   a bound path reference.
 * @param modifier Layout and styling modifiers to apply to the container.
 */
@SduiExample(
    name = "booking-form",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "booking"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "booking", "components": [
    {"id": "root", "component": "Column", "spacing": 12, "modifier": [{"type": "padding", "all": 16}], "content": ["booking_title", "room_picker", "booking_gap", "date_input", "extras_flow", "terms_modal", "confirm_text"]},
    {"id": "booking_title", "component": "BasicText", "text": "Book a room"},
    {"id": "room_picker", "component": "ChoicePicker", "label": "Room", "options": [{"label": "Single", "value": "single"}, {"label": "Double", "value": "double"}, {"label": "Suite", "value": "suite"}], "value": {"@path": "/booking/room"}},
    {"id": "booking_gap", "component": "Spacer", "height": 8},
    {"id": "date_input", "component": "DateTimeInput", "label": "Check-in", "value": {"@path": "/booking/checkIn"}, "enableDate": true, "enableTime": false},
    {"id": "extras_flow", "component": "FlowRow", "horizontalSpacing": 8, "verticalSpacing": 8, "content": ["extra_breakfast", "extra_parking", "extra_late"]},
    {"id": "extra_breakfast", "component": "BasicText", "text": "Breakfast included"},
    {"id": "extra_parking", "component": "BasicText", "text": "Free parking"},
    {"id": "extra_late", "component": "BasicText", "text": "Late check-out"},
    {"id": "terms_modal", "component": "Modal", "trigger": ["terms_link"], "content": ["terms_text"]},
    {"id": "terms_link", "component": "BasicText", "text": "Cancellation terms", "color": {"type": "color", "value": "blue"}},
    {"id": "terms_text", "component": "BasicText", "text": "Free cancellation until 24 hours before check-in."},
    {"id": "confirm_text", "component": "BasicText", "text": "Confirm booking", "color": {"type": "color", "value": "blue"}, "modifier": [{"type": "clickable", "action": {"event": {"name": "confirm_booking", "context": {"room": {"@path": "/booking/room"}, "checkIn": {"@path": "/booking/checkIn"}}}}}]}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "booking", "path": "/booking", "value": {"room": "double", "checkIn": "2026-11-02"}}}
]""",
)
@SduiComponent
@Composable
fun ChoicePicker(
    @SduiSchema(
        """{"type":"array","description":"Array of selectable option objects each specifying a value and label. At most 200 are drawn.","items":{"type":"object","properties":{"label":{"description":"The text to display for this option.","${'$'}ref":"common_types.json#/${'$'}defs/DynamicString"},"value":{"type":"string","description":"The stable value associated with this option."}}}}"""
    )
    @SduiDefault("kotlinx.serialization.json.JsonArray(emptyList())")
    options: JsonArray = JsonArray(emptyList()),
    @SduiDefault("null") value: JsonElement? = null,
    @SduiDefault("\"\"") label: String = "",
    @SduiDefault("\"mutuallyExclusive\"") variant: String = "mutuallyExclusive",
    @SduiDefault("\"checkbox\"") displayStyle: String = "checkbox",
    @SduiDefault("false") filterable: Boolean = false,
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val renderScope = LocalRenderScope.current ?: return
    val resolvedValue = renderScope.resolveValue(value)
    // A literal value has nowhere to write: draw the options disabled (#611).
    val interactive = enabled && boundPath(value) != null

    var searchQuery by remember { mutableStateOf("") }
    val isMultiple = variant == "multipleSelection"

    val selectedValues =
        remember(resolvedValue) {
            when (resolvedValue) {
                is JsonArray -> resolvedValue.mapNotNull { (it as? JsonPrimitive)?.content }.toSet()
                is JsonPrimitive ->
                    if (resolvedValue.content.isNotEmpty()) setOf(resolvedValue.content)
                    else emptySet()
                else -> emptySet()
            }
        }

    // Once per option count, when the pass is applied.
    SideEffect(options.size) {
        if (options.size > MAX_ARRAY_ENTRIES)
            SduiDiagnostics.report(
                "AnySDUI: ChoicePicker draws the first $MAX_ARRAY_ENTRIES of ${options.size} options."
            )
    }
    // Not remembered on `options`: comparing the key walks the whole array on every pass (#806).
    val parsedOptions =
        options.take(MAX_ARRAY_ENTRIES).mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val optVal = (obj["value"] as? JsonPrimitive)?.content ?: return@mapNotNull null
            val optLabelElem = obj["label"]
            val optLabel =
                (renderScope.resolveValue(optLabelElem) as? JsonPrimitive)?.content ?: optVal
            optLabel to optVal
        }

    val filteredOptions =
        if (filterable && searchQuery.isNotEmpty()) {
            parsedOptions.filter { it.first.contains(searchQuery, ignoreCase = true) }
        } else {
            parsedOptions
        }

    Column(modifier = modifier) {
        if (label.isNotEmpty()) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Spacer(modifier = Modifier.height(4.dp))
        }

        if (filterable) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Filter") },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
        }

        if (displayStyle == "chips") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                filteredOptions.forEach { (optLabel, optVal) ->
                    val isSelected = selectedValues.contains(optVal)
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            if (interactive) {
                                if (isMultiple) {
                                    val nextSet =
                                        if (isSelected) selectedValues - optVal
                                        else selectedValues + optVal
                                    renderScope.writeBound(
                                        value,
                                        JsonArray(nextSet.map { JsonPrimitive(it) }),
                                    )
                                } else {
                                    renderScope.writeBound(value, JsonPrimitive(optVal))
                                }
                            }
                        },
                        enabled = interactive,
                        label = { Text(optLabel) },
                    )
                }
            }
        } else {
            filteredOptions.forEach { (optLabel, optVal) ->
                val isSelected = selectedValues.contains(optVal)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier =
                        Modifier.fillMaxWidth()
                            .clickable(enabled = interactive) {
                                if (interactive) {
                                    if (isMultiple) {
                                        val nextSet =
                                            if (isSelected) selectedValues - optVal
                                            else selectedValues + optVal
                                        renderScope.writeBound(
                                            value,
                                            JsonArray(nextSet.map { JsonPrimitive(it) }),
                                        )
                                    } else {
                                        renderScope.writeBound(value, JsonPrimitive(optVal))
                                    }
                                }
                            }
                            .padding(vertical = 4.dp),
                ) {
                    if (isMultiple) {
                        Checkbox(
                            checked = isSelected,
                            onCheckedChange = null,
                            enabled = interactive,
                        )
                    } else {
                        RadioButton(selected = isSelected, onClick = null, enabled = interactive)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(optLabel)
                }
            }
        }
    }
}

/**
 * Standard A2UI DateTimeInput date/time picker conforming to basic catalog schema.
 *
 * Formats picked timestamp to exact ISO 8601 string and updates the target data model path.
 *
 * @param value Current date/time value or bound data model path reference.
 * @param label Descriptive text label for the date/time input field.
 * @param enableDate Whether selecting a calendar date is enabled.
 * @param enableTime Whether selecting a time is enabled.
 * @param min Minimum allowable date/time in ISO 8601 format.
 * @param max Maximum allowable date/time in ISO 8601 format.
 * @param enabled Whether the date/time input is interactive.
 * @param readOnly Whether the date/time input is read-only and suppresses the picker dialog; a
 *   [value] that is not a bound path reference acts as read-only too.
 * @param modifier Layout and styling modifiers to apply to the input field.
 */
@OptIn(ExperimentalMaterial3Api::class)
@SduiComponent
@Composable
fun DateTimeInput(
    @SduiDefault("null") value: JsonElement? = null,
    @SduiDefault("\"Select Date\"") label: String = "Select Date",
    @SduiDefault("true") enableDate: Boolean = true,
    @SduiDefault("false") enableTime: Boolean = false,
    @SduiDefault("\"\"") min: String = "",
    @SduiDefault("\"\"") max: String = "",
    @SduiDefault("true") enabled: Boolean = true,
    @SduiDefault("false") readOnly: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val renderScope = LocalRenderScope.current ?: return
    val resolvedVal = renderScope.resolveValue(value)
    val selectedVal = (resolvedVal as? JsonPrimitive)?.content ?: ""
    var showDialog by remember { mutableStateOf(false) }
    // A literal value has nowhere to write: act as read-only, no picker (#611).
    val editable = enabled && !readOnly && boundPath(value) != null

    OutlinedTextField(
        value = selectedVal,
        onValueChange = {},
        label = { Text(label) },
        readOnly = true,
        enabled = enabled,
        modifier = if (editable) modifier.clickable { showDialog = true } else modifier,
    )

    if (showDialog && enableDate && editable) {
        val datePickerState = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showDialog = false },
            confirmButton = {
                Button(
                    onClick = {
                        val timeInMillis = datePickerState.selectedDateMillis
                        if (timeInMillis != null) {
                            val isoDate =
                                Instant.fromEpochMilliseconds(timeInMillis)
                                    .toLocalDateTime(TimeZone.UTC)
                                    .date
                                    .toString()
                            renderScope.writeBound(value, JsonPrimitive(isoDate))
                        }
                        showDialog = false
                    }
                ) {
                    Text("OK")
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

/**
 * Standard A2UI Video media presentation component conforming to basic catalog schema.
 *
 * @param url Remote media URL or stream locator of the video resource.
 * @param description Optional descriptive title or caption for the video.
 * @param modifier Layout and styling modifiers to apply to the video player container.
 */
@SduiExample(
    name = "media-card",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "media"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "media", "components": [
    {"id": "root", "component": "Column", "spacing": 8, "modifier": [{"type": "padding", "all": 16}], "content": ["media_video", "controls_row", "media_caption"]},
    {"id": "media_video", "component": "Video", "url": {"@path": "/media/videoUrl"}, "description": "Product introduction"},
    {"id": "controls_row", "component": "Row", "spacing": 16, "content": ["play_text", "pause_text"]},
    {"id": "play_text", "component": "BasicText", "text": "Play", "modifier": [{"type": "clickable", "action": {"event": {"name": "play_media"}}}]},
    {"id": "pause_text", "component": "BasicText", "text": "Pause", "modifier": [{"type": "clickable", "action": {"event": {"name": "pause_media"}}}]},
    {"id": "media_caption", "component": "BasicText", "text": {"@path": "/media/caption"}, "color": {"type": "color", "value": "darkGray"}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "media", "path": "/media", "value": {"caption": "A two-minute tour of the product.", "videoUrl": "https://example.com/media/intro.mp4"}}}
]""",
)
@SduiComponent
@Composable
fun Video(
    url: String,
    @SduiDefault("\"\"") description: String = "",
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(12.dp)) {
            if (description.isNotEmpty()) {
                Text(description, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
            }
            Box(
                modifier = Modifier.fillMaxWidth().height(180.dp).background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                Text("Video Stream: $url", color = Color.White)
            }
        }
    }
}

/**
 * Standard A2UI AudioPlayer media playback component conforming to basic catalog schema.
 *
 * @param url Remote media URL or stream locator of the audio resource.
 * @param description Optional descriptive title or caption for the audio track.
 * @param enabled Whether media playback controls are interactive.
 * @param modifier Layout and styling modifiers to apply to the audio player container.
 */
@SduiComponent
@Composable
fun AudioPlayer(
    url: String,
    @SduiDefault("\"\"") description: String = "",
    @SduiDefault("true") enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier) {
        Row(
            modifier = Modifier.padding(12.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (description.isNotEmpty()) {
                    Text(description, style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(4.dp))
                }
                Text("Audio: $url", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            }
            Spacer(modifier = Modifier.width(12.dp))
            var isPlaying by remember { mutableStateOf(false) }
            Button(
                onClick = { isPlaying = !isPlaying },
                enabled = enabled,
            ) {
                Text(if (isPlaying) "Pause" else "Play")
            }
        }
    }
}
