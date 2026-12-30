package com.github.melancholic.fintrace.core.ui

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSTimeZone
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeZoneForSecondsFromGMT

internal actual fun formatUtc(epochSeconds: Long, skeleton: String): String {
    val formatter = NSDateFormatter()
    // Before the template, which is read in it.
    formatter.locale = appDateLocale()
    formatter.timeZone = NSTimeZone.timeZoneForSecondsFromGMT(0)
    formatter.setLocalizedDateFormatFromTemplate(skeleton)
    return formatter.stringFromDate(NSDate.dateWithTimeIntervalSince1970(epochSeconds.toDouble()))
}
