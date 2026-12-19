package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.Image as ComposeImage
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon as M3Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiPreferred
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.openUrlFromLink
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Text with a Markdown subset: emphasis, strong, strikethrough, inline code, links, headings,
 * bullet, numbered and task lists, quotes, fenced code, paragraphs and line breaks.
 *
 * A link, `<https://...>` or bare http(s) address whose host is a name or a dotted IPv4 address,
 * with no user name or password and no invalid port, shows that host and opens only after the user
 * confirms; any other link is shown as its label. A link address ends at its first `)`, and styling
 * inside a link's label is not applied. Tables, images (alt text), reference links and HTML stay
 * text.
 *
 * @param text The text to show; simple Markdown is styled.
 * @param variant Size and emphasis of the text.
 */
@SduiPreferred
@SduiComponent
@SduiRole(SduiSemanticRole.DISPLAY, "markdown")
@Composable
fun Text(text: String, @SduiDefault("TextVariant.Body") variant: TextVariant = TextVariant.Body) {
    // Read at click time, so a new scope or node does not rebuild the text.
    val current by rememberUpdatedState(currentNode())
    val styled =
        rememberMarkdown(text) { link ->
            current?.let { (scope, node) ->
                @OptIn(AnysduiInternalApi::class) scope.openUrlFromLink(node, link)
            }
        }
    val typography = MaterialTheme.typography
    M3Text(
        styled,
        nodeModifier(),
        style = if (variant == TextVariant.Caption) typography.bodySmall else typography.bodyMedium,
    )
}

/**
 * An image from an https URL. It is drawn only when the app allows the image's origin; otherwise,
 * and while it loads or when it cannot be loaded, a labelled placeholder is drawn.
 *
 * Limits: PNG, JPEG, GIF, WebP or BMP; at most 10 MB and 4096 pixels on a side.
 *
 * @param url Address of the image.
 * @param description Text alternative, read by screen readers and shown in the placeholder.
 * @param fit How the image fills its box.
 * @param variant Size and shape preset.
 */
@SduiPreferred
@SduiComponent
@SduiRole(SduiSemanticRole.DISPLAY, "media_image")
@Composable
fun Image(
    url: String,
    @SduiDefault("null") description: String? = null,
    @SduiDefault("ImageFit.Fill") fit: ImageFit = ImageFit.Fill,
    @SduiDefault("ImageVariant.MediumFeature") variant: ImageVariant = ImageVariant.MediumFeature,
) {
    // After the node's own modifier, so its sizes (a weight) win over the box.
    val modifier = nodeModifier(stretch = false).then(variant.box())
    when (val load = rememberImageLoad(url)) {
        is ImageLoad.Unavailable ->
            if (variant == ImageVariant.Avatar || variant == ImageVariant.Icon) {
                val shape =
                    if (variant == ImageVariant.Avatar) CircleShape else MaterialTheme.shapes.small
                CompactUnsupportedPlaceholder("Image", load.reason, description, modifier, shape)
            } else {
                UnsupportedPlaceholder("Image", load.reason, description, modifier)
            }
        is ImageLoad.Ready ->
            ComposeImage(
                bitmap = load.bitmap,
                contentDescription = description,
                modifier = modifier,
                contentScale =
                    when (fit) {
                        ImageFit.Contain -> ContentScale.Fit
                        ImageFit.Cover -> ContentScale.Crop
                        ImageFit.Fill -> ContentScale.FillBounds
                        ImageFit.None -> ContentScale.None
                        ImageFit.ScaleDown -> ContentScale.Inside
                    },
            )
    }
}

/** The box [ImageVariant] documents for each variant. */
private fun ImageVariant.box(): Modifier =
    when (this) {
        ImageVariant.Icon -> Modifier.size(24.dp)
        ImageVariant.Avatar -> Modifier.size(40.dp).clip(CircleShape)
        ImageVariant.SmallFeature -> Modifier.size(96.dp)
        ImageVariant.MediumFeature -> Modifier.availableWidth().height(160.dp)
        ImageVariant.LargeFeature -> Modifier.availableWidth().height(240.dp)
        ImageVariant.Header -> Modifier.availableWidth().height(200.dp)
    }

/** Width of a full-width image where the width is unbounded, as in a horizontal List. */
private val UNBOUNDED_IMAGE_WIDTH = 320.dp

/**
 * The full available width, or [UNBOUNDED_IMAGE_WIDTH] where it is unbounded: `fillMaxWidth` alone
 * would leave the picture at its bitmap's width there.
 */
private fun Modifier.availableWidth(): Modifier = layout { measurable, constraints ->
    val width =
        if (constraints.hasBoundedWidth) constraints.maxWidth
        else UNBOUNDED_IMAGE_WIDTH.roundToPx().coerceAtLeast(constraints.minWidth)
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/**
 * A 24 dp icon: one of the named icons, or a custom shape given as SVG path data on a 24×24 grid.
 *
 * @param name An icon name, a custom `svgPath`, or a binding to an icon name.
 */
@SduiExample(
    name = "basic-card-grid",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "dashboard"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "dashboard", "components": [
    {"id": "root", "component": "Column", "children": ["top_row", "bottom_row"]},
    {"id": "top_row", "component": "Row", "children": ["orders_card", "visits_card"]},
    {"id": "bottom_row", "component": "Row", "children": ["rating_card", "alerts_card"]},
    {"id": "orders_card", "component": "Card", "weight": 1, "child": "orders"},
    {"id": "orders", "component": "Column", "children": ["orders_icon", "orders_value", "orders_label"]},
    {"id": "orders_icon", "component": "Icon", "name": "shoppingCart"},
    {"id": "orders_value", "component": "Text", "text": {"@path": "/stats/orders"}},
    {"id": "orders_label", "component": "Text", "text": "Orders today", "variant": "caption"},
    {"id": "visits_card", "component": "Card", "weight": 1, "child": "visits"},
    {"id": "visits", "component": "Column", "children": ["visits_icon", "visits_value", "visits_label"]},
    {"id": "visits_icon", "component": "Icon", "name": "person"},
    {"id": "visits_value", "component": "Text", "text": {"@path": "/stats/visits"}},
    {"id": "visits_label", "component": "Text", "text": "Visits today", "variant": "caption"},
    {"id": "rating_card", "component": "Card", "weight": 1, "child": "rating"},
    {"id": "rating", "component": "Column", "children": ["rating_icon", "rating_value", "rating_label"]},
    {"id": "rating_icon", "component": "Icon", "name": "star"},
    {"id": "rating_value", "component": "Text", "text": {"@path": "/stats/rating"}},
    {"id": "rating_label", "component": "Text", "text": "Average rating", "variant": "caption"},
    {"id": "alerts_card", "component": "Card", "weight": 1, "child": "alerts"},
    {"id": "alerts", "component": "Column", "children": ["alerts_icon", "alerts_value", "alerts_label"]},
    {"id": "alerts_icon", "component": "Icon", "name": "warning"},
    {"id": "alerts_value", "component": "Text", "text": {"@path": "/stats/alerts"}},
    {"id": "alerts_label", "component": "Text", "text": "Open alerts", "variant": "caption"}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "dashboard", "path": "/stats", "value": {"orders": "128", "visits": "2,340", "rating": "4.6", "alerts": "3"}}}
]""",
)
@SduiPreferred
@SduiComponent
@Composable
fun Icon(
    @SduiSchema(
        """{"description":"An icon name, a custom svgPath, or a binding to an icon name.","oneOf":[{"type":"string","enum":["accountCircle","add","arrowBack","arrowForward","attachFile","calendarToday","call","camera","check","close","delete","download","edit","event","error","fastForward","favorite","favoriteOff","folder","help","home","info","locationOn","lock","lockOpen","mail","menu","moreVert","moreHoriz","notificationsOff","notifications","pause","payment","person","phone","photo","play","print","refresh","rewind","search","send","settings","share","shoppingCart","skipNext","skipPrevious","star","starHalf","starOff","stop","upload","visibility","visibilityOff","volumeDown","volumeMute","volumeOff","volumeUp","warning"]},{"type":"object","properties":{"svgPath":{"${'$'}ref":"common_types.json#/${'$'}defs/DynamicString","description":"SVG path data on a 24x24 grid, at most 4096 characters and 512 commands."}},"required":["svgPath"],"additionalProperties":false},{"${'$'}ref":"common_types.json#/${'$'}defs/DataBinding"}]}"""
    )
    name: JsonElement?
) {
    val scope = LocalRenderScope.current
    val custom = (name as? JsonObject)?.get("svgPath")
    val vector =
        if (custom != null) {
            val data = ((scope?.resolveValue(custom) ?: custom) as? JsonPrimitive)?.content
            remember(data) { data?.let(::parseSvgPath)?.let(::svgPathVector) }
        } else {
            ((scope?.resolveValue(name) ?: name) as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?.let(::basicIcon)
        }
    if (vector != null) {
        M3Icon(
            vector,
            contentDescription = null,
            modifier = nodeModifier(stretch = false).size(24.dp),
        )
    } else {
        UnsupportedPlaceholder(
            "Icon",
            if (custom != null) "the svgPath is invalid or too large" else "unknown icon name",
            modifier = nodeModifier(stretch = false),
        )
    }
}

/** A 24×24 vector of [nodes], filled with whatever tint the icon is drawn in. */
private fun svgPathVector(nodes: List<PathNode>): ImageVector =
    ImageVector.Builder(
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        )
        .addPath(pathData = nodes, fill = SolidColor(Color.Black))
        .build()
