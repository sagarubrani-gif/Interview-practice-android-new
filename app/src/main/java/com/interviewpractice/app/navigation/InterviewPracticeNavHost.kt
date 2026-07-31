package com.interviewpractice.app.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.interviewpractice.app.feature.home.HomeScreen
import com.interviewpractice.app.feature.splash.SplashScreen

/** Route constants. Kept as a single object so no screen has to hard-code a peer's route string. */
object Route {
    const val SPLASH = "splash"
    const val HOME = "home"
}

@Composable
fun InterviewPracticeNavHost(
    navController: NavHostController = rememberNavController(),
) {
    NavHost(
        navController = navController,
        startDestination = Route.SPLASH,
    ) {
        composable(Route.SPLASH) {
            SplashScreen(
                onFinished = {
                    // Splash is popped so back from home exits the app rather than
                    // replaying the animation.
                    navController.navigate(Route.HOME) {
                        popUpTo(Route.SPLASH) { inclusive = true }
                    }
                },
            )
        }

        composable(Route.HOME) {
            HomeScreen()
        }
    }
}
