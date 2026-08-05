package com.interviewpractice.app.domain.ai

import com.interviewpractice.app.domain.interviewsetup.AnswerLength
import com.interviewpractice.app.domain.interviewsetup.AnswerTone
import com.interviewpractice.app.domain.interviewsetup.InterviewSetup
import com.interviewpractice.app.domain.profile.UserProfile
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Assembles the prompt sent to an AI provider for a practice question.
 *
 * This is where the user's profile and interview setup finally earn their keep: without them the
 * app would return the same generic answer to everyone, which is no more useful than a search
 * engine. The system prompt frames the model as an interview coach producing a *model answer to
 * study*, not a script to read out — the app is for rehearsing and reviewing, and the prompt says
 * so explicitly rather than leaving the framing to chance.
 */
@Singleton
class InterviewPromptBuilder @Inject constructor() {

    fun buildMessages(
        profile: UserProfile,
        setup: InterviewSetup,
        question: String,
        recentTranscript: List<String> = emptyList(),
        images: List<ImageAttachment> = emptyList(),
    ): List<ChatMessage> {
        val messages = mutableListOf(
            ChatMessage(ChatMessage.Role.SYSTEM, buildSystemPrompt(profile, setup)),
        )

        if (recentTranscript.isNotEmpty()) {
            messages += ChatMessage(
                ChatMessage.Role.USER,
                buildString {
                    appendLine("Recent conversation, for context:")
                    recentTranscript.forEach { line -> appendLine(line) }
                },
            )
        }

        // A pasted screenshot with no typed question is still a question: it is almost always a
        // coding problem or job description the user wants addressed.
        val questionText = question.trim().ifBlank {
            if (images.isNotEmpty()) {
                "Answer the interview question shown in this image."
            } else {
                question.trim()
            }
        }

        messages += ChatMessage(
            role = ChatMessage.Role.USER,
            content = questionText,
            images = images,
        )
        return messages
    }

    private fun buildSystemPrompt(profile: UserProfile, setup: InterviewSetup): String =
        buildString {
            appendLine(
                "You are an interview coach helping someone rehearse for job interviews. They " +
                    "are practising, either alone or with a friend playing the interviewer. " +
                    "Produce a strong model answer they can study, learn from, and adapt in " +
                    "their own words.",
            )
            appendLine()

            appendLine("About the candidate:")
            appendLine("- Name: ${profile.fullName.ifBlank { "not given" }}")
            appendLine("- Target role: ${profile.targetRole.ifBlank { "not given" }}")
            appendLine("- Seniority being practised for: ${profile.interviewLevel.label}")
            if (profile.currentRole.isNotBlank()) {
                appendLine("- Current role: ${profile.currentRole}")
            }
            if (profile.company.isNotBlank()) appendLine("- Company: ${profile.company}")
            if (profile.yearsOfExperience.isNotBlank()) {
                appendLine("- Years of experience: ${profile.yearsOfExperience}")
            }
            if (profile.skills.isNotBlank()) appendLine("- Skills: ${profile.skills}")
            if (profile.education.isNotBlank()) appendLine("- Education: ${profile.education}")
            if (profile.additionalNotes.isNotBlank()) {
                appendLine("- Additional context: ${profile.additionalNotes}")
            }
            appendLine()

            appendLine("This interview:")
            appendLine("- Type: ${setup.interviewType.label}")
            appendLine("- Difficulty: ${setup.difficulty.label}")
            if (setup.programmingLanguage.isNotBlank()) {
                appendLine("- Programming language: ${setup.programmingLanguage}")
            }
            if (setup.framework.isNotBlank()) appendLine("- Framework: ${setup.framework}")
            appendLine()

            appendLine("How to answer:")
            appendLine("- Length: ${setup.answerLength.guidance()}")
            appendLine("- Tone: ${setup.answerTone.guidance()}")
            appendLine("- Write in ${setup.answerLanguage}.")
            appendLine(
                "- Speak as the candidate, in the first person, so the answer can be practised " +
                    "aloud as written.",
            )
            appendLine(
                "- Ground the answer in the candidate's own background above wherever it is " +
                    "relevant. Do not invent experience they have not mentioned.",
            )
            if (setup.extraPrompt.isNotBlank()) {
                appendLine("- ${setup.extraPrompt}")
            }

            // The transcript comes from on-device speech recognition, which has no punctuation and
            // makes mistakes. Saying so stops the model treating a mis-transcription as a
            // deliberate word choice and answering the wrong question confidently.
            appendLine()
            appendLine(
                "A spoken question is transcribed on-device, so it may be lowercase, " +
                    "unpunctuated, or contain recognition errors. Infer what was most likely " +
                    "meant. If it is too garbled to answer, say briefly what you think was " +
                    "asked and answer that. If an image is attached, read the question from it.",
            )
        }

    private fun AnswerLength.guidance(): String = when (this) {
        AnswerLength.CONCISE -> "Keep it short — a few sentences, the core point only."
        AnswerLength.STANDARD -> "A normal spoken answer, roughly 30 to 60 seconds aloud."
        AnswerLength.DETAILED -> "Thorough, with structure and examples, but still speakable."
    }

    private fun AnswerTone.guidance(): String = when (this) {
        AnswerTone.CONVERSATIONAL -> "Natural and conversational, as in a real interview."
        AnswerTone.FORMAL -> "Professional and measured."
        AnswerTone.CONFIDENT -> "Direct and self-assured, without overstating."
    }
}
