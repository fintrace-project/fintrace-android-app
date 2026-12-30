package com.github.melancholic.fintrace.core.ui

import android.icu.text.DateFormat
import android.icu.util.TimeZone
import java.util.Date

internal actual fun formatUtc(epochSeconds: Long, skeleton: String): String =
    with(DateFormat.getInstanceForSkeleton(skeleton, appDateLocale())) {
        timeZone = TimeZone.GMT_ZONE
        format(Date(epochSeconds * 1000))
    }
