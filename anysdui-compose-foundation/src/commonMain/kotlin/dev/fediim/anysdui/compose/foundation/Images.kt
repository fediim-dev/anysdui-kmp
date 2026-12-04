package dev.fediim.anysdui.compose.foundation

import androidx.compose.foundation.Image as ComposeImage
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRes

/**
 * Vector image component that displays an icon or vector asset.
 *
 * @param image Vector asset resource token to render.
 * @param modifier Layout and styling modifiers to apply to the image.
 */
@SduiExample(
    name = "image-banner",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "banner"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "banner", "components": [
    {"id": "root", "component": "Box", "modifier": [{"type": "fillMaxWidth"}, {"type": "background", "color": {"type": "color", "value": "lightGray"}}, {"type": "padding", "all": 16}], "content": ["banner_column"]},
    {"id": "banner_column", "component": "Column", "spacing": 8, "content": ["banner_image", "banner_title", "banner_subtitle"]},
    {"id": "banner_image", "component": "Image", "image": {"type": "icon", "value": "dummy"}, "modifier": [{"type": "size", "width": 64, "height": 64}]},
    {"id": "banner_title", "component": "BasicText", "text": {"@path": "/banner/title"}},
    {"id": "banner_subtitle", "component": "BasicText", "text": {"@path": "/banner/subtitle"}, "color": {"type": "color", "value": "darkGray"}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "banner", "path": "/banner", "value": {"title": "Spring sale", "subtitle": "Save 20% until Friday."}}}
]""",
)
@SduiComponent
@Composable
fun Image(
    @SduiRes(ResType.ICON) image: ImageVector,
    modifier: Modifier = Modifier,
) {
    ComposeImage(
        imageVector = image,
        contentDescription = null,
        modifier = modifier,
    )
}
