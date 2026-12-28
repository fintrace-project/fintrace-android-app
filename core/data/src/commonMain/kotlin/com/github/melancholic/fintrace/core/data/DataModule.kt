package com.github.melancholic.fintrace.core.data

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
    single<Ledger> { LocalLedger(get(), get()) }
    single<Outbox> {
        LocalOutbox(get()) {
            get<Sync>().request()
            get<BackgroundWork>().ask(newWrite = true)
        }
    }
    single { BackgroundReplay(get(), get()) }
    single<Statistics> { LocalStatistics(get()) }
    single<LocalData> { DeviceData(get()) }
    single<WorkspaceCreation> {
        val zone = { TimeZoneContext.System.currentTimeZone().id }
        CoreCreation(get(), get(), get(), get<CoreEngine>().engine, get(), zone, get<DataScope>().scope)
    }
    single<Sync> {
        val zone = { TimeZoneContext.System.currentTimeZone().id }
        val pull = CorePull(get(), get(), get(), get(), get(), get<CoreEngine>().engine, zone)
        LocalSync(pull, get(), get<DataScope>().scope, background = get())
    }
}
