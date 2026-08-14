package com.interviewpractice.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.interviewpractice.app.core.ui.findActivity
import com.interviewpractice.app.feature.aisettings.AiSettingsScreen
import com.interviewpractice.app.feature.auth.AuthScreen
import com.interviewpractice.app.feature.clipboard.ClipboardScreen
import com.interviewpractice.app.feature.home.HomeScreen
import com.interviewpractice.app.feature.interviewsetup.InterviewSetupScreen
import com.interviewpractice.app.feature.profile.ProfileScreen
import com.interviewpractice.app.feature.session.SessionGateViewModel
import com.interviewpractice.app.feature.session.SessionScreen
import com.interviewpractice.app.feature.session.SessionState
import com.interviewpractice.app.feature.splash.SplashScreen
import com.interviewpractice.app.feature.voiceconsent.VoiceConsentScreen

/** Route constants. Kept as a single object so no screen has to hard-code a peer's route string. */
object Route {
    const val SPLASH = "splash"
    const val AUTH = "auth"
    const val PROFILE_SETUP = "profile_setup"
    const val HOME = "home"
    const val PROFILE_EDIT = "profile_edit"
    const val INTERVIEW_SETUP = "interview_setup"
    const val AI_SETTINGS = "ai_settings"
    const val CLIPBOARD = "clipboard"

    // Practice session flow: consent, then straight into the session. There is no enrolment step
    // -- speakers are discovered automatically as they talk.
    const val VOICE_CONSENT = "voice_consent"
    const val PRACTICE_SESSION = "practice_session"
}

// Destinations reached by forward navigation from Home rather than by a session-state change.
// The session-gate effect must never redirect away from these while they are on screen.
private val FORWARD_ONLY_ROUTES = setOf(
    Route.PROFILE_EDIT,
    Route.INTERVIEW_SETUP,
    Route.AI_SETTINGS,
    Route.CLIPBOARD,
    Route.VOICE_CONSENT,
    Route.PRACTICE_SESSION,
)

@Composable
fun InterviewPracticeNavHost(
    navController: NavHostController = rememberNavController(),
    sessionGateViewModel: SessionGateViewModel = hiltViewModel(),
) {
    val sessionState by sessionGateViewModel.sessionState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // The splash hold, Firebase's session restore and the stored profile read all run
    // concurrently. Navigation waits for all of them: whichever finishes last triggers the move,
    // so a fast restore still shows the full splash and a slow one never lands the user on the
    // wrong screen.
    var splashFinished by remember { mutableStateOf(false) }

    LaunchedEffect(splashFinished, sessionState) {
        if (!splashFinished || sessionState == SessionState.UNKNOWN) return@LaunchedEffect

        val target = when (sessionState) {
            SessionState.SIGNED_OUT -> Route.AUTH
            SessionState.NEEDS_PROFILE -> Route.PROFILE_SETUP
            SessionState.READY -> Route.HOME
            SessionState.UNKNOWN -> return@LaunchedEffect
        }

        val current = navController.currentDestination?.route
        if (current == target || current in FORWARD_ONLY_ROUTES) return@LaunchedEffect

        navController.navigate(target) {
            // Nothing above the session boundary should stay on the back stack: back from home
            // must exit the app, not return to the sign-in form or replay the splash.
            popUpTo(navController.graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }

    NavHost(
        navController = navController,
        startDestination = Route.SPLASH,
    ) {
        composable(Route.SPLASH) {
            SplashScreen(onFinished = { splashFinished = true })
        }

        composable(Route.AUTH) {
            AuthScreen()
        }

        composable(Route.PROFILE_SETUP) {
            ProfileScreen(isInitialSetup = true)
        }

        composable(Route.PROFILE_EDIT) {
            ProfileScreen(
                isInitialSetup = false,
                onSaved = { navController.popBackStack() },
                onBack = { navController.popBackStack() },
            )
        }

        composable(Route.INTERVIEW_SETUP) {
            InterviewSetupScreen(
                onSaved = { navController.popBackStack() },
                onBack = { navController.popBackStack() },
            )
        }

        composable(Route.AI_SETTINGS) {
            AiSettingsScreen(onBack = { navController.popBackStack() })
        }

        composable(Route.CLIPBOARD) {
            ClipboardScreen(onBack = { navController.popBackStack() })
        }

        composable(Route.VOICE_CONSENT) {
            VoiceConsentScreen(
                onConsentGranted = {
                    // Consent is replaced rather than stacked: returning to it after granting
                    // the microphone permission would be a dead end.
                    navController.navigate(Route.PRACTICE_SESSION) {
                        popUpTo(Route.VOICE_CONSENT) { inclusive = true }
                    }
                },
                onDeclined = { navController.popBackStack() },
            )
        }

        composable(Route.PRACTICE_SESSION) {
            SessionScreen(
                onBack = { navController.popBackStack() },
                onOpenAiSettings = { navController.navigate(Route.AI_SETTINGS) },
            )
        }

        composable(Route.HOME) {
            HomeScreen(
                onStartSession = { navController.navigate(Route.VOICE_CONSENT) },
                onEditProfile = { navController.navigate(Route.PROFILE_EDIT) },
                onOpenInterviewSetup = { navController.navigate(Route.INTERVIEW_SETUP) },
                onOpenAiSettings = { navController.navigate(Route.AI_SETTINGS) },
                onOpenClipboard = { navController.navigate(Route.CLIPBOARD) },
                onSignOut = { sessionGateViewModel.signOut(context.findActivity()) },
            )
        }
    }
}
