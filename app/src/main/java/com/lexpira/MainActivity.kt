package com.lexpira

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.i18n.AppStrings
import com.lexpira.core.common.preferences.UserPreferences
import com.lexpira.core.common.preferences.UserPreferencesStore
import com.lexpira.core.document.DocumentRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var documentRepository: DocumentRepository

    @Inject
    lateinit var preferencesStore: UserPreferencesStore

    /** Set when a PDF arrives via ACTION_VIEW / ACTION_SEND or a notification deep-link. */
    private var pendingRoute by mutableStateOf<String?>(null)

    /** Set when opening/importing a shared PDF fails so the user sees a clear message. */
    private var intentErrorMessage by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)
        setContent {
            val prefs by preferencesStore.preferences.collectAsStateWithLifecycle(initialValue = UserPreferences())
            LexpiraApp(
                navigateToRoute = pendingRoute,
                onRouteHandled = { pendingRoute = null },
                intentErrorMessage = intentErrorMessage,
                onDismissIntentError = { intentErrorMessage = null },
                appLanguage = prefs.appLanguage,
                appThemeMode = prefs.appThemeMode,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val deepLinkRoute = IntentRouteValidator.validateNavigateRoute(
            intent.getStringExtra(EXTRA_NAVIGATE_ROUTE),
        )
        if (deepLinkRoute != null) {
            pendingRoute = deepLinkRoute
            return
        }

        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> extractSharedStreamUri(intent)
            else -> null
        }
        if (uri == null) return

        // Handle tomevo://doc/{documentId}#page={oneBasedPage} deep links (e.g., from Obsidian exports)
        if (uri.scheme.equals("tomevo", ignoreCase = true)) {
            IntentRouteValidator.parseTomevoDocDeepLink(uri)?.let { validatedRoute ->
                pendingRoute = validatedRoute
            }
            return
        }

        // Security boundary: reject non-content/file URIs and file:// URIs pointing at app-private storage.
        val appDataCanonical = runCatching { applicationInfo.dataDir?.let { java.io.File(it).canonicalPath } }.getOrNull()
        if (!IntentRouteValidator.isSafeExternalDocumentUri(uri, appDataCanonical)) {
            lifecycleScope.launch {
                val prefs = preferencesStore.preferences.first()
                val strings = AppStrings.forLanguage(prefs.appLanguage)
                intentErrorMessage = strings.library.openIntentImportFailed
            }
            return
        }

        lifecycleScope.launch {
            val prefs = preferencesStore.preferences.first()
            val strings = AppStrings.forLanguage(prefs.appLanguage)
            when (val result = documentRepository.importFromUri(uri, copyToStorage = prefs.copyImportedDocuments)) {
                is AppResult.Ok -> {
                    intentErrorMessage = null
                    pendingRoute = Routes.reader(result.value.id.value)
                }
                is AppResult.Err -> {
                    intentErrorMessage = strings.formatAppError(
                        result.error,
                        strings.library.openIntentImportFailed,
                    )
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSharedStreamUri(intent: Intent): Uri? {
        val stream = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
        }
        if (stream != null) return stream
        val clip = intent.clipData
        if (clip != null && clip.itemCount > 0) {
            return clip.getItemAt(0).uri
        }
        return intent.data
    }

    companion object {
        const val EXTRA_NAVIGATE_ROUTE = "com.lexpira.extra.NAVIGATE_ROUTE"
    }
}