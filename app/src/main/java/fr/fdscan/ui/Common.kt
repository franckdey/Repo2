package fr.fdscan.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile

fun Context.findActivity(): Activity? {
    var c = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/** Displays a bitmap produced asynchronously. */
@Composable
fun AsyncBitmap(
    key: Any,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    loader: suspend () -> Bitmap?,
) {
    val bmp by produceState<Bitmap?>(null, key) { value = runCatching { loader() }.getOrNull() }
    Box(modifier, contentAlignment = Alignment.Center) {
        val b = bmp
        if (b == null || b.isRecycled) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
            CircularProgressIndicator()
        } else {
            Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = contentScale)
        }
    }
}

/** System folder picker; remembers the permission across reboots. */
@Composable
fun rememberFolderPicker(vm: ScanViewModel, remember: Boolean = true, onPicked: (Uri) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            if (remember) {
                vm.settings.folderUri = uri
                vm.settings.folderName = DocumentFile.fromTreeUri(ctx, uri)?.name ?: "Dossier"
            }
            onPicked(uri)
        }
    }
    return { launcher.launch(vm.settings.folderUri) }
}

fun formatRemaining(ms: Long): String {
    if (ms <= 0) return "expiré"
    val h = ms / 3_600_000
    val m = (ms / 60_000) % 60
    if (h >= 48) return "encore ${h / 24} jours"
    return if (h > 0) "encore ${h} h ${m.toString().padStart(2, '0')}" else "encore $m min"
}

/** Adresses déjà utilisées, à toucher pour les reprendre. */
@Composable
fun RecipientSuggestions(history: List<String>, current: String, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    val others = history.filterNot { it.equals(current.trim(), ignoreCase = true) }
    if (others.isEmpty()) return
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        others.forEach { SuggestionChip(onClick = { onPick(it) }, label = { Text(it) }) }
    }
}

/** Demande le destinataire avant d'ouvrir la messagerie ; prérempli avec la dernière adresse. */
@Composable
fun RecipientDialog(initial: String, history: List<String>, onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var to by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Envoyer à") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    to, { to = it }, label = { Text("Destinataire(s)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Séparez plusieurs adresses par une virgule") },
                )
                RecipientSuggestions(history, to) { to = it }
            }
        },
        confirmButton = { TextButton(onClick = { onSend(to.trim()) }, enabled = to.contains('@')) { Text("Envoyer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
