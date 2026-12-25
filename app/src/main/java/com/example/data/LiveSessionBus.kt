package com.example.data

import com.example.model.LiveSessionState
import com.example.model.ServiceStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Lightweight in-process event bus syncing foreground capture service, floating overlay, and UI.
 */
object LiveSessionBus {
    private const val MAX_RECENT_LINES = 8

    private val _state = MutableStateFlow(LiveSessionState())
    val state: StateFlow<LiveSessionState> = _state.asStateFlow()

    fun setRunning(running: Boolean) {
        _state.update {
            it.copy(
                isRunning = running,
                status = if (running) ServiceStatus.LISTENING else ServiceStatus.IDLE,
                errorMessage = if (running) null else it.errorMessage,
                isDubbingSpeaking = if (running) it.isDubbingSpeaking else false,
            )
        }
    }

    fun setStatus(status: ServiceStatus, errorMessage: String? = null) {
        _state.update {
            it.copy(
                status = status,
                errorMessage = errorMessage,
            )
        }
    }

    fun setDemoOverlayVisible(visible: Boolean) {
        _state.update { it.copy(isDemoOverlayVisible = visible) }
    }

    fun setDubbingSpeaking(speaking: Boolean) {
        _state.update { it.copy(isDubbingSpeaking = speaking) }
    }

    fun appendSubtitleLine(line: String) {
        val cleaned = line.trim()
        if (cleaned.isEmpty()) return
        _state.update { current ->
            val updatedRecent = (listOf(cleaned) + current.recentLines)
                .distinct()
                .take(MAX_RECENT_LINES)
            current.copy(
                currentSubtitle = cleaned,
                recentLines = updatedRecent,
                status = if (current.isRunning) ServiceStatus.LISTENING else current.status,
                errorMessage = null,
            )
        }
    }

    fun clearHistory() {
        _state.update { it.copy(currentSubtitle = "", recentLines = emptyList()) }
    }
}
