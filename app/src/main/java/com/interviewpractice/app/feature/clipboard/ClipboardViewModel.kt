package com.interviewpractice.app.feature.clipboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.interviewpractice.app.data.clipboard.AutoCopyPreference
import com.interviewpractice.app.data.clipboard.ClipboardWriter
import com.interviewpractice.app.domain.clipboard.ClipItem
import com.interviewpractice.app.domain.clipboard.ClipKind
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
    val autoCopyEnabled: Boolean = false,
)

@HiltViewModel
class ClipboardViewModel @Inject constructor(
    private val repository: ClipboardRepository,
    private val clipboardWriter: ClipboardWriter,
    private val autoCopyPreference: AutoCopyPreference,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ClipboardUiState(autoCopyEnabled = autoCopyPreference.isEnabled()),
    )
    val uiState: StateFlow<ClipboardUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observeClips().collect { clips ->
                _uiState.update { it.copy(clips = clips) }
            }
        }
    }

    /**
     * Copies one clip into this device's own clipboard on demand — the manual counterpart to
     * what the background service does automatically when auto-copy is on. Works for both text
     * and images; see [ClipboardWriter] for why an image needs a real file underneath it rather
     * than being copied as raw bytes.
     */
    fun copy(clip: ClipItem) {
        val succeeded = when (clip.kind) {
            ClipKind.TEXT -> clipboardWriter.writeText(clip.content)
            ClipKind.IMAGE -> clipboardWriter.writeImage(clip.content, clip.mimeType)
        }
        if (succeeded) _uiState.update { it.copy(copiedClipId = clip.id) }
    }

    /**
     * Persists the preference immediately so it survives process death, but does not start or
     * stop the service itself — starting a foreground service needs a notification permission
     * check first on API 33+, which only the screen (with access to an Activity) can run.
     */
    fun setAutoCopyPreference(enabled: Boolean) {
        autoCopyPreference.setEnabled(enabled)
        _uiState.update { it.copy(autoCopyEnabled = enabled) }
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
