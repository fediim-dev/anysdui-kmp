package com.acme.sdui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import com.acme.ds.AcmeButton
import com.acme.ds.AcmeCard
import com.acme.ds.AcmeIcon
import com.acme.ds.AcmeOrderState
import com.acme.ds.AcmeOrderStatus
import com.acme.ds.AcmeProductCard
import com.acme.ds.AcmeQuickReplies
import com.acme.ds.AcmeText
import com.acme.ds.AcmeTextField
import com.acme.sdui.BrandTypography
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

// Each wrapper is served under the design system's own component name; the generated renderer calls
// the wrapper by its function name.

@SduiUsage("Plain text: a reply, a caption, a label inside a button.")
@SduiComponent(name = "AcmeText")
@Composable
fun AcmeTextSdui(
    text: String,
    @SduiRes(ResType.COLOR) @SduiDefault("Color.Unspecified") color: Color = Color.Unspecified,
    @SduiRes(ResType.TYPOGRAPHY)
    @SduiDefault("BrandTypography.body")
    style: TextStyle = BrandTypography.body,
    modifier: Modifier = Modifier,
) {
    AcmeText(text = text, color = color, style = style, modifier = modifier)
}

@SduiUsage("A brand icon (check, cart, truck).")
@SduiComponent(name = "AcmeIcon")
@Composable
fun AcmeIconSdui(
    @SduiRes(ResType.ICON) icon: ImageVector,
    @SduiRes(ResType.COLOR) @SduiDefault("Color.Unspecified") tint: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
) {
    AcmeIcon(icon = icon, tint = tint, modifier = modifier)
}

@SduiUsage(
    "Groups related content on a rounded brand surface. Not for a product: use AcmeProductCard."
)
@SduiComponent(name = "AcmeCard")
@Composable
fun AcmeCardSdui(
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable ColumnScope.() -> Unit,
) {
    AcmeCard(modifier = modifier, content = content)
}

@SduiUsage("A brand button. Its label is a child AcmeText; the button colours it.")
@SduiComponent(name = "AcmeButton")
@SduiCheckable
@Composable
fun AcmeButtonSdui(
    @SduiUserGesture onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    val scope = LocalRenderScope.current
    val node = scope?.state?.components?.get(LocalComponentId.current)
    val enabled = node == null || scope.evaluateChecks(node).isEmpty()
    AcmeButton(onClick = onClick, modifier = modifier, enabled = enabled, content = content)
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
@SduiComponent(name = "AcmeQuickReplies")
@Composable
fun AcmeQuickRepliesSdui(
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    AcmeQuickReplies(modifier = modifier, content = content)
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
@SduiComponent(name = "AcmeProductCard")
@Composable
fun AcmeProductCardSdui(
    title: String,
    price: String,
    buyLabel: String,
    @SduiUserGesture onBuy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AcmeProductCard(
        title = title,
        price = price,
        buyLabel = buyLabel,
        onBuy = onBuy,
        modifier = modifier,
    )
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
@SduiComponent(name = "AcmeOrderStatus")
@Composable
fun AcmeOrderStatusSdui(
    @SduiReadyWhenResolved orderId: String,
    status: AcmeOrderState,
    modifier: Modifier = Modifier,
) {
    AcmeOrderStatus(orderId = orderId, status = status, modifier = modifier)
}

@SduiUsage(
    "Free text from the user, such as a delivery note. Bind value to a data path: {\"@path\": \"/note\"}."
)
@SduiComponent(name = "AcmeTextField")
@SduiCheckable
@Composable
fun AcmeTextFieldSdui(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        AcmeTextField(value = value, onValueChange = onValueChange, label = label)
        val scope = LocalRenderScope.current
        val node = scope?.state?.components?.get(LocalComponentId.current)
        if (node != null) scope.RenderErrorMessage(node)
    }
}
