package com.lexpira

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.designsystem.LexpiraTheme
import com.lexpira.feature.aisettings.AiSettingsScreen
import com.lexpira.feature.library.LibraryScreen
import com.lexpira.feature.reader.ReaderWorkspaceScreen
import com.lexpira.feature.settings.SettingsScreen
import com.lexpira.feature.settings.StylusDiagnosticsScreen

object Routes {
    const val LIBRARY = "library"
    const val READER = "reader/{documentId}?page={page}&captureId={captureId}"
    const val SETTINGS = "settings"
    const val AI_SETTINGS = "ai_settings"
    const val STYLUS_DIAGNOSTICS = "stylus_diagnostics"
    const val RESEARCH_NOTEBOOK = "research"
    const val VOCABULARY = "vocabulary"
    const val ABOUT = "about"
    const val NOTE_EDITOR = "note_editor/{annotationId}"

    fun reader(documentId: String, page: Int? = null, captureId: String? = null): String =
        "reader/$documentId?page=${page ?: -1}&captureId=${android.net.Uri.encode(captureId.orEmpty())}"
}

@Composable
fun LexpiraApp(
    navigateToRoute: String? = null,
    appLanguage: AppLanguage = AppLanguage.SYSTEM,
) {
    LexpiraTheme(appLanguage = appLanguage) {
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
                    onOpenResearch = { navController.navigate(Routes.RESEARCH_NOTEBOOK) },
                    onOpenVocabulary = { navController.navigate(Routes.VOCABULARY) },
                )
            }
            composable(
                route = Routes.READER,
                arguments = listOf(
                    navArgument("documentId") { type = NavType.StringType },
                    navArgument("page") {
                        type = NavType.IntType
                        defaultValue = -1
                    },
                    navArgument("captureId") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { entry ->
                val documentId = entry.arguments?.getString("documentId").orEmpty()
                val page = entry.arguments?.getInt("page") ?: -1
                ReaderWorkspaceScreen(
                    documentId = documentId,
                    initialPage = page,
                    sourceCaptureId = entry.arguments?.getString("captureId")?.takeIf { it.isNotEmpty() },
                    onBack = { navController.popBackStack() },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    onOpenAiSettings = { navController.navigate(Routes.AI_SETTINGS) },
                    onOpenResearch = { navController.navigate(Routes.RESEARCH_NOTEBOOK) },
                    onOpenVocabulary = { navController.navigate(Routes.VOCABULARY) },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenStylusDiagnostics = { navController.navigate(Routes.STYLUS_DIAGNOSTICS) },
                    onOpenAiSettings = { navController.navigate(Routes.AI_SETTINGS) },
                    onOpenAbout = { navController.navigate(Routes.ABOUT) },
                )
            }
            composable(Routes.ABOUT) { AboutScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.VOCABULARY) {
                com.lexpira.feature.dictionary.VocabularyScreen(
                    onBack = { navController.popBackStack() },
                    onOpenSource = { documentId, pageIndex, captureId ->
                        navController.navigate(Routes.reader(documentId, pageIndex, captureId))
                    },
                )
            }
            composable(Routes.AI_SETTINGS) {
                AiSettingsScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.STYLUS_DIAGNOSTICS) {
                StylusDiagnosticsScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.RESEARCH_NOTEBOOK) {
                com.lexpira.feature.research.ResearchNotebookScreen(
                    onNavigateToSource = { documentId, pageIndex ->
                        navController.navigate(Routes.reader(documentId, pageIndex))
                    },
                    onEditNote = { annotationId ->
                        navController.navigate("note_editor/$annotationId")
                    },
                    onBack = { navController.popBackStack() },
                )
            }
            composable(
                route = Routes.NOTE_EDITOR,
                arguments = listOf(navArgument("annotationId") { type = NavType.StringType }),
            ) { entry ->
                val annotationId = entry.arguments?.getString("annotationId").orEmpty()
                com.lexpira.feature.research.NoteEditorScreen(
                    annotationId = annotationId,
                    documentId = "",
                    pageIndex = 0,
                    initialQuote = "",
                    onDone = { navController.popBackStack() },
                )
            }
        }
    }
}
