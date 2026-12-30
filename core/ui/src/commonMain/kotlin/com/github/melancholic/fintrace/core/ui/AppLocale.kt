package com.github.melancholic.fintrace.core.ui

// Where the app's language is decided: English for now, whatever the phone's. Without the phone's region, which would
// bring its own separators under English words.
internal const val APP_LANGUAGE = "en"

// Dates and times alone: the day before the month, as the designs have them.
internal const val APP_DATE_LANGUAGE = "en-GB"

// The one thing of the phone's region the formatters keep.
internal expect fun phoneUses24Hours(): Boolean
