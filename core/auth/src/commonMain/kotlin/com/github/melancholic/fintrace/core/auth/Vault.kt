package com.github.melancholic.fintrace.core.auth

// Text kept encrypted, and out of every backup.
internal interface Vault {
    // Null when there is none, or it cannot be read any more.
    suspend fun read(name: String): String?

    // Durable once it returns; throws when it could not be written.
    suspend fun write(name: String, value: String)

    suspend fun delete(name: String)
}
