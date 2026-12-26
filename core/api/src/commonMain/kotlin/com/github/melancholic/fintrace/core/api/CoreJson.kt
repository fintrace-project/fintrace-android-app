package com.github.melancholic.fintrace.core.api

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

// Core may add fields. Defaults stay unencoded, so an optional field the caller left out is not sent as null.
@OptIn(ExperimentalSerializationApi::class)
val CoreJson =
    Json {
        ignoreUnknownKeys = true
        // Its messages otherwise quote the input, and failures get logged: amounts, comments.
        exceptionsWithDebugInfo = false
    }
