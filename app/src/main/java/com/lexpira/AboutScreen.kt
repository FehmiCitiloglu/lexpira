package com.lexpira

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val version = remember(context) { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty() }
    var section by remember { mutableStateOf("privacy") }
    val text by produceState("Loading…", section) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.assets.open("legal/${if (section == "privacy") "privacy" else "third-party"}.txt").bufferedReader().use { it.readText() } }
                .getOrDefault("This report has not been generated for this build.")
        }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("Privacy & licenses") }, navigationIcon = {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
    }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilterChip(section == "privacy", { section = "privacy" }, label = { Text("Privacy & AI") })
                FilterChip(section == "licenses", { section = "licenses" }, label = { Text("Third-party notices") })
            }
            Text("Version $version · Offline-first · Optional BYOK AI", style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 16.dp))
            SelectionContainer { LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(text.split("\n\n")) { paragraph -> Text(paragraph, style = MaterialTheme.typography.bodyMedium) }
            } }
        }
    }
}
