package com.github.melancholic.fintrace.core.fakes

enum class Scenario {
    // Three accounts, two months of entries, one planned, one recorded balance with a difference.
    ORDINARY,

    // A NEW workspace: the four system categories, no account.
    EMPTY,

    // Signed in, the workspace known, nothing of it on the phone yet.
    FIRST_PULL,

    // ORDINARY offline, with an operation, a transfer, an account and a balance waiting.
    PENDING,

    // An account refused and two expenses waiting for it; an archived category; a balance order.
    REFUSED,

    // 60-character names, a 255-character comment, 12-digit amounts, 40 categories in one branch.
    LONG_TEXT,

    // Offline with two entries waiting: eight accounts, long names, large and negative balances.
    MANY_ACCOUNTS,

    // A read-only workspace, an archived account and category.
    ARCHIVED,
    SIGNED_OUT,
    SIGN_IN_EXPIRED,
    CLOCK_AHEAD,

    // ORDINARY, where creating a workspace does not end well. In every other scenario it does.
    CREATION_REFUSED,
    CREATION_PARTIAL,
    CREATION_NO_ANSWER,

    // ORDINARY, where an import does not end well. SIGN_IN_EXPIRED ends it for want of a sign-in.
    IMPORT_REFUSED,
    IMPORT_OFFLINE,
    IMPORT_TOO_LARGE,
    IMPORT_UNKNOWN,

    // The last sync failed on the phone itself.
    FAILED,

    // ORDINARY with money in a currency there is no rate for.
    MISSING_RATE,

    // The workspace list with none open: an active, a new and an archived one.
    WORKSPACES,

    // Signed in, the list not here yet: being fetched, or no network.
    UNLISTED,
    UNLISTED_OFFLINE,
    NO_WORKSPACES,

    // The list alone, no ledger yet: online, and offline.
    NOT_FETCHED,
    NOT_FETCHED_OFFLINE,

    // A first sync that has lasted: one of three in, none open.
    SYNCING,

    // One of the three being imported.
    IMPORTING,

    // One deleted elsewhere, kept for a refused write.
    GONE,

    // The list never fetched, for want of a sign-in.
    UNLISTED_SIGN_IN,

    // A long pull of one workspace alone.
    SYNCING_ONE,

    // WORKSPACES, where opening takes as long as behind a big save.
    SLOW_OPEN,

    // ORDINARY with every category of the statistics' history.
    STATISTICS,

    // STATISTICS offline, with only January 2027's page and December's cash flow opened before.
    STATISTICS_OFFLINE,

    // STATISTICS from a Core that gives no category share, account change or ratio of converted money.
    STATISTICS_OLDER_CORE,

    // STATISTICS whose own currency has no rate: nothing of its several currencies can be added up.
    STATISTICS_NO_RATE,
}
