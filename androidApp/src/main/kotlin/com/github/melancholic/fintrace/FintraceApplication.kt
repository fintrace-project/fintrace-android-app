package com.github.melancholic.fintrace

import android.app.Application
import android.content.Context
import com.github.melancholic.fintrace.composeapp.initKoin
import org.koin.dsl.module

class FintraceApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        initKoin(module { single<Context> { this@FintraceApplication } })
    }
}
