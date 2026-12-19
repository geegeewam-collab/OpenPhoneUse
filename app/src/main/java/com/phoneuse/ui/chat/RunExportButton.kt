package com.phoneuse.ui.chat

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.phoneuse.chat.*
import com.phoneuse.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun RunExportButton(messages: List<ChatMessage>, reply: ChatMessage) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember(reply.id) { mutableStateOf(false) }
    var include by remember(reply.id) { mutableStateOf(false) }
    var pending by remember(reply.id) { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val report = pending
        pending = null
        if (uri != null && report != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use { it.write(report) } }.isSuccess
            }
            Toast.makeText(context, if (ok) "Saved" else "Couldn’t save", Toast.LENGTH_SHORT).show()
            if (ok) { open = false; include = false }
        }
    }
    TextButton(onClick = { include = false; open = true }) { Text("Export this run") }
    if (!open) return
    val preview = remember(messages, reply, include) { runReport(messages, reply, include) }
    AlertDialog(
        onDismissRequest = { open = false; include = false },
        title = { Text("Review before saving") },
        text = {
            Column {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(include, { include = it })
                    Text("Include private text, results, queries and links")
                }
                Text(preview, Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()))
            }
        },
        confirmButton = {
            TextButton(onClick = { pending = preview; save.launch("Jarvis-${reply.id}.txt") }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = { open = false; include = false }) { Text("Cancel") } },
    )
}
