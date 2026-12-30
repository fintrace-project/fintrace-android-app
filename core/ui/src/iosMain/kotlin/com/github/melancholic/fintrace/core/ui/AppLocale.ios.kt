package com.github.melancholic.fintrace.core.ui

import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale

internal fun appLocale(): NSLocale = NSLocale(localeIdentifier = APP_LANGUAGE)

internal fun appDateLocale(): NSLocale = NSLocale(localeIdentifier = APP_DATE_LANGUAGE)

internal actual fun phoneUses24Hours(): Boolean =
    NSDateFormatter.dateFormatFromTemplate("j", 0u, NSLocale.currentLocale)?.contains('H') == true
