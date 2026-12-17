package com.retail.shelf.data.media

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object ShortsRecorderState {

    const val MAX_DURATION_SEC = 60

    data class RecordingUiState(
        val isRecording: Boolean = false,
        val elapsedSec: Int = 0,
        val maxDurationSec: Int = MAX_DURATION_SEC,
        val lastSavedUri: Uri? = null,
        val lastDurationSec: Int = 0,
        val errorMessage: String? = null,
    )

    private val _state = MutableStateFlow(RecordingUiState())
    val state: StateFlow<RecordingUiState> = _state.asStateFlow()

    fun onStarted() {
        _state.value = RecordingUiState(
            isRecording = true,
            elapsedSec = 0,
            maxDurationSec = MAX_DURATION_SEC,
            lastSavedUri = null,
            lastDurationSec = 0,
            errorMessage = null,
        )
    }

    fun onTick(elapsedSec: Int) {
        if (!_state.value.isRecording) return
        _state.value = _state.value.copy(elapsedSec = elapsedSec)
    }

    fun onFinished(uri: Uri?, durationSec: Int) {
        _state.value = RecordingUiState(
            isRecording = false,
            elapsedSec = 0,
            maxDurationSec = MAX_DURATION_SEC,
            lastSavedUri = uri,
            lastDurationSec = durationSec.coerceAtLeast(1),
            errorMessage = null,
        )
    }

    fun onError(message: String) {
        _state.value = _state.value.copy(
            isRecording = false,
            elapsedSec = 0,
            errorMessage = message,
        )
    }

    fun clearLastResult() {
        _state.value = _state.value.copy(lastSavedUri = null, lastDurationSec = 0)
    }

    fun clearError() {
        _state.value = _state.value.copy(errorMessage = null)
    }
}
