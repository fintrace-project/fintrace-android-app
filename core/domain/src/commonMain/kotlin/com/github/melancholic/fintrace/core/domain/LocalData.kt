package com.github.melancholic.fintrace.core.domain

interface LocalData {
    suspend fun unsettled(): Int // waiting and refused, for the warning before signing out
    suspend fun erase()
}
