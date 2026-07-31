package com.interviewpractice.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * Application entry point. Annotated with [HiltAndroidApp] to trigger generation of the
 * Hilt component hierarchy rooted at the application container.
 */
@HiltAndroidApp
class InterviewPracticeApp : Application()
