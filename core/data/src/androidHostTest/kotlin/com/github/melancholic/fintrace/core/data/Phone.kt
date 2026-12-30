package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.domain.AccessTokens
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.Connection
import com.github.melancholic.fintrace.core.domain.ConnectionSettings
import com.github.melancholic.fintrace.core.domain.FeedPage
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.RecordedBalance
import com.github.melancholic.fintrace.core.domain.Totals
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlin.time.Clock
import kotlin.time.Instant

internal class TestClock : PhoneClock {
    override val today = MutableStateFlow(LocalDate(2027, 2, 3))

    override fun now() = error("not asked")

    override fun at(picked: LocalDateTime) = error("not asked")
}

internal class TestTokens : AccessTokens {
    var token: String? = "token-1"
    var fails = false
    val refused = mutableListOf<String>()

    // Runs while the token is being read.
    var whileRead: () -> Unit = {}

    override suspend fun current(): String? {
        whileRead()
        return if (fails) error("no network") else token
    }

    override suspend fun refused(token: String) {
        refused += token
        this.token = "token-2"
    }
}

internal class TestConnection : Connection {
    override val settings = MutableStateFlow(ConnectionSettings("http://core.test", "http://realm.test", "id", "secret"))

    override suspend fun change(settings: ConnectionSettings) {
        this.settings.value = settings
    }
}

// What the screens can see of one workspace.
internal data class Seen(
    val accounts: List<Account>,
    val categories: List<String>,
    val feed: FeedPage,
    val recorded: List<RecordedBalance>,
    val totals: Fetched<Totals>?,
)

// core:data as the app wires it, against a Core in memory.
internal class Phone : AutoCloseable {
    val core = FakeCore()
    val session = TestSession()
    val tokens = TestTokens()
    val clock = TestClock()
    val files = TestFiles()
    val scope = CoroutineScope(Dispatchers.Default)
    val store = LocalStore(files, session, scope)
    val connection = TestConnection()
    var now = Instant.parse("2027-02-03T07:00:00Z")
    val time = object : Clock {
        override fun now() = this@Phone.now
    }
    val cache = StatisticsCache(store, time, { TimeZone.of("Europe/Helsinki") })
    val permits = Semaphore(4)
    private val fetch =
        StatisticsFetch(store, session, tokens, connection, core.engine, { "Europe/Helsinki" }, cache, permits)
    val statistics = LocalStatistics(store, cache, clock.today, fetch::refresh)
    val ledger = LocalLedger(store, clock, time)
    val pull = CorePull(store, session, tokens, connection, clock, core.engine, { "Europe/Helsinki" }, time)

    fun pass() = runBlocking { pull.pass() }

    fun seen(workspace: String = "w1") = runBlocking {
        val id = WorkspaceId(workspace)
        val accounts = ledger.accounts(id).first()
        Seen(
            accounts = accounts,
            categories = ledger.categories(id).first().all.map { it.name }.sorted(),
            feed = ledger.feed(id, 10_000).first(),
            recorded = accounts.flatMap { ledger.recordedBalances(it.id).first() },
            totals = statistics.totals(id).first(),
        )
    }

    fun workspaces() = runBlocking { ledger.workspaces().first() }

    fun <T> database(read: com.github.melancholic.fintrace.core.data.db.LocalDatabase.() -> T) =
        runBlocking { store.current()!!.write(read) }

    override fun close() {
        scope.cancel()
        files.clear()
    }
}
