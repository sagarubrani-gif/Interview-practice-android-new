package com.interviewpractice.app.domain.profile

/**
 * How senior the interviews being practised are. Drives the difficulty and framing of generated
 * model answers.
 */
enum class InterviewLevel(val label: String) {
    FRESHER("Fresher"),
    JUNIOR("Junior"),
    MID("Mid-level"),
    SENIOR("Senior"),
    LEAD("Lead / Staff"),
}

/**
 * Everything the app knows about the person practising. Collected once after sign-up and editable
 * afterwards; used to personalise generated answers.
 *
 * Every field defaults to empty so a partially filled profile is representable without nulls.
 */
data class UserProfile(
    val fullName: String = "",
    val currentRole: String = "",
    val company: String = "",
    val yearsOfExperience: String = "",
    val skills: String = "",
    val education: String = "",
    val targetRole: String = "",
    val interviewLevel: InterviewLevel = InterviewLevel.MID,
    val preferredLanguage: String = "English",
    val additionalNotes: String = "",
) {
    /**
     * Only name and target role are required. Demanding all ten fields before the app becomes
     * usable is a poor first run; the rest improve answer quality and can be added later from
     * settings.
     */
    val isComplete: Boolean
        get() = fullName.isNotBlank() && targetRole.isNotBlank()
}
