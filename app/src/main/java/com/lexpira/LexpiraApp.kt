package com.lexpira

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.lexpira.core.designsystem.LexpiraTheme
import com.lexpira.feature.aisettings.AiSettingsScreen
import com.lexpira.feature.library.LibraryScreen
import com.lexpira.feature.reader.ReaderScreen
import com.lexpira.feature.settings.SettingsScreen
import com.lexpira.feature.settings.StylusDiagnosticsScreen

object Routes {
    const val LIBRARY = "library"
    const val READER = "reader/{documentId}"
    const val SETTINGS = "settings"
    const val AI_SETTINGS = "ai_settings"
    const val STYLUS_DIAGNOSTICS = "stylus_diagnostics"

    fun reader(documentId: String) = "reader/$documentId"
}

@Composable
fun LexpiraApp(navigateToRoute: String? = null) {
    LexpiraTheme {
        val navController = rememberNavController()

        LaunchedEffect(navigateToRoute) {
            navigateToRoute?.let { route ->
                navController.navigate(route) {
                    popUpTo(Routes.LIBRARY)
                }
            }
        }

        NavHost(navController = navController, startDestination = Routes.LIBRARY) {
            composable(Routes.LIBRARY) {
                LibraryScreen(
                    onOpenDocument = { documentId ->
                        navController.navigate(Routes.reader(documentId))
                    },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onOpenAiSettings = { navController.navigate(Routes.AI_SETTINGS) },
                )
            }
            composable(
                route = Routes.READER,
                arguments = listOf(navArgument("documentId") { type = NavType.StringType }),
            ) { entry ->
                val documentId = entry.arguments?.getString("documentId").orEmpty()
                ReaderScreen(
                    documentId = documentId,
                    onBack = { navController.popBackStack() },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenStylusDiagnostics = { navController.navigate(Routes.STYLUS_DIAGNOSTICS) },
                    onOpenAiSettings = { navController.navigate(Routes.AI_SETTINGS) },
                )
            }
            composable(Routes.AI_SETTINGS) {
                AiSettingsScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.STYLUS_DIAGNOSTICS) {
                StylusDiagnosticsScreen(onBack = { navController.popBackStack() })
            }
        }
    }
}