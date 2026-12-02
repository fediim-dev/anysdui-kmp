package dev.fediim.anysdui.compose.material3

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.Card as ComposeCard
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard as ComposeElevatedCard
import androidx.compose.material3.OutlinedCard as ComposeOutlinedCard
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiPreferred
import dev.fediim.anysdui.annotations.SduiRes

/**
 * Resolves the colours for [M3Card].
 *
 * [Invariant] Resolves the container *before* deriving the content colour. Deriving from an
 * unspecified container instead would call the top-level `contentColorFor`, whose fallback is
 * `LocalContentColor` — a specified colour, which then overrides the theme default inside
 * `CardColors.copy` and renders black outside a Material `Surface`. [Invariant] With both arguments
 * unspecified the result equals `CardDefaults.cardColors()`, because the theme derives its own
 * content colour from the same container token. When [enabled] is false, container and content
 * colours switch to [disabledContainerColor] and [disabledContentColor] fallbacks.
 */
@Composable
internal fun m3CardColors(
    containerColor: Color,
    contentColor: Color,
    disabledContainerColor: Color = Color.Unspecified,
    disabledContentColor: Color = Color.Unspecified,
    enabled: Boolean = true,
): CardColors {
    val defaultColors = CardDefaults.cardColors()
    val resolvedContainer = containerColor.takeOrElse { defaultColors.containerColor }
    val resolvedContent = contentColor.takeOrElse { contentColorFor(resolvedContainer) }
    val resolvedDisabledContainer = disabledContainerColor.takeOrElse {
        defaultColors.disabledContainerColor
    }
    val resolvedDisabledContent = disabledContentColor.takeOrElse {
        defaultColors.disabledContentColor
    }
    return CardDefaults.cardColors(
        containerColor = if (enabled) resolvedContainer else resolvedDisabledContainer,
        contentColor = if (enabled) resolvedContent else resolvedDisabledContent,
        disabledContainerColor = resolvedDisabledContainer,
        disabledContentColor = resolvedDisabledContent,
    )
}

/** Resolves the colours for [M3ElevatedCard]; contract as [m3CardColors]. */
@Composable
internal fun m3ElevatedCardColors(
    containerColor: Color,
    contentColor: Color,
    disabledContainerColor: Color = Color.Unspecified,
    disabledContentColor: Color = Color.Unspecified,
    enabled: Boolean = true,
): CardColors {
    val defaultColors = CardDefaults.elevatedCardColors()
    val resolvedContainer = containerColor.takeOrElse { defaultColors.containerColor }
    val resolvedContent = contentColor.takeOrElse { contentColorFor(resolvedContainer) }
    val resolvedDisabledContainer = disabledContainerColor.takeOrElse {
        defaultColors.disabledContainerColor
    }
    val resolvedDisabledContent = disabledContentColor.takeOrElse {
        defaultColors.disabledContentColor
    }
    return CardDefaults.elevatedCardColors(
        containerColor = if (enabled) resolvedContainer else resolvedDisabledContainer,
        contentColor = if (enabled) resolvedContent else resolvedDisabledContent,
        disabledContainerColor = resolvedDisabledContainer,
        disabledContentColor = resolvedDisabledContent,
    )
}

/**
 * Resolves the colours for [M3OutlinedCard]; contract as [m3CardColors].
 *
 * [Anti-Pattern] Do not assume an explicit `contentColor` also shifts `disabledContentColor` here.
 * The outlined factory derives that member from the container argument, not from `contentColor`,
 * unlike the filled and elevated factories.
 */
@Composable
internal fun m3OutlinedCardColors(
    containerColor: Color,
    contentColor: Color,
    disabledContainerColor: Color = Color.Unspecified,
    disabledContentColor: Color = Color.Unspecified,
    enabled: Boolean = true,
): CardColors {
    val defaultColors = CardDefaults.outlinedCardColors()
    val resolvedContainer = containerColor.takeOrElse { defaultColors.containerColor }
    val resolvedContent = contentColor.takeOrElse { contentColorFor(resolvedContainer) }
    val resolvedDisabledContainer = disabledContainerColor.takeOrElse {
        defaultColors.disabledContainerColor
    }
    val resolvedDisabledContent = disabledContentColor.takeOrElse {
        defaultColors.disabledContentColor
    }
    return CardDefaults.outlinedCardColors(
        containerColor = if (enabled) resolvedContainer else resolvedDisabledContainer,
        contentColor = if (enabled) resolvedContent else resolvedDisabledContent,
        disabledContainerColor = resolvedDisabledContainer,
        disabledContentColor = resolvedDisabledContent,
    )
}

/**
 * Filled Material 3 card.
 *
 * [Invariant] An unspecified `containerColor` or `contentColor` resolves to the Material 3 default
 * for this card variant; an unspecified `contentColor` paired with a specified `containerColor`
 * resolves to the content colour Material maps to that container. When [enabled] is false,
 * container and content colours switch to [disabledContainerColor] and [disabledContentColor]
 * fallbacks.
 *
 * @param modifier Layout and styling modifiers to apply to the card.
 * @param enabled Whether the card responds to user interaction and uses active colors.
 * @param containerColor Background color token of the card surface.
 * @param contentColor Color token for text and icon elements within the card.
 * @param disabledContainerColor Background color token of the card surface when disabled.
 * @param disabledContentColor Color token for text and icon elements within the card when disabled.
 * @param content Composable slot for the card content.
 */
@SduiExample(
    name = "contact-card",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "contact"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "contact", "components": [
    {"id": "root", "component": "M3Card", "modifier": [{"type": "padding", "all": 16}], "content": ["contact_column"]},
    {"id": "contact_column", "component": "M3Column", "spacing": 8, "modifier": [{"type": "padding", "all": 16}], "content": ["contact_name", "contact_email", "message_button"]},
    {"id": "contact_name", "component": "M3Text", "text": {"@path": "/contact/name"}, "style": {"type": "typography", "value": "titleLarge"}},
    {"id": "contact_email", "component": "M3Text", "text": {"@path": "/contact/email"}, "style": {"type": "typography", "value": "bodyMedium"}, "color": {"type": "color", "value": "onSurfaceVariant"}},
    {"id": "message_button", "component": "M3Button", "onClick": {"event": {"name": "message_contact"}}, "content": ["message_label"]},
    {"id": "message_label", "component": "M3Text", "text": "Message"}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "contact", "path": "/contact", "value": {"name": "Ada Lovelace", "email": "ada@example.com"}}}
]""",
)
@SduiPreferred
@SduiComponent
@Composable
fun M3Card(
    @SduiPreferred modifier: Modifier = Modifier,
    @SduiPreferred @SduiDefault("true") enabled: Boolean = true,
    @SduiPreferred
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiPreferred
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContainerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContentColor: Color = Color.Unspecified,
    @SduiChildren content: @Composable ColumnScope.() -> Unit,
) {
    ComposeCard(
        modifier = modifier,
        colors =
            m3CardColors(
                containerColor,
                contentColor,
                disabledContainerColor,
                disabledContentColor,
                enabled,
            ),
        content = content,
    )
}

/**
 * Elevated Material 3 card.
 *
 * [Invariant] Colour resolution matches [M3Card], against the elevated-card defaults.
 *
 * @param modifier Layout and styling modifiers to apply to the card.
 * @param enabled Whether the card responds to user interaction and uses active colors.
 * @param containerColor Background color token of the card surface.
 * @param contentColor Color token for text and icon elements within the card.
 * @param disabledContainerColor Background color token of the card surface when disabled.
 * @param disabledContentColor Color token for text and icon elements within the card when disabled.
 * @param content Composable slot for the card content.
 */
@SduiExample(
    name = "stats-dashboard",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "stats_dashboard"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "stats_dashboard", "components": [
    {"id": "root", "component": "M3Column", "spacing": 16, "modifier": [{"type": "padding", "all": 16}], "content": ["dashboard_title", "stats_row"]},
    {"id": "dashboard_title", "component": "M3Text", "text": "Today", "style": {"type": "typography", "value": "headlineSmall"}},
    {"id": "stats_row", "component": "M3Row", "spacing": 16, "content": ["users_card", "revenue_card"]},
    {"id": "users_card", "component": "M3ElevatedCard", "content": ["users_column"]},
    {"id": "users_column", "component": "M3Column", "spacing": 4, "modifier": [{"type": "padding", "all": 16}], "content": ["users_label", "users_value"]},
    {"id": "users_label", "component": "M3Text", "text": "Active users", "style": {"type": "typography", "value": "labelLarge"}, "color": {"type": "color", "value": "onSurfaceVariant"}},
    {"id": "users_value", "component": "M3Text", "text": {"@path": "/stats/activeUsers"}, "style": {"type": "typography", "value": "headlineMedium"}, "color": {"type": "color", "value": "primary"}},
    {"id": "revenue_card", "component": "M3ElevatedCard", "content": ["revenue_column"]},
    {"id": "revenue_column", "component": "M3Column", "spacing": 4, "modifier": [{"type": "padding", "all": 16}], "content": ["revenue_label", "revenue_value"]},
    {"id": "revenue_label", "component": "M3Text", "text": "Revenue", "style": {"type": "typography", "value": "labelLarge"}, "color": {"type": "color", "value": "onSurfaceVariant"}},
    {"id": "revenue_value", "component": "M3Text", "text": {"@path": "/stats/revenue"}, "style": {"type": "typography", "value": "headlineMedium"}, "color": {"type": "color", "value": "primary"}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "stats_dashboard", "path": "/stats", "value": {"activeUsers": "1,284", "revenue": "48,200 USD"}}}
]""",
)
@SduiPreferred
@SduiComponent
@Composable
fun M3ElevatedCard(
    @SduiPreferred modifier: Modifier = Modifier,
    @SduiPreferred @SduiDefault("true") enabled: Boolean = true,
    @SduiPreferred
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiPreferred
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContainerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContentColor: Color = Color.Unspecified,
    @SduiChildren content: @Composable ColumnScope.() -> Unit,
) {
    ComposeElevatedCard(
        modifier = modifier,
        colors =
            m3ElevatedCardColors(
                containerColor,
                contentColor,
                disabledContainerColor,
                disabledContentColor,
                enabled,
            ),
        content = content,
    )
}

/**
 * Outlined Material 3 card.
 *
 * [Invariant] Colour resolution matches [M3Card], against the outlined-card defaults, except that
 * an explicit `contentColor` does not shift `disabledContentColor`: the outlined factory derives
 * that member from the container. The outline itself is not configurable from the catalog.
 *
 * @param modifier Layout and styling modifiers to apply to the card.
 * @param enabled Whether the card responds to user interaction and uses active colors.
 * @param containerColor Background color token of the card surface.
 * @param contentColor Color token for text and icon elements within the card.
 * @param disabledContainerColor Background color token of the card surface when disabled.
 * @param disabledContentColor Color token for text and icon elements within the card when disabled.
 * @param content Composable slot for the card content.
 */
@SduiExample(
    name = "m3-upload-progress",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "upload"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "upload", "components": [
    {"id": "root", "component": "M3OutlinedCard", "modifier": [{"type": "padding", "all": 16}], "content": ["upload_column"]},
    {"id": "upload_column", "component": "M3Column", "spacing": 8, "modifier": [{"type": "padding", "all": 16}], "content": ["upload_header", "upload_bar", "upload_status"]},
    {"id": "upload_header", "component": "M3Row", "spacing": 12, "verticalAlignment": "centerVertically", "content": ["upload_spinner", "upload_name", "upload_cancel"]},
    {"id": "upload_spinner", "component": "M3CircularProgressIndicator"},
    {"id": "upload_name", "component": "M3Text", "text": {"@path": "/upload/fileName"}, "style": {"type": "typography", "value": "titleMedium"}},
    {"id": "upload_cancel", "component": "M3IconButton", "onClick": {"event": {"name": "cancel_upload", "context": {"uploadId": {"@path": "/upload/id"}}}}, "content": ["upload_cancel_icon"]},
    {"id": "upload_cancel_icon", "component": "M3Icon", "image": {"type": "icon", "value": "close"}},
    {"id": "upload_bar", "component": "M3LinearProgressIndicator", "modifier": [{"type": "fillMaxWidth"}]},
    {"id": "upload_status", "component": "M3Text", "text": {"@path": "/upload/status"}, "style": {"type": "typography", "value": "bodySmall"}, "color": {"type": "color", "value": "onSurfaceVariant"}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "upload", "path": "/upload", "value": {"id": "u_19", "fileName": "quarterly-report.pdf", "status": "Uploading to the team drive"}}}
]""",
)
@SduiPreferred
@SduiComponent
@Composable
fun M3OutlinedCard(
    @SduiPreferred modifier: Modifier = Modifier,
    @SduiPreferred @SduiDefault("true") enabled: Boolean = true,
    @SduiPreferred
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiPreferred
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContainerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    disabledContentColor: Color = Color.Unspecified,
    @SduiChildren content: @Composable ColumnScope.() -> Unit,
) {
    ComposeOutlinedCard(
        modifier = modifier,
        colors =
            m3OutlinedCardColors(
                containerColor,
                contentColor,
                disabledContainerColor,
                disabledContentColor,
                enabled,
            ),
        content = content,
    )
}
