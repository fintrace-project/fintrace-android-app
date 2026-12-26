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
}
