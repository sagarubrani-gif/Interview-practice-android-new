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
import com.interviewpractice.app.feature.auth.AuthScreen
import com.interviewpractice.app.feature.home.HomeScreen
import com.interviewpractice.app.feature.profile.ProfileScreen
import com.interviewpractice.app.feature.session.SessionGateViewModel
import com.interviewpractice.app.feature.session.SessionState
import com.interviewpractice.app.feature.splash.SplashScreen

/** Route constants. Kept as a single object so no screen has to hard-code a peer's route string. */
object Route {
    const val SPLASH = "splash"
    const val AUTH = "auth"
    const val PROFILE_SETUP = "profile_setup"
    const val HOME = "home"
    const val PROFILE_EDIT = "profile_edit"
}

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
        // Editing a profile from home is a normal forward navigation, not a session change, so it
        // must not be yanked back to home by this effect.
        if (current == target || current == Route.PROFILE_EDIT) return@LaunchedEffect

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

        composable(Route.HOME) {
            HomeScreen(
                onEditProfile = { navController.navigate(Route.PROFILE_EDIT) },
                onSignOut = { sessionGateViewModel.signOut(context.findActivity()) },
            )
        }
    }
}
