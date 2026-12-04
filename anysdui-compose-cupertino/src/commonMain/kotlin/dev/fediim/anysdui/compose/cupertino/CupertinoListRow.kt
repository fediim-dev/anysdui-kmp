package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.runtime.TwoWayCodec
import kotlinx.serialization.json.JsonElement

/**
 * An iOS-style list row: an optional leading component, a one-line title with an optional one-line
 * subtitle under it, and an optional trailing component, on a full-width line.
 *
 * [Invariant] At least 44 dp tall, as wide as its parent, never draws outside its bounds. Title and
 * subtitle are cut at one line each. A blank or missing [subtitle] draws no second line. The row is
 * not interactive and takes no `enabled`; put a CupertinoButton in [trailing] or [leading] for an
 * action, which keeps its own role and `enabled`.
 *
 * @param title The row title.
 * @param subtitle The second line under the title; omit for a title only row.
 * @param modifier Layout and styling modifiers to apply to the row.
 * @param leading Component id drawn before the text, such as an icon.
 * @param trailing Component id drawn after the text, such as a switch.
 */
@SduiExample(
    name = "cupertino-list-row-wifi",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "wifi_row"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "wifi_row", "components": [
    {"id": "root", "component": "CupertinoListRow", "title": "Wi-Fi", "subtitle": "Home network", "trailing": "toggle"},
    {"id": "toggle", "component": "CupertinoSwitch", "label": "Wi-Fi", "value": {"@path": "/settings/wifi"}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "wifi_row", "path": "/settings", "value": {"wifi": true}}}
]""",
)
@SduiComponent
@Composable
fun CupertinoListRow(
    title: String,
    @SduiSchema(
        """{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"The second line under the title. Omit it or leave it blank for a title only row."}"""
    )
    @SduiDefault("null")
    subtitle: JsonElement? = null,
    modifier: Modifier = Modifier,
    @SduiChild @SduiDefault("{}") leading: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") trailing: @Composable () -> Unit = {},
) {
    val subtitleText = boundValue(subtitle, TwoWayCodec.Text).value
    val separator = CupertinoColor.Separator.resolved()
    val hasLeading = slotGiven("leading")
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = ROW_MIN_HEIGHT_DP.dp)
            .background(CupertinoColor.AlertSurface.resolved())
            .drawBehind {
                val line = 1.dp.toPx()
                drawRect(separator, Offset(0f, size.height - line), Size(size.width, line))
            }
            .clipToBounds()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        if (hasLeading) Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            RowText(title, 17, CupertinoColor.Label)
            if (subtitleText.isNotBlank()) RowText(subtitleText, 13, CupertinoColor.SecondaryLabel)
        }
        trailing()
    }
}

private const val ROW_MIN_HEIGHT_DP = 44

@Composable
private fun RowText(text: String, sizeSp: Int, color: CupertinoColor) {
    BasicText(
        text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = color.resolved(), fontSize = sizeSp.sp),
    )
}
