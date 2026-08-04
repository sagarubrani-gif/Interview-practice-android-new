package com.interviewpractice.app.data.voice

import com.interviewpractice.app.core.common.AppResult
import com.interviewpractice.app.domain.voice.AudioCaptureSource
import com.interviewpractice.app.domain.voice.AudioConfig
import com.interviewpractice.app.domain.voice.EnrollmentState
import com.interviewpractice.app.domain.voice.SpeakerEmbedder
import com.interviewpractice.app.domain.voice.SpeakerEmbedding
import com.interviewpractice.app.domain.voice.SpeakerEnroller
import com.interviewpractice.app.domain.voice.SpeakerEnrollment
import com.interviewpractice.app.domain.voice.SpeakerLabel
import com.interviewpractice.app.domain.voice.SpeechSegment
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/**
 * Captures a reference voice print per speaker by recording until enough *speech* (as opposed to
 * elapsed time) has been collected.
 *
 * Gating on speech duration rather than wall-clock matters: a fixed five-second timer that catches
 * someone hesitating produces a voice print built mostly from silence, and every later match
 * against it is degraded. The VAD decides what counts.
 */
@Singleton
class DefaultSpeakerEnroller @Inject constructor(
    private val captureSource: AudioCaptureSource,
    private val embedder: SpeakerEmbedder,
) : SpeakerEnroller {

    private val _state = MutableStateFlow<EnrollmentState>(EnrollmentState.Idle)
    override val state: StateFlow<EnrollmentState> = _state.asStateFlow()

    private val _enrolledSpeakers = MutableStateFlow<Set<SpeakerLabel>>(emptySet())
    override val enrolledSpeakers: StateFlow<Set<SpeakerLabel>> = _enrolledSpeakers.asStateFlow()

    private var speakerOne: SpeakerEmbedding? = null
    private var speakerTwo: SpeakerEmbedding? = null

    override fun completedEnrollment(): SpeakerEnrollment? {
        val one = speakerOne ?: return null
        val two = speakerTwo ?: return null
        return SpeakerEnrollment(speakerOne = one, speakerTwo = two)
    }

    override fun reset() {
        speakerOne = null
        speakerTwo = null
        _enrolledSpeakers.value = emptySet()
        _state.value = EnrollmentState.Idle
    }

    override suspend fun enroll(speaker: SpeakerLabel) {
        if (speaker == SpeakerLabel.UNKNOWN) {
            _state.value = EnrollmentState.Failed("Cannot enroll an unknown speaker")
            return
        }

        _state.value = EnrollmentState.WaitingFor(speaker)

        val detector = EnergyBasedVoiceActivityDetector()
        detector.reset()

        val collected = ArrayList<Short>()
        var speechSamples = 0
        val requiredSamples =
            (SpeakerEnroller.REQUIRED_SPEECH_SECONDS * AudioConfig.SAMPLE_RATE).toInt()

        try {
            captureSource.captureFrames().first { result ->
                when (result) {
                    is AppResult.Failure -> {
                        _state.value = EnrollmentState.Failed("Microphone unavailable")
                        true // stop collecting
                    }

                    is AppResult.Success -> {
                        val frame = result.data

                        // Keep every sample for the embedding, but only count frames the VAD
                        // considers speech toward the requirement.
                        collected.ensureCapacity(collected.size + frame.size)
                        frame.forEach { collected.add(it) }

                        if (detector.isSpeechFrame(frame)) {
                            speechSamples += frame.size
                            _state.value = EnrollmentState.Recording(
                                speaker = speaker,
                                secondsCaptured = speechSamples.toFloat() / AudioConfig.SAMPLE_RATE,
                            )
                        }

                        speechSamples >= requiredSamples
                    }

                    AppResult.Loading -> false
                }
            }
        } catch (e: Exception) {
            _state.value = EnrollmentState.Failed(e.message ?: "Enrollment failed")
            return
        }

        if (_state.value is EnrollmentState.Failed) return

        if (speechSamples < requiredSamples) {
            _state.value = EnrollmentState.Failed("Not enough speech captured")
            return
        }

        val segment = SpeechSegment(
            samples = collected.toShortArray(),
            startedAtMillis = 0L,
            endedAtMillis = (collected.size * 1000L) / AudioConfig.SAMPLE_RATE,
        )

        val embedding = embedder.embed(segment)
        if (embedding == null) {
            _state.value = EnrollmentState.Failed("Could not build a voice print")
            return
        }

        when (speaker) {
            SpeakerLabel.SPEAKER_ONE -> speakerOne = embedding
            SpeakerLabel.SPEAKER_TWO -> speakerTwo = embedding
            SpeakerLabel.UNKNOWN -> Unit
        }

        _enrolledSpeakers.value = _enrolledSpeakers.value + speaker
        _state.value = EnrollmentState.Captured(speaker)

        completedEnrollment()?.let { enrollment ->
            _state.value = EnrollmentState.Complete(enrollment)
        }
    }
}
