package com.github.melancholic.fintrace.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.melancholic.fintrace.core.domain.Connection
import com.github.melancholic.fintrace.core.domain.ConnectionSettings
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ConnectionField { BASE_URL, ISSUER, ACCESS_ID, ACCESS_SECRET }

data class ConnectionForm(
    val baseUrl: String = "",
    val issuer: String = "",
    val accessClientId: String = "",
    // Only what was typed here: a stored secret is never shown again.
    val secret: String = "",
    val secretStored: Boolean = false,
    val signedIn: Boolean = false,
    val fault: ConnectionField? = null,
    val notSaved: Boolean = false,
    val saved: Boolean = false,
) {
    override fun toString() = "ConnectionForm($baseUrl)"
}

class ConnectionViewModel(
    private val connection: Connection,
    session: Session,
) : ViewModel() {
    private val current = MutableStateFlow(ConnectionForm(signedIn = session.state.value is SessionState.SignedIn))
    val form = current.asStateFlow()
    private var typed = false

    init {
        viewModelScope.launch {
            // Blank until the secure storage was read.
            val stored = connection.settings.first { it.baseUrl.isNotBlank() }
            if (!typed) {
                current.update {
                    it.copy(
                        baseUrl = stored.baseUrl,
                        issuer = stored.issuer,
                        accessClientId = stored.accessClientId.orEmpty(),
                        secretStored = stored.accessClientSecret != null,
                    )
                }
            }
        }
    }

    fun edit(change: (ConnectionForm) -> ConnectionForm) {
        typed = true
        current.update { change(it).copy(fault = null, notSaved = false) }
    }

    fun save() {
        val form = current.value
        val stored = connection.settings.value
        val id = form.accessClientId.trim()
        // Kept only for the same server and id: another server must not be sent it.
        val kept = stored.accessClientSecret.takeIf {
            id == stored.accessClientId && form.baseUrl.trim().trimEnd('/').equals(stored.baseUrl, ignoreCase = true)
        }
        val secret = form.secret.ifBlank { null } ?: kept.takeIf { id.isNotEmpty() }
        viewModelScope.launch {
            try {
                connection.change(ConnectionSettings(form.baseUrl, form.issuer, id.ifEmpty { null }, secret))
                current.update { it.copy(secret = "", saved = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                // The refusal names the field at fault.
                val fault = when (e.message) {
                    "baseUrl" -> ConnectionField.BASE_URL
                    "issuer" -> ConnectionField.ISSUER
                    "accessClientId" -> ConnectionField.ACCESS_ID
                    "accessClientSecret" -> ConnectionField.ACCESS_SECRET
                    else -> null
                }
                current.update { it.copy(fault = fault, notSaved = fault == null) }
            } catch (_: Exception) {
                current.update { it.copy(notSaved = true) }
            }
        }
    }
}
