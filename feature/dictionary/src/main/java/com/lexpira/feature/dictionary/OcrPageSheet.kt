package com.lexpira.feature.dictionary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lexpira.core.designsystem.LocalAppStrings
import com.lexpira.core.dictionary.language.OcrPage
import com.lexpira.core.dictionary.language.OcrWord

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OcrPageSheet(loading: Boolean, page: OcrPage?, message: String?, onWord: (OcrWord) -> Unit,
    onRetry: () -> Unit, onDismiss: () -> Unit, onRepair: ((OcrWord) -> Unit)? = null) {
    val strings = LocalAppStrings.current
    var query by remember { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 650.dp), contentPadding = PaddingValues(20.dp)) {
            item {
                Text(strings.vocabulary.ocrTitle, style = MaterialTheme.typography.headlineSmall)
                Text(strings.vocabulary.ocrDescription)
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                message?.let { Text(it) }
                OutlinedTextField(query, { query = it.take(100) }, label = { Text(strings.vocabulary.ocrSearchLabel) }, modifier = Modifier.fillMaxWidth())
            }
            val words = page?.words.orEmpty().filter { it.text.contains(query, ignoreCase = true) }
            items(words.take(500)) { word -> Row {
                TextButton(onClick = { onWord(word) }) { Text(word.text) }
                if (onRepair != null) TextButton(onClick = { onRepair(word) }) { Text(strings.vocabulary.ocrReanchorBtn) }
            } }
            if (words.size > 500) item { Text(strings.vocabulary.ocrFirst500Notice) }
            item { TextButton(onClick = onRetry, enabled = !loading) { Text(strings.vocabulary.ocrRecognizeCurrentBtn) } }
        }
    }
}
