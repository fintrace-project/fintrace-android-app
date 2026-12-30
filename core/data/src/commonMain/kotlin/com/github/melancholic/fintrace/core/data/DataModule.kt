package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.domain.Import
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.LocalData
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.WorkspaceCreation
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.datetime.TimeZoneContext
import org.koin.core.module.Module
import org.koin.dsl.module
import kotlin.time.Clock

internal expect val platformModule: Module

// Not bound as the bare types, which another module may want its own of.
internal class DataScope(
    val scope: CoroutineScope,
)

internal class CoreEngine(
    val engine: HttpClientEngine,
)

// Needs a Session, AccessTokens and a Connection from whoever signs in.
val dataModule: Module = module {
    includes(platformModule)
    single { DataScope(CoroutineScope(SupervisorJob() + Dispatchers.Default)) }
    single<PhoneClock> { SystemPhoneClock(get<DataScope>().scope) }
    single { LocalCopyHealth() }
    single { LocalStore(get(), get(), get<DataScope>().scope, health = get()) }
    single { ImportBlocks(get(), Clock.System, get<DataScope>().scope) }
    single<Ledger> {
        // Lifts an import's block when its time is over, also one left by a process that died.
        get<ImportBlocks>()
        LocalLedger(get(), get())
    }
    single<Outbox> {
        LocalOutbox(get()) {
            get<Sync>().request()
            get<BackgroundWork>().ask(newWrite = true)
        }
    }
    single { BackgroundReplay(get(), get()) }
    single { StatisticsCache(get()) }
    single {
        val zone = { TimeZoneContext.System.currentTimeZone().id }
        val engine = get<CoreEngine>().engine
        StatisticsFetch(get(), get(), get(), get(), engine, zone, get())
    }
    single<Statistics> { LocalStatistics(get(), get(), get<PhoneClock>().today, get<StatisticsFetch>()::refresh) }
    single<LocalData> { DeviceData(get()) }
    single { NewWorkspaces() }
    single<WorkspaceCreation> {
        val zone = { TimeZoneContext.System.currentTimeZone().id }
        CoreCreation(get(), get(), get(), get<CoreEngine>().engine, get(), zone, get<DataScope>().scope, get())
    }
    single<Import> {
        val zone = { TimeZoneContext.System.currentTimeZone().id }
        val engine = get<CoreEngine>().engine
        CoreImport(get(), get(), get(), engine, get(), get(), get(), zone, get<DataScope>().scope)
    }
    single<Sync> {
        val zone = { TimeZoneContext.System.currentTimeZone().id }
        val pull = CorePull(get(), get(), get(), get(), get(), get<CoreEngine>().engine, zone)
        LocalSync(pull, get(), get<DataScope>().scope, prefetch = get<StatisticsFetch>()::prefetch, background = get())
    }
}
