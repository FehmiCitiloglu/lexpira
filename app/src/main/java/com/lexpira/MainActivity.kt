package com.lexpira

import android.content.Intent
import android.net.Uri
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
import com.lexpira.core.common.preferences.UserPreferences
import com.lexpira.core.common.preferences.UserPreferencesStore
import com.lexpira.core.document.DocumentRepository
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var documentRepository: DocumentRepository

    @Inject
    lateinit var preferencesStore: UserPreferencesStore

    /** Set when a PDF arrives via the Sharesheet / file manager (ACTION_VIEW). */
    private var sharedImportRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleViewIntent(intent)
        setContent {
            val prefs by preferencesStore.preferences.collectAsStateWithLifecycle(initialValue = UserPreferences())
            LexpiraApp(
                navigateToRoute = sharedImportRoute,
                appLanguage = prefs.appLanguage,
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleViewIntent(intent)
    }

    private fun handleViewIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri: Uri = intent.data ?: return
        lifecycleScope.launch {
            when (val result = documentRepository.importFromUri(uri, copyToStorage = true)) {
                is AppResult.Ok -> sharedImportRoute = "reader/${result.value.id.value}"
                is AppResult.Err -> Unit
            }
        }
    }
}