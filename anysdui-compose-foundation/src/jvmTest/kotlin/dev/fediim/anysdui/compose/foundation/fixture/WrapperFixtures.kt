package dev.fediim.anysdui.compose.foundation.fixture

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.fediim.anysdui.annotations.SduiCatalog
import dev.fediim.anysdui.annotations.SduiChildren
import dev.fediim.anysdui.annotations.SduiComponent
import dev.fediim.anysdui.protocol.Action
import dev.fediim.anysdui.runtime.ActionInterceptor
import dev.fediim.anysdui.runtime.LocalRenderScope
import dev.fediim.anysdui.runtime.WithTheme
import dev.fediim.anysdui.validation.decodeThemeSpec
import kotlinx.serialization.json.JsonObject

/**
 * Test-only catalog entry point. Its explicit id lets the renderer KSP generates from this file sit
 * beside the shipped foundation renderer in one composite.
 */
@SduiCatalog(catalogId = "urn:anysdui:test-wrapper-fixture:1.0.0") object DsTheme

/** Test-only: every action a child of [InterceptedList] sent, in order. */
object FixtureInterceptor : ActionInterceptor {
    val seen = mutableListOf<Action>()

    override fun intercept(action: Action): Action? {
        seen += action
        return action
    }
}

/** Test-only: a container that themes its `@SduiChildren` slot with [theme]. */
@SduiComponent
@Composable
fun ThemedList(theme: JsonObject, @SduiChildren children: @Composable () -> Unit) {
    val scope = LocalRenderScope.current!!
    val spec = remember(theme) { decodeThemeSpec(theme).getOrThrow() }
    scope.WithTheme(spec) { children() }
}

/** Test-only: a container that passes its slot's actions through [FixtureInterceptor]. */
@SduiComponent
@Composable
fun InterceptedList(@SduiChildren children: @Composable () -> Unit) {
    LocalRenderScope.current!!.WithActionInterceptor(FixtureInterceptor) { children() }
}
