package com.interviewpractice.app.domain.profile

import kotlinx.serialization.Serializable

/**
 * How senior the interviews being practised are. Drives the difficulty and framing of generated
 * model answers.
 *
 * Serialised by entry name, so entries may be added freely but must not be renamed or removed
 * without a migration for profiles already on disk.
 */
@Serializable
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
 * Every field has a default, and that is what makes stored profiles forward and backward
 * compatible: a blob written by an older build simply omits newer fields and they fall back to
 * these values on decode.
 */
@Serializable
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
     * usable is a poor first run; the rest improve answer quality and can be added later.
     */
    val isComplete: Boolean
        get() = fullName.isNotBlank() && targetRole.isNotBlank()

    /**
     * Trims every free-text field. Applied before persisting so storage never holds stray
     * whitespace, and so a whitespace-only language does not blank out the default.
     */
    fun normalised() = copy(
        fullName = fullName.trim(),
        currentRole = currentRole.trim(),
        company = company.trim(),
        yearsOfExperience = yearsOfExperience.trim(),
        skills = skills.trim(),
        education = education.trim(),
        targetRole = targetRole.trim(),
        preferredLanguage = preferredLanguage.trim().ifBlank { "English" },
        additionalNotes = additionalNotes.trim(),
    )
}
