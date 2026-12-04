package dev.fediim.anysdui.compose.media

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.media3.common.Player
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

/** #1756: a player under [pauseOnStop] pauses when the screen stops, and only then. */
class PauseOnStopTest {

    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle
            get() = registry
    }

    /** A [Player] that records the name of every method called on it. */
    private fun recordingPlayer(calls: MutableList<String>): Player =
        Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) {
            _,
            method,
            _ ->
            calls += method.name
            null
        } as Player

    @Test
    fun playbackPausesWhenTheLifecycleMovesToStopped() {
        val calls = mutableListOf<String>()
        val owner = Owner()
        owner.registry.addObserver(pauseOnStop(recordingPlayer(calls)))

        owner.registry.currentState = Lifecycle.State.RESUMED
        assertEquals(emptyList(), calls)

        owner.registry.currentState = Lifecycle.State.CREATED
        assertEquals(listOf("pause"), calls)
    }
}
