package com.lexpira.feature.dictionary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lexpira.core.dictionary.language.OcrPage
import com.lexpira.core.dictionary.language.OcrWord

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OcrPageSheet(loading: Boolean, page: OcrPage?, message: String?, onWord: (OcrWord) -> Unit,
    onRetry: () -> Unit, onDismiss: () -> Unit, onRepair: ((OcrWord) -> Unit)? = null) {
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 650.dp), contentPadding = PaddingValues(20.dp)) {
            item {
                Text("Recognized page words", style = MaterialTheme.typography.headlineSmall)
                Text("On-device Latin-script OCR. Recognition can contain errors; choose a word to look it up. Hover targeting is also available on this page after recognition.")
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                message?.let { Text(it) }
                OutlinedTextField(query, { query = it.take(100) }, label = { Text("Find a recognized word") }, modifier = Modifier.fillMaxWidth())
            }
            val words = page?.words.orEmpty().filter { it.text.contains(query, ignoreCase = true) }
            items(words.take(500)) { word -> Row {
                TextButton(onClick = { onWord(word) }) { Text(word.text) }
                if (onRepair != null) TextButton(onClick = { onRepair(word) }) { Text("Re-anchor saved source") }
            } }
            if (words.size > 500) item { Text("Showing the first 500 matches. Search to narrow the list.") }
            item { TextButton(onClick = onRetry, enabled = !loading) { Text("Recognize current page") } }
        }
    }
}
