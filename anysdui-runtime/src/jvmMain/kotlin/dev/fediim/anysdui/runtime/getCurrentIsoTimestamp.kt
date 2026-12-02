package dev.fediim.anysdui.runtime

import java.time.Instant

public actual fun getCurrentIsoTimestamp(): String {
    return Instant.now().toString()
}
