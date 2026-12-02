package dev.fediim.anysdui.compose.foundation

import androidx.compose.runtime.Composable
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiSchema
import dev.fediim.anysdui.annotations.SduiUsage
import dev.fediim.anysdui.runtime.LocalComponentId
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.WithAgentTheme
import dev.fediim.anysdui.validation.AnysduiInternalApi
import kotlinx.serialization.json.JsonObject

/**
 * Themes its one child apart from the rest of the surface: [theme] is merged over the enclosing
 * theme for the child and everything below it, and nowhere else.
 *
 * [Invariant] [theme] is bounded as the `createSurface` theme is (nesting, size, `checkThemeSpec`)
 * and obeys the host's theme policy: under `HOST_ONLY` it changes nothing.
 *
 * [Invariant] A [theme] that fails is not applied: the child renders under the enclosing theme, one
 * renderer diagnostic is reported, and the agent gets no error.
 *
 * [Invariant] `motion` in [theme] is ignored; motion stays the surface's.
 *
 * [Invariant] Nested ThemeScopes merge, the innermost last; a ThemeScope inside 8 others is refused
 * like a failing [theme].
 *
 * [Invariant] A [theme] is checked once per surface, however many template rows hold this
 * component.
 *
 * @param theme The theme for the child, in the shape of the `createSurface` theme extension
 *   (`mode`, `colors`, `components`, ...).
 * @param child Id of the component drawn under [theme].
 */
@SduiUsage(
    "Use to theme one subtree, such as a dark panel on a light surface or a brand-coloured card. " +
        "Do not use it to theme the whole surface; send the theme in createSurface for that."
)
@SduiExample(
    name = "theme-scope-card",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "themed", "metadata": {"extensions": {"anysdui_theme": {"mode": "light", "colors": {"white": {"light": "#FFFFFFFF", "dark": "#FF1E1E1E"}, "black": {"light": "#FF000000", "dark": "#FFFFFFFF"}}}}}}},
  {"version": "1.0", "updateComponents": {"surfaceId": "themed", "components": [
    {"id": "root", "component": "Column", "content": ["plain", "dark_panel"]},
    {"id": "plain", "component": "BasicText", "text": "Follows the surface theme"},
    {"id": "dark_panel", "component": "ThemeScope", "theme": {"mode": "dark"}, "child": "panel"},
    {"id": "panel", "component": "Box", "modifier": [{"type": "background", "color": {"type": "color", "value": "white"}}, {"type": "padding", "all": 16}], "content": ["panel_text"]},
    {"id": "panel_text", "component": "BasicText", "text": "Dark inside the scope", "color": {"type": "color", "value": "black"}}
  ]}}
]""",
)
@SduiComponent
@Composable
@OptIn(AnysduiInternalApi::class)
fun ThemeScope(
    @SduiSchema(
        """{"${'$'}ref":"anysdui_types.compose-foundation.json#/${'$'}defs/ThemeSpec","description":"The theme for the child, in the shape of the createSurface theme extension (mode, colors, components, ...). Ignored under a HOST_ONLY theme policy; motion is ignored."}"""
    )
    theme: JsonObject,
    @SduiChild child: @Composable () -> Unit,
) {
    val scope = LocalRenderScope.current
    if (scope == null) child()
    else scope.WithAgentTheme(theme, LocalComponentId.current) { child() }
}
