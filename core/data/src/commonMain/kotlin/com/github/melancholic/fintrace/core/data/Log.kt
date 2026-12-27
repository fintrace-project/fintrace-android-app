package com.github.melancholic.fintrace.core.data

import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.SIMPLE

// The class and the stage alone: a message may quote data.
internal fun logFailure(stage: String, failure: Throwable) =
    Logger.SIMPLE.log("fintrace: the local copy or its sync failed at $stage with ${failure::class.simpleName}")

internal fun logDifference(account: String) = Logger.SIMPLE.log("fintrace: the balance query and Core differ for the account $account")
