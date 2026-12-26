package com.github.melancholic.fintrace.core.api

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

// Core may add fields. Defaults stay unencoded, so an optional field the caller left out is not sent as null.
@OptIn(ExperimentalSerializationApi::class)
val CoreJson =
    Json {
        ignoreUnknownKeys = true
        // An enum value added later reads as null where null is allowed, and fails where it would change a meaning.
        coerceInputValues = true
        // Its messages otherwise quote the input, and failures get logged: amounts, comments.
        exceptionsWithDebugInfo = false
    }
