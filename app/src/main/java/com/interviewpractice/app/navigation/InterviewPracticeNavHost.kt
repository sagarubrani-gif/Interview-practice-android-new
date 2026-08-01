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
import com.interviewpractice.app.feature.auth.AuthGateViewModel
import com.interviewpractice.app.feature.auth.AuthScreen
import com.interviewpractice.app.feature.auth.AuthState
import com.interviewpractice.app.feature.home.HomeScreen
import com.interviewpractice.app.feature.splash.SplashScreen

/** Route constants. Kept as a single object so no screen has to hard-code a peer's route string. */
object Route {
    const val SPLASH = "splash"
    const val AUTH = "auth"
    const val HOME = "home"
}

@Composable
fun InterviewPracticeNavHost(
    navController: NavHostController = rememberNavController(),
    authGateViewModel: AuthGateViewModel = hiltViewModel(),
) {
    val authState by authGateViewModel.authState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // The splash hold and Firebase's session restore run concurrently. Navigation waits for both:
    // whichever finishes last triggers the move, so a fast restore still shows the full splash and
    // a slow one never lands the user on the wrong screen.
    var splashFinished by remember { mutableStateOf(false) }

    LaunchedEffect(splashFinished, authState) {
        if (!splashFinished || authState == AuthState.UNKNOWN) return@LaunchedEffect

        val target = if (authState == AuthState.SIGNED_IN) Route.HOME else Route.AUTH
        if (navController.currentDestination?.route == target) return@LaunchedEffect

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

        composable(Route.HOME) {
            HomeScreen(onSignOut = { authGateViewModel.signOut(context.findActivity()) })
        }
    }
}
