package dev.fediim.anysdui.compose.material3

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.BottomAppBar as ComposeBottomAppBar
import androidx.compose.material3.BottomAppBarDefaults
import androidx.compose.material3.CenterAlignedTopAppBar as ComposeCenterAlignedTopAppBar
import androidx.compose.material3.LargeTopAppBar as ComposeLargeTopAppBar
import androidx.compose.material3.MediumTopAppBar as ComposeMediumTopAppBar
import androidx.compose.material3.TopAppBar as ComposeTopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.semantics.Role
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRes
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSemanticRole

/**
 * How a small top app bar reacts to the scroll of the [M3Scaffold] content.
 *
 * [Invariant] Needs an enclosing [M3Scaffold]; without one the bar never moves.
 */
enum class M3TopAppBarScroll {
    /** The bar stays in place. */
    Pinned,

    /** The bar leaves on scroll down and returns on scroll up. */
    EnterAlways,
}

/**
 * How a medium or large top app bar reacts to the scroll of the [M3Scaffold] content.
 *
 * [Invariant] Needs an enclosing [M3Scaffold]; without one the bar never moves.
 */
enum class M3CollapsingTopAppBarScroll {
    /** The bar stays in place at its expanded height. */
    Pinned,

    /** The bar leaves on scroll down and returns on scroll up. */
    EnterAlways,

    /** The bar collapses to a small bar on scroll down and expands again at the top. */
    ExitUntilCollapsed,
}

@Composable
private fun M3TopAppBarScroll.behavior(): TopAppBarScrollBehavior =
    when (this) {
        M3TopAppBarScroll.Pinned -> TopAppBarDefaults.pinnedScrollBehavior()
        M3TopAppBarScroll.EnterAlways -> TopAppBarDefaults.enterAlwaysScrollBehavior()
    }

@Composable
private fun M3CollapsingTopAppBarScroll.behavior(): TopAppBarScrollBehavior =
    when (this) {
        M3CollapsingTopAppBarScroll.Pinned -> TopAppBarDefaults.pinnedScrollBehavior()
        M3CollapsingTopAppBarScroll.EnterAlways -> TopAppBarDefaults.enterAlwaysScrollBehavior()
        M3CollapsingTopAppBarScroll.ExitUntilCollapsed ->
            TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    }

/**
 * Lets the enclosing [M3Scaffold] feed its content scroll to [behavior].
 *
 * [Invariant] On leaving, unregisters only its own connection, so a later bar keeps its own.
 */
@Composable
private fun RegisterScroll(behavior: TopAppBarScrollBehavior) {
    val link = LocalScaffoldScroll.current ?: return
    DisposableEffect(link, behavior) {
        val connection = behavior.nestedScrollConnection
        link.target = connection
        onDispose { if (link.target === connection) link.target = null }
    }
}

/** The `navigationIcon` slot: nothing when absent, else the icon that opens an enclosing drawer. */
@Composable
private fun navigationIconSlot(navigationIcon: @Composable () -> Unit): @Composable () -> Unit {
    if (!slotGiven("navigationIcon")) return {}
    val drawer = LocalModalDrawer.current
    return {
        Box(
            if (drawer != null)
                Modifier.clickable(onClickLabel = "Open navigation drawer", role = Role.Button) {
                    drawer.open()
                }
            else Modifier
        ) {
            navigationIcon()
        }
    }
}

/**
 * Material 3 top app bar: a small bar with a title, an optional navigation icon and actions.
 *
 * [Invariant] With an enclosing [M3ModalNavigationDrawer], a tap on a [navigationIcon] that has no
 * click of its own, such as an `Icon`, opens the drawer; an `M3IconButton` keeps its own click.
 *
 * [Invariant] [scrollBehavior] needs an enclosing [M3Scaffold] to see the scroll of its content.
 *
 * @param title Component id of the title.
 * @param navigationIcon Component id at the start of the bar, such as a menu icon; omit for none.
 * @param actions Component ids at the end of the bar, in order.
 * @param containerColor Background of the bar; omit for the Material colour.
 * @param scrollBehavior How the bar reacts to scrolling content.
 * @param modifier Layout and styling modifiers to apply to the bar.
 */
@SduiExample(
    name = "m3-top-app-bar",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "mail"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "mail", "components": [
    {"id": "root", "component": "M3TopAppBar", "title": "heading"},
    {"id": "heading", "component": "Text", "text": "Inbox"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@Composable
fun M3TopAppBar(
    @SduiChild title: @Composable () -> Unit,
    @SduiChild @SduiDefault("{}") navigationIcon: @Composable () -> Unit = {},
    @SduiChildren @SduiDefault("{}") actions: @Composable RowScope.() -> Unit = {},
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiDefault("dev.fediim.anysdui.compose.material3.M3TopAppBarScroll.Pinned")
    scrollBehavior: M3TopAppBarScroll = M3TopAppBarScroll.Pinned,
    modifier: Modifier = Modifier,
) {
    val behavior = scrollBehavior.behavior()
    RegisterScroll(behavior)
    ComposeTopAppBar(
        title = title,
        modifier = modifier,
        navigationIcon = navigationIconSlot(navigationIcon),
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = containerColor),
        scrollBehavior = behavior,
    )
}

/**
 * Material 3 center aligned top app bar: a small bar whose title is centred.
 *
 * [Invariant] With an enclosing [M3ModalNavigationDrawer], a tap on a [navigationIcon] that has no
 * click of its own, such as an `Icon`, opens the drawer; an `M3IconButton` keeps its own click.
 *
 * [Invariant] [scrollBehavior] needs an enclosing [M3Scaffold] to see the scroll of its content.
 *
 * @param title Component id of the title.
 * @param navigationIcon Component id at the start of the bar, such as a menu icon; omit for none.
 * @param actions Component ids at the end of the bar, in order.
 * @param containerColor Background of the bar; omit for the Material colour.
 * @param scrollBehavior How the bar reacts to scrolling content.
 * @param modifier Layout and styling modifiers to apply to the bar.
 */
@SduiExample(
    name = "m3-center-aligned-top-app-bar",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "mail"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "mail", "components": [
    {"id": "root", "component": "M3CenterAlignedTopAppBar", "title": "heading"},
    {"id": "heading", "component": "Text", "text": "Inbox"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@Composable
fun M3CenterAlignedTopAppBar(
    @SduiChild title: @Composable () -> Unit,
    @SduiChild @SduiDefault("{}") navigationIcon: @Composable () -> Unit = {},
    @SduiChildren @SduiDefault("{}") actions: @Composable RowScope.() -> Unit = {},
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiDefault("dev.fediim.anysdui.compose.material3.M3TopAppBarScroll.Pinned")
    scrollBehavior: M3TopAppBarScroll = M3TopAppBarScroll.Pinned,
    modifier: Modifier = Modifier,
) {
    val behavior = scrollBehavior.behavior()
    RegisterScroll(behavior)
    ComposeCenterAlignedTopAppBar(
        title = title,
        modifier = modifier,
        navigationIcon = navigationIconSlot(navigationIcon),
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = containerColor),
        scrollBehavior = behavior,
    )
}

/**
 * Material 3 medium top app bar: a two row bar with a larger title below the icons that collapses
 * on scroll.
 *
 * [Invariant] With an enclosing [M3ModalNavigationDrawer], a tap on a [navigationIcon] that has no
 * click of its own, such as an `Icon`, opens the drawer; an `M3IconButton` keeps its own click.
 *
 * [Invariant] [scrollBehavior] needs an enclosing [M3Scaffold] to see the scroll of its content.
 *
 * @param title Component id of the title.
 * @param navigationIcon Component id at the start of the bar, such as a menu icon; omit for none.
 * @param actions Component ids at the end of the bar, in order.
 * @param containerColor Background of the bar; omit for the Material colour.
 * @param scrollBehavior How the bar reacts to scrolling content.
 * @param modifier Layout and styling modifiers to apply to the bar.
 */
@SduiExample(
    name = "m3-medium-top-app-bar",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "mail"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "mail", "components": [
    {"id": "root", "component": "M3MediumTopAppBar", "title": "heading"},
    {"id": "heading", "component": "Text", "text": "Inbox"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@Composable
fun M3MediumTopAppBar(
    @SduiChild title: @Composable () -> Unit,
    @SduiChild @SduiDefault("{}") navigationIcon: @Composable () -> Unit = {},
    @SduiChildren @SduiDefault("{}") actions: @Composable RowScope.() -> Unit = {},
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiDefault("dev.fediim.anysdui.compose.material3.M3CollapsingTopAppBarScroll.Pinned")
    scrollBehavior: M3CollapsingTopAppBarScroll = M3CollapsingTopAppBarScroll.Pinned,
    modifier: Modifier = Modifier,
) {
    val behavior = scrollBehavior.behavior()
    RegisterScroll(behavior)
    ComposeMediumTopAppBar(
        title = title,
        modifier = modifier,
        navigationIcon = navigationIconSlot(navigationIcon),
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = containerColor),
        scrollBehavior = behavior,
    )
}

/**
 * Material 3 large top app bar: a two row bar with a tall title below the icons that collapses on
 * scroll.
 *
 * [Invariant] With an enclosing [M3ModalNavigationDrawer], a tap on a [navigationIcon] that has no
 * click of its own, such as an `Icon`, opens the drawer; an `M3IconButton` keeps its own click.
 *
 * [Invariant] [scrollBehavior] needs an enclosing [M3Scaffold] to see the scroll of its content.
 *
 * @param title Component id of the title.
 * @param navigationIcon Component id at the start of the bar, such as a menu icon; omit for none.
 * @param actions Component ids at the end of the bar, in order.
 * @param containerColor Background of the bar; omit for the Material colour.
 * @param scrollBehavior How the bar reacts to scrolling content.
 * @param modifier Layout and styling modifiers to apply to the bar.
 */
@SduiExample(
    name = "m3-large-top-app-bar",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "mail"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "mail", "components": [
    {"id": "root", "component": "M3LargeTopAppBar", "title": "heading"},
    {"id": "heading", "component": "Text", "text": "Inbox"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@Composable
fun M3LargeTopAppBar(
    @SduiChild title: @Composable () -> Unit,
    @SduiChild @SduiDefault("{}") navigationIcon: @Composable () -> Unit = {},
    @SduiChildren @SduiDefault("{}") actions: @Composable RowScope.() -> Unit = {},
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiDefault("dev.fediim.anysdui.compose.material3.M3CollapsingTopAppBarScroll.Pinned")
    scrollBehavior: M3CollapsingTopAppBarScroll = M3CollapsingTopAppBarScroll.Pinned,
    modifier: Modifier = Modifier,
) {
    val behavior = scrollBehavior.behavior()
    RegisterScroll(behavior)
    ComposeLargeTopAppBar(
        title = title,
        modifier = modifier,
        navigationIcon = navigationIconSlot(navigationIcon),
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = containerColor),
        scrollBehavior = behavior,
    )
}

/**
 * Material 3 bottom app bar: a bar of actions with an optional floating action.
 *
 * [Invariant] [actions] is required; it may list no ids. The bar does not scroll away.
 *
 * @param actions Component ids at the start of the bar, in order.
 * @param floatingActionButton Component id of the floating action at the end of the bar; omit for
 *   none.
 * @param containerColor Background of the bar; omit for the Material colour.
 * @param contentColor Colour of the content; omit to derive it from the background.
 * @param modifier Layout and styling modifiers to apply to the bar.
 */
@SduiExample(
    name = "m3-bottom-app-bar",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "mail"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "mail", "components": [
    {"id": "root", "component": "M3BottomAppBar", "actions": ["hint"]},
    {"id": "hint", "component": "Text", "text": "3 unread"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.NAVIGATION)
@Composable
fun M3BottomAppBar(
    @SduiChildren actions: @Composable RowScope.() -> Unit,
    @SduiChild @SduiDefault("{}") floatingActionButton: @Composable () -> Unit = {},
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    contentColor: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
) {
    val container = containerColor.takeOrElse { BottomAppBarDefaults.containerColor }
    ComposeBottomAppBar(
        actions = actions,
        modifier = modifier,
        floatingActionButton =
            if (slotGiven("floatingActionButton")) floatingActionButton else null,
        containerColor = container,
        contentColor = contentColor.takeOrElse { contentColorFor(container) },
    )
}
