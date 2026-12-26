package com.github.melancholic.fintrace.core.api

import kotlinx.serialization.json.Json

// Core may add fields. Defaults stay unencoded, so an optional field the caller left out is not sent as null.
val CoreJson = Json { ignoreUnknownKeys = true }
