package com.acme.ds

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

enum class AcmeButtonStyle {
    Primary,
    Secondary,
}

@Composable
fun AcmeButton(
    onClick: () -> Unit,
    style: AcmeButtonStyle,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {}
