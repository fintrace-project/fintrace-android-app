package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.Account_row
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.data.db.Workspace

// A workspace in EUR with these accounts, as a pull leaves them: ids and currencies.
internal fun LocalDatabase.ledger(vararg accounts: Pair<String, String>) {
    workspaceQueries.insertRow(Workspace("w1", 0, "Home", "ACTIVE", "EUR", 1, null, 1, null, null, null, 0))
    accounts.forEach { (id, currency) ->
        accountRowQueries.insertRow(Account_row(0, id, "w1", id, currency, null, 0, 0, null, 0))
    }
}
