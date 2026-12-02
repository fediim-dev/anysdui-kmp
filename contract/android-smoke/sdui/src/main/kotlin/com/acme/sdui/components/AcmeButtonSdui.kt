package com.acme.sdui.components

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.acme.ds.AcmeButton
import com.acme.ds.AcmeButtonStyle
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiUserGesture

/** Served as "AcmeButton"; the generated renderer calls this function by its own name. */
@SduiComponent(name = "AcmeButton")
@Composable
fun AcmeButtonSdui(
    @SduiUserGesture onClick: () -> Unit,
    @SduiDefault("AcmeButtonStyle.Primary") style: AcmeButtonStyle = AcmeButtonStyle.Primary,
    modifier: Modifier = Modifier,
    @SduiChildren content: @Composable RowScope.() -> Unit,
) {
    AcmeButton(onClick = onClick, style = style, modifier = modifier, content = content)
}
