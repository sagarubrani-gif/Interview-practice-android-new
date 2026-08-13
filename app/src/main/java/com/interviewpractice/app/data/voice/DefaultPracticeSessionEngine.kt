package com.interviewpractice.app.data.voice

import com.interviewpractice.app.domain.voice.LiveSpeechRecognizer
import com.interviewpractice.app.domain.voice.PracticeSessionEngine
import com.interviewpractice.app.domain.voice.RecognitionEvent
import com.interviewpractice.app.domain.voice.SessionEvent
import com.interviewpractice.app.domain.voice.SpeakerLabel
import com.interviewpractice.app.domain.voice.SpeakerRole
import com.interviewpractice.app.domain.voice.TranscriptEntry
import com.interviewpractice.app.domain.voice.UtteranceIntent
import com.interviewpractice.app.domain.voice.UtteranceIntentClassifier
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect

/**
 * Live practice session driven by the platform speech recogniser.
 *
 * Speakers are attributed by **turn-taking**, not by voice: a long enough silence between two
 * utterances is treated as the other person taking over. That is a real downgrade in accuracy from
 * voice-print diarization, and it is a deliberate trade — the platform recogniser does not expose
 * raw audio, so an embedding model cannot run alongside it, and transcription quality and Hindi
 * support matter more here than perfect labels. See ADR-010 in ARCHITECTURE.md.
 *
 * The interviewer is still inferred automatically from who asks the questions, so no manual role
 * control is needed.
 */
@Singleton
class DefaultPracticeSessionEngine @Inject constructor(
    private val speechRecognizer: LiveSpeechRecognizer,
    private val intentClassifier: UtteranceIntentClassifier,
    private val roleInferencer: InterviewerRoleInferencer,
) : PracticeSessionEngine {

    // extraBufferCapacity so a slow collector cannot stall recognition; dropping a transcript
    // line is better than blocking the recogniser callback thread.
    private val _events = MutableSharedFlow<SessionEvent>(extraBufferCapacity = 64)
    override val events: Flow<SessionEvent> = _events.asSharedFlow()

    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _detectedInterviewer = MutableStateFlow<SpeakerLabel?>(null)
    override val detectedInterviewer: StateFlow<SpeakerLabel?> = _detectedInterviewer.asStateFlow()

    private val _speakerCount = MutableStateFlow(0)
    override val speakerCount: StateFlow<Int> = _speakerCount.asStateFlow()

    private val _partialText = MutableStateFlow("")
    override val partialText: StateFlow<String> = _partialText.asStateFlow()

    private var currentSpeaker = SpeakerLabel.SPEAKER_ONE
    private var lastUtteranceEnded = 0L
    private var seenSpeakers = mutableSetOf<SpeakerLabel>()

    private var hasActiveAnswer = false
    private var lastQuestionAtMillis = 0L

    override suspend fun start(languageTag: String?) {
        currentSpeaker = SpeakerLabel.SPEAKER_ONE
        lastUtteranceEnded = 0L
        seenSpeakers = mutableSetOf()
        hasActiveAnswer = false
        lastQuestionAtMillis = 0L

        roleInferencer.reset()
        _detectedInterviewer.value = null
        _speakerCount.value = 0
        _partialText.value = ""

        _isListening.value = true
        try {
            speechRecognizer.listen(languageTag).collect { event -> onRecognition(event) }
        } finally {
            _isListening.value = false
            _partialText.value = ""
        }
    }

    private suspend fun onRecognition(event: RecognitionEvent) {
        when (event) {
            RecognitionEvent.ReadyForSpeech -> Unit

            is RecognitionEvent.SpeechStarted -> {
                // A long pause before someone starts speaking is the signal that the other person
                // has taken over. Short gaps are the same speaker continuing.
                if (lastUtteranceEnded > 0 &&
                    event.atMillis - lastUtteranceEnded > SPEAKER_SWITCH_GAP_MILLIS
                ) {
                    currentSpeaker = currentSpeaker.other()
                }
            }

            is RecognitionEvent.Partial -> _partialText.value = event.text

            is RecognitionEvent.Final -> {
                _partialText.value = ""
                onUtterance(event)
            }

            is RecognitionEvent.Failed -> {
                _events.emit(SessionEvent.Error(event.message))
            }
        }
    }

    private suspend fun onUtterance(event: RecognitionEvent.Final) {
        lastUtteranceEnded = event.endedAtMillis

        seenSpeakers.add(currentSpeaker)
        _speakerCount.value = seenSpeakers.size

        val elapsed = event.endedAtMillis - lastQuestionAtMillis
        val intent = intentClassifier.classify(
            text = event.text,
            hasActiveAnswer = hasActiveAnswer,
            millisSinceLastQuestion = elapsed,
        )
        val wasQuestion = intent != UtteranceIntent.CHATTER

        roleInferencer.record(currentSpeaker, wasQuestion)
        val interviewer = roleInferencer.currentInterviewer()
        _detectedInterviewer.value = interviewer

        val role = when {
            interviewer == null -> null
            currentSpeaker == interviewer -> SpeakerRole.INTERVIEWER
            else -> SpeakerRole.INTERVIEWEE
        }

        _events.emit(
            SessionEvent.Transcribed(
                TranscriptEntry(
                    speaker = currentSpeaker,
                    role = role,
                    text = event.text,
                    startedAtMillis = event.startedAtMillis,
                    endedAtMillis = event.endedAtMillis,
                ),
            ),
        )

        // Only the interviewer's questions are answered; answering the interviewee's own words
        // would defeat the point of detecting roles at all.
        if (role != SpeakerRole.INTERVIEWER || !wasQuestion) return

        if (intent == UtteranceIntent.NEW_QUESTION) {
            lastQuestionAtMillis = event.endedAtMillis
        }
        hasActiveAnswer = true

        _events.emit(SessionEvent.Answerable(text = event.text, intent = intent))
    }

    private fun SpeakerLabel.other(): SpeakerLabel = when (this) {
        SpeakerLabel.SPEAKER_ONE -> SpeakerLabel.SPEAKER_TWO
        else -> SpeakerLabel.SPEAKER_ONE
    }

    private companion object {
        /**
         * Silence long enough to count as the other person taking over. Tuned to sit above a
         * natural pause mid-answer but below the gap between one person finishing and the other
         * responding. Turn-taking is inherently approximate, so this will sometimes be wrong.
         */
        const val SPEAKER_SWITCH_GAP_MILLIS = 1_500L
    }
}
