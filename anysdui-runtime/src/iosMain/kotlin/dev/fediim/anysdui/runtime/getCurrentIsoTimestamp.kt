package dev.fediim.anysdui.runtime

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.timeZoneWithName

public actual fun getCurrentIsoTimestamp(): String {
    val formatter =
        NSDateFormatter().apply {
            dateFormat = "yyyy-MM-dd'T'HH:mm:ss'Z'"
            timeZone = NSTimeZone.timeZoneWithName("UTC")!!
            locale = NSLocale("en_US_POSIX")
        }
    return formatter.stringFromDate(NSDate())
}
