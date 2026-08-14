package com.interviewpractice.app.feature.clipboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.interviewpractice.app.domain.clipboard.ClipItem
import com.interviewpractice.app.domain.clipboard.ClipboardRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ClipboardUiState(
    val clips: List<ClipItem> = emptyList(),
    val copiedClipId: String? = null,
)

@HiltViewModel
class ClipboardViewModel @Inject constructor(
    private val repository: ClipboardRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ClipboardUiState())
    val uiState: StateFlow<ClipboardUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observeClips().collect { clips ->
                _uiState.update { it.copy(clips = clips) }
            }
        }
    }

    /** Marks a clip as read locally (for the copy-confirmation checkmark) without removing it. */
    fun markCopied(clipId: String) {
        _uiState.update { it.copy(copiedClipId = clipId) }
    }

    /**
     * Removes a clip once the person is done with it. Deliberately not automatic on display: the
     * person may want to glance at a pasted screenshot for a few seconds before dismissing it,
     * and deleting on first render would make it disappear mid-glance.
     */
    fun dismiss(clipId: String) {
        viewModelScope.launch { repository.consume(clipId) }
    }
}
