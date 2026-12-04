package dev.fediim.anysdui.runtime

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// java.text is kept from before minSdk 28 (#415, #147).
// SimpleDateFormat is not thread-safe, so each call makes its own.
public actual fun getCurrentIsoTimestamp(): String =
    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }
        .format(Date())
