package com.acme.sdui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.acme.sdui.BrandTypography
import com.acme.sdui.LocalAcmeColors
import com.acme.sdui.LocalAcmeContentColor
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiCheckable
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiReadyWhenResolved
import dev.fediim.anysdui.annotations.SduiRes
import dev.fediim.anysdui.annotations.SduiUsage
import dev.fediim.anysdui.annotations.SduiUserGesture
import dev.fediim.anysdui.runtime.LocalComponentId
import dev.fediim.anysdui.runtime.LocalRenderScope

// The same eight components, with the same properties, defaults, usage and examples, as the
// wrappers of the "android" variant;
// here the design system is source, so they are annotated directly.

enum class AcmeOrderState {
    Placed,
    Packed,
    Shipped,
}

@SduiUsage("Plain text: a reply, a caption, a label inside a button.")
@SduiComponent
@Composable
fun AcmeText(
    text: String,
    @SduiRes(ResType.COLOR) @SduiDefault("Color.Unspecified") color: Color = Color.Unspecified,
    @SduiRes(ResType.TYPOGRAPHY)
    @SduiDefault("BrandTypography.body")
    style: TextStyle = BrandTypography.body,
    modifier: Modifier = Modifier,
) {
    val textColor = color.takeOrElse { LocalAcmeContentColor.current }
    BasicText(text, modifier, style = style.merge(TextStyle(color = textColor)))
}

@SduiUsage("A brand icon (check, cart, truck).")
@SduiComponent
@Composable
fun AcmeIcon(
    @SduiRes(ResType.ICON) icon: ImageVector,
    @SduiRes(ResType.COLOR) @SduiDefault("Color.Unspecified") tint: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
) {
    val iconTint = tint.takeOrElse { LocalAcmeContentColor.current }
    Image(
        painter = rememberVectorPainter(icon),
        contentDescription = null,
        colorFilter = ColorFilter.tint(iconTint),
        modifier = modifier.size(20.dp),
    )
}

@SduiUsage(
    "Groups related content on a rounded brand surface. Not for a product: use AcmeProductCard."
)
@SduiComponent
@Composable
fun AcmeCard(
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(LocalAcmeColors.current.surface)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@SduiUsage("A brand button. Its label is a child AcmeText; the button colours it.")
@SduiComponent
@SduiCheckable
@Composable
fun AcmeButton(
    @SduiUserGesture onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    val colors = LocalAcmeColors.current
    val scope = LocalRenderScope.current
    val node = scope?.state?.components?.get(LocalComponentId.current)
    val enabled = node == null || scope.evaluateChecks(node).isEmpty()
    Row(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(colors.primary)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalAcmeContentColor provides colors.onPrimary) { content() }
    }
}

@SduiExample(
    name = "acme-quick-replies",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "replies"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "replies", "components": [
    {"id": "root", "component": "AcmeQuickReplies", "content": ["shoes_button", "jackets_button"]},
    {"id": "shoes_button", "component": "AcmeButton", "onClick": {"event": {"name": "reply", "context": {"text": "Show me running shoes"}}}, "content": ["shoes_label"]},
    {"id": "shoes_label", "component": "AcmeText", "text": "Running shoes"},
    {"id": "jackets_button", "component": "AcmeButton", "onClick": {"event": {"name": "reply", "context": {"text": "Show me jackets"}}}, "content": ["jackets_label"]},
    {"id": "jackets_label", "component": "AcmeText", "text": "Jackets"}
  ]}}
]""",
)
@SduiUsage("A row of suggested replies at the end of a message. Children are AcmeButtons.")
@SduiComponent
@Composable
fun AcmeQuickReplies(
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@SduiExample(
    name = "acme-product-card",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "product"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "product", "components": [
    {"id": "root", "component": "AcmeProductCard", "title": "Trail Runner", "price": "89 EUR", "buyLabel": "Buy", "onBuy": {"event": {"name": "buy", "context": {"sku": "trail-runner"}}}}
  ]}}
]""",
)
@SduiUsage(
    "One product the user asked about, with its Buy button. onBuy must be the event buy with the product's sku in its context."
)
@SduiComponent
@Composable
fun AcmeProductCard(
    title: String,
    price: String,
    buyLabel: String,
    @SduiUserGesture onBuy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAcmeColors.current
    AcmeCard(modifier) {
        BasicText(
            title,
            style =
                TextStyle(color = colors.onSurface, fontSize = 20.sp, fontWeight = FontWeight.Bold),
        )
        BasicText(price, style = TextStyle(color = colors.muted, fontSize = 16.sp))
        AcmeButton(onClick = onBuy) {
            BasicText(buyLabel, style = TextStyle(color = colors.onPrimary, fontSize = 16.sp))
        }
    }
}

@SduiExample(
    name = "acme-order-status",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "order"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "order", "components": [
    {"id": "root", "component": "AcmeOrderStatus", "orderId": "A-1001", "status": "placed"}
  ]}}
]""",
)
@SduiUsage("The state of an order, shown right after a buy event. Not for anything else.")
@SduiComponent
@Composable
fun AcmeOrderStatus(
    @SduiReadyWhenResolved orderId: String,
    status: AcmeOrderState,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAcmeColors.current
    AcmeCard(modifier) {
        BasicText("Order $orderId", style = TextStyle(color = colors.muted, fontSize = 14.sp))
        BasicText(
            status.name,
            style =
                TextStyle(color = colors.primary, fontSize = 20.sp, fontWeight = FontWeight.Bold),
        )
    }
}

@SduiUsage(
    "Free text from the user, such as a delivery note. Bind value to a data path: {\"@path\": \"/note\"}."
)
@SduiComponent
@SduiCheckable
@Composable
fun AcmeTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAcmeColors.current
    Column(modifier.fillMaxWidth()) {
        BasicText(label, style = TextStyle(color = colors.muted, fontSize = 12.sp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = TextStyle(color = colors.onSurface, fontSize = 16.sp),
            modifier =
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.surface)
                    .padding(8.dp),
        )
        val scope = LocalRenderScope.current
        val node = scope?.state?.components?.get(LocalComponentId.current)
        if (node != null) scope.RenderErrorMessage(node)
    }
}
