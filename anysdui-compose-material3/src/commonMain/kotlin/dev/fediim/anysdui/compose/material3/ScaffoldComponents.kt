package dev.fediim.anysdui.compose.material3

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FabPosition
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold as ComposeScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import dev.fediim.anysdui.annotations.ResType
import dev.fediim.anysdui.annotations.SduiChild
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.annotations.SduiDefault
import dev.fediim.anysdui.annotations.SduiExample
import dev.fediim.anysdui.annotations.SduiRes
import dev.fediim.anysdui.annotations.SduiRole
import dev.fediim.anysdui.annotations.SduiSemanticRole

/**
 * Forwards the nested scroll of the [M3Scaffold] content to the top app bar that registered.
 *
 * [Invariant] With no [target] it consumes nothing; with one it returns the target's values
 * unchanged.
 */
internal class ScaffoldScrollLink : NestedScrollConnection {
    var target: NestedScrollConnection? = null

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        target?.onPreScroll(available, source) ?: Offset.Zero

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset = target?.onPostScroll(consumed, available, source) ?: Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity =
        target?.onPreFling(available) ?: Velocity.Zero

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        target?.onPostFling(consumed, available) ?: Velocity.Zero
}

/** The scroll link of the [M3Scaffold] being composed; null outside one. */
internal val LocalScaffoldScroll: ProvidableCompositionLocal<ScaffoldScrollLink?> =
    compositionLocalOf {
        null
    }

/**
 * Draws [content] when the incoming max height is bounded, else the misplaced-component error box
 * naming [what]; [modifier] goes on the measuring box.
 */
@Composable
internal fun BoundedHeight(
    what: String,
    modifier: Modifier,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier) {
        if (constraints.hasBoundedHeight) content()
        else RenderMisplaced("$what needs a bounded height; do not put it in a scrolling parent")
    }
}

/** Where the floating action of an [M3Scaffold] sits. */
enum class M3FabPosition {
    /** At the end, above the bottom bar. */
    End,

    /** At the centre, above the bottom bar. */
    Center,

    /** At the end, overlapping the bottom bar. */
    EndOverlay,
}

/**
 * Material 3 scaffold: the page frame that places a top bar, a bottom bar, a snackbar host and a
 * floating action around the content.
 *
 * [Invariant] The content is laid out inside the bars, so it is never under them; a top app bar in
 * [topBar] sees the scroll of the content, which is the only way [M3TopAppBarScroll] and
 * [M3CollapsingTopAppBarScroll] take effect.
 *
 * [Invariant] Needs a bounded height: in a parent that gives none, such as a vertically scrolling
 * column, it shows an error box instead of the page.
 *
 * @param topBar Component id of the bar at the top, usually a top app bar; omit for none.
 * @param bottomBar Component id of the bar at the bottom, such as a navigation bar; omit for none.
 * @param snackbarHost Component id drawn where snackbars appear, usually an `M3SnackbarHost`; omit
 *   for none.
 * @param floatingActionButton Component id of the floating action; omit for none.
 * @param floatingActionButtonPosition Where the floating action sits.
 * @param containerColor Background of the page; omit for the Material colour.
 * @param modifier Layout and styling modifiers to apply to the scaffold.
 * @param content Component id of the page content.
 */
@SduiExample(
    name = "m3-scaffold",
    json =
        """[
  {"version": "1.0", "createSurface": {"surfaceId": "mail"}},
  {"version": "1.0", "updateComponents": {"surfaceId": "mail", "components": [
    {"id": "root", "component": "M3Scaffold", "topBar": "bar", "content": "body"},
    {"id": "bar", "component": "M3TopAppBar", "title": "heading"},
    {"id": "heading", "component": "Text", "text": "Inbox"},
    {"id": "body", "component": "Text", "text": "No mail"}
  ]}}
]""",
)
@SduiComponent
@SduiRole(SduiSemanticRole.CONTAINER, "bounded_height")
@Composable
fun M3Scaffold(
    @SduiChild @SduiDefault("{}") topBar: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") bottomBar: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") snackbarHost: @Composable () -> Unit = {},
    @SduiChild @SduiDefault("{}") floatingActionButton: @Composable () -> Unit = {},
    @SduiDefault("dev.fediim.anysdui.compose.material3.M3FabPosition.End")
    floatingActionButtonPosition: M3FabPosition = M3FabPosition.End,
    @SduiRes(ResType.COLOR)
    @SduiDefault("androidx.compose.ui.graphics.Color.Unspecified")
    containerColor: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    @SduiChild content: @Composable () -> Unit,
) {
    val link = remember { ScaffoldScrollLink() }
    val position =
        when (floatingActionButtonPosition) {
            M3FabPosition.End -> FabPosition.End
            M3FabPosition.Center -> FabPosition.Center
            M3FabPosition.EndOverlay -> FabPosition.EndOverlay
        }
    BoundedHeight("M3Scaffold", modifier) {
        CompositionLocalProvider(LocalScaffoldScroll provides link) {
            ComposeScaffold(
                topBar = if (slotGiven("topBar")) topBar else ({}),
                bottomBar = if (slotGiven("bottomBar")) bottomBar else ({}),
                snackbarHost = if (slotGiven("snackbarHost")) snackbarHost else ({}),
                floatingActionButton =
                    if (slotGiven("floatingActionButton")) floatingActionButton else ({}),
                floatingActionButtonPosition = position,
                containerColor =
                    containerColor.takeOrElse {
                        MaterialTheme.colorScheme.background
                    },
            ) { innerPadding ->
                Box(Modifier.padding(innerPadding).nestedScroll(link)) {
                    content()
                }
            }
        }
    }
}
