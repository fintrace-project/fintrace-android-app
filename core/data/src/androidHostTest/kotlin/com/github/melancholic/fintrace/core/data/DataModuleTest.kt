package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.domain.AccessTokens
import com.github.melancholic.fintrace.core.domain.Connection
import com.github.melancholic.fintrace.core.domain.Import
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.LocalData
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.WorkspaceCreation
import kotlinx.coroutines.cancel
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals

class DataModuleTest {
    @Test
    fun `the module answers each interface once signing in gives it what it needs`() {
        // The platform's module wants a Context and an engine: the files and the engine are replaced here.
        val app = koinApplication {
            allowOverride(true)
            modules(
                dataModule,
                module {
                    single<Session> { TestSession() }
                    single<AccessTokens> { TestTokens() }
                    single<Connection> { TestConnection() }
                    single<DatabaseFiles> { TestFiles() }
                    single { CoreEngine(FakeCore().engine) }
                    single<BackgroundWork> { BackgroundWork {} }
                },
            )
        }
        val koin = app.koin

        val answered = listOf(
            koin.get<Ledger>(),
            koin.get<Outbox>(),
            koin.get<Sync>(),
            koin.get<Statistics>(),
            koin.get<LocalData>(),
            koin.get<PhoneClock>(),
            koin.get<BackgroundReplay>(),
            koin.get<WorkspaceCreation>(),
            koin.get<Import>(),
        )

        assertEquals(9, answered.size)
        koin.get<DataScope>().scope.cancel()
        app.close()
    }
}
