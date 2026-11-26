package com.lexpira

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.lexpira.core.common.preferences.AppLanguage
import com.lexpira.core.common.preferences.AppThemeMode
import com.lexpira.core.designsystem.LexpiraTheme
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.feature.aisettings.AiSettingsScreen
import com.lexpira.feature.library.LibraryScreen
import com.lexpira.feature.reader.ReaderWorkspaceScreen
import com.lexpira.feature.settings.BackupAndSyncScreen
import com.lexpira.feature.settings.SettingsScreen
import com.lexpira.feature.settings.StylusDiagnosticsScreen

object Routes {
    const val LIBRARY = "library"
    const val READER = "reader/{documentId}?page={page}&captureId={captureId}"
    const val SETTINGS = "settings"
    const val BACKUP_SYNC = "backup_sync"
    const val AI_SETTINGS = "ai_settings"
    const val STYLUS_DIAGNOSTICS = "stylus_diagnostics"
    const val RESEARCH_NOTEBOOK = "research"
    const val VOCABULARY = "vocabulary"
    const val DICTIONARY_PACKS = "dictionary_packs"
    const val STUDY_SESSION = "study_session?deckId={deckId}&resume={resume}"
    const val CARD_EDITOR = "card_editor/{noteId}"
    const val MANUAL_CARD_CREATOR = "manual_card_creator"
    const val IMAGE_OCCLUSION_EDITOR = "image_occlusion_editor?noteId={noteId}&excerptId={excerptId}"
    const val FSRS_OPTIMIZER = "fsrs_optimizer"
    const val LEARNING_SETTINGS = "learning_settings"
    const val ABOUT = "about"
    const val NOTE_EDITOR = "note_editor/{annotationId}"
    const val NEW_SYNTHESIS_NOTE = "note_editor_new_synthesis"
    const val SYNTHESIS_MATRIX = "synthesis_matrix"
    const val KNOWLEDGE_GRAPH = "knowledge_graph"

    fun reader(documentId: String, page: Int? = null, captureId: String? = null): String =
        "reader/$documentId?page=${page ?: -1}&captureId=${android.net.Uri.encode(captureId.orEmpty())}"

    fun studySession(deckId: String? = null, resume: Boolean = true): String =
        "study_session?deckId=${android.net.Uri.encode(deckId.orEmpty())}&resume=$resume"

    fun cardEditor(noteId: String): String =
        "card_editor/${android.net.Uri.encode(noteId)}"

    fun imageOcclusionEditor(noteId: String? = null, excerptId: String? = null): String =
        "image_occlusion_editor?noteId=${android.net.Uri.encode(noteId.orEmpty())}&excerptId=${android.net.Uri.encode(excerptId.orEmpty())}"
}

@Composable
fun LexpiraApp(
    navigateToRoute: String? = null,
    onRouteHandled: () -> Unit = {},
    intentErrorMessage: String? = null,
    onDismissIntentError: () -> Unit = {},
    appLanguage: AppLanguage = AppLanguage.SYSTEM,
    appThemeMode: AppThemeMode = AppThemeMode.SYSTEM,
) {
    val isDarkTheme = when (appThemeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
    LexpiraTheme(darkTheme = isDarkTheme, appLanguage = appLanguage) {
        val navController = rememberNavController()
        val strings = LocalAppStrings.current

        LaunchedEffect(navigateToRoute) {
            navigateToRoute?.let { route ->
                navController.navigate(route) {
                    popUpTo(Routes.LIBRARY)
                    launchSingleTop = true
                }
                onRouteHandled()
            }
        }

        if (intentErrorMessage != null) {
            AlertDialog(
                onDismissRequest = onDismissIntentError,
                title = { Text(strings.common.appName) },
                text = { Text(intentErrorMessage) },
                confirmButton = {
                    TextButton(onClick = onDismissIntentError) {
                        Text(strings.common.ok)
                    }
                },
            )
        }

        NavHost(navController = navController, startDestination = Routes.LIBRARY) {
            composable(Routes.LIBRARY) {
                LibraryScreen(
                    onOpenDocument = { documentId ->
                        navController.navigate(Routes.reader(documentId))
                    },
                    onOpenDocumentAtPage = { documentId, pageIndex ->
                        navController.navigate(Routes.reader(documentId, page = pageIndex))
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
                    onOpenImageOcclusion = { excerptId ->
                        navController.navigate(Routes.imageOcclusionEditor(excerptId = excerptId))
                    },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenStylusDiagnostics = { navController.navigate(Routes.STYLUS_DIAGNOSTICS) },
                    onOpenAiSettings = { navController.navigate(Routes.AI_SETTINGS) },
                    onOpenBackupAndSync = { navController.navigate(Routes.BACKUP_SYNC) },
                    onOpenAbout = { navController.navigate(Routes.ABOUT) },
                )
            }
            composable(Routes.BACKUP_SYNC) {
                BackupAndSyncScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.ABOUT) { AboutScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.VOCABULARY) {
                com.lexpira.feature.learning.ui.VocabularyStudioScreen(
                    onBack = { navController.popBackStack() },
                    onStartReview = { deckId, resume ->
                        navController.navigate(Routes.studySession(deckId, resume))
                    },
                    onEditNote = { noteId ->
                        navController.navigate(Routes.cardEditor(noteId))
                    },
                    onOpenSettingsAndExport = {
                        navController.navigate(Routes.LEARNING_SETTINGS)
                    },
                    onOpenDictionaryPacks = {
                        navController.navigate(Routes.DICTIONARY_PACKS)
                    },
                    onOpenSource = { documentId, pageIndex, captureId ->
                        navController.navigate(Routes.reader(documentId, pageIndex, captureId))
                    },
                    onCreateManualCard = {
                        navController.navigate(Routes.MANUAL_CARD_CREATOR)
                    },
                    onOpenOptimizer = {
                        navController.navigate(Routes.FSRS_OPTIMIZER)
                    },
                )
            }
            composable(Routes.DICTIONARY_PACKS) {
                com.lexpira.feature.dictionary.VocabularyScreen(
                    onBack = { navController.popBackStack() },
                    onOpenSource = { documentId, pageIndex, captureId ->
                        navController.navigate(Routes.reader(documentId, pageIndex, captureId))
                    },
                    onOpenLearningStudio = {
                        navController.navigate(Routes.VOCABULARY) {
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable(
                route = Routes.STUDY_SESSION,
                arguments = listOf(
                    navArgument("deckId") { type = NavType.StringType; defaultValue = "" },
                    navArgument("resume") { type = NavType.BoolType; defaultValue = true },
                ),
            ) { entry ->
                val deckId = entry.arguments?.getString("deckId")?.takeIf { it.isNotEmpty() }
                val resume = entry.arguments?.getBoolean("resume") ?: true
                com.lexpira.feature.learning.ui.StudySessionScreen(
                    deckId = deckId,
                    resumeExisting = resume,
                    onBack = { navController.popBackStack() },
                    onOpenSource = { documentId, pageIndex, captureId ->
                        navController.navigate(Routes.reader(documentId, pageIndex, captureId))
                    },
                    onEditNote = { noteId ->
                        navController.navigate(Routes.cardEditor(noteId))
                    },
                )
            }
            composable(
                route = Routes.CARD_EDITOR,
                arguments = listOf(navArgument("noteId") { type = NavType.StringType }),
            ) { entry ->
                val noteId = entry.arguments?.getString("noteId").orEmpty()
                com.lexpira.feature.learning.ui.CardEditorScreen(
                    noteId = noteId,
                    onBack = { navController.popBackStack() },
                    onEditImageOcclusion = { id ->
                        navController.navigate(Routes.imageOcclusionEditor(noteId = id))
                    },
                )
            }
            composable(Routes.MANUAL_CARD_CREATOR) {
                com.lexpira.feature.learning.ui.ManualCardCreatorScreen(
                    onBack = { navController.popBackStack() },
                    onOpenImageOcclusion = {
                        navController.navigate(Routes.imageOcclusionEditor())
                    },
                )
            }
            composable(
                route = Routes.IMAGE_OCCLUSION_EDITOR,
                arguments = listOf(
                    navArgument("noteId") { type = NavType.StringType; defaultValue = "" },
                    navArgument("excerptId") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { entry ->
                val noteId = entry.arguments?.getString("noteId")?.takeIf { it.isNotEmpty() }
                val excerptId = entry.arguments?.getString("excerptId")?.takeIf { it.isNotEmpty() }
                com.lexpira.feature.learning.ui.ImageOcclusionEditorScreen(
                    noteId = noteId,
                    excerptId = excerptId,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(Routes.FSRS_OPTIMIZER) {
                com.lexpira.feature.learning.ui.FsrsOptimizerScreen(
                    onBack = { navController.popBackStack() },
                )
            }
            composable(Routes.LEARNING_SETTINGS) {
                com.lexpira.feature.learning.ui.LearningSettingsAndExportScreen(
                    onBack = { navController.popBackStack() },
                    onOpenOptimizer = { navController.navigate(Routes.FSRS_OPTIMIZER) },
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
                    onCreateSynthesisNote = {
                        navController.navigate(Routes.NEW_SYNTHESIS_NOTE)
                    },
                    onOpenMatrix = {
                        navController.navigate(Routes.SYNTHESIS_MATRIX)
                    },
                    onOpenGraph = {
                        navController.navigate(Routes.KNOWLEDGE_GRAPH)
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
                    onNavigateToSource = { docId, page ->
                        navController.navigate(Routes.reader(docId, page))
                    },
                    onDone = { navController.popBackStack() },
                )
            }
            composable(Routes.NEW_SYNTHESIS_NOTE) {
                com.lexpira.feature.research.NoteEditorScreen(
                    annotationId = null,
                    documentId = "",
                    pageIndex = 0,
                    initialQuote = "",
                    onNavigateToSource = { docId, page ->
                        navController.navigate(Routes.reader(docId, page))
                    },
                    onDone = { navController.popBackStack() },
                )
            }
            composable(Routes.SYNTHESIS_MATRIX) {
                com.lexpira.feature.research.matrix.SynthesisMatrixScreen(
                    onBack = { navController.popBackStack() },
                    onNavigateToDocument = { docId ->
                        navController.navigate(Routes.reader(docId))
                    },
                    onOpenAnnotation = { annId ->
                        navController.navigate("note_editor/$annId")
                    },
                )
            }
            composable(Routes.KNOWLEDGE_GRAPH) {
                com.lexpira.feature.research.graph.KnowledgeGraphScreen(
                    onBack = { navController.popBackStack() },
                    onEditNote = { annId ->
                        navController.navigate("note_editor/$annId")
                    },
                    onNavigateToSource = { docId, page ->
                        navController.navigate(Routes.reader(docId, page))
                    },
                )
            }
        }
    }
}
