package com.interviewpractice.app.domain.interviewsetup

import kotlinx.serialization.Serializable

/** Serialised by entry name — entries may be added freely but not renamed or removed. */
@Serializable
enum class InterviewType(val label: String) {
    TECHNICAL("Technical"),
    BEHAVIORAL("Behavioral"),
    SYSTEM_DESIGN("System design"),
    CASE_STUDY("Case study"),
    MIXED("Mixed"),
}

@Serializable
enum class Difficulty(val label: String) {
    EASY("Easy"),
    MEDIUM("Medium"),
    HARD("Hard"),
}

@Serializable
enum class AnswerLength(val label: String) {
    CONCISE("Concise"),
    STANDARD("Standard"),
    DETAILED("Detailed"),
}

@Serializable
enum class AnswerTone(val label: String) {
    CONVERSATIONAL("Conversational"),
    FORMAL("Formal"),
    CONFIDENT("Confident"),
}

/**
 * Defaults applied when generating a model answer. Distinct from [UserProfile][com.interviewpractice.app.domain.profile.UserProfile]:
 * the profile describes the person, this describes the interview they are about to practise, and
 * every field here is expected to change from session to session.
 *
 * Every field has a default so this is meaningful even before the user has touched it — there is
 * no first-run gate on this screen the way there is on the profile.
 */
@Serializable
data class InterviewSetup(
    val interviewType: InterviewType = InterviewType.TECHNICAL,
    val programmingLanguage: String = "",
    val framework: String = "",
    val difficulty: Difficulty = Difficulty.MEDIUM,
    val answerLength: AnswerLength = AnswerLength.STANDARD,
    val answerTone: AnswerTone = AnswerTone.CONVERSATIONAL,
    val answerLanguage: String = "English",
    val extraPrompt: String = "",
) {
    fun normalised() = copy(
        programmingLanguage = programmingLanguage.trim(),
        framework = framework.trim(),
        answerLanguage = answerLanguage.trim().ifBlank { "English" },
        extraPrompt = extraPrompt.trim(),
    )
}
