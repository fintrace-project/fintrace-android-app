package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.domain.LocalData

internal class DeviceData(
    private val store: LocalStore
) : LocalData {
    override suspend fun unsettled(): Int = store.current()?.read { queuedWriteQueries.unsettled().executeAsOne().toInt() } ?: 0

    override suspend fun erase() = store.erase()
}
