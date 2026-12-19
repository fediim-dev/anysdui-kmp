package dev.fediim.anysdui.compose.cupertino

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSemanticRole
import dev.fediim.anysdui.runtime.LocalComponentId
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.validation.ComponentNode

/**
 * The node of the component being rendered, or null outside a surface.
 *
 * [Invariant] Resolves the node through `resolveEffectiveNode`, so theme-supplied properties count
 * as present.
 */
@Composable
internal fun currentNode(): ComponentNode? {
    val scope = LocalRenderScope.current ?: return null
    val id = LocalComponentId.current ?: return null
    val node = scope.state.components[id] ?: return null
    return scope.resolveEffectiveNode(node)
}

/**
 * Whether the current node carries the optional slot [prop].
 *
 * [Invariant] True outside a surface, where there is no node to ask. A slot naming a missing id
 * still counts as given.
 */
@Composable
internal fun slotGiven(prop: String): Boolean {
    val node = currentNode() ?: return true
    return node[prop] != null
}

/** The system bars and display cutout, limited to [sides]; zero where the platform has none. */
@Composable
internal fun barInsets(sides: WindowInsetsSides): WindowInsets =
    WindowInsets.systemBars.union(WindowInsets.displayCutout).only(sides)

private const val BAR_HEIGHT_DP = 44
private const val LARGE_TITLE_HEIGHT_DP = 52

/** A 1 dp hairline across the full width. */
@Composable
private fun Hairline() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(CupertinoColor.Separator.resolved()))
}

/**
 * The frame of a bar at the bottom of a screen: the bar background padded by the bottom and side
 * system-bar insets, then the hairline, then [content].
 */
@Composable
internal fun BottomBarFrame(modifier: Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .background(CupertinoColor.BarSurface.resolved())
            .windowInsetsPadding(barInsets(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
    ) {
        Hairline()
        content()
    }
}

/**
 * Draws the runtime's error box with [message] in place of the current component.
 *
 * [Invariant] Draws nothing outside a surface, where there is no node to replace.
 */
@Composable
internal fun RenderComponentError(message: String) {
    val scope = LocalRenderScope.current
    val node = currentNode()
    if (scope != null && node != null)
        scope.RenderErrorComponent(node, IllegalStateException(message))
}

/**
 * An iOS-style navigation bar: a centred title between leading and trailing components, or a large
 * start-aligned title under them.
 *
 * [Invariant] Opaque, draws its own system-bar inset inside its background, and never draws outside
 * its bounds. The title never overlaps a slot: it is centred when it fits and ends between the
 * slots otherwise. The large title stays expanded; it does not collapse on scroll. The title is
 * exposed as a heading. The bar takes no `enabled`; input belongs to the children.
 *
 * @param title The bar title.
 * @param leading Components at the start of the bar, such as a back button.
 * @param trailing Components at the end of the bar, such as a done button.
 * @param largeTitle Whether the title is drawn large, start-aligned, in a row under the bar.
 * @param modifier Layout and styling modifiers to apply to the bar.
 */
@SduiExample(
    name = "cupertino-navigation-settings",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "settings_bar"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "settings_bar", "components": [
    {"id": "root", "component": "CupertinoNavigationBar", "title": "Settings", "trailing": ["done"]},
    {"id": "done", "component": "CupertinoButton", "label": "Done", "onClick": {"event": {"name": "done_tapped"}}}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@Composable
fun CupertinoNavigationBar(
    title: String,
    @SduiChildren @SduiDefault("{}") leading: @Composable () -> Unit = {},
    @SduiChildren @SduiDefault("{}") trailing: @Composable () -> Unit = {},
    @SduiDefault("false") largeTitle: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val label = CupertinoColor.Label.resolved()
    Column(
        modifier
            .fillMaxWidth()
            .background(CupertinoColor.BarSurface.resolved())
            .windowInsetsPadding(barInsets(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
    ) {
        Layout(
            content = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    leading()
                }
                BasicText(
                    if (largeTitle) "" else title,
                    if (largeTitle) Modifier else Modifier.semantics { heading() },
                    style =
                        TextStyle(
                            color = label,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    trailing()
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = BAR_HEIGHT_DP.dp).clipToBounds(),
        ) { measurables, constraints ->
            val bounded = constraints.hasBoundedWidth
            val loose =
                Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight)
            val lead = measurables[0].measure(loose)
            val trail =
                measurables[2].measure(
                    loose.copy(
                        maxWidth =
                            if (bounded) (constraints.maxWidth - lead.width).coerceAtLeast(0)
                            else constraints.maxWidth
                    )
                )
            val room =
                if (bounded) (constraints.maxWidth - lead.width - trail.width).coerceAtLeast(0)
                else constraints.maxWidth
            val middle = measurables[1].measure(loose.copy(maxWidth = room))
            val width =
                if (bounded) constraints.maxWidth else lead.width + middle.width + trail.width
            val height =
                maxOf(constraints.minHeight, lead.height, middle.height, trail.height)
                    .coerceAtMost(constraints.maxHeight)
            layout(width, height) {
                lead.placeRelative(0, (height - lead.height) / 2)
                trail.placeRelative(width - trail.width, (height - trail.height) / 2)
                val low = lead.width
                val high = maxOf(low, width - trail.width - middle.width)
                val x = ((width - middle.width) / 2).coerceIn(low, high)
                middle.placeRelative(x, (height - middle.height) / 2)
            }
        }
        if (largeTitle) {
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = LARGE_TITLE_HEIGHT_DP.dp)
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    title,
                    Modifier.semantics { heading() },
                    style =
                        TextStyle(color = label, fontSize = 34.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Hairline()
    }
}

/**
 * An iOS-style toolbar: a row of action components spread across the width, at the bottom of a
 * screen.
 *
 * [Invariant] Opaque, draws its own system-bar inset inside its background, and never draws outside
 * its bounds; actions that do not fit are cut. The toolbar takes no `enabled`; input belongs to the
 * children.
 *
 * @param actions Components of the toolbar, spread from start to end.
 * @param modifier Layout and styling modifiers to apply to the toolbar.
 */
@SduiExample(
    name = "cupertino-toolbar-editing",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "editing_bar"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "editing_bar", "components": [
    {"id": "root", "component": "CupertinoToolbar", "actions": ["share", "delete"]},
    {"id": "share", "component": "CupertinoButton", "label": "Share", "onClick": {"event": {"name": "share_tapped"}}},
    {"id": "delete", "component": "CupertinoButton", "label": "Delete", "onClick": {"event": {"name": "delete_tapped"}}}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@Composable
fun CupertinoToolbar(@SduiChildren actions: @Composable () -> Unit, modifier: Modifier = Modifier) {
    BottomBarFrame(modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = BAR_HEIGHT_DP.dp).clipToBounds(),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            actions()
        }
    }
}

/**
 * An iOS-style screen frame: an optional navigation bar on top, an optional toolbar below, and the
 * page content between them.
 *
 * [Invariant] Content is laid out between the bars, never under them, and clipped to its box, so a
 * tall content never covers a bar or its actions. Needs a bounded height: in a parent that gives
 * none, such as a vertically scrolling column, it shows an error box instead. Where a bar is
 * absent, the content pads the system-bar inset on that side. If the bars are taller than the
 * scaffold, the top bar wins, then the bottom bar, and the content gets no height.
 *
 * @param topBar Component id of the bar at the top, usually a CupertinoNavigationBar; omit for
 *   none.
 * @param bottomBar Component id of the bar at the bottom, usually a CupertinoToolbar or
 *   CupertinoTabBar; omit for none.
 * @param modifier Layout and styling modifiers to apply to the scaffold.
 * @param content Component id of the page content.
 */
@SduiExample(
    name = "cupertino-scaffold-settings",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "settings_screen"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "settings_screen", "components": [
    {"id": "root", "component": "CupertinoScaffold", "topBar": "bar", "bottomBar": "tools", "content": "wifi"},
    {"id": "bar", "component": "CupertinoNavigationBar", "title": "Settings"},
    {"id": "tools", "component": "CupertinoToolbar", "actions": ["reset"]},
    {"id": "reset", "component": "CupertinoButton", "label": "Reset", "onClick": {"event": {"name": "reset_tapped"}}},
    {"id": "wifi", "component": "CupertinoSwitch", "label": "Wi-Fi", "value": {"@path": "/settings/wifi"}}
  ]}},
  {"version": "1.0", "updateDataModel": {"surfaceId": "settings_screen", "path": "/settings", "value": {"wifi": true}}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.CONTAINER, "bounded_height")
@Composable
fun CupertinoScaffold(
    @SduiChild @SduiDefault("{}") topBar: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") bottomBar: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
    @SduiChild content: @Composable () -> Unit,
) {
    val topGiven = slotGiven("topBar")
    val bottomGiven = slotGiven("bottomBar")
    BoxWithConstraints(modifier) {
        if (!constraints.hasBoundedHeight) {
            RenderComponentError(
                "CupertinoScaffold needs a bounded height; do not put it in a scrolling parent"
            )
        } else {
            var sides = WindowInsetsSides.Horizontal
            if (!topGiven) sides += WindowInsetsSides.Top
            if (!bottomGiven) sides += WindowInsetsSides.Bottom
            Column(Modifier.fillMaxSize().background(CupertinoColor.PageBackground.resolved())) {
                topBar()
                Box(
                    Modifier.weight(1f)
                        .fillMaxWidth()
                        .clipToBounds()
                        .windowInsetsPadding(barInsets(sides))
                ) {
                    content()
                }
                bottomBar()
            }
        }
    }
}
