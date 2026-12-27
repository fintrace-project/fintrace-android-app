package com.github.melancholic.fintrace

import android.os.Bundle
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module

// The app over a FakeWorld: adb shell am start -S -n com.github.melancholic.fintrace/.FakeActivity --es scenario PENDING
class FakeActivity : MainActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Kept over a rotation, with what was written into it.
        if (savedInstanceState == null || !loaded) {
            load(FakeWorld(Scenario.valueOf(intent.getStringExtra("scenario") ?: Scenario.ORDINARY.name)))
            loaded = true
        }
        super.onCreate(savedInstanceState)
    }

    private fun load(world: FakeWorld) = loadKoinModules(
        module {
            single { world } // for a test to add what no scenario holds
            single { world.ledger }
            single { world.outbox }
            single { world.sync }
            single { world.session }
            single { world.connection }
            single { world.localData }
            single { world.statistics }
            single { world.clock }
            single { world.creation }
            single { world.imports }
        },
    )

    private companion object {
        var loaded = false
    }
}
