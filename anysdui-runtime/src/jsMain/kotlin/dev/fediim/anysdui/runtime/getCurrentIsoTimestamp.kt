package dev.fediim.anysdui.runtime

import kotlin.js.Date

public actual fun getCurrentIsoTimestamp(): String {
    return Date().toISOString()
}
