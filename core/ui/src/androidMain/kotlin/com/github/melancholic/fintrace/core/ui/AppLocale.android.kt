package com.github.melancholic.fintrace.core.ui

import android.content.res.Resources
import android.icu.text.DateTimePatternGenerator
import java.util.Locale

internal fun appLocale(): Locale = Locale.forLanguageTag(APP_LANGUAGE)

internal fun appDateLocale(): Locale = Locale.forLanguageTag(APP_DATE_LANGUAGE)

internal actual fun phoneUses24Hours(): Boolean =
    'H' in DateTimePatternGenerator.getInstance(Resources.getSystem().configuration.locales[0]).getBestPattern("j")
