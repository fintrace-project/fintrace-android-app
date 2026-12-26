package com.github.melancholic.fintrace

import android.app.Application
import com.github.melancholic.fintrace.composeapp.initKoin

class FintraceApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        initKoin()
    }
}
