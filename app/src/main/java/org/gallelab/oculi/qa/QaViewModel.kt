package org.gallelab.oculi.qa

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class QaMessage(
    val query: String,
    val response: IntentResponse,
)

data class QaUiState(
    val activeSlug: String? = null,
    val draftQuery: String = "",
    val history: List<QaMessage> = emptyList(),
)

/**
 * State holder for the offline deterministic ES/EN Q&A router, ready for Stitch UI + SpeechRecognizer/TTS.
 */
class QaViewModel(
    private val intentRouter: IntentRouter,
) : ViewModel() {

    private val _uiState = MutableStateFlow(QaUiState())
    val uiState: StateFlow<QaUiState> = _uiState.asStateFlow()

    fun setActiveSlug(slug: String?) {
        _uiState.value = _uiState.value.copy(activeSlug = slug)
    }

    fun updateDraftQuery(text: String) {
        _uiState.value = _uiState.value.copy(draftQuery = text)
    }

    fun submitQuery(query: String = _uiState.value.draftQuery, preferredLanguage: QaLanguage? = null) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        val response = intentRouter.route(
            rawQuery = trimmed,
            activeSlug = _uiState.value.activeSlug,
            preferredLanguage = preferredLanguage,
        )
        _uiState.value = _uiState.value.copy(
            draftQuery = "",
            history = _uiState.value.history + QaMessage(query = trimmed, response = response),
        )
    }

    fun clearHistory() {
        _uiState.value = _uiState.value.copy(history = emptyList())
    }
}
