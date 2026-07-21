package com.example.practiceapp.ui

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.practiceapp.ui.screens.ChatScreen
import com.example.practiceapp.ui.screens.HomeScreen
import com.example.practiceapp.ui.screens.NewSessionScreen
import com.example.practiceapp.ui.screens.SettingsScreen

@Composable
fun AppRoot() {
    val navController = rememberNavController()
    NavHost(navController = navController, startDestination = "home") {
        composable("home") { HomeScreen(navController) }
        composable("new") { NewSessionScreen(navController) }
        composable("settings") { SettingsScreen(navController) }
        composable("session/{id}") { backStackEntry ->
            val id = backStackEntry.arguments?.getString("id") ?: return@composable
            ChatScreen(navController, id)
        }
    }
}
