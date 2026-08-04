package com.interviewpractice.app.data.voice

import com.interviewpractice.app.core.common.AppResult
import com.interviewpractice.app.domain.voice.AudioCaptureSource
import com.interviewpractice.app.domain.voice.PracticeSessionEngine
import com.interviewpractice.app.domain.voice.SessionEvent
import com.interviewpractice.app.domain.voice.SpeakerEmbedder
import com.interviewpractice.app.domain.voice.SpeakerLabel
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
 * Live practice session pipeline, fully automatic.
 *
 * One microphone stream is fanned out rather than opened twice — Android only permits a single
 * recorder, which is the constraint that ruled out `SpeechRecognizer` in the first place (see
 * ARCHITECTURE.md). Each completed [SpeechSegment] from the VAD is then transcribed and embedded
 * concurrently, since neither depends on the other and running them in sequence would add the
 * slower one's latency to every utterance.
 *
 * Speakers are discovered by [OnlineSpeakerClusterer] as they talk, and the interviewer is
 * inferred by [InterviewerRoleInferencer] from who is actually asking questions. Only the
 * interviewer's questions produce [SessionEvent.Answerable] — that gate is the entire point of
 * speaker detection here: in a mock interview both people talk, and answering everything would
 * make the feature useless.
 */
@Singleton
class DefaultPracticeSessionEngine @Inject constructor(
    private val captureSource: AudioCaptureSource,
    private val recognitionEngine: SpeechRecognitionEngine,
    private val embedder: SpeakerEmbedder,
    private val intentClassifier: UtteranceIntentClassifier,
    private val clusterer: OnlineSpeakerClusterer,
    private val roleInferencer: InterviewerRoleInferencer,
) : PracticeSessionEngine {

    // extraBufferCapacity so a slow collector cannot stall the audio pipeline; dropping a
    // transcript line is far better than blocking microphone reads and losing audio outright.
    private val _events = MutableSharedFlow<SessionEvent>(extraBufferCapacity = 64)
    override val events: Flow<SessionEvent> = _events.asSharedFlow()

    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _detectedInterviewer = MutableStateFlow<SpeakerLabel?>(null)
    override val detectedInterviewer: StateFlow<SpeakerLabel?> = _detectedInterviewer.asStateFlow()

    private val _speakerCount = MutableStateFlow(0)
    override val speakerCount: StateFlow<Int> = _speakerCount.asStateFlow()

    // Context the intent classifier needs to tell a follow-up from a fresh question.
    private var hasActiveAnswer = false
    private var lastQuestionAtMillis = 0L

    override suspend fun start() {
        val detector = EnergyBasedVoiceActivityDetector()
        detector.reset()
        clusterer.reset()
        roleInferencer.reset()

        hasActiveAnswer = false
        lastQuestionAtMillis = 0L
        _detectedInterviewer.value = null
        _speakerCount.value = 0

        _isListening.value = true
        try {
            captureSource.captureFrames().collect { result ->
                when (result) {
                    is AppResult.Failure -> {
                        _events.emit(SessionEvent.Error("Microphone unavailable"))
                    }

                    is AppResult.Success -> {
                        val segment = detector.onFrame(result.data)
                        if (segment != null) processSegment(segment)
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
    private suspend fun processSegment(segment: SpeechSegment) = coroutineScope {
        val transcriptDeferred = async {
            recognitionEngine.transcribe(segment).firstOrNull()
        }
        val embeddingDeferred = async { embedder.embed(segment) }

        val transcript = transcriptDeferred.await()
        val embedding = embeddingDeferred.await()

        val text = transcript?.text?.trim().orEmpty()
        if (text.isBlank()) return@coroutineScope

        val speaker = embedding
            ?.let { clusterer.assign(it) }
            ?: SpeakerLabel.UNKNOWN
        _speakerCount.value = clusterer.speakerCount()

        // Intent is classified for every utterance, not just the interviewer's, because role
        // inference needs to know who is asking questions before it can decide who is asking
        // the most of them.
        val elapsed = segment.endedAtMillis - lastQuestionAtMillis
        val intent = intentClassifier.classify(
            text = text,
            hasActiveAnswer = hasActiveAnswer,
            millisSinceLastQuestion = elapsed,
        )
        val wasQuestion = intent != UtteranceIntent.CHATTER

        roleInferencer.record(speaker, wasQuestion)
        val interviewer = roleInferencer.currentInterviewer()
        _detectedInterviewer.value = interviewer

        val role = when {
            speaker == SpeakerLabel.UNKNOWN || interviewer == null -> null
            speaker == interviewer -> SpeakerRole.INTERVIEWER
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

        // Only the interviewer's questions are answered. An unattributable utterance is
        // deliberately not answered either: guessing wrong would generate an answer to the
        // interviewee's own words, which is worse than staying quiet.
        if (role != SpeakerRole.INTERVIEWER || !wasQuestion) return@coroutineScope

        if (intent == UtteranceIntent.NEW_QUESTION) {
            lastQuestionAtMillis = segment.endedAtMillis
        }
        hasActiveAnswer = true

        _events.emit(SessionEvent.Answerable(text = text, intent = intent))
    }
}
