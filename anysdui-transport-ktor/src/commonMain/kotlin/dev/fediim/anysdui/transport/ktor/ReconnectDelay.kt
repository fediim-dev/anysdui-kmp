package dev.fediim.anysdui.transport.ktor

import kotlin.random.Random

/** Equal jitter: a wait in [backoff/2, backoff], so it is never above [backoff] (the cap). */
internal fun reconnectDelay(backoff: Long, random: Random = Random.Default): Long {
    val half = backoff / 2
    return half + random.nextLong(backoff - half + 1)
}
