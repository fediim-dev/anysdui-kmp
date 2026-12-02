package com.acme.ds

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

enum class AcmeOrderState {
    Placed,
    Packed,
    Shipped,
}

@Composable
fun AcmeText(
    text: String,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalAcmeTypography.current.body,
    modifier: Modifier = Modifier,
) {
    val textColor = color.takeOrElse { LocalAcmeContentColor.current }
    BasicText(text, modifier, style = style.merge(TextStyle(color = textColor)))
}

@Composable
fun AcmeIcon(
    icon: ImageVector,
    tint: Color = Color.Unspecified,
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

@Composable
fun AcmeCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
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

@Composable
fun AcmeButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = LocalAcmeColors.current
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

@Composable
fun AcmeQuickReplies(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
fun AcmeProductCard(
    title: String,
    price: String,
    buyLabel: String,
    onBuy: () -> Unit,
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

@Composable
fun AcmeOrderStatus(orderId: String, status: AcmeOrderState, modifier: Modifier = Modifier) {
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
    }
}
