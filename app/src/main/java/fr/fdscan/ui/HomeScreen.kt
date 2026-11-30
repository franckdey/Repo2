package fr.fdscan.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.fdscan.data.RecentDoc
import fr.fdscan.export.Actions
import fr.fdscan.imaging.ImageIo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: ScanViewModel, onScan: () -> Unit, onReview: () -> Unit, onSettings: () -> Unit) {
    val ctx = LocalContext.current
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        if (uris.isNotEmpty()) { vm.importImages(uris); onReview() }
    }
    val googleScan = rememberGoogleScanner(
        onPages = { vm.addScannedPages(it); onReview() },
        onError = { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() },
    )
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("FD Scan", fontWeight = FontWeight.Bold) },
                actions = { IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Réglages") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = googleScan,
                icon = { Icon(Icons.Default.CameraAlt, null) },
                text = { Text("Nouveau scan") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            vm.update?.let { v ->
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.SystemUpdate, null)
                            Spacer(Modifier.width(12.dp))
                            Text("Nouvelle version ${v.versionName} disponible", Modifier.weight(1f))
                            FilledTonalButton(
                                onClick = { vm.installUpdate { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() } },
                                enabled = !vm.updating,
                            ) { Text(if (vm.updating) "Téléchargement…" else "Installer") }
                        }
                    }
                }
            }
            if (vm.pages.isNotEmpty() || vm.pending > 0) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Description, null)
                            Spacer(Modifier.width(12.dp))
                            val n = vm.pages.size + vm.pending
                            Text(vm.editing?.let { "Modification de « ${it.name} » : $n page(s)" } ?: "Scan en cours : $n page(s)",
                                Modifier.weight(1f))
                            FilledTonalButton(onClick = onReview) { Text("Reprendre") }
                        }
                    }
                }
            }
            item {
                OutlinedButton(onClick = onScan, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.PhotoCamera, null); Spacer(Modifier.width(8.dp))
                    Text("Appareil photo FD Scan (lampe réglable)")
                }
            }
            item {
                OutlinedButton(
                    onClick = { importer.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(8.dp))
                    Text("Importer des photos existantes")
                }
            }
            item {
                Text("Récents", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                Text(
                    "Chaque document reste disponible 10 jours ici, même s'il n'a pas été enregistré, pour le renvoyer, l'enregistrer ou reprendre son cadrage plus tard.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (vm.recent.isEmpty()) {
                item {
                    Text(
                        "Aucun document pour l'instant. Appuyez sur « Nouveau scan » pour commencer.",
                        Modifier.padding(vertical = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(vm.recent, key = { it.dir.name }) { doc ->
                RecentCard(vm, doc, onReview, onToast = { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() })
            }
        }
    }
}

@Composable
private fun RecentCard(vm: ScanViewModel, doc: RecentDoc, onReview: () -> Unit, onToast: (String) -> Unit) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var confirmEdit by remember { mutableStateOf(false) }
    fun edit() {
        if (vm.editRecent(doc)) onReview() else onToast("Ce document ne peut pas être modifié (photos d'origine absentes)")
    }
    if (confirmEdit) {
        AlertDialog(
            onDismissRequest = { confirmEdit = false },
            title = { Text("Modifier « ${doc.name} » ?") },
            text = { Text("Le scan en cours, pas encore transformé en document, sera abandonné.") },
            confirmButton = { TextButton(onClick = { confirmEdit = false; edit() }) { Text("Modifier") } },
            dismissButton = { TextButton(onClick = { confirmEdit = false }) { Text("Annuler") } },
        )
    }
    var askRecipient by remember { mutableStateOf(false) }
    if (askRecipient) {
        val s = vm.settings
        RecipientDialog(s.emailTo, s.emailHistory, onDismiss = { askRecipient = false }) { to ->
            askRecipient = false
            s.rememberRecipient(to)
            ctx.startActivity(Actions.emailIntent(ctx, doc.files, to,
                s.emailSubject.replace("{nom}", doc.name), s.emailBody.replace("{nom}", doc.name)))
            vm.markRecent(doc, emailed = true)
        }
    }
    val picker = rememberFolderPicker(vm, remember = false) { uri ->
        vm.saveRecent(doc, uri) { err -> onToast(err?.let { "Erreur : $it" } ?: "Enregistré") }
    }
    val date = remember(doc.createdAt) { SimpleDateFormat("EEE d MMM, HH:mm", Locale.FRANCE).format(doc.createdAt) }
    Card {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncBitmap(
                key = doc.thumbnail.path,
                modifier = Modifier.size(64.dp, 84.dp).clip(RoundedCornerShape(6.dp)),
                contentScale = ContentScale.Crop,
            ) { withContext(Dispatchers.IO) { ImageIo.decodeSampled(doc.thumbnail, 300) } }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(doc.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("$date · ${doc.pageCount} p. · ${doc.files.joinToString(", ") { it.extension.uppercase() }.let { if (it.isEmpty()) "" else it }}",
                    style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val status = buildList {
                        if (doc.savedTo != null) add("Enregistré : ${doc.savedTo}") else add("Non enregistré")
                        if (doc.emailed) add("Envoyé")
                        if (doc.printed) add("Imprimé")
                    }
                    Text(status.joinToString(" · "), style = MaterialTheme.typography.labelSmall,
                        color = if (doc.savedTo == null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary)
                }
                Text(formatRemaining(doc.expiresAt - System.currentTimeMillis()), style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray)
            }
            Column(horizontalAlignment = Alignment.End) {
                IconButton(onClick = { askRecipient = true }) { Icon(Icons.Default.Email, "Renvoyer par e-mail") }
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Plus") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (doc.editable) {
                        DropdownMenuItem(text = { Text("Modifier (cadrage, pages…)") }, leadingIcon = { Icon(Icons.Default.Crop, null) }, onClick = {
                            menu = false
                            when {
                                vm.editing?.dir == doc.dir -> onReview()
                                vm.pages.isNotEmpty() || vm.pending > 0 -> confirmEdit = true
                                else -> edit()
                            }
                        })
                    }
                    DropdownMenuItem(text = { Text("Imprimer") }, leadingIcon = { Icon(Icons.Default.Print, null) }, onClick = {
                        menu = false
                        val pdf = doc.pdf; val act = ctx.findActivity()
                        if (pdf != null && act != null) { Actions.print(act, pdf, doc.name); vm.markRecent(doc, printed = true) }
                    })
                    DropdownMenuItem(text = { Text("Enregistrer dans un dossier…") }, leadingIcon = { Icon(Icons.Default.FolderOpen, null) }, onClick = {
                        menu = false; picker()
                    })
                    DropdownMenuItem(text = { Text("Partager") }, leadingIcon = { Icon(Icons.Default.Share, null) }, onClick = {
                        menu = false; ctx.startActivity(Actions.shareIntent(ctx, doc.files, doc.name))
                    })
                    val ouvrir: (java.io.File, String) -> Unit = { f, type ->
                        menu = false
                        runCatching { ctx.startActivity(Actions.openIntent(ctx, f)) }
                            .onFailure { onToast("Aucune appli pour ouvrir un $type") }
                    }
                    doc.pdf?.let { f ->
                        DropdownMenuItem(text = { Text("Ouvrir le PDF") }, leadingIcon = { Icon(Icons.Default.OpenInNew, null) },
                            onClick = { ouvrir(f, "PDF") })
                    }
                    doc.word?.let { f ->
                        DropdownMenuItem(text = { Text("Ouvrir dans Word") }, leadingIcon = { Icon(Icons.Default.Description, null) },
                            onClick = { ouvrir(f, "document Word") })
                    }
                    doc.excel?.let { f ->
                        DropdownMenuItem(text = { Text("Ouvrir dans Excel") }, leadingIcon = { Icon(Icons.Default.TableChart, null) },
                            onClick = { ouvrir(f, "tableau Excel") })
                    }
                    DropdownMenuItem(text = { Text("Supprimer") }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = {
                        menu = false; vm.deleteRecent(doc)
                    })
                }
            }
        }
    }
}
