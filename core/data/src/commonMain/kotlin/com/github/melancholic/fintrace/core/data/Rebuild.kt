package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.LocalDatabase

// Layer 1 from the queue: inside every transaction that changes the queue or layer 0.
internal fun LocalDatabase.rebuild(workspace: String) {
    // 7.6a: delete layer 1 here in any case and apply the writes. Until then, rows of a queue stay as they are.
    if (queuedWriteQueries.applicable(workspace).executeAsOne() > 0) return
    accountRowQueries.deleteLayer(workspace, 1)
    categoryRowQueries.deleteLayer(workspace, 1)
    anchorRowQueries.deleteLayer(workspace, 1)
    entryRowQueries.deleteLayer(workspace, 1)
    balanceEffectQueries.deleteOfWorkspace(workspace)
}
