package com.interviewpractice.app.data.voice

import com.interviewpractice.app.core.common.AppResult
import com.interviewpractice.app.domain.voice.AudioCaptureSource
import com.interviewpractice.app.domain.voice.PracticeSessionEngine
import com.interviewpractice.app.domain.voice.SessionEvent
import com.interviewpractice.app.domain.voice.SpeakerEmbedder
import com.interviewpractice.app.domain.voice.SpeakerEnrollment
import com.interviewpractice.app.domain.voice.SpeakerLabel
import com.interviewpractice.app.domain.voice.SpeakerMatcher
import com.interviewpractice.app.domain.voice.SpeakerRole
import com.interviewpractice.app.domain.voice.SpeechRecognitionEngine
import com.interviewpractice.app.domain.voice.SpeechSegment
import com.interviewpractice.app.domain.voice.TranscriptEntry
import com.interviewpractice.app.domain.voice.UtteranceIntent
import com.interviewpractice.app.domain.voice.UtteranceIntentClassifier
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.firstOrNull

/**
 * Live practice session pipeline.
 *
 * One microphone stream is fanned out rather than opened twice — Android only permits a single
 * recorder, which is the constraint that ruled out `SpeechRecognizer` in the first place (see
 * ARCHITECTURE.md). Each completed [SpeechSegment] from the VAD is then transcribed and embedded
 * concurrently, since neither depends on the other and running them in sequence would add the
 * slower one's latency to every utterance.
 *
 * Only utterances from whoever currently holds [SpeakerRole.INTERVIEWER] are emitted as
 * [SessionEvent.Answerable]. That gate is the entire point of speaker detection here: in a mock
 * interview both people talk, and generating an answer every time the interviewee speaks would
 * make the feature useless.
 */
@Singleton
class DefaultPracticeSessionEngine @Inject constructor(
    private val captureSource: AudioCaptureSource,
    private val recognitionEngine: SpeechRecognitionEngine,
    private val embedder: SpeakerEmbedder,
    private val intentClassifier: UtteranceIntentClassifier,
) : PracticeSessionEngine {

    // extraBufferCapacity so a slow collector cannot stall the audio pipeline; dropping a
    // transcript line is far better than blocking microphone reads and losing audio outright.
    private val _events = MutableSharedFlow<SessionEvent>(extraBufferCapacity = 64)
    override val events: Flow<SessionEvent> = _events.asSharedFlow()

    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _interviewer = MutableStateFlow(SpeakerLabel.SPEAKER_ONE)
    override val interviewer: StateFlow<SpeakerLabel> = _interviewer.asStateFlow()

    // Context the intent classifier needs to tell a follow-up from a fresh question.
    private var hasActiveAnswer = false
    private var lastQuestionAtMillis = 0L

    override fun swapRoles() {
        _interviewer.value = when (_interviewer.value) {
            SpeakerLabel.SPEAKER_ONE -> SpeakerLabel.SPEAKER_TWO
            else -> SpeakerLabel.SPEAKER_ONE
        }
    }

    override fun setInterviewer(speaker: SpeakerLabel) {
        if (speaker != SpeakerLabel.UNKNOWN) _interviewer.value = speaker
    }

    override suspend fun start(enrollment: SpeakerEnrollment) {
        val detector = EnergyBasedVoiceActivityDetector()
        detector.reset()
        hasActiveAnswer = false
        lastQuestionAtMillis = 0L

        _isListening.value = true
        try {
            captureSource.captureFrames().collect { result ->
                when (result) {
                    is AppResult.Failure -> {
                        _events.emit(SessionEvent.Error("Microphone unavailable"))
                    }

                    is AppResult.Success -> {
                        val segment = detector.onFrame(result.data)
                        if (segment != null) {
                            processSegment(segment, enrollment)
                        }
                    }

                    AppResult.Loading -> Unit
                }
            }
        } finally {
            _isListening.value = false
        }
    }

    /**
     * Transcribes and attributes one utterance. Transcription and embedding run concurrently:
     * they are independent, and serialising them would make every utterance wait for the sum of
     * both rather than the slower of the two.
     */
    private suspend fun processSegment(
        segment: SpeechSegment,
        enrollment: SpeakerEnrollment,
    ) = coroutineScope {
        val transcriptDeferred = async {
            recognitionEngine.transcribe(segment).firstOrNull()
        }
        val embeddingDeferred = async { embedder.embed(segment) }

        val transcript = transcriptDeferred.await()
        val embedding = embeddingDeferred.await()

        val text = transcript?.text?.trim().orEmpty()
        if (text.isBlank()) return@coroutineScope

        val speaker = embedding
            ?.let { SpeakerMatcher.match(it, enrollment) }
            ?: SpeakerLabel.UNKNOWN

        val role = when (speaker) {
            SpeakerLabel.UNKNOWN -> null
            _interviewer.value -> SpeakerRole.INTERVIEWER
            else -> SpeakerRole.INTERVIEWEE
        }

        _events.emit(
            SessionEvent.Transcribed(
                TranscriptEntry(
                    speaker = speaker,
                    role = role,
                    text = text,
                    startedAtMillis = segment.startedAtMillis,
                    endedAtMillis = segment.endedAtMillis,
                ),
            ),
        )

        // An unattributable utterance is deliberately not answered. Guessing wrong here would
        // generate an answer to the interviewee's own words, which is worse than staying quiet.
        if (role != SpeakerRole.INTERVIEWER) return@coroutineScope

        val elapsed = segment.endedAtMillis - lastQuestionAtMillis
        val intent = intentClassifier.classify(
            text = text,
            hasActiveAnswer = hasActiveAnswer,
            millisSinceLastQuestion = elapsed,
        )

        if (intent == UtteranceIntent.CHATTER) return@coroutineScope

        if (intent == UtteranceIntent.NEW_QUESTION) {
            lastQuestionAtMillis = segment.endedAtMillis
        }
        hasActiveAnswer = true

        _events.emit(SessionEvent.Answerable(text = text, intent = intent))
    }
}
