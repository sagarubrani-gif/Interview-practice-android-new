package com.interviewpractice.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.interviewpractice.app.core.designsystem.InterviewPracticeTheme
import com.interviewpractice.app.navigation.InterviewPracticeNavHost
import dagger.hilt.android.AndroidEntryPoint

/**
 * Single activity host. All screens are composables reached through the nav graph; this class
 * should stay this small.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            InterviewPracticeTheme {
                InterviewPracticeNavHost()
            }
        }
    }
}
